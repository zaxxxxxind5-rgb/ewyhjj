package com.example

import android.app.Application
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.android.privilege.AccessTier
import com.example.android.privilege.AdbKeyManager
import com.example.android.privilege.DevicePrivilegeManager
import com.example.android.privilege.PrivilegeExecutionResult
import com.example.android.privilege.PrivilegeMode
import com.example.android.privilege.PrivilegedActionId
import com.example.android.privilege.RootAuthorizationStatus
import com.example.android.privilege.WirelessAdbManager
import com.example.android.privilege.WirelessAdbStatus
import com.example.android.privilege.readAdbPacket
import com.example.android.privilege.sendAdbPacket
import com.example.core.common.ConversationalTone
import com.example.core.common.FemaleVoiceCatalog
import com.example.core.common.MemoryCatalog
import com.example.core.database.ConversationMessageEntity
import com.example.core.database.MemoryRepository
import com.example.core.database.NyvoraDatabase
import com.example.core.database.TaskHistoryEntity
import com.example.core.security.KeystoreCryptoManager
import com.example.domain.agent.NyvoraAgentContainer
import com.example.features.home.HomeScreen
import com.example.features.main.NyvoraViewModel
import com.example.features.settings.AdvancedSettingsScreen
import com.example.features.tools.MemoryAndHistoryScreen
import com.example.ui.navigation.NyvoraRoutes
import com.example.ui.theme.NyvoraTheme
import com.example.voice.AvatarExpression
import com.example.voice.LipSyncController
import androidx.compose.ui.test.onNodeWithText
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NyvoraUpgradeVerificationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun buildRepo(db: NyvoraDatabase, crypto: KeystoreCryptoManager): MemoryRepository {
        return MemoryRepository(
            conversationDao = db.conversationDao(),
            memoryDao = db.memoryDao(),
            taskHistoryDao = db.taskHistoryDao(),
            memorySummaryDao = db.memorySummaryDao(),
            cryptoManager = crypto
        )
    }

    // CHECK 1, 2 & 3: Full-screen AI female character renders behind Home, Voice, Chat, Tasks, and More,
    // persists across tab switches, and keeps foreground inputs & buttons clickable.
    @Test
    fun `check 1 2 3 - full screen female character renders behind all main tabs and keeps UI interactive`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        runBlocking {
            vm.prefsRepo.setOnboardingCompleted(true)
        }

        composeRule.setContent {
            NyvoraTheme {
                NyvoraAppRoot(
                    initialNavigationTarget = NyvoraRoutes.HOME,
                    viewModel = vm
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("home_mic_mute_btn").fetchSemanticsNodes().isNotEmpty()
        }

        // Home screen has persistent full-screen character behind UI
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()
        composeRule.onNodeWithTag("home_mic_mute_btn").performScrollTo().assertIsDisplayed()

        // Navigate across Voice, Chat, Tasks, More and verify background + interactive foreground remain
        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.LIVE_VOICE}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()

        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.CHAT}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()
        composeRule.onNodeWithTag("chat_message_input").assertIsDisplayed().performTextInput("Hello Nyvora")
        composeRule.onNodeWithTag("chat_send_button").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.TASK_PROGRESS}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()

        composeRule.onNodeWithTag("bottom_nav_${NyvoraRoutes.SETTINGS_HUB}").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("fullscreen_ai_character_background").assertExists()
    }

    // CHECK 4: Natural emotional character animation + audio cadence lip-sync without Visualizer
    @Test
    fun `check 4 - lip sync controller drives natural expressions and cadence mouth motion`() {
        val lipSync = LipSyncController()
        lipSync.setSuggestedExpressionFromTone(ConversationalTone.HAPPY_APPRECIATIVE)
        assertEquals(AvatarExpression.HAPPY, lipSync.state.value.expression)
        assertEquals(AvatarExpression.HAPPY, lipSync.state.value.baseMoodExpression)

        lipSync.updateFromSpokenTextCadence("Hello Arman, let us check your project progress!", 0.04f)
        assertTrue(lipSync.state.value.mouthOpenness > 0.25f)
        assertTrue(lipSync.state.value.isAudioSynced)

        lipSync.resetToIdle()
        assertFalse(lipSync.state.value.isAudioSynced)
        assertEquals(0.0f, lipSync.state.value.mouthOpenness, 0.01f)
    }

    // CHECK 5 & 6: Mic mute/unmute works on Home & Voice screens and blocks voice capture when muted
    @Test
    fun `check 5 6 - mic mute toggle works on Home and prevents voice capture while muted`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)
        vm.voiceEngine.stopAllVoice()

        composeRule.setContent {
            NyvoraTheme {
                HomeScreen(
                    viewModel = vm,
                    onNavigate = {},
                    onRequestMicPermission = {},
                    onRequestOverlayPermission = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Mute from Home screen
        composeRule.onNodeWithTag("home_mic_mute_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(vm.voiceState.value.isMuted)
        assertEquals("Muted", vm.voiceState.value.micStatusLabel)

        // Attempting to start voice or speech recognizer while muted is strictly blocked
        vm.startVoiceInteraction()
        vm.startSpeechFallbackOnce()
        assertFalse(vm.voiceState.value.isListening)
        assertTrue(vm.voiceState.value.isMuted)

        // Unmute restores ready state
        composeRule.onNodeWithTag("home_mic_mute_btn").performClick()
        composeRule.waitForIdle()
        assertFalse(vm.voiceState.value.isMuted)
    }

    // CHECK 7 & 8: Explicit memory commands parse cleanly, persist in Room, survive DB close & reopen (app restart)
    @Test
    fun `check 7 8 - explicit remember commands persist to Room and survive database restart`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val dbName = "nyvora_restart_test_${System.currentTimeMillis()}.db"
            app.deleteDatabase(dbName)

            val crypto = KeystoreCryptoManager()
            val db1 = NyvoraDatabase.buildPersistentDatabase(app, dbName)
            val repo1 = buildRepo(db1, crypto)

            // Parse explicit command variants
            val parsed1 = MemoryCatalog.parseExplicitRememberCommand("Remember this.")
            assertNotNull(parsed1)
            assertTrue(parsed1!!.inlineContent == null)

            val parsed2 = MemoryCatalog.parseExplicitRememberCommand("Save this information: My thesis topic is Edge AI")
            assertNotNull(parsed2)
            assertEquals("My thesis topic is Edge AI", parsed2!!.inlineContent)

            val parsed3 = MemoryCatalog.parseExplicitRememberCommand("Remember that I want to do this later: deploy Xiaomi overlay fix")
            assertNotNull(parsed3)
            assertTrue(parsed3!!.isLaterWork)

            // Simulate prior context message + bare "Remember this."
            repo1.recordMessageAndVerify(
                ConversationMessageEntity(
                    sessionId = "s_restart",
                    role = "user",
                    content = "I am building an autonomous Kotlin assistant for Xiaomi 13 Lite",
                    detectedLanguage = "en",
                    inputSource = "chat"
                )
            )
            val saved1 = repo1.handleExplicitRememberRequest(parsed1, "s_restart", "Remember this.")
            assertTrue(saved1.isSuccess)

            val saved2 = repo1.handleExplicitRememberRequest(
                parsed2,
                "s_restart",
                "Save this information: My thesis topic is Edge AI"
            )
            assertTrue(saved2.isSuccess)

            val yesterday = System.currentTimeMillis() - (24L * 60L * 60L * 1000L)
            db1.taskHistoryDao().insertTask(
                TaskHistoryEntity(
                    userPrompt = "Backup NYVORA project archive",
                    goalSummary = "Archive local repository cleanly",
                    status = "COMPLETED",
                    stepsJson = "[\"Step 1\", \"Step 2\"]",
                    stepCount = 2,
                    resultSummary = "Archived cleanly",
                    startedAt = yesterday
                )
            )
            repo1.refreshSessionSummary("s_restart", "Kotlin assistant Xiaomi 13 Lite")

            // Simulate full app kill/restart by closing db1 and opening db2 on the same file
            db1.close()

            val db2 = NyvoraDatabase.buildPersistentDatabase(app, dbName)
            val repo2 = buildRepo(db2, crypto)

            val memoriesAfterRestart = repo2.getApprovedMemoriesSync()
            assertEquals(2, memoriesAfterRestart.size)
            assertTrue(memoriesAfterRestart.any { repo2.decryptMemoryValue(it).contains("Xiaomi 13 Lite") })
            assertTrue(memoriesAfterRestart.any { repo2.decryptMemoryValue(it).contains("Edge AI") })

            val messagesAfterRestart = repo2.getRecentMessagesChronological(10)
            assertTrue(messagesAfterRestart.any { it.content.contains("Kotlin assistant") })

            val tasksAfterRestart = db2.taskHistoryDao().searchTasks("Backup", 10)
            assertEquals(1, tasksAfterRestart.size)

            db2.close()
            app.deleteDatabase(dbName)
        }
    }

    @Test
    fun `check 8b - non destructive room migration v1 to v2 preserves existing rows`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val migDbName = "nyvora_mig_v1_v2_${System.currentTimeMillis()}.db"
        app.deleteDatabase(migDbName)

        // Create a v1 SQLite database directly with existing data
        val v1OpenHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(app)
                .name(migDbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `memory_entries` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `category` TEXT NOT NULL,
                                `keyLabel` TEXT NOT NULL,
                                `valuePayload` TEXT NOT NULL,
                                `isSensitive` INTEGER NOT NULL,
                                `userApproved` INTEGER NOT NULL,
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `conversation_messages` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `sessionId` TEXT NOT NULL,
                                `role` TEXT NOT NULL,
                                `content` TEXT NOT NULL,
                                `detectedLanguage` TEXT NOT NULL,
                                `inputSource` TEXT NOT NULL,
                                `linkedTaskId` INTEGER,
                                `timestamp` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `task_history` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `userPrompt` TEXT NOT NULL,
                                `goalSummary` TEXT NOT NULL,
                                `targetAppPackage` TEXT,
                                `targetAppName` TEXT,
                                `status` TEXT NOT NULL,
                                `stepsJson` TEXT NOT NULL,
                                `stepCount` INTEGER NOT NULL,
                                `resultSummary` TEXT NOT NULL,
                                `startedAt` INTEGER NOT NULL,
                                `completedAt` INTEGER
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `api_usage_records` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `modelName` TEXT NOT NULL,
                                `operationType` TEXT NOT NULL,
                                `statusCode` INTEGER NOT NULL,
                                `usedFallbackModel` INTEGER NOT NULL,
                                `latencyMs` INTEGER NOT NULL,
                                `promptChars` INTEGER NOT NULL,
                                `responseChars` INTEGER NOT NULL,
                                `errorMessage` TEXT,
                                `timestamp` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `routines` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `title` TEXT NOT NULL,
                                `triggerPhrase` TEXT NOT NULL,
                                `instructionPrompt` TEXT NOT NULL,
                                `isEnabled` INTEGER NOT NULL,
                                `lastRunAt` INTEGER,
                                `createdAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `download_records` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `url` TEXT NOT NULL,
                                `fileName` TEXT NOT NULL,
                                `localPath` TEXT NOT NULL,
                                `mimeType` TEXT NOT NULL,
                                `bytesDownloaded` INTEGER NOT NULL,
                                `totalBytes` INTEGER NOT NULL,
                                `status` TEXT NOT NULL,
                                `errorMessage` TEXT,
                                `updatedAt` INTEGER NOT NULL
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            "INSERT INTO memory_entries (category, keyLabel, valuePayload, isSensitive, userApproved, updatedAt) VALUES ('Ongoing projects', 'LegacyProject', 'Preserved across migration', 0, 1, 1000)"
                        )
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {}
                })
                .build()
        )
        v1OpenHelper.writableDatabase.close()

        val migratedDb = Room.databaseBuilder(app, NyvoraDatabase::class.java, migDbName)
            .addMigrations(
                NyvoraDatabase.MIGRATION_1_2,
                NyvoraDatabase.MIGRATION_2_3,
                NyvoraDatabase.MIGRATION_3_4,
                NyvoraDatabase.MIGRATION_4_5
            )
            .allowMainThreadQueries()
            .build()

        runBlocking {
            val existing = migratedDb.memoryDao().getApprovedMemories()
            assertEquals(1, existing.size)
            assertEquals("LegacyProject", existing.first().keyLabel)
        }
        migratedDb.close()
        app.deleteDatabase(migDbName)
    }

    // CHECK 9, 10, 11, 12: Cross-session search, yesterday's tasks, project recall, continuation, & zero fabrication
    @Test
    fun `check 9 10 11 12 - recall queries find stored memories yesterday tasks projects and avoid hallucination`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val dbName = "nyvora_recall_test_${System.currentTimeMillis()}.db"
            app.deleteDatabase(dbName)
            val db = NyvoraDatabase.buildPersistentDatabase(app, dbName)
            val repo = buildRepo(db, KeystoreCryptoManager())

            repo.saveExplicitMemoryAndVerify(
                category = "Ongoing projects",
                keyLabel = "Android AI Agent",
                value = "Upgrading NYVORA memory and voice on Xiaomi 13 Lite",
                isSensitive = false
            )
            repo.saveExplicitMemoryAndVerify(
                category = "Ongoing projects",
                keyLabel = "Planned Later Work",
                value = "Continue testing voice cadence synchronization on Xiaomi",
                isSensitive = false
            )
            repo.recordMessageAndVerify(
                ConversationMessageEntity(
                    sessionId = "old_session",
                    role = "user",
                    content = "We discussed the Flutter vs Kotlin rewrite last week",
                    detectedLanguage = "en",
                    inputSource = "chat",
                    timestamp = System.currentTimeMillis() - (2 * 24 * 60 * 60 * 1000L)
                )
            )
            val yesterdayTs = System.currentTimeMillis() - (24L * 60L * 60L * 1000L)
            db.taskHistoryDao().insertTask(
                TaskHistoryEntity(
                    userPrompt = "Open YouTube and search Dr. Sahib lecture",
                    goalSummary = "Open YouTube search results",
                    status = "COMPLETED",
                    stepsJson = "[\"Launch YouTube\", \"Search query\"]",
                    stepCount = 2,
                    resultSummary = "Opened YouTube search results",
                    startedAt = yesterdayTs
                )
            )
            repo.refreshSessionSummary("old_session")

            // Check 9: What did I tell you to remember?
            val memRecall = repo.searchAndRecall("What did I tell you to remember?")
            assertTrue(memRecall.foundAnyMatch)
            assertTrue(memRecall.matchedMemories.isNotEmpty())

            // Check 10: Check our previous conversations
            val convRecall = repo.searchAndRecall("Check our previous conversations")
            assertTrue(convRecall.foundAnyMatch)
            assertTrue(convRecall.matchedMessages.isNotEmpty() || convRecall.matchedSummaries.isNotEmpty())

            // Check 11: What task did I give you yesterday?
            val yestRecall = repo.searchAndRecall("What task did I give you yesterday?")
            assertTrue(yestRecall.foundAnyMatch)
            assertTrue(yestRecall.matchedTasks.any { it.userPrompt.contains("YouTube") })

            // Check 12a: Project recall
            val projRecall = repo.searchAndRecall("Did I previously tell you about my project?")
            assertTrue(projRecall.foundAnyMatch)
            assertTrue(projRecall.formattedReply.contains("Android AI Agent"))

            // Check 12b: Continue previous work
            val contRecall = repo.searchAndRecall("Continue the work I asked you to do previously")
            assertTrue(contRecall.isContinuationIntent)
            assertTrue(contRecall.continuableWorkPrompt?.contains("Continue testing voice cadence") == true)

            // Check 12c: Honest not-found for unknown topic (no fabrication!)
            val unknownRecall = repo.searchAndRecall("Did I tell you anything about underwater basket weaving?")
            assertFalse(unknownRecall.foundAnyMatch)
            assertTrue(unknownRecall.formattedReply.contains("didn't find any verified record"))

            db.close()
            app.deleteDatabase(dbName)
        }
    }

    // CHECK 13: Memory Management UI search over saved memories and previous history
    @Test
    fun `check 13 - memory management screen searches saved memories and conversation history`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)
        runBlocking {
            vm.memoryRepository.saveExplicitMemoryAndVerify(
                category = "Ongoing projects",
                keyLabel = "Xiaomi Voice Upgrade",
                value = "Female voice cadence and persistent SQLite recall",
                isSensitive = false
            )
        }

        composeRule.setContent {
            NyvoraTheme {
                MemoryAndHistoryScreen(viewModel = vm, onBack = {}, onNavigate = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(2)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("memory_search_input").assertIsDisplayed().performTextInput("Xiaomi")
        composeRule.onNodeWithTag("history_search_input").assertIsDisplayed().performTextInput("Xiaomi")
        composeRule.onNodeWithTag("history_search_btn").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertTrue(vm.memories.value.isNotEmpty() || vm.historySearchResult.value != null)
    }

    // CHECK 14: Improved female voice selection (high-quality + offline + UK gba female allowed, male excluded)
    @Test
    fun `check 14 - female tts voice selector prioritizes quality female voices without excluding gba`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val voiceEngine = NyvoraAgentContainer.getInstance(app).voiceEngine

        val maleVoice = Voice("en-us-x-sfg-male-local", Locale.US, Voice.QUALITY_VERY_HIGH, Voice.LATENCY_NORMAL, false, emptySet())
        val ukFemaleVoice = Voice("en-gb-x-gba-local", Locale.UK, Voice.QUALITY_VERY_HIGH, Voice.LATENCY_NORMAL, false, setOf("female"))
        val usLowFemale = Voice("en-us-x-sfg-female-network", Locale.US, Voice.QUALITY_NORMAL, Voice.LATENCY_HIGH, true, emptySet())

        val fakeTts = object : TextToSpeech(app, null) {
            override fun getVoices(): MutableSet<Voice> = mutableSetOf(maleVoice, usLowFemale, ukFemaleVoice)
        }

        val picked = voiceEngine.pickVerifiedFemaleTtsVoice(fakeTts)
        assertNotNull(picked)
        assertEquals("en-gb-x-gba-local", picked!!.name)
        assertTrue(FemaleVoiceCatalog.voices.all { it.id.isNotBlank() })
    }

    // CHECK 15: Optional ADB & Root Advanced Mode detection, confirmation gate, allowlisted execution, and safe fallback
    @Test
    fun `check 15 - device privilege manager enforces confirmation gate and safely falls back when unavailable`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()

            // Case A: Unrooted device -> safe fallback, never crashes
            val nonRootMgr = DevicePrivilegeManager(
                context = app,
                suPathProbe = { null },
                shellExecutor = { _, _ -> PrivilegeExecutionResult(false, "", "Should not execute") }
            )
            val capsA = nonRootMgr.refreshCapabilities(PrivilegeMode.ROOT)
            assertFalse(capsA.suBinaryFound)
            assertTrue(capsA.statusSummary.contains("Normal Mode"))

            val denied = nonRootMgr.executeAllowlistedCommand(
                actionId = PrivilegedActionId.ROOT_VERIFY_SU_UID,
                userConfirmed = true
            )
            assertFalse(denied.succeeded)
            assertTrue(denied.error!!.contains("no `su` binary"))

            // Case B: Rooted device, WITHOUT user confirmation -> MUST block!
            var executed = false
            val rootMgr = DevicePrivilegeManager(
                context = app,
                suPathProbe = { "/system/bin/su" },
                shellExecutor = { cmd, _ ->
                    executed = true
                    PrivilegeExecutionResult(true, "uid=0(root) gid=0(root) cmd=${cmd.joinToString(" ")}")
                }
            )
            val blocked = rootMgr.executeAllowlistedCommand(
                actionId = PrivilegedActionId.ROOT_VERIFY_SU_UID,
                userConfirmed = false
            )
            assertFalse(blocked.succeeded)
            assertFalse(executed)
            assertTrue(blocked.error!!.contains("Explicit user confirmation is required"))

            // Case C: Rooted device WITH explicit confirmation -> executes allowlisted `id` and verifies uid=0
            val allowed = rootMgr.executeAllowlistedCommand(
                actionId = PrivilegedActionId.ROOT_VERIFY_SU_UID,
                userConfirmed = true
            )
            assertTrue(allowed.succeeded)
            assertTrue(executed)
            assertTrue(rootMgr.capabilities.value.rootAccessVerified)
            assertEquals(RootAuthorizationStatus.GRANTED, rootMgr.capabilities.value.rootAuthStatus)
            assertTrue(rootMgr.logs.value.isNotEmpty())
        }
    }

    // CHECK 16: AdbKeyManager RSA-2048 X.509 cert & ADB AUTH signing
    @Test
    fun `check 16 - adb key manager builds valid X509 cert and ADB public key payload`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val keyDir = File(app.cacheDir, "adb_test_keys_${System.currentTimeMillis()}")
        val keyMgr = AdbKeyManager(keyDir)
        try {
            val cert = keyMgr.getOrCreateCertificate()
            assertTrue(cert.subjectX500Principal.name.contains("ARMAN-JARVIS"))
            val pubPayload = String(keyMgr.encodeAdbPublicKeyPayload(), Charsets.UTF_8)
            assertTrue(pubPayload.contains("nyvora@arman-jarvis"))
            val sig = keyMgr.signAuthToken(ByteArray(20) { it.toByte() })
            assertEquals(256, sig.size) // 2048-bit RSA signature
            assertTrue(keyMgr.getPublicKeyFingerprint().isNotBlank())
            val sslCtx = keyMgr.createMutualTlsContext()
            assertNotNull(sslCtx.socketFactory)
        } finally {
            keyDir.deleteRecursively()
        }
    }

    // CHECK 17: Native Wireless Debugging ADB workflow, loopback wire handshake, Wi-Fi loss & disconnect
    @Test
    fun `check 17 - wireless adb handles QR pairing, verified handshake, diagnostics, wifi loss, and disconnect`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val keyDir = File(app.cacheDir, "adb_wire_keys_${System.currentTimeMillis()}")
            val keyMgr = AdbKeyManager(keyDir)
            var wifiUp = true
            val adbMgr = WirelessAdbManager(
                context = app,
                keyManager = keyMgr,
                wifiConnectedChecker = { wifiUp },
                ioDispatcher = Dispatchers.Unconfined
            )
            try {
                // Verify exact 6 status labels exist
                assertEquals(
                    listOf(
                        "Not connected",
                        "Waiting for pairing",
                        "Pairing",
                        "Connected",
                        "Disconnected",
                        "Connection failed"
                    ),
                    WirelessAdbStatus.entries.map { it.label }
                )
                assertEquals(WirelessAdbStatus.NOT_CONNECTED, adbMgr.state.value.status)

                // QR code parser
                val qr = adbMgr.applyQrOrEndpointString("WIFI:T:ADB;S:ADB_WIFI_Xiaomi13;P:739204;;")
                assertEquals("739204", qr.pairingCode)
                assertEquals("739204", adbMgr.state.value.pairingCode)
                assertEquals(WirelessAdbStatus.WAITING_FOR_PAIRING, adbMgr.state.value.status)

                // Never claim connected if target port is unreachable or unverified
                val failed = adbMgr.connect(host = "127.0.0.1", connectPortInput = "1", requirePairingOrTrustedHost = false)
                assertFalse(failed)
                assertEquals(WirelessAdbStatus.CONNECTION_FAILED, adbMgr.state.value.status)

                // Start loopback ADB daemon server to verify real wire protocol (CNXN + AUTH_TOKEN + AUTH_SIGNATURE + OPEN/WRTE/CLSE)
                val server = ServerSocket(0)
                var serverErr: Throwable? = null
                val serverThread = thread(start = true) {
                    runCatching {
                        repeat(2) {
                            val client = server.accept()
                            client.use { sock ->
                                val input = sock.getInputStream()
                                val output = sock.getOutputStream()
                                val cnxn = readAdbPacket(input) ?: return@use // Close non-ADB (e.g. TLS ClientHello) immediately
                                assertEquals(WirelessAdbManager.CMD_CNXN, cnxn.command)

                                // Challenge with AUTH_TOKEN
                                sendAdbPacket(output, WirelessAdbManager.CMD_AUTH, WirelessAdbManager.AUTH_TOKEN, 0, ByteArray(20) { 0x5A })
                                val authResp = readAdbPacket(input)!!
                                assertEquals(WirelessAdbManager.CMD_AUTH, authResp.command)
                                assertEquals(WirelessAdbManager.AUTH_SIGNATURE, authResp.arg0)

                                // Accept with server CNXN banner
                                sendAdbPacket(
                                    output,
                                    WirelessAdbManager.CMD_CNXN,
                                    WirelessAdbManager.ADB_VERSION,
                                    WirelessAdbManager.ADB_MAXDATA,
                                    "device::ro.product.model=Xiaomi_13_Lite\u0000".toByteArray(Charsets.UTF_8)
                                )

                                // Handle shell command OPEN -> OKAY + WRTE + CLSE
                                val openPkt = readAdbPacket(input)!!
                                assertEquals(WirelessAdbManager.CMD_OPEN, openPkt.command)
                                sendAdbPacket(output, WirelessAdbManager.CMD_OKAY, 99, openPkt.arg0, ByteArray(0))
                                sendAdbPacket(output, WirelessAdbManager.CMD_WRTE, 99, openPkt.arg0, "level: 87\nstatus: 2".toByteArray(Charsets.UTF_8))
                                readAdbPacket(input) // client OKAY
                                sendAdbPacket(output, WirelessAdbManager.CMD_CLSE, 99, openPkt.arg0, ByteArray(0))
                                return@repeat
                            }
                        }
                    }.onFailure { serverErr = it }
                }

                // Connecting without trust requirement against loopback verified server succeeds cleanly
                val connected = adbMgr.connect(
                    host = "127.0.0.1",
                    connectPortInput = server.localPort.toString(),
                    requirePairingOrTrustedHost = false
                )
                assertTrue(
                    "Expected ADB connect=true, logs=${adbMgr.state.value.logs}, serverErr=${serverErr?.stackTraceToString()}",
                    connected
                )
                assertEquals(WirelessAdbStatus.CONNECTED, adbMgr.state.value.status)
                assertTrue(adbMgr.state.value.connectedDeviceBanner!!.contains("Xiaomi_13_Lite"))

                val batteryRes = adbMgr.runAllowlistedDiagnostic("dumpsys battery")
                assertTrue(batteryRes.succeeded)
                assertTrue(batteryRes.output.contains("level: 87"))

                // Wi-Fi loss cleanly disconnects active session
                wifiUp = false
                adbMgr.onWifiStateChanged(connected = false, reason = "Test Wi-Fi dropped")
                assertEquals(WirelessAdbStatus.DISCONNECTED, adbMgr.state.value.status)
                assertFalse(adbMgr.state.value.wifiAvailable)

                serverThread.join(1500)
                server.close()
            } finally {
                adbMgr.release()
                keyDir.deleteRecursively()
            }
        }
    }

    // CHECK 18: Strict 3-tier access separation, destructive command guard, and denied root handling
    @Test
    fun `check 18 - access levels stay separated and destructive root commands are blocked`() {
        runBlocking {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val mgr = DevicePrivilegeManager(
                context = app,
                suPathProbe = { "/system/bin/su" },
                shellExecutor = { _, _ -> PrivilegeExecutionResult(false, "", "Permission denied by Magisk") }
            )

            // Destructive commands always blocked
            assertFalse(DevicePrivilegeManager.isCommandSafeNonDestructive("rm -rf /data"))
            assertFalse(DevicePrivilegeManager.isCommandSafeNonDestructive("dd if=/dev/zero of=/dev/block/sda"))
            assertFalse(DevicePrivilegeManager.isCommandSafeNonDestructive("fastboot flash boot boot.img"))
            assertFalse(DevicePrivilegeManager.isCommandSafeNonDestructive("setenforce 0"))
            assertTrue(mgr.validateCustomCommandBlockedIfUnsafe("rm -rf /").error!!.contains("Blocked"))

            // Root denial sets DENIED without breaking Normal Mode
            val res = mgr.executeAllowlistedCommand(PrivilegedActionId.ROOT_VERIFY_SU_UID, userConfirmed = true)
            assertFalse(res.succeeded)
            assertEquals(RootAuthorizationStatus.DENIED, mgr.capabilities.value.rootAuthStatus)

            // Wireless ADB summary explicitly guarantees it does NOT grant root
            assertTrue(AccessTier.WIRELESS_ADB.summary.contains("does NOT grant Root"))
            assertTrue(AccessTier.NORMAL_ANDROID.summary.contains("NOT required"))
        }
    }

    // CHECK 19: Advanced Settings UI exposes Access Level Separation, Wireless ADB controls, and Optional Root section
    @Test
    fun `check 19 - advanced settings UI shows access tiers, wireless adb workflow, and root controls`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = NyvoraViewModel(app)

        composeRule.setContent {
            NyvoraTheme {
                AdvancedSettingsScreen(viewModel = vm, onBack = {})
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(6)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Access Level Separation").assertIsDisplayed()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(7)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("B. Wireless Debugging ADB (Native)").assertIsDisplayed()
        composeRule.onNodeWithTag("wireless_adb_status_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("wireless_adb_pair_btn").assertExists()
        composeRule.onNodeWithTag("wireless_adb_disconnect_btn").assertExists()

        composeRule.onNode(hasScrollToIndexAction()).performScrollToIndex(8)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("C. Optional Root Access (`su`) & Diagnostics").assertIsDisplayed()
        composeRule.onNodeWithTag("root_auth_status_pill").assertIsDisplayed()
    }
}
