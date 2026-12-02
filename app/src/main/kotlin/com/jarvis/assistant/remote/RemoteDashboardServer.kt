package com.jarvis.assistant.remote

import android.content.Context
import com.jarvis.assistant.system.HardwareInspector
import com.jarvis.core.data.repository.ActivityLogRepository
import com.jarvis.core.data.repository.RemoteAccessRepository
import com.jarvis.core.data.repository.WorkflowRepository
import com.jarvis.core.data.security.SecureCredentialStore
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class RemoteServerState(
    val isRunning: Boolean = false,
    val bindUrl: String = "",
    val activePairingCode: String = "",
    val pairingExpiresAtMs: Long = 0L,
    val activeSessionsCount: Int = 0,
    val lastClientIp: String = "",
    val errorMessage: String? = null
)

/**
 * Optional Authenticated Local Wi-Fi Remote Dashboard Server (DISABLED by default).
 * Security controls:
 * - 6-digit expiring one-time pairing code -> issues 256-bit bearer token stored ONLY as SHA-256 hash
 * - Expiring session tokens (24h)
 * - Per-IP token-bucket rate limiting (max 30 req / minute)
 * - Connection audit logs & instant remote-access revocation
 * - Serves responsive futuristic HUD web dashboard with optional Web Speech API voice input
 */
class RemoteDashboardServer(
    private val context: Context,
    private val remoteRepo: RemoteAccessRepository,
    private val workflowRepo: WorkflowRepository,
    private val logRepo: ActivityLogRepository,
    private val onCommandSubmitted: suspend (String) -> String,
    private val onEmergencyStop: () -> Unit,
    private val statusProvider: () -> ExecutionProgress
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val random = SecureRandom()

    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null
    private val rateCounters = ConcurrentHashMap<String, Pair<Long, Int>>()

    private val _state = MutableStateFlow(RemoteServerState())
    val state: StateFlow<RemoteServerState> = _state.asStateFlow()

    fun generatePairingCode(): String {
        val code = "%06d".format(random.nextInt(1_000_000))
        val expires = System.currentTimeMillis() + 5 * 60_000L
        _state.value = _state.value.copy(activePairingCode = code, pairingExpiresAtMs = expires)
        return code
    }

    fun start(port: Int = 8765): Result<String> {
        if (_state.value.isRunning) return Result.success(_state.value.bindUrl)
        return runCatching {
            val socket = ServerSocket(port)
            serverSocket = socket
            val ip = resolveLocalWifiIp()
            val url = "http://$ip:$port"
            val code = generatePairingCode()
            _state.value = _state.value.copy(
                isRunning = true,
                bindUrl = url,
                activePairingCode = code,
                errorMessage = null
            )
            acceptJob = scope.launch {
                logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.SECURITY, "Remote dashboard started", "Listening on $url (pairing required)")
                while (isActive && !socket.isClosed) {
                    val client = runCatching { socket.accept() }.getOrNull() ?: break
                    launch { handleClient(client) }
                }
            }
            url
        }.onFailure { err ->
            _state.value = _state.value.copy(isRunning = false, errorMessage = err.localizedMessage)
        }
    }

    fun stop() {
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _state.value = RemoteServerState(isRunning = false)
    }

    suspend fun revokeAllSessions() {
        remoteRepo.revokeAll()
        _state.value = _state.value.copy(activeSessionsCount = 0)
        logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.SECURITY, "Revoked all remote devices", "All bearer tokens invalidated")
    }

    /** Exposed for unit testing of pairing + token auth + rate limiting without opening sockets */
    suspend fun pairWithCode(code: String, deviceName: String, clientIp: String): Result<Pair<String, PairedRemoteDevice>> {
        val cur = _state.value
        val now = System.currentTimeMillis()
        if (cur.activePairingCode.isBlank() || now > cur.pairingExpiresAtMs) {
            return Result.failure(SecurityException("Pairing code expired. Generate a new code on the Android device."))
        }
        if (code.trim() != cur.activePairingCode) {
            logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.SECURITY, "Failed pairing attempt", "Invalid code from $clientIp")
            return Result.failure(SecurityException("Invalid pairing code."))
        }
        val rawBytes = ByteArray(32).also { random.nextBytes(it) }
        val rawToken = rawBytes.joinToString("") { "%02x".format(it) }
        val device = PairedRemoteDevice(
            id = "dev_${UUID.randomUUID().toString().take(8)}",
            deviceName = deviceName.trim().take(60).ifBlank { "Remote Browser" },
            tokenHash = SecureCredentialStore.sha256Hex(rawToken),
            pairedAtMs = now,
            expiresAtMs = now + 24 * 3600_000L,
            lastSeenMs = now,
            lastIp = clientIp,
            isRevoked = false
        )
        remoteRepo.saveDevice(device)
        // Consume one-time pairing code immediately
        _state.value = _state.value.copy(activePairingCode = "", activeSessionsCount = _state.value.activeSessionsCount + 1, lastClientIp = clientIp)
        logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.SECURITY, "Paired remote device '${device.deviceName}'", "IP=$clientIp, expires in 24h")
        return Result.success(rawToken to device)
    }

    fun isRateLimited(clientIp: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val windowMs = 60_000L
        val current = rateCounters[clientIp]
        return if (current == null || nowMs - current.first > windowMs) {
            rateCounters[clientIp] = nowMs to 1
            false
        } else {
            val nextCount = current.second + 1
            rateCounters[clientIp] = current.first to nextCount
            nextCount > 30
        }
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { sock ->
            sock.soTimeout = 8_000
            val ip = sock.inetAddress?.hostAddress ?: "unknown"
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val out = sock.getOutputStream()

            if (isRateLimited(ip)) {
                writeResponse(out, 429, "application/json", """{"error":"Rate limit exceeded. Slow down."}""")
                return
            }

            val requestLine = reader.readLine() ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val path = parts[1].substringBefore("?")

            val headers = mutableMapOf<String, String>()
            var line: String?
            while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                val idx = line!!.indexOf(':')
                if (idx > 0) {
                    headers[line!!.substring(0, idx).trim().lowercase()] = line!!.substring(idx + 1).trim()
                }
            }
            val contentLength = headers["content-length"]?.toIntOrNull()?.coerceIn(0, 16_384) ?: 0
            val bodyChars = CharArray(contentLength)
            if (contentLength > 0) {
                reader.read(bodyChars, 0, contentLength)
            }
            val body = String(bodyChars)

            // Serve responsive HUD web dashboard at "/"
            if (method == "GET" && (path == "/" || path == "/index.html")) {
                writeResponse(out, 200, "text/html; charset=utf-8", buildDashboardHtml())
                return
            }

            // Pairing endpoint (only unauthenticated POST allowed — requires live 6-digit code)
            if (method == "POST" && path == "/api/pair") {
                val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                val code = obj?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
                val deviceName = obj?.get("deviceName")?.jsonPrimitive?.contentOrNull.orEmpty()
                val res = pairWithCode(code, deviceName, ip)
                if (res.isSuccess) {
                    val (token, dev) = res.getOrThrow()
                    val respJson = buildJsonObject {
                        put("token", token)
                        put("deviceId", dev.id)
                        put("expiresAtMs", dev.expiresAtMs)
                    }.toString()
                    writeResponse(out, 200, "application/json", respJson)
                } else {
                    writeResponse(out, 401, "application/json", """{"error":"${res.exceptionOrNull()?.message ?: "Unauthorized"}"}""")
                }
                return
            }

            // All control endpoints strictly require valid non-revoked, non-expired Bearer token
            val bearer = headers["authorization"]?.removePrefix("Bearer ")?.trim().orEmpty()
            val authedDevice = if (bearer.isNotBlank()) remoteRepo.authenticateToken(bearer, ip) else null
            if (authedDevice == null) {
                writeResponse(out, 401, "application/json", """{"error":"Authentication required. Pair with a 6-digit code first."}""")
                return
            }
            _state.value = _state.value.copy(lastClientIp = ip)

            when {
                method == "GET" && path == "/api/status" -> {
                    val hw = HardwareInspector.inspect(context)
                    val exec = statusProvider()
                    val payload = buildJsonObject {
                        put("device", authedDevice.deviceName)
                        put("batteryPercent", hw.batteryPercent)
                        put("isCharging", hw.isCharging)
                        put("availableRamMb", hw.availableRamMb)
                        put("totalRamMb", hw.totalRamMb)
                        put("executionStatus", exec.status.name)
                        put("executionStep", exec.currentStepDescription)
                    }.toString()
                    writeResponse(out, 200, "application/json", payload)
                }
                method == "GET" && path == "/api/workflows" -> {
                    val workflows = workflowRepo.getAll().map {
                        buildJsonObject {
                            put("id", it.id)
                            put("name", it.name)
                            put("steps", it.steps.size)
                            put("risk", it.highestRisk.name)
                        }
                    }
                    writeResponse(out, 200, "application/json", JsonArray(workflows).toString())
                }
                method == "POST" && path == "/api/command" -> {
                    val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                    val text = obj?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty().trim()
                    if (text.isBlank()) {
                        writeResponse(out, 400, "application/json", """{"error":"Empty command"}""")
                    } else {
                        logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.INFO, "Remote command from ${authedDevice.deviceName}", text.take(120))
                        val reply = onCommandSubmitted(text)
                        val resp = buildJsonObject { put("reply", reply) }.toString()
                        writeResponse(out, 200, "application/json", resp)
                    }
                }
                method == "POST" && path == "/api/stop" -> {
                    onEmergencyStop()
                    logRepo.log(LogCategory.REMOTE_ACCESS, LogSeverity.SECURITY, "Remote Emergency Stop", "Triggered by ${authedDevice.deviceName}")
                    writeResponse(out, 200, "application/json", """{"status":"stopped"}""")
                }
                else -> writeResponse(out, 404, "application/json", """{"error":"Not found"}""")
            }
        }
    }

    private fun writeResponse(out: OutputStream, status: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            429 -> "Too Many Requests"
            else -> "Error"
        }
        val header = "HTTP/1.1 $status $statusText\r\n" +
            "Content-Type: $contentType\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun resolveLocalWifiIp(): String {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                ?.hostAddress ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    private fun buildDashboardHtml(): String = """
        <!doctype html>
        <html lang="en">
        <head>
        <meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>JARVIS Remote HUD</title>
        <style>
        body{background:#050810;color:#d8f8ff;font-family:system-ui,sans-serif;margin:0;padding:16px}
        .card{background:#0a1224;border:1px solid #00a8ff55;border-radius:14px;padding:14px;margin-bottom:12px}
        h1{color:#00f0ff;font-size:20px;margin:0 0 8px}
        input,button{border-radius:10px;border:1px solid #00a8ff77;padding:10px;font-size:15px}
        input{background:#050810;color:#fff;width:100%;box-sizing:border-box;margin-bottom:8px}
        button{background:#00a8ff;color:#050810;font-weight:700;cursor:pointer;margin-right:8px}
        .stop{background:#ff3355;color:#fff}
        #log{white-space:pre-wrap;font-size:14px;max-height:260px;overflow:auto;background:#04070e;padding:10px;border-radius:10px}
        </style>
        </head>
        <body>
        <h1>JARVIS // REMOTE HUD</h1>
        <div class="card" id="pairCard">
          <b>Pair Device (Local Wi-Fi / VPN)</b>
          <input id="devName" placeholder="Device name (e.g. iPad)" value="Remote Device">
          <input id="code" placeholder="6-digit pairing code shown on Android">
          <button onclick="pair()">Pair</button>
        </div>
        <div class="card" id="ctrlCard" style="display:none">
          <div id="status">Loading device telemetry...</div><br>
          <input id="cmd" placeholder="Enter command for JARVIS...">
          <button onclick="sendCmd()">Send</button>
          <button onclick="voiceCmd()">Voice</button>
          <button class="stop" onclick="eStop()">EMERGENCY STOP</button>
          <div id="log" style="margin-top:10px"></div>
          <div id="wfs" style="margin-top:10px"></div>
        </div>
        <script>
        let token=localStorage.getItem('jarvis_token')||'';
        function showCtrl(){if(token){document.getElementById('pairCard').style.display='none';document.getElementById('ctrlCard').style.display='block';refresh();}}
        async function pair(){
          const r=await fetch('/api/pair',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({code:document.getElementById('code').value,deviceName:document.getElementById('devName').value})});
          const d=await r.json();
          if(d.token){token=d.token;localStorage.setItem('jarvis_token',token);showCtrl();}else{alert(d.error||'Pairing failed');}
        }
        async function refresh(){
          const r=await fetch('/api/status',{headers:{'Authorization':'Bearer '+token}});
          if(r.status===401){localStorage.removeItem('jarvis_token');location.reload();return;}
          const d=await r.json();
          document.getElementById('status').innerText='Battery: '+d.batteryPercent+'% | RAM free: '+d.availableRamMb+' MB | Task: '+d.executionStatus+' '+d.executionStep;
          const wr=await fetch('/api/workflows',{headers:{'Authorization':'Bearer '+token}});
          const wfs=await wr.json();
          document.getElementById('wfs').innerHTML='<b>Approved Workflows:</b><br>'+wfs.map(w=>'<button onclick="runWf(\''+w.name.replace(/'/g,'')+'\')">'+w.name+' ('+w.steps+' steps)</button>').join(' ');
        }
        async function sendCmd(override){
          const text=override||document.getElementById('cmd').value;if(!text)return;
          document.getElementById('cmd').value='';
          const r=await fetch('/api/command',{method:'POST',headers:{'Content-Type':'application/json','Authorization':'Bearer '+token},body:JSON.stringify({text})});
          const d=await r.json();
          document.getElementById('log').innerText='> '+text+'\nJARVIS: '+(d.reply||d.error)+'\n\n'+document.getElementById('log').innerText;
          refresh();
        }
        function runWf(name){sendCmd('Run my '+name+' workflow');}
        async function eStop(){await fetch('/api/stop',{method:'POST',headers:{'Authorization':'Bearer '+token}});refresh();}
        function voiceCmd(){
          const SR=window.SpeechRecognition||window.webkitSpeechRecognition;
          if(!SR){alert('Browser SpeechRecognition not supported');return;}
          const rec=new SR();rec.onresult=e=>{sendCmd(e.results[0][0].transcript);};rec.start();
        }
        showCtrl();setInterval(()=>{if(token)refresh();},6000);
        </script>
        </body></html>
    """.trimIndent()
}
