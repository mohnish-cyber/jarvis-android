package com.jarvis.core.data

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.jarvis.core.data.db.JarvisDatabase
import com.jarvis.core.data.repository.*
import com.jarvis.core.data.security.SecureCredentialStore
import com.jarvis.core.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CoreDataPersistenceTest {
    private lateinit var context: Context
    private lateinit var db: JarvisDatabase
    private lateinit var crypto: SecureCredentialStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = JarvisDatabase.createInMemory(context)
        crypto = SecureCredentialStore(context)
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun memoryPersistence_deletion_knowledgeGraph_andSensitiveRefusal() = runTest {
        val repo = MemoryRepository(db, crypto)

        val saved = repo.saveMemory(
            MemoryItem(title = "Android Capstone", content = "Building JARVIS assistant in Kotlin", category = MemoryCategory.PROJECT, importance = 5)
        )
        assertTrue(saved.isSuccess)
        val id = saved.getOrThrow()

        val found = repo.search(MemorySearchQuery(text = "JARVIS Kotlin"))
        assertEquals(1, found.size)
        assertEquals("Android Capstone", found.first().title)

        // Knowledge graph entity + relation automatically indexed
        val entities = repo.observeEntities().first()
        assertTrue(entities.any { it.name == "Android Capstone" })

        // Refuses storing OTP/password
        val blocked = repo.saveMemory(MemoryItem(title = "Bank", content = "My OTP is 839201", category = MemoryCategory.FACT))
        assertTrue(blocked.isFailure)

        // Permanent deletion
        repo.deleteMemory(id)
        val afterDelete = repo.search(MemorySearchQuery(text = "JARVIS"))
        assertTrue(afterDelete.isEmpty())
    }

    @Test
    fun conversationState_persistsNormalMessages_andSkipsPrivateMessages() = runTest {
        val repo = ConversationRepository(db)
        repo.appendMessage(ConversationMessage(sessionId = "s1", role = "user", content = "Hello JARVIS", isPrivate = false))
        repo.appendMessage(ConversationMessage(sessionId = "s1", role = "user", content = "Secret private note", isPrivate = true))

        val persisted = repo.observeSession("s1").first()
        assertEquals(1, persisted.size)
        assertEquals("Hello JARVIS", persisted.first().content)
    }

    @Test
    fun workflowPersistence_revisionsAndRollback() = runTest {
        val repo = WorkflowRepository(db)
        val wf1 = WorkflowDefinition(
            id = "wf_test1",
            revision = 1,
            name = "Morning Check",
            triggerPhrase = "morning check",
            steps = listOf(WorkflowStep(0, WorkflowActionType.OPEN_APP, targetPackage = "com.example.news"))
        )
        repo.save(wf1, "Initial version")

        val wf2 = wf1.copy(
            revision = 2,
            steps = wf1.steps + WorkflowStep(1, WorkflowActionType.SCROLL_DOWN, targetPackage = "com.example.news")
        )
        repo.save(wf2, "Added scroll step")

        val revisions = repo.observeRevisions("wf_test1").first()
        assertEquals(2, revisions.size)

        val rolledBack = repo.rollbackToRevision("wf_test1", 1)
        assertNotNull(rolledBack)
        assertEquals(1, rolledBack!!.steps.size)
        assertEquals(2, rolledBack.revision) // bumped from restored rev 1 -> 2
    }

    @Test
    fun databaseMigration_v1ToV2_preservesDataAndCreatesCheckpointsTable() {
        val helperConfig = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null) // in-memory SQLite
            .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE paired_remote_devices (
                            id TEXT NOT NULL PRIMARY KEY,
                            deviceName TEXT NOT NULL,
                            tokenHash TEXT NOT NULL,
                            pairedAtMs INTEGER NOT NULL,
                            expiresAtMs INTEGER NOT NULL,
                            lastSeenMs INTEGER NOT NULL,
                            isRevoked INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL("INSERT INTO paired_remote_devices VALUES ('d1','iPad','hash1',100,900,100,0)")
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
            }).build()

        val helper = FrameworkSQLiteOpenHelperFactory().create(helperConfig)
        val sqliteDb = helper.writableDatabase
        JarvisDatabase.MIGRATION_1_2.migrate(sqliteDb)

        sqliteDb.query("SELECT id, deviceName, lastIp FROM paired_remote_devices WHERE id = 'd1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("iPad", c.getString(1))
            assertEquals("", c.getString(2))
        }
        sqliteDb.execSQL("INSERT INTO execution_checkpoints VALUES ('run1','wf1',1,2,3,'fp',1234)")
        sqliteDb.query("SELECT runId, currentStepIndex FROM execution_checkpoints WHERE runId = 'run1'").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals(2, c.getInt(1))
        }
        helper.close()
    }

    @Test
    fun appRestartSimulation_dataSurvivesDatabaseReopen() = runTest {
        val dbFileName = "jarvis_restart_test.db"
        context.deleteDatabase(dbFileName)

        val db1 = androidx.room.Room.databaseBuilder(context, JarvisDatabase::class.java, dbFileName)
            .allowMainThreadQueries()
            .build()
        val memRepo1 = MemoryRepository(db1, crypto)
        memRepo1.saveMemory(MemoryItem(title = "Persistent Fact", content = "Survives app restart", category = MemoryCategory.FACT))
        db1.close()

        val db2 = androidx.room.Room.databaseBuilder(context, JarvisDatabase::class.java, dbFileName)
            .allowMainThreadQueries()
            .build()
        val memRepo2 = MemoryRepository(db2, crypto)
        val loaded = memRepo2.search(MemorySearchQuery(text = "Survives"))
        assertEquals(1, loaded.size)
        assertEquals("Persistent Fact", loaded.first().title)
        db2.close()
        context.deleteDatabase(dbFileName)
    }
}
