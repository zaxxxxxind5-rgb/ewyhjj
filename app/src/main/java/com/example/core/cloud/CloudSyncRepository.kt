package com.example.core.cloud

import android.content.Context
import android.util.Log
import androidx.annotation.Keep
import com.example.R
import com.example.core.database.AgentTaskDao
import com.example.core.database.AgentTaskEntity
import com.example.core.database.ConversationDao
import com.example.core.database.ConversationMessageEntity
import com.example.core.database.CustomAgentDao
import com.example.core.database.CustomAgentEntity
import com.example.core.database.MemoryDao
import com.example.core.database.MemoryEntryEntity
import com.example.core.database.NoteDao
import com.example.core.database.NoteEntity
import com.example.core.database.OrchestrationDao
import com.example.core.database.OrchestrationRunEntity
import com.example.core.database.ReminderDao
import com.example.core.database.ReminderEntity
import com.example.data.preferences.NyvoraPreferencesRepository
import com.example.voice.cloning.CustomVoiceRepository
import com.example.data.preferences.NyvoraUserSettings
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.ServerTimestamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.security.MessageDigest

@Keep
@IgnoreExtraProperties
data class CloudSyncCounts(
    val conversationsUploaded: Int = 0,
    val conversationsRestored: Int = 0,
    val memoriesUploaded: Int = 0,
    val memoriesRestored: Int = 0,
    val notesUploaded: Int = 0,
    val notesRestored: Int = 0,
    val remindersUploaded: Int = 0,
    val remindersRestored: Int = 0,
    val agentsUploaded: Int = 0,
    val agentsRestored: Int = 0,
    val tasksUploaded: Int = 0,
    val tasksRestored: Int = 0,
    val orchestrationRunsUploaded: Int = 0,
    val orchestrationRunsRestored: Int = 0,
    val voiceProfilesUploaded: Int = 0,
    val voiceProfilesRestored: Int = 0,
    val settingsSynced: Boolean = false,
    val sensitiveMemoriesSkipped: Int = 0,
    val syncedAtMs: Long = System.currentTimeMillis()
)

sealed interface CloudSyncState {
    data object Idle : CloudSyncState
    data class Syncing(val stage: String) : CloudSyncState
    data class Success(val counts: CloudSyncCounts) : CloudSyncState
    data class Error(val message: String) : CloudSyncState
}

@Keep
@IgnoreExtraProperties
data class CloudNoteDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val title: String = "",
    val content: String = "",
    val tag: String = "General",
    val isPinned: Boolean = false,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudReminderDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val title: String = "",
    val notes: String = "",
    val dueAtMs: Long? = null,
    val recurrence: String = "NONE",
    val priority: String = "MEDIUM",
    val isCompleted: Boolean = false,
    val isCancelled: Boolean = false,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudMemoryDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val category: String = "",
    val keyLabel: String = "",
    val valuePayload: String = "",
    val isSensitive: Boolean = false,
    val userApproved: Boolean = true,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudConversationDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val sessionId: String = "",
    val role: String = "user",
    val content: String = "",
    val detectedLanguage: String = "en",
    val inputSource: String = "text",
    val clientTimestamp: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudCustomAgentDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val name: String = "",
    val description: String = "",
    val role: String = "",
    val personality: String = "",
    val instructions: String = "",
    val toolsCsv: String = "",
    val preferredProviderId: String = "firebase_gemini",
    val allowMemoryAccess: Boolean = true,
    val allowTaskExecution: Boolean = false,
    val isEnabled: Boolean = true,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudAgentTaskDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val syncId: String = "",
    val agentId: String = "",
    val agentName: String = "",
    val parentPlanId: String = "",
    val objective: String = "",
    val status: String = "WAITING",
    val progress: Double = 0.0,
    val verificationSummary: String = "",
    val resultSummary: String = "",
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudOrchestrationRunDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val planId: String = "",
    val objective: String = "",
    val complexity: String = "STANDARD",
    val overallStatus: String = "COMPLETED",
    val usedDirectPath: Boolean = false,
    val verificationSummary: String = "",
    val finalDeliverable: String = "",
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudVoiceProfileDoc(
    @DocumentId val id: String = "",
    val ownerId: String = "",
    val profileId: String = "",
    val name: String = "",
    val providerId: String = "",
    val providerVoiceId: String = "",
    val languageHint: String = "multilingual",
    val sampleDurationMs: Long = 0L,
    val sampleFormat: String = "",
    val isVerified: Boolean = false,
    val clientUpdatedAt: Long = 0L,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

/**
 * Offline-first Cloud Sync repository backed by the provisioned named Firestore database.
 * - Never uploads API keys, App Lock PIN hashes/salts, raw voice audio samples, or sensitive Keystore-encrypted memories.
 * - Uses deterministic IDs & latest clientUpdatedAt timestamps for conflict resolution.
 */
class CloudSyncRepository(
    private val context: Context,
    private val authManager: GoogleAuthManager,
    private val conversationDao: ConversationDao,
    private val memoryDao: MemoryDao,
    private val noteDao: NoteDao,
    private val reminderDao: ReminderDao,
    private val customAgentDao: CustomAgentDao,
    private val agentTaskDao: AgentTaskDao,
    private val prefsRepo: NyvoraPreferencesRepository,
    private val orchestrationDao: OrchestrationDao? = null,
    private val customVoiceRepository: CustomVoiceRepository? = null
) {
    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id))
    }

    private val _syncState = MutableStateFlow<CloudSyncState>(CloudSyncState.Idle)
    val syncState: StateFlow<CloudSyncState> = _syncState.asStateFlow()

    suspend fun syncNow(): Result<CloudSyncCounts> {
        val account = authManager.getCurrentUserSnapshot()
            ?: return Result.failure(IllegalStateException("Sign in with Google before syncing to the cloud."))
        val uid = account.uid

        _syncState.value = CloudSyncState.Syncing("Updating profile")
        return try {
            val userRef = db.collection("users").document(uid)
            val existingProfile = runCatching { userRef.get().await() }.getOrNull()
            val profileData = mutableMapOf<String, Any?>(
                "uid" to uid,
                "email" to account.email.take(200),
                "displayName" to account.displayName.take(120),
                "photoUrl" to account.photoUrl.take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingProfile == null || !existingProfile.exists()) {
                profileData["createdAt"] = FieldValue.serverTimestamp()
                userRef.set(profileData.filterValues { it != null }).await()
            } else {
                userRef.set(profileData.filterValues { it != null }, SetOptions.merge()).await()
            }

            // 1. Notes (bidirectional by updatedAt)
            _syncState.value = CloudSyncState.Syncing("Syncing notes")
            val (notesUp, notesDown) = syncNotes(uid)

            // 2. Reminders
            _syncState.value = CloudSyncState.Syncing("Syncing reminders")
            val (remUp, remDown) = syncReminders(uid)

            // 3. Memories (explicitly skips sensitive Keystore-encrypted memories)
            _syncState.value = CloudSyncState.Syncing("Syncing memories")
            val (memUp, memDown, skippedSensitive) = syncMemories(uid)

            // 4. Conversations (latest 150)
            _syncState.value = CloudSyncState.Syncing("Syncing conversations")
            val (convUp, convDown) = syncConversations(uid)

            // 5. Custom Agents
            _syncState.value = CloudSyncState.Syncing("Syncing custom agents")
            val (agUp, agDown) = syncCustomAgents(uid)

            // 6. Agent Tasks (latest 60)
            _syncState.value = CloudSyncState.Syncing("Syncing agent tasks")
            val (taskUp, taskDown) = syncAgentTasks(uid)

            // 6b. Universal Orchestration Runs (Part 1 DAG records)
            _syncState.value = CloudSyncState.Syncing("Syncing orchestration runs")
            val (runUp, runDown) = syncOrchestrationRuns(uid)

            // 6c. Voice profile metadata ONLY (never raw audio recordings or API keys)
            _syncState.value = CloudSyncState.Syncing("Syncing voice profile metadata")
            val (vpUp, vpDown) = syncVoiceProfileMetadata(uid)

            // 7. Safe non-secret preferences
            _syncState.value = CloudSyncState.Syncing("Syncing preferences")
            val settingsSynced = syncSettings(uid)

            val counts = CloudSyncCounts(
                conversationsUploaded = convUp,
                conversationsRestored = convDown,
                memoriesUploaded = memUp,
                memoriesRestored = memDown,
                notesUploaded = notesUp,
                notesRestored = notesDown,
                remindersUploaded = remUp,
                remindersRestored = remDown,
                agentsUploaded = agUp,
                agentsRestored = agDown,
                tasksUploaded = taskUp,
                tasksRestored = taskDown,
                orchestrationRunsUploaded = runUp,
                orchestrationRunsRestored = runDown,
                voiceProfilesUploaded = vpUp,
                voiceProfilesRestored = vpDown,
                settingsSynced = settingsSynced,
                sensitiveMemoriesSkipped = skippedSensitive,
                syncedAtMs = System.currentTimeMillis()
            )
            prefsRepo.setLastCloudSyncAtMs(counts.syncedAtMs)
            prefsRepo.setConnectedGoogleEmail(account.email)
            _syncState.value = CloudSyncState.Success(counts)
            Result.success(counts)
        } catch (ce: CancellationException) {
            _syncState.value = CloudSyncState.Idle
            throw ce
        } catch (e: Exception) {
            handleFirestoreError("syncNow", "users/$uid", e)
            val msg = e.message ?: "Cloud sync failed."
            _syncState.value = CloudSyncState.Error(msg)
            Result.failure(e)
        }
    }

    suspend fun restoreFromCloud(): Result<CloudSyncCounts> {
        // Bidirectional sync pulls newer cloud records without overwriting newer local edits.
        return syncNow()
    }

    suspend fun deleteAllCloudData(): Result<Int> {
        val account = authManager.getCurrentUserSnapshot()
            ?: return Result.failure(IllegalStateException("Sign in with Google before deleting cloud data."))
        val uid = account.uid
        var deletedCount = 0
        val subcollections = listOf(
            "conversations",
            "memories",
            "notes",
            "reminders",
            "custom_agents",
            "agent_tasks",
            "orchestration_runs",
            "voice_profiles",
            "settings"
        )
        return try {
            val userRef = db.collection("users").document(uid)
            for (sub in subcollections) {
                val snap = userRef.collection(sub).get().await()
                for (doc in snap.documents) {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }
            userRef.delete().await()
            deletedCount++
            prefsRepo.setLastCloudSyncAtMs(0L)
            _syncState.value = CloudSyncState.Idle
            Result.success(deletedCount)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError("deleteAllCloudData", "users/$uid", e)
            _syncState.value = CloudSyncState.Error(e.message ?: "Cloud deletion failed.")
            Result.failure(e)
        }
    }

    private suspend fun syncNotes(uid: String): Pair<Int, Int> {
        val col = db.collection("users").document(uid).collection("notes")
        val local = noteDao.observeAllNotes().first()
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudNoteDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localSyncIds = mutableSetOf<String>()

        for (note in local) {
            val sid = stableId("note", "${note.createdAt}_${note.title.take(40)}")
            localSyncIds += sid
            val remote = remoteBySyncId[sid]
            if (remote == null || note.updatedAt > remote.clientUpdatedAt) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "title" to note.title.take(240),
                    "content" to note.content.take(16000),
                    "tag" to note.tag.take(60),
                    "isPinned" to note.isPinned,
                    "clientUpdatedAt" to note.updatedAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            } else if (remote.clientUpdatedAt > note.updatedAt) {
                noteDao.upsertNote(
                    note.copy(
                        title = remote.title,
                        content = remote.content,
                        tag = remote.tag,
                        isPinned = remote.isPinned,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.title.isNotBlank()) {
                noteDao.upsertNote(
                    NoteEntity(
                        title = remote.title,
                        content = remote.content,
                        tag = remote.tag,
                        isPinned = remote.isPinned,
                        createdAt = remote.clientUpdatedAt,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncReminders(uid: String): Pair<Int, Int> {
        val col = db.collection("users").document(uid).collection("reminders")
        val local = reminderDao.observeAllReminders().first()
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudReminderDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localSyncIds = mutableSetOf<String>()

        for (rem in local) {
            val sid = stableId("rem", "${rem.createdAt}_${rem.title.take(40)}")
            localSyncIds += sid
            val remote = remoteBySyncId[sid]
            if (remote == null || rem.updatedAt > remote.clientUpdatedAt) {
                val safeRec = rem.recurrence.takeIf { it in listOf("NONE", "DAILY", "WEEKLY") } ?: "NONE"
                val safePri = rem.priority.takeIf { it in listOf("LOW", "MEDIUM", "HIGH") } ?: "MEDIUM"
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "title" to rem.title.take(240),
                    "notes" to rem.notes.take(4000),
                    "dueAtMs" to rem.dueAtMs,
                    "recurrence" to safeRec,
                    "priority" to safePri,
                    "isCompleted" to rem.isCompleted,
                    "isCancelled" to rem.isCancelled,
                    "clientUpdatedAt" to rem.updatedAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            } else if (remote.clientUpdatedAt > rem.updatedAt) {
                reminderDao.upsertReminder(
                    rem.copy(
                        title = remote.title,
                        notes = remote.notes,
                        dueAtMs = remote.dueAtMs,
                        recurrence = remote.recurrence,
                        priority = remote.priority,
                        isCompleted = remote.isCompleted,
                        isCancelled = remote.isCancelled,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.title.isNotBlank()) {
                reminderDao.upsertReminder(
                    ReminderEntity(
                        title = remote.title,
                        notes = remote.notes,
                        dueAtMs = remote.dueAtMs,
                        recurrence = remote.recurrence,
                        priority = remote.priority,
                        isCompleted = remote.isCompleted,
                        isCancelled = remote.isCancelled,
                        createdAt = remote.clientUpdatedAt,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncMemories(uid: String): Triple<Int, Int, Int> {
        val col = db.collection("users").document(uid).collection("memories")
        val local = memoryDao.observeAllMemories().first()
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudMemoryDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        var skippedSensitive = 0
        val localSyncIds = mutableSetOf<String>()

        for (mem in local) {
            if (mem.isSensitive) {
                skippedSensitive++
                continue
            }
            if (!mem.userApproved) continue
            val sid = stableId("mem", mem.keyLabel.lowercase().trim())
            localSyncIds += sid
            val remote = remoteBySyncId[sid]
            if (remote == null || mem.updatedAt > remote.clientUpdatedAt) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "category" to mem.category.take(60),
                    "keyLabel" to mem.keyLabel.take(160),
                    "valuePayload" to mem.valuePayload.take(8000),
                    "isSensitive" to false,
                    "userApproved" to mem.userApproved,
                    "clientUpdatedAt" to mem.updatedAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            } else if (remote.clientUpdatedAt > mem.updatedAt) {
                memoryDao.upsertMemory(
                    mem.copy(
                        category = remote.category,
                        valuePayload = remote.valuePayload,
                        userApproved = remote.userApproved,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.keyLabel.isNotBlank() && !remote.isSensitive) {
                memoryDao.upsertMemory(
                    MemoryEntryEntity(
                        category = remote.category,
                        keyLabel = remote.keyLabel,
                        valuePayload = remote.valuePayload,
                        isSensitive = false,
                        userApproved = remote.userApproved,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }
        return Triple(uploaded, restored, skippedSensitive)
    }

    private suspend fun syncConversations(uid: String): Pair<Int, Int> {
        val col = db.collection("users").document(uid).collection("conversations")
        val local = conversationDao.getRecentMessages(120)
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudConversationDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localSyncIds = mutableSetOf<String>()

        for (msg in local) {
            val sid = stableId("conv", "${msg.sessionId}_${msg.timestamp}_${msg.role}_${msg.content.take(32)}")
            localSyncIds += sid
            if (!remoteBySyncId.containsKey(sid)) {
                val safeRole = msg.role.takeIf { it in listOf("user", "assistant", "system") } ?: "user"
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "sessionId" to msg.sessionId.take(128).ifBlank { "default" },
                    "role" to safeRole,
                    "content" to msg.content.take(16000),
                    "detectedLanguage" to msg.detectedLanguage.take(32),
                    "inputSource" to msg.inputSource.take(40),
                    "clientTimestamp" to msg.timestamp,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.content.isNotBlank()) {
                conversationDao.insertMessage(
                    ConversationMessageEntity(
                        sessionId = remote.sessionId,
                        role = remote.role,
                        content = remote.content,
                        detectedLanguage = remote.detectedLanguage,
                        inputSource = remote.inputSource,
                        timestamp = remote.clientTimestamp
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncCustomAgents(uid: String): Pair<Int, Int> {
        val col = db.collection("users").document(uid).collection("custom_agents")
        val local = customAgentDao.getAllSync()
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudCustomAgentDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localSyncIds = mutableSetOf<String>()

        for (agent in local) {
            val sid = sanitizeId(agent.syncId)
            localSyncIds += sid
            val remote = remoteBySyncId[sid]
            if (remote == null || agent.updatedAt > remote.clientUpdatedAt) {
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "name" to agent.name.take(80),
                    "description" to agent.description.take(400),
                    "role" to agent.role.take(120),
                    "personality" to agent.personality.take(300),
                    "instructions" to agent.instructions.take(4000),
                    "toolsCsv" to agent.toolsCsv.take(400),
                    "preferredProviderId" to agent.preferredProviderId.take(60),
                    "allowMemoryAccess" to agent.allowMemoryAccess,
                    "allowTaskExecution" to agent.allowTaskExecution,
                    "isEnabled" to agent.isEnabled,
                    "clientUpdatedAt" to agent.updatedAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            } else if (remote.clientUpdatedAt > agent.updatedAt) {
                customAgentDao.upsert(
                    agent.copy(
                        name = remote.name,
                        description = remote.description,
                        role = remote.role,
                        personality = remote.personality,
                        instructions = remote.instructions,
                        toolsCsv = remote.toolsCsv,
                        preferredProviderId = remote.preferredProviderId,
                        allowMemoryAccess = remote.allowMemoryAccess,
                        allowTaskExecution = remote.allowTaskExecution,
                        isEnabled = remote.isEnabled,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.name.isNotBlank()) {
                customAgentDao.upsert(
                    CustomAgentEntity(
                        syncId = sid,
                        name = remote.name,
                        description = remote.description,
                        role = remote.role,
                        personality = remote.personality,
                        instructions = remote.instructions,
                        toolsCsv = remote.toolsCsv,
                        preferredProviderId = remote.preferredProviderId,
                        allowMemoryAccess = remote.allowMemoryAccess,
                        allowTaskExecution = remote.allowTaskExecution,
                        isEnabled = remote.isEnabled,
                        createdAt = remote.clientUpdatedAt,
                        updatedAt = remote.clientUpdatedAt
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncAgentTasks(uid: String): Pair<Int, Int> {
        val col = db.collection("users").document(uid).collection("agent_tasks")
        val local = agentTaskDao.getAllSync().take(60)
        val remoteSnap = col.get().await()
        val remoteBySyncId = remoteSnap.documents.mapNotNull { it.toObject(CloudAgentTaskDoc::class.java) }
            .associateBy { it.syncId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localSyncIds = mutableSetOf<String>()

        val validStatuses = setOf(
            "WAITING", "WORKING", "PAUSED", "COMPLETED", "PARTIAL",
            "WAITING_PERMISSION", "FAILED", "CANCELLED", "UNSUPPORTED"
        )

        for (task in local) {
            val sid = sanitizeId(task.syncId)
            localSyncIds += sid
            val remote = remoteBySyncId[sid]
            if (remote == null || task.updatedAt > remote.clientUpdatedAt) {
                val safeStatus = task.status.takeIf { it in validStatuses } ?: "COMPLETED"
                val payload = mapOf(
                    "ownerId" to uid,
                    "syncId" to sid,
                    "agentId" to task.agentId.take(128),
                    "agentName" to task.agentName.take(80),
                    "parentPlanId" to task.parentPlanId.take(128),
                    "objective" to task.objective.take(1000),
                    "status" to safeStatus,
                    "progress" to task.progress.toDouble().coerceIn(0.0, 1.0),
                    "verificationSummary" to task.verificationSummary.take(1000),
                    "resultSummary" to task.resultSummary.take(8000),
                    "clientUpdatedAt" to task.updatedAt,
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                col.document(sid).set(payload).await()
                uploaded++
            }
        }

        for ((sid, remote) in remoteBySyncId) {
            if (sid !in localSyncIds && remote.objective.isNotBlank()) {
                agentTaskDao.upsert(
                    AgentTaskEntity(
                        syncId = sid,
                        agentId = remote.agentId,
                        agentName = remote.agentName,
                        parentPlanId = remote.parentPlanId,
                        objective = remote.objective,
                        status = remote.status,
                        progress = remote.progress.toFloat().coerceIn(0f, 1f),
                        verificationSummary = remote.verificationSummary,
                        resultSummary = remote.resultSummary,
                        startedAt = remote.clientUpdatedAt,
                        updatedAt = remote.clientUpdatedAt,
                        completedAt = if (remote.status == "COMPLETED") remote.clientUpdatedAt else null
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncOrchestrationRuns(uid: String): Pair<Int, Int> {
        val dao = orchestrationDao ?: return 0 to 0
        val col = db.collection("users").document(uid).collection("orchestration_runs")
        val local = dao.getRecentRunsSync()
        val remoteSnap = col.get().await()
        val remoteByPlanId = remoteSnap.documents.mapNotNull { it.toObject(CloudOrchestrationRunDoc::class.java) }
            .associateBy { it.planId.ifBlank { it.id } }

        var uploaded = 0
        var restored = 0
        val localPlanIds = mutableSetOf<String>()
        val validStatuses = setOf("WAITING", "PLANNING", "RUNNING", "REVIEWING", "COMPLETED", "FAILED", "CANCELLED", "BLOCKED")

        for (run in local) {
            val sid = sanitizeId(run.planId)
            localPlanIds += sid
            val remote = remoteByPlanId[sid]
            if (remote == null || run.updatedAtMs > remote.clientUpdatedAt) {
                val safeStatus = run.overallStatus.takeIf { it in validStatuses } ?: "COMPLETED"
                val payload = mapOf(
                    "ownerId" to uid,
                    "planId" to sid,
                    "objective" to run.objective.take(1000),
                    "complexity" to run.complexity.take(32),
                    "overallStatus" to safeStatus,
                    "usedDirectPath" to run.usedDirectPath,
                    "verificationSummary" to run.verificationSummary.take(1000),
                    "finalDeliverable" to run.finalDeliverable.take(12000),
                    "clientUpdatedAt" to run.updatedAtMs,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                col.document(sid).set(payload).await()
                uploaded++
            }
        }

        for ((sid, remote) in remoteByPlanId) {
            if (sid !in localPlanIds && remote.objective.isNotBlank()) {
                dao.upsertRun(
                    OrchestrationRunEntity(
                        planId = sid,
                        objective = remote.objective,
                        complexity = remote.complexity,
                        expectedDeliverable = "Restored from Cloud Sync",
                        rationale = "Synced from another device",
                        usedDirectPath = remote.usedDirectPath,
                        overallStatus = remote.overallStatus,
                        finalDeliverable = remote.finalDeliverable,
                        verificationSummary = remote.verificationSummary,
                        createdAtMs = remote.clientUpdatedAt,
                        updatedAtMs = remote.clientUpdatedAt,
                        completedAtMs = if (remote.overallStatus == "COMPLETED") remote.clientUpdatedAt else null
                    )
                )
                restored++
            }
        }
        return uploaded to restored
    }

    private suspend fun syncVoiceProfileMetadata(uid: String): Pair<Int, Int> {
        val repo = customVoiceRepository ?: return 0 to 0
        val col = db.collection("users").document(uid).collection("voice_profiles")
        val snap = repo.snapshotFlow.first()
        var uploaded = 0
        for (profile in snap.profiles) {
            val sid = sanitizeId(profile.id)
            val payload = mapOf(
                "ownerId" to uid,
                "profileId" to sid,
                "name" to profile.name.take(80),
                "providerId" to profile.providerId.take(60),
                "providerVoiceId" to profile.providerVoiceId.take(120),
                "languageHint" to profile.languageHint.take(32),
                "sampleDurationMs" to profile.sampleDurationMs.coerceAtLeast(0L),
                "sampleFormat" to profile.sampleFormat.take(20),
                "isVerified" to profile.isVerified,
                "clientUpdatedAt" to profile.createdAtMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            col.document(sid).set(payload).await()
            uploaded++
        }
        return uploaded to 0
    }

    private suspend fun syncSettings(uid: String): Boolean {
        val docRef = db.collection("users").document(uid).collection("settings").document("preferences")
        val local = prefsRepo.settingsFlow.first()
        val remote = runCatching { docRef.get().await() }.getOrNull()
        val remoteUpdated = remote?.getLong("clientUpdatedAt") ?: 0L
        val now = System.currentTimeMillis()

        if (remote == null || !remote.exists() || remoteUpdated <= local.lastCloudSyncAtMs) {
            val payload = mapOf(
                "ownerId" to uid,
                "userName" to local.userName.take(80),
                "selectedVoiceId" to local.selectedVoiceId.take(80),
                "speechSpeed" to local.speechSpeed.toDouble().coerceIn(0.5, 2.0),
                "voicePitch" to local.voicePitch.toDouble().coerceIn(0.5, 1.5),
                "ttsVolume" to local.ttsVolume.toDouble().coerceIn(0.0, 1.0),
                "voiceStyle" to local.voiceStyle,
                "communicationStyle" to local.communicationStyle,
                "humorLevel" to local.humorLevel.toDouble().coerceIn(0.0, 1.0),
                "emotionIntensity" to local.emotionIntensity.toDouble().coerceIn(0.0, 1.0),
                "directnessLevel" to local.directnessLevel.toDouble().coerceIn(0.0, 1.0),
                "formalityLevel" to local.formalityLevel.toDouble().coerceIn(0.0, 1.0),
                "responseLength" to local.responseLength,
                "preferredLanguage" to local.preferredLanguage.take(16),
                "orchestrationMode" to local.orchestrationMode,
                "defaultProviderId" to local.defaultProviderId.take(60),
                "clientUpdatedAt" to now,
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            docRef.set(payload).await()
            return true
        } else {
            applyRemoteSettings(remote, local)
            return true
        }
    }

    private suspend fun applyRemoteSettings(remote: DocumentSnapshot, local: NyvoraUserSettings) {
        remote.getString("userName")?.takeIf { it.isNotBlank() }?.let { prefsRepo.setUserName(it) }
        remote.getString("selectedVoiceId")?.takeIf { it.isNotBlank() }?.let { prefsRepo.setSelectedVoice(it) }
        remote.getDouble("speechSpeed")?.let { prefsRepo.setSpeechSpeed(it.toFloat()) }
        remote.getDouble("voicePitch")?.let { prefsRepo.setVoicePitch(it.toFloat()) }
        remote.getDouble("ttsVolume")?.let { prefsRepo.setTtsVolume(it.toFloat()) }
        remote.getString("voiceStyle")?.let { prefsRepo.setVoiceStyle(it) }
        remote.getString("communicationStyle")?.let { prefsRepo.setCommunicationStyle(it) }
        remote.getDouble("humorLevel")?.let { prefsRepo.setHumorLevel(it.toFloat()) }
        remote.getDouble("emotionIntensity")?.let { prefsRepo.setEmotionIntensity(it.toFloat()) }
        remote.getDouble("directnessLevel")?.let { prefsRepo.setDirectnessLevel(it.toFloat()) }
        remote.getDouble("formalityLevel")?.let { prefsRepo.setFormalityLevel(it.toFloat()) }
        remote.getString("responseLength")?.let { prefsRepo.setResponseLength(it) }
        remote.getString("preferredLanguage")?.let { prefsRepo.setPreferredLanguage(it) }
        remote.getString("orchestrationMode")?.let { prefsRepo.setOrchestrationMode(it) }
        remote.getString("defaultProviderId")?.let { if (it.isNotBlank()) prefsRepo.setDefaultProviderId(it) }
        if (local.userName.isBlank()) {
            prefsRepo.setUserName("Arman")
        }
    }

    private fun stableId(prefix: String, seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return "${prefix}_$hex"
    }

    private fun sanitizeId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)
        return cleaned.ifBlank { stableId("id", System.nanoTime().toString()) }
    }

    private fun handleFirestoreError(operation: String, path: String, error: Throwable) {
        val payload = JSONObject().apply {
            put("operation", operation)
            put("path", path)
            put("uid", authManager.getCurrentUserSnapshot()?.uid ?: "unauthenticated")
            put("error", error.message ?: error.javaClass.simpleName)
        }
        Log.e(TAG, "FIRESTORE_ERROR: $payload", error)
    }

    companion object {
        private const val TAG = "CloudSyncRepository"
    }
}
