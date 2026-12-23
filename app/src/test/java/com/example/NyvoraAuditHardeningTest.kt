package com.example

import android.content.Context
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.android.reminders.ReminderBroadcastReceiver
import com.example.android.reminders.ReminderScheduler
import com.example.core.common.NaturalLanguagePersonalParser
import com.example.core.common.ParsedPersonalIntent
import com.example.core.database.NyvoraDatabase
import com.example.core.database.ReminderEntity
import com.example.core.diagnostics.DiagnosticHealth
import com.example.core.diagnostics.DiagnosticItem
import com.example.core.diagnostics.SystemDiagnostics
import com.example.core.security.AppSecurityManager
import com.example.core.security.KeystoreCryptoManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NyvoraAuditHardeningTest {

    @Test
    fun appSecurityManager_usesPbkdf2V2AndVerifiesCorrectly() {
        val salt = AppSecurityManager.generateSalt()
        val hash = AppSecurityManager.hashPin("4829", salt)
        assertTrue("Expected PBKDF2_V2 prefix", hash.startsWith("PBKDF2_V2:"))
        assertTrue(AppSecurityManager.verifyPin("4829", hash, salt))
        assertFalse(AppSecurityManager.verifyPin("4828", hash, salt))
        assertFalse(AppSecurityManager.verifyPin("", hash, salt))
        assertFalse(AppSecurityManager.verifyPin("4829", "", salt))
    }

    @Test
    fun appSecurityManager_verifiesLegacySaltedSha256Hash() {
        val salt = AppSecurityManager.generateSalt()
        val saltBytes = Base64.decode(salt, Base64.NO_WRAP)
        val digest = MessageDigest.getInstance("SHA-256")
        var input = saltBytes + "1357".toByteArray(Charsets.UTF_8)
        repeat(500) {
            digest.reset()
            digest.update(saltBytes)
            input = digest.digest(input)
        }
        val legacyHash = Base64.encodeToString(input, Base64.NO_WRAP)
        assertFalse(legacyHash.startsWith("PBKDF2_V2:"))
        assertTrue(AppSecurityManager.verifyPin("1357", legacyHash, salt))
        assertFalse(AppSecurityManager.verifyPin("9999", legacyHash, salt))
    }

    @Test
    fun keystoreCryptoManager_encryptRequiredFailsClosedWithoutKeystore() {
        val crypto = KeystoreCryptoManager()
        val result = crypto.encryptRequired("sk-test-secret-value-123456")
        assertTrue(
            "encryptRequired must not silently return plaintext when Keystore is unavailable",
            result.isFailure
        )
    }

    @Test
    fun personalParser_parsesExplicitEnglishRomanUrduAnd24hTimes() {
        val baseCal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 20, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = baseCal.timeInMillis

        val en = NaturalLanguagePersonalParser.parse("remind me to call Ali tomorrow at 5:30 pm", nowMs)
            as? ParsedPersonalIntent.CreateReminder
        assertNotNull(en)
        assertFalse(en!!.needsTimeClarification)
        assertNotNull(en.dueAtMs)
        val enCal = Calendar.getInstance().apply { timeInMillis = en.dueAtMs!! }
        assertEquals(21, enCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(17, enCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, enCal.get(Calendar.MINUTE))

        val urdu = NaturalLanguagePersonalParser.parse("mujhe yaad dilana call Ali kal shaam 6 baje", nowMs)
            as? ParsedPersonalIntent.CreateReminder
        assertNotNull(urdu)
        assertFalse(urdu!!.needsTimeClarification)
        val urduCal = Calendar.getInstance().apply { timeInMillis = urdu.dueAtMs!! }
        assertEquals(21, urduCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(18, urduCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, urduCal.get(Calendar.MINUTE))

        val c24 = NaturalLanguagePersonalParser.parse("remind me standup at 17:15", nowMs)
            as? ParsedPersonalIntent.CreateReminder
        assertNotNull(c24)
        assertFalse(c24!!.needsTimeClarification)
        val c24Cal = Calendar.getInstance().apply { timeInMillis = c24.dueAtMs!! }
        assertEquals(17, c24Cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, c24Cal.get(Calendar.MINUTE))

        val vagueKal = NaturalLanguagePersonalParser.parse("remind me to call Ali kal", nowMs)
            as? ParsedPersonalIntent.CreateReminder
        assertNotNull(vagueKal)
        assertTrue(vagueKal!!.needsTimeClarification)
        assertTrue(vagueKal.dueLabel.contains("tomorrow"))

        val nonKalWord = NaturalLanguagePersonalParser.parse("remind me buy kale salad", nowMs)
            as? ParsedPersonalIntent.CreateReminder
        assertNotNull(nonKalWord)
        assertNull("Word 'kale' must not trigger 'kal' tomorrow matching", nonKalWord!!.dueAtMs)
    }

    @Test
    fun reminderScheduler_computeNextDuePreservesWallClockHour() {
        val startCal = Calendar.getInstance().apply {
            set(2026, Calendar.MARCH, 7, 9, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nextDaily = ReminderScheduler.computeNextDueMs(
            currentDueMs = startCal.timeInMillis,
            recurrence = "DAILY",
            nowMs = startCal.timeInMillis + 1000L
        )
        assertNotNull(nextDaily)
        val dailyCal = Calendar.getInstance().apply { timeInMillis = nextDaily!! }
        assertEquals(8, dailyCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, dailyCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, dailyCal.get(Calendar.MINUTE))

        val nextWeekly = ReminderScheduler.computeNextDueMs(
            currentDueMs = startCal.timeInMillis,
            recurrence = "WEEKLY",
            nowMs = startCal.timeInMillis + 1000L
        )
        assertNotNull(nextWeekly)
        val weeklyCal = Calendar.getInstance().apply { timeInMillis = nextWeekly!! }
        assertEquals(14, weeklyCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, weeklyCal.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, weeklyCal.get(Calendar.MINUTE))

        assertNull(ReminderScheduler.computeNextDueMs(startCal.timeInMillis, "NONE", startCal.timeInMillis))
    }

    @Test
    fun reminderScheduler_rescheduleAllPendingSkipsCompletedCancelledAndStaleOneTime() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val scheduler = ReminderScheduler(context)
        val now = 1_700_000_000_000L
        val reminders = listOf(
            ReminderEntity(id = 1, title = "Future one-time", dueAtMs = now + 3_600_000L),
            ReminderEntity(id = 2, title = "Overdue daily", dueAtMs = now - 3_600_000L, recurrence = "DAILY"),
            ReminderEntity(id = 3, title = "Completed", dueAtMs = now + 3_600_000L, isCompleted = true),
            ReminderEntity(id = 4, title = "Cancelled", dueAtMs = now + 3_600_000L, isCancelled = true),
            ReminderEntity(id = 5, title = "No due time", dueAtMs = null),
            ReminderEntity(id = 6, title = "Stale one-time", dueAtMs = now - 600_000L, recurrence = "NONE")
        )
        val scheduledCount = scheduler.rescheduleAllPending(reminders, nowMs = now)
        assertEquals(2, scheduledCount)
    }

    @Test
    fun reminderReceiver_actionRequestCodesDoNotCollide() {
        val seen = mutableSetOf<Int>()
        for (id in 1L..100L) {
            for (slot in 0..2) {
                val code = ReminderBroadcastReceiver.actionRequestCode(id, slot)
                assertTrue("Collision detected for id=$id slot=$slot code=$code", seen.add(code))
            }
        }
        val id1Slot0 = ReminderBroadcastReceiver.actionRequestCode(1L, 0)
        val id1001Slot0 = ReminderBroadcastReceiver.actionRequestCode(1001L, 0)
        assertTrue(id1Slot0 != id1001Slot0)
    }

    @Test
    fun nyvoraDatabase_migrationsV1ToV2ToV3PreserveDataAndCreateNewTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "audit_migration_test.db"
        context.deleteDatabase(dbName)

        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "CREATE TABLE IF NOT EXISTS conversations (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sessionId TEXT NOT NULL, role TEXT NOT NULL, content TEXT NOT NULL, language TEXT NOT NULL, timestamp INTEGER NOT NULL)"
                        )
                        db.execSQL(
                            "INSERT INTO conversations (sessionId, role, content, language, timestamp) VALUES ('s1', 'user', 'keep me', 'en', 1000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        val rawDb = helper.writableDatabase
        NyvoraDatabase.MIGRATION_1_2.migrate(rawDb)
        NyvoraDatabase.MIGRATION_2_3.migrate(rawDb)

        rawDb.query("SELECT content FROM conversations WHERE sessionId = 's1'").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("keep me", cursor.getString(0))
        }
        listOf("memory_summaries", "notes", "reminders", "visual_memories").forEach { table ->
            rawDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='$table'").use { cursor ->
                assertTrue("Expected table $table after migration", cursor.moveToFirst())
            }
        }
        rawDb.close()
        helper.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun systemDiagnostics_buildSafeExportReportRedactsSecretsAndListsAllStatuses() {
        val fakeKey = "sk-liveSecretKey9876543210"
        val fakeHash = "PBKDF2_V2:abc123def456+/=="
        val items = listOf(
            DiagnosticItem("App", "Runtime", DiagnosticHealth.WORKING, "OK"),
            DiagnosticItem("Hardware", "Camera", DiagnosticHealth.PERMISSION_REQUIRED, "Needs CAMERA"),
            DiagnosticItem("Automation", "Accessibility", DiagnosticHealth.NOT_CONFIGURED, "Disabled"),
            DiagnosticItem("Network", "Internet", DiagnosticHealth.TEMPORARILY_UNAVAILABLE, "Offline"),
            DiagnosticItem("Security", "LeakCheck", DiagnosticHealth.ERROR, "Failed near $fakeKey and $fakeHash")
        )
        val report = SystemDiagnostics.buildSafeExportReport(items, generatedAtMs = 1_700_000_000_000L)
        assertTrue(report.contains("[Working]"))
        assertTrue(report.contains("[Permission Required]"))
        assertTrue(report.contains("[Not Configured]"))
        assertTrue(report.contains("[Temporarily Unavailable]"))
        assertTrue(report.contains("[Error]"))
        assertFalse("Exported report must redact API keys", report.contains(fakeKey))
        assertFalse("Exported report must redact PBKDF2 hashes", report.contains(fakeHash))
        assertTrue(report.contains("[REDACTED]"))
    }
}
