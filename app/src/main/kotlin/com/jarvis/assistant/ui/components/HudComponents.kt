package com.jarvis.assistant.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jarvis.assistant.ui.theme.JarvisColors
import com.jarvis.core.domain.model.AssistantState
import com.jarvis.core.domain.model.ExecutionPlan
import com.jarvis.core.domain.model.RiskLevel

@Composable
fun ArcReactorCore(
    state: AssistantState,
    lowPerformanceMode: Boolean,
    size: Dp = 190.dp,
    onClick: () -> Unit = {}
) {
    val accent = when (state) {
        AssistantState.IDLE -> JarvisColors.ElectricBlue
        AssistantState.LISTENING -> JarvisColors.NeonCyan
        AssistantState.THINKING -> JarvisColors.PurpleThink
        AssistantState.SPEAKING -> JarvisColors.EmeraldOk
        AssistantState.EXECUTING -> JarvisColors.AmberWarn
        AssistantState.RECORDING -> JarvisColors.CrimsonDanger
        AssistantState.ERROR -> JarvisColors.CrimsonDanger
    }

    val outerAngle: Float
    val innerAngle: Float
    val pulseScale: Float

    if (lowPerformanceMode) {
        outerAngle = 0f
        innerAngle = 45f
        pulseScale = 1f
    } else {
        val infinite = rememberInfiniteTransition(label = "arc_core")
        val speedMs = when (state) {
            AssistantState.THINKING, AssistantState.EXECUTING -> 2600
            AssistantState.LISTENING, AssistantState.SPEAKING -> 3800
            else -> 8000
        }
        val a1 by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(speedMs, easing = LinearEasing)),
            label = "outer_rot"
        )
        val a2 by infinite.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = infiniteRepeatable(tween((speedMs * 1.4f).toInt(), easing = LinearEasing)),
            label = "inner_rot"
        )
        val p by infinite.animateFloat(
            initialValue = 0.92f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulse"
        )
        outerAngle = a1
        innerAngle = a2
        pulseScale = p
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val radius = this.size.minDimension / 2f

            // Ambient radial glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.30f), Color.Transparent),
                    center = center,
                    radius = radius * pulseScale
                ),
                radius = radius
            )

            // Outer segmented HUD ring
            val outerStroke = Stroke(width = 6f, cap = StrokeCap.Round)
            for (seg in 0 until 6) {
                drawArc(
                    color = accent.copy(alpha = 0.85f),
                    startAngle = outerAngle + seg * 60f,
                    sweepAngle = 40f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius * 0.88f, center.y - radius * 0.88f),
                    size = Size(radius * 1.76f, radius * 1.76f),
                    style = outerStroke
                )
            }

            // Counter-rotating inner telemetry ring
            val midStroke = Stroke(width = 4f, cap = StrokeCap.Round)
            for (seg in 0 until 4) {
                drawArc(
                    color = JarvisColors.SoftCyan.copy(alpha = 0.7f),
                    startAngle = innerAngle + seg * 90f,
                    sweepAngle = 55f,
                    useCenter = false,
                    topLeft = Offset(center.x - radius * 0.68f, center.y - radius * 0.68f),
                    size = Size(radius * 1.36f, radius * 1.36f),
                    style = midStroke
                )
            }

            // Core nucleus
            drawCircle(
                color = JarvisColors.DeepNavy,
                radius = radius * 0.48f,
                center = center
            )
            drawCircle(
                color = accent,
                radius = radius * 0.48f,
                center = center,
                style = Stroke(width = 3.5f)
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "J.A.R.V.I.S",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                color = JarvisColors.TextPrimary,
                letterSpacing = 1.8.sp
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = state.name,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp,
                color = accent
            )
        }
    }
}

@Composable
fun AudioWaveformCanvas(
    samples: List<Float>,
    active: Boolean,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .height(48.dp)
) {
    val barColor = if (active) JarvisColors.NeonCyan else JarvisColors.ElectricBlue.copy(alpha = 0.45f)
    Canvas(modifier = modifier) {
        if (samples.isEmpty()) return@Canvas
        val count = samples.size
        val stepX = size.width / count
        val midY = size.height / 2f
        val barWidth = (stepX * 0.52f).coerceAtLeast(3f)

        samples.forEachIndexed { idx, amp ->
            val h = (amp.coerceIn(0.06f, 1f) * size.height * 0.9f)
            val x = idx * stepX + stepX / 2f
            drawLine(
                color = barColor,
                start = Offset(x, midY - h / 2f),
                end = Offset(x, midY + h / 2f),
                strokeWidth = barWidth,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun HudCard(
    modifier: Modifier = Modifier,
    borderColor: Color = JarvisColors.BorderCyan,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = JarvisColors.HudSurface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun OfflineOnlineBadge(isOffline: Boolean, label: String? = null) {
    val color = if (isOffline) JarvisColors.EmeraldOk else JarvisColors.ElectricBlue
    val text = label ?: if (isOffline) "OFFLINE" else "ONLINE"
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isOffline) Icons.Default.CloudOff else Icons.Default.Cloud,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(11.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = text,
                color = color,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Clip
            )
        }
    }
}

@Composable
fun EmergencyStopButton(onEmergencyStop: () -> Unit, compact: Boolean = false) {
    Button(
        onClick = onEmergencyStop,
        colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.CrimsonDanger, contentColor = Color.White),
        shape = RoundedCornerShape(10.dp),
        contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 5.dp) else PaddingValues(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Icon(Icons.Default.StopCircle, contentDescription = "Emergency Stop", modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = if (compact) "STOP" else "EMERGENCY STOP",
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HudScreenScaffold(
    title: String,
    subtitle: String? = null,
    isOfflineFeature: Boolean? = null,
    onBack: (() -> Unit)? = null,
    onEmergencyStop: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        containerColor = JarvisColors.DeepBlack,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = JarvisColors.DeepNavy,
                    titleContentColor = JarvisColors.TextPrimary
                ),
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = JarvisColors.NeonCyan)
                        }
                    }
                },
                title = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = JarvisColors.NeonCyan,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isOfflineFeature != null) {
                                OfflineOnlineBadge(isOffline = isOfflineFeature)
                            }
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    fontSize = 11.sp,
                                    color = JarvisColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                },
                actions = {
                    actions()
                    Spacer(Modifier.width(4.dp))
                    EmergencyStopButton(onEmergencyStop = onEmergencyStop, compact = true)
                    Spacer(Modifier.width(6.dp))
                }
            )
        },
        content = content
    )
}

@Composable
fun PendingActionConfirmationCard(
    plan: ExecutionPlan,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    val border = if (plan.highestRisk >= RiskLevel.HIGH) JarvisColors.CrimsonDanger else JarvisColors.AmberWarn
    HudCard(borderColor = border) {
        Text(
            "SAFETY CONFIRMATION REQUIRED (${plan.highestRisk.name} RISK)",
            color = border,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(6.dp))
        Text(plan.summary, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onApprove,
                colors = ButtonDefaults.buttonColors(containerColor = JarvisColors.EmeraldOk, contentColor = JarvisColors.DeepBlack)
            ) {
                Text("Approve & Execute", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(
                onClick = onDeny,
                border = BorderStroke(1.dp, JarvisColors.CrimsonDanger)
            ) {
                Text("Deny", color = JarvisColors.CrimsonDanger)
            }
        }
    }
}
