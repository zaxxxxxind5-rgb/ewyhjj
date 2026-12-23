package com.example.domain.agents

import com.example.core.database.CustomAgentEntity
import java.util.UUID

enum class AgentStatus(val label: String) {
    ONLINE("Online"),
    WORKING("Working"),
    WAITING("Waiting"),
    COMPLETED("Completed"),
    PARTIAL("Partially Completed"),
    WAITING_PERMISSION("Waiting Permission"),
    PAUSED("Paused"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    UNSUPPORTED("Unsupported");

    val isTerminal: Boolean
        get() = this == COMPLETED || this == PARTIAL || this == FAILED || this == CANCELLED || this == UNSUPPORTED

    companion object {
        fun fromStored(raw: String): AgentStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ONLINE
    }
}

object AgentToolCatalog {
    const val TOOL_AI_REASONING = "ai_reasoning"
    const val TOOL_WEB_RESEARCH = "web_research"
    const val TOOL_MEMORY = "memory"
    const val TOOL_NOTES_REMINDERS = "notes_reminders"
    const val TOOL_ANDROID_DEVICE = "android_device"
    const val TOOL_COMMUNICATION_DRAFT = "communication_draft"
    const val TOOL_VOICE_TTS = "voice_tts"
    const val TOOL_CODE_ANALYSIS = "code_analysis"
    const val TOOL_TASK_PLANNER = "task_planner"
    const val TOOL_SECURITY_AUDIT = "security_audit"

    val allToolOptions: List<Pair<String, String>> = listOf(
        TOOL_AI_REASONING to "AI Reasoning",
        TOOL_WEB_RESEARCH to "Web Research",
        TOOL_MEMORY to "Memory Retrieval",
        TOOL_NOTES_REMINDERS to "Notes & Reminders",
        TOOL_ANDROID_DEVICE to "Android Actions (Permission-Gated)",
        TOOL_COMMUNICATION_DRAFT to "Message/Email Drafts (Confirm Send)",
        TOOL_VOICE_TTS to "Voice / Speech",
        TOOL_CODE_ANALYSIS to "Code & Gradle Analysis",
        TOOL_TASK_PLANNER to "Step Planning & Verification",
        TOOL_SECURITY_AUDIT to "Permission & Privacy Audit"
    )
}

data class AgentDefinition(
    val id: String,
    val name: String,
    val identityTag: String,
    val role: String,
    val description: String,
    val personality: String = "Clear, respectful, and accurate",
    val instructions: String = "",
    val tools: List<String>,
    val capabilities: List<String>,
    val preferredProviderId: String = "firebase_gemini",
    val allowMemoryAccess: Boolean = true,
    val allowTaskExecution: Boolean = false,
    val isBuiltIn: Boolean = true,
    val isEnabled: Boolean = true,
    val customEntityId: Long? = null
) {
    fun toCustomEntity(): CustomAgentEntity = CustomAgentEntity(
        id = customEntityId ?: 0L,
        syncId = if (customEntityId != null) id else UUID.randomUUID().toString(),
        name = name.trim(),
        description = description.trim(),
        role = role.trim(),
        personality = personality.trim(),
        instructions = instructions.trim(),
        toolsCsv = tools.distinct().joinToString(","),
        preferredProviderId = preferredProviderId.ifBlank { "firebase_gemini" },
        allowMemoryAccess = allowMemoryAccess,
        allowTaskExecution = allowTaskExecution,
        isEnabled = isEnabled,
        updatedAt = System.currentTimeMillis()
    )
}

fun CustomAgentEntity.toDefinition(): AgentDefinition {
    val parsedTools = toolsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
    return AgentDefinition(
        id = "custom_$syncId",
        name = name,
        identityTag = "Custom • $role",
        role = role,
        description = description.ifBlank { "Custom user-defined assistant agent." },
        personality = personality,
        instructions = instructions,
        tools = parsedTools.ifEmpty { listOf(AgentToolCatalog.TOOL_AI_REASONING) },
        capabilities = parsedTools.map { key ->
            AgentToolCatalog.allToolOptions.firstOrNull { it.first == key }?.second ?: key
        },
        preferredProviderId = preferredProviderId,
        allowMemoryAccess = allowMemoryAccess,
        allowTaskExecution = allowTaskExecution,
        isBuiltIn = false,
        isEnabled = isEnabled,
        customEntityId = id
    )
}

data class AgentActivityEvent(
    val id: String = UUID.randomUUID().toString(),
    val taskId: Long = 0L,
    val agentId: String,
    val agentName: String,
    val message: String,
    val status: AgentStatus,
    val progress: Float = 0f,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AgentRuntimeSnapshot(
    val agentId: String,
    val status: AgentStatus = AgentStatus.ONLINE,
    val currentTask: String = "",
    val progress: Float = 0f,
    val activeTaskId: Long? = null,
    val lastError: String? = null,
    val lastCompletedAt: Long? = null
)

data class PlannedSubtask(
    val agent: AgentDefinition,
    val subtaskObjective: String,
    val canRunInParallel: Boolean = true
)

data class OrchestrationOutcome(
    val parentPlanId: String,
    val objective: String,
    val finalStatus: AgentStatus,
    val combinedResponse: String,
    val subtaskIds: List<Long>,
    val contributors: List<String>,
    val verificationSummary: String
)

object BuiltInAgents {
    const val ID_PERSONAL = "personal_assistant"
    const val ID_RESEARCH = "research"
    const val ID_ANDROID = "android_device"
    const val ID_COMMUNICATION = "communication"
    const val ID_MEMORY = "memory"
    const val ID_VOICE = "voice"
    const val ID_CODING = "coding_tech"
    const val ID_AUTOMATION = "task_automation"
    const val ID_SECURITY = "security"
    const val ID_ORCHESTRATOR = "central_orchestrator"

    val all: List<AgentDefinition> = listOf(
        AgentDefinition(
            id = ID_PERSONAL,
            name = "Personal Assistant Agent",
            identityTag = "Everyday Organization",
            role = "Daily planning, notes, reminders & personal context",
            description = "Manages everyday organization, notes, reminders, daily plans, user preferences, and conversation continuity.",
            personality = "Warm, organized, and concise",
            instructions = "Organize tasks clearly, respect user preferences, and distinguish saved notes/reminders from suggestions.",
            tools = listOf(AgentToolCatalog.TOOL_AI_REASONING, AgentToolCatalog.TOOL_NOTES_REMINDERS, AgentToolCatalog.TOOL_MEMORY),
            capabilities = listOf("Everyday assistance", "Notes & reminders", "Daily planning", "Preference alignment", "Task organization"),
            allowMemoryAccess = true,
            allowTaskExecution = true
        ),
        AgentDefinition(
            id = ID_RESEARCH,
            name = "Research Agent",
            identityTag = "Deep Research & Sources",
            role = "Web research, cross-checking & structured reports",
            description = "Performs web searches via configured search services, compares sources, verifies claims, and prepares cited reports.",
            personality = "Analytical, objective, and thorough",
            instructions = "Always cite verified sources returned by search tools, flag uncertainty clearly, and never fabricate links.",
            tools = listOf(AgentToolCatalog.TOOL_AI_REASONING, AgentToolCatalog.TOOL_WEB_RESEARCH, AgentToolCatalog.TOOL_MEMORY),
            capabilities = listOf("Web search", "Source comparison", "Claim verification", "Detailed reports"),
            allowMemoryAccess = true,
            allowTaskExecution = true
        ),
        AgentDefinition(
            id = ID_ANDROID,
            name = "Android Device Agent",
            identityTag = "Authorized Android Control",
            role = "Installed app launching & Accessibility workflows",
            description = "Opens installed apps and interacts with authorized Android Accessibility APIs strictly within Android security limits.",
            personality = "Careful, transparent, and permission-aware",
            instructions = "Never claim an Android action succeeded unless the authorized tool confirmed it. Stop if permissions are missing.",
            tools = listOf(AgentToolCatalog.TOOL_ANDROID_DEVICE, AgentToolCatalog.TOOL_TASK_PLANNER),
            capabilities = listOf("Open installed apps", "Read accessible screen content", "Permission-gated taps/scrolls/typing", "Device telemetry"),
            allowMemoryAccess = false,
            allowTaskExecution = true
        ),
        AgentDefinition(
            id = ID_COMMUNICATION,
            name = "Communication Agent",
            identityTag = "Drafting & Confirm-First Messaging",
            role = "Drafts messages/emails and requires confirmation to send",
            description = "Prepares polished message and email drafts, organizes communication, and requires explicit user confirmation before sending.",
            personality = "Polite, articulate, and safety-first",
            instructions = "Always produce a clear draft first. Never send messages or emails without explicit user confirmation.",
            tools = listOf(AgentToolCatalog.TOOL_AI_REASONING, AgentToolCatalog.TOOL_COMMUNICATION_DRAFT, AgentToolCatalog.TOOL_MEMORY),
            capabilities = listOf("Message drafting", "Email preparation", "Tone polishing", "Confirmation-gated sending"),
            allowMemoryAccess = true,
            allowTaskExecution = false
        ),
        AgentDefinition(
            id = ID_MEMORY,
            name = "Memory Agent",
            identityTag = "Persistent Context & Privacy",
            role = "Extracts, retrieves, updates & audits personal memory",
            description = "Identifies useful memory candidates, detects duplicates or contradictions, retrieves relevant context, and enforces privacy controls.",
            personality = "Precise, respectful of privacy, and structured",
            instructions = "Retrieve only context relevant to the task. Flag contradictory facts and never store secrets or credentials.",
            tools = listOf(AgentToolCatalog.TOOL_MEMORY, AgentToolCatalog.TOOL_AI_REASONING),
            capabilities = listOf("Memory candidate extraction", "Context retrieval", "Duplicate & contradiction detection", "Summarization"),
            allowMemoryAccess = true,
            allowTaskExecution = false
        ),
        AgentDefinition(
            id = ID_VOICE,
            name = "Voice Agent",
            identityTag = "Urdu / Multilingual Speech",
            role = "Speech recognition, Pakistani/Roman Urdu & custom TTS",
            description = "Handles multilingual voice conversations (Urdu, Roman Urdu, Hindi, English), TTS playback, and voice handoff to other agents.",
            personality = "Natural, clear, and expressive",
            instructions = "Match the user's spoken language naturally and keep spoken answers concise and easy to follow.",
            tools = listOf(AgentToolCatalog.TOOL_VOICE_TTS, AgentToolCatalog.TOOL_AI_REASONING, AgentToolCatalog.TOOL_MEMORY),
            capabilities = listOf("Pakistani Urdu & Roman Urdu", "Multilingual STT", "Custom female TTS settings", "Voice handoff to agents"),
            allowMemoryAccess = true,
            allowTaskExecution = false
        ),
        AgentDefinition(
            id = ID_CODING,
            name = "Coding & Technical Agent",
            identityTag = "Android / Kotlin / Gradle Specialist",
            role = "Code review, debugging, architecture & safe patches",
            description = "Assists with Android development, Kotlin/Java analysis, Gradle troubleshooting, stack traces, and safe implementation plans.",
            personality = "Direct, technically rigorous, and concise",
            instructions = "Verify logic carefully, explain root causes clearly, and propose safe, minimal fixes without breaking existing data.",
            tools = listOf(AgentToolCatalog.TOOL_CODE_ANALYSIS, AgentToolCatalog.TOOL_AI_REASONING, AgentToolCatalog.TOOL_WEB_RESEARCH),
            capabilities = listOf("Kotlin/Java analysis", "Gradle troubleshooting", "Error explanation", "Architecture planning"),
            allowMemoryAccess = true,
            allowTaskExecution = false
        ),
        AgentDefinition(
            id = ID_AUTOMATION,
            name = "Task Automation Agent",
            identityTag = "Multi-Step Planner & Verifier",
            role = "Decomposes goals, tracks steps, retries & verifies outcomes",
            description = "Breaks complex objectives into verifiable steps, coordinates checkpoints, handles retries, and reports honest completion status.",
            personality = "Methodical, reliable, and verifiable",
            instructions = "Track completed vs pending steps explicitly. Never mark a task complete if verification failed.",
            tools = listOf(AgentToolCatalog.TOOL_TASK_PLANNER, AgentToolCatalog.TOOL_NOTES_REMINDERS, AgentToolCatalog.TOOL_AI_REASONING),
            capabilities = listOf("Goal decomposition", "Progress tracking", "Error recovery & retries", "Outcome verification"),
            allowMemoryAccess = true,
            allowTaskExecution = true
        ),
        AgentDefinition(
            id = ID_SECURITY,
            name = "Security Agent",
            identityTag = "Defensive Privacy & Permission Audit",
            role = "Permission checks, privacy advice & defensive security review",
            description = "Reviews app permissions, local encryption, backup settings, and security posture strictly for defensive protection.",
            personality = "Cautious, honest, and defensive-only",
            instructions = "Provide defensive security and privacy reviews only. Refuse unauthorized access, credential theft, or surveillance.",
            tools = listOf(AgentToolCatalog.TOOL_SECURITY_AUDIT, AgentToolCatalog.TOOL_AI_REASONING),
            capabilities = listOf("Permission analysis", "Privacy recommendations", "Configuration audit", "Defensive reviews"),
            allowMemoryAccess = false,
            allowTaskExecution = false
        )
    )

    fun findById(id: String): AgentDefinition? = all.firstOrNull { it.id == id }
}
