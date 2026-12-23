package com.example.domain.orchestration

import com.example.domain.agents.AgentDefinition
import com.example.domain.agents.AgentToolCatalog
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central Tool Registry declaring real tools and their truthful runtime availability.
 * External/unavailable tools are never faked as working.
 */
object AgentToolRegistry {
    const val TOOL_AI_REASONING = AgentToolCatalog.TOOL_AI_REASONING
    const val TOOL_WEB_RESEARCH = AgentToolCatalog.TOOL_WEB_RESEARCH
    const val TOOL_MEMORY = AgentToolCatalog.TOOL_MEMORY
    const val TOOL_NOTES_REMINDERS = AgentToolCatalog.TOOL_NOTES_REMINDERS
    const val TOOL_ANDROID_DEVICE = AgentToolCatalog.TOOL_ANDROID_DEVICE
    const val TOOL_COMMUNICATION_DRAFT = AgentToolCatalog.TOOL_COMMUNICATION_DRAFT
    const val TOOL_VOICE_TTS = AgentToolCatalog.TOOL_VOICE_TTS
    const val TOOL_CODE_ANALYSIS = AgentToolCatalog.TOOL_CODE_ANALYSIS
    const val TOOL_TASK_PLANNER = AgentToolCatalog.TOOL_TASK_PLANNER
    const val TOOL_SECURITY_AUDIT = AgentToolCatalog.TOOL_SECURITY_AUDIT
    const val TOOL_DATA_ANALYSIS = "data_analysis"
    const val TOOL_DOCUMENT_ANALYSIS = "document_analysis"
    const val TOOL_IMAGE_GENERATION = "image_generation"
    const val TOOL_VIDEO_GENERATION = "video_generation"
    const val TOOL_MEDIA_PROCESSING = "media_processing"
    const val TOOL_RESULT_VERIFICATION = "result_verification"
    const val TOOL_APP_TESTING = "app_testing"

    val allTools: List<ToolSpec> = listOf(
        ToolSpec(
            TOOL_AI_REASONING, "AI Reasoning",
            "Multi-provider LLM reasoning & synthesis via Firebase Gemini and configured external APIs.",
            inputFormat = "System prompt + task objective + shared context",
            outputFormat = "Markdown or structured JSON response",
            executionHandler = "UniversalModelRouter + NyvoraAiClient",
            errorBehavior = "Circuit-breaks failing provider and fails over to next healthy model"
        ),
        ToolSpec(
            TOOL_WEB_RESEARCH, "Web Search & Research",
            "Live web search & summarization using configured search endpoint / WebResearchEngine.",
            requiredPermissions = listOf("INTERNET"),
            inputFormat = "Search query string",
            outputFormat = "Verified URL list, snippets, and source summary",
            executionHandler = "WebResearchEngine",
            errorBehavior = "Reports offline or empty search results honestly without fabricating URLs"
        ),
        ToolSpec(
            TOOL_MEMORY, "Persistent Memory",
            "Scoped retrieval of user-approved long-term memories from Room and synced Firestore.",
            inputFormat = "Context query / memory key",
            outputFormat = "Approved non-sensitive memory entries",
            executionHandler = "MemoryRepository",
            errorBehavior = "Excludes sensitive/unapproved entries; falls back to local Room offline"
        ),
        ToolSpec(
            TOOL_NOTES_REMINDERS, "Notes & Reminders",
            "Reads/organizes local notes and reminders in Room with AlarmManager scheduling.",
            requiredPermissions = listOf("POST_NOTIFICATIONS (optional for alarms)"),
            inputFormat = "Note/reminder filter or creation payload",
            outputFormat = "Saved note/reminder entities or formatted list",
            executionHandler = "NoteDao + ReminderDao + ReminderScheduler",
            errorBehavior = "Persists locally even if notification permission is denied"
        ),
        ToolSpec(
            TOOL_ANDROID_DEVICE,
            "Android Device Actions",
            "App catalog inspection, intents, safe app-close guidance, and permission-gated Accessibility automation.",
            capabilityTier = SpecialistCapabilityTier.PERMISSION_REQUIRED,
            requirementNote = "UI reading/gestures require Accessibility Service enabled.",
            requiredPermissions = listOf("QUERY_ALL_PACKAGES", "Accessibility Service (optional)"),
            inputFormat = "Action name + optional app/text target",
            outputFormat = "Action result message + verified state",
            executionHandler = "DeviceControlManager + AccessibilityBridge",
            errorBehavior = "Never closes NYVORA; returns honest blocker when OS restricts action"
        ),
        ToolSpec(
            TOOL_COMMUNICATION_DRAFT,
            "Communication Drafting",
            "Prepares email/message drafts and enforces explicit confirmation before sending.",
            capabilityTier = SpecialistCapabilityTier.PERMISSION_REQUIRED,
            requirementNote = "Sending always requires user confirmation.",
            requiredPermissions = listOf("User confirmation before send"),
            inputFormat = "Recipient, channel, intent, and tone",
            outputFormat = "Ready-to-review draft text",
            executionHandler = "CommunicationIntentHelper",
            errorBehavior = "Never auto-sends; always halts at confirmation step"
        ),
        ToolSpec(
            TOOL_VOICE_TTS, "Voice & Audio",
            "Multilingual STT, female fallback TTS (incl. ur-PK), and optional ElevenLabs custom voice synthesis.",
            requiredPermissions = listOf("RECORD_AUDIO (for mic/recording)"),
            inputFormat = "Spoken audio stream or text + language hint",
            outputFormat = "Transcript text or synthesized PCM/TTS audio",
            executionHandler = "NyvoraVoiceEngine + CustomVoiceRepository",
            errorBehavior = "Falls back to system female TTS if custom voice key is absent or rate-limited"
        ),
        ToolSpec(
            TOOL_CODE_ANALYSIS, "Code & Gradle Analysis",
            "Deep code review, Kotlin/Java/Compose architecture, debugging, Gradle diagnostics, and patch design.",
            inputFormat = "Source code, stack trace, or SAF project file",
            outputFormat = "Explanation, review findings, or patch code",
            executionHandler = "CodingWorkspaceScreen -> UniversalExecutionEngine",
            errorBehavior = "Never fabricates compilation or APK artifacts when no build runner is attached"
        ),
        ToolSpec(
            TOOL_TASK_PLANNER, "DAG Task Planner",
            "Dynamic dependency planning, checkpoints, parallel wave scheduling, and step tracking.",
            inputFormat = "User objective + complexity estimate",
            outputFormat = "Directed acyclic graph of TaskNode steps",
            executionHandler = "DynamicTaskDecomposer + UniversalTaskStore",
            errorBehavior = "Persists checkpoints to Room; supports retry & resume after restart"
        ),
        ToolSpec(
            TOOL_SECURITY_AUDIT, "Defensive Security Audit",
            "Defensive cybersecurity education, live Android permission diagnostics, Keystore hygiene, and threat modeling.",
            inputFormat = "App feature, manifest, code snippet, or live permission state",
            outputFormat = "Prioritized defensive findings and hardening steps",
            executionHandler = "PermissionMonitor + Security Specialist",
            errorBehavior = "Refuses offensive exploitation, malware, or unauthorized-access requests"
        ),
        ToolSpec(
            TOOL_DATA_ANALYSIS, "Structured Data Analysis",
            "Statistical reasoning, comparison tables, JSON/CSV structuring, and anomaly checks.",
            inputFormat = "Tables, CSV/JSON snippets, or metrics",
            outputFormat = "Structured summary, comparisons, and caveats",
            executionHandler = "UniversalExecutionEngine",
            errorBehavior = "Flags missing/ambiguous values instead of inventing numbers"
        ),
        ToolSpec(
            TOOL_DOCUMENT_ANALYSIS, "Document Analysis",
            "Long-context extraction, summarization, and cross-referencing of user-selected documents.",
            inputFormat = "SAF text/document content",
            outputFormat = "Structured outline, key facts, and citations",
            executionHandler = "UniversalExecutionEngine + MediaStudioEngine",
            errorBehavior = "Reports unreadable or oversized files clearly"
        ),
        ToolSpec(
            TOOL_IMAGE_GENERATION,
            "Image Generation & Editing",
            "Connected to Firebase AI Logic gemini-nano-banana-2.1 inside Media Studio (supports reference image editing and gallery export).",
            capabilityTier = SpecialistCapabilityTier.AVAILABLE,
            requirementNote = "Requires Firebase Blaze billing & valid App Check token on device.",
            requiredPermissions = listOf("INTERNET"),
            inputFormat = "Text prompt + optional downscaled reference Bitmap + aspect ratio",
            outputFormat = "PNG Bitmap (optional save to Pictures/NYVORA)",
            executionHandler = "MediaStudioEngine.generateOrEditImage",
            errorBehavior = "60s timeout; surfaces quota/App Check errors verbatim with zero placeholder images"
        ),
        ToolSpec(
            TOOL_VIDEO_GENERATION,
            "Video Generation",
            "Requires an external video-generation cloud API (e.g. Veo / Runway) not provisioned in this app.",
            capabilityTier = SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE,
            requirementNote = "Text-to-video and image-to-video require connecting an external video API.",
            requiredPermissions = listOf("INTERNET"),
            inputFormat = "Prompt or image frame (external API required)",
            outputFormat = "Unavailable until external video API is connected",
            executionHandler = "Unconnected (honest blocker)",
            errorBehavior = "Immediately reports unavailable capability without simulating output"
        ),
        ToolSpec(
            TOOL_MEDIA_PROCESSING,
            "Media Processing & Analysis",
            "Local video metadata extraction plus multimodal image, audio, and video summarization (<= 20 MB bounded read) via Firebase Gemini.",
            requiredPermissions = listOf("INTERNET (for AI summary)"),
            inputFormat = "Photo Picker image/video or SAF audio URI (<= 20 MB inline)",
            outputFormat = "Metadata report and AI text summary",
            executionHandler = "MediaStudioEngine",
            errorBehavior = "Bounded stream reader rejects > 20 MB files safely to prevent OOM"
        ),
        ToolSpec(
            TOOL_RESULT_VERIFICATION, "Result Verification",
            "Evidence checks, source validation, contradiction detection, and completeness auditing.",
            inputFormat = "Upstream TaskNode outputs + original objective",
            outputFormat = "Verification summary and conflict warnings",
            executionHandler = "ResultVerifierAndConflictDetector",
            errorBehavior = "Flags unresolved uncertainty instead of treating agreement as proof"
        ),
        ToolSpec(
            TOOL_APP_TESTING, "App Testing & QA",
            "Test plan generation, edge-case auditing, Robolectric/JUnit test authoring, and bug reproduction analysis.",
            inputFormat = "Target feature/class specification or bug report",
            outputFormat = "Unit/Compose test code and QA checklist",
            executionHandler = "CodingWorkspaceScreen -> UniversalExecutionEngine",
            errorBehavior = "Never reports tests as executed unless run by a real build/test runner"
        )
    )

    fun find(id: String): ToolSpec? = allTools.firstOrNull { it.id == id }
}

/**
 * Scalable Universal Specialist Agent Registry covering all 19 core specialist roles
 * plus NYVORA's existing personal/android/communication agents, user custom agents,
 * and dynamic runtime-created specialists when a task requires an uncovered role.
 */
class SpecialistAgentRegistry {
    private val dynamicAgents = ConcurrentHashMap<String, SpecialistAgentSpec>()

    val coreSpecialists: List<SpecialistAgentSpec> = listOf(
        // 1. Research Agent
        SpecialistAgentSpec(
            id = "research",
            name = "Research Agent",
            category = "Knowledge & Search",
            role = "Deep research, source synthesis & structured briefs",
            description = "Synthesizes factual briefings across web evidence and approved context while flagging uncertainty.",
            responsibilities = listOf("Compare credible sources", "Synthesize multi-source briefs", "Flag unsupported claims"),
            toolIds = listOf(AgentToolRegistry.TOOL_WEB_RESEARCH, AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "Research question and optional upstream search notes",
            outputsDescription = "Structured brief with explicit citations and confidence notes",
            instructions = "Never fabricate URLs or studies. Separate verified facts from assumptions clearly.",
            preferredCategoryKey = "research"
        ),
        // 2. Web Search Agent
        SpecialistAgentSpec(
            id = "web_search",
            name = "Web Search Agent",
            category = "Knowledge & Search",
            role = "Live query execution & external fact lookup",
            description = "Runs targeted web search queries through WebResearchEngine and returns raw verified snippets and links.",
            responsibilities = listOf("Craft precise search queries", "Fetch live URLs & snippets", "Report empty/offline results honestly"),
            toolIds = listOf(AgentToolRegistry.TOOL_WEB_RESEARCH),
            inputsDescription = "Search objective or verification claim",
            outputsDescription = "Verified source list and excerpt summary",
            instructions = "Return only URLs and facts actually returned by the search tool. State clearly when offline or no URLs found.",
            preferredCategoryKey = "research"
        ),
        // 3. Planning Agent
        SpecialistAgentSpec(
            id = "planning",
            name = "Planning Agent",
            category = "Strategy & Reasoning",
            role = "Roadmaps, architecture milestones & dependency sequencing",
            description = "Breaks ambitious goals into ordered phases, risks, milestones, and measurable acceptance criteria.",
            responsibilities = listOf("Sequence milestones", "Identify dependencies & risks", "Define success criteria"),
            toolIds = listOf(AgentToolRegistry.TOOL_TASK_PLANNER, AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "Goal, constraints, and deadline or scope",
            outputsDescription = "Actionable phased plan with risks and checkpoints",
            instructions = "Keep plans realistic, ordered by dependency, and explicit about prerequisites.",
            preferredCategoryKey = "reasoning"
        ),
        // 4. Reasoning Agent
        SpecialistAgentSpec(
            id = "reasoning",
            name = "Reasoning Agent",
            category = "Strategy & Reasoning",
            role = "Logical analysis, trade-offs & complex problem solving",
            description = "Performs rigorous step-by-step analysis, trade-off evaluation, math/logic verification, and decision framing.",
            responsibilities = listOf("Evaluate alternatives", "Check logical consistency", "Recommend evidence-backed decisions"),
            toolIds = listOf(AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Complex question, constraints, or competing options",
            outputsDescription = "Structured reasoning trace and clear recommendation",
            instructions = "State assumptions explicitly, test edge cases, and compare trade-offs neutrally.",
            preferredCategoryKey = "reasoning",
            allowMemoryAccess = false
        ),
        // 5. Writing Agent
        SpecialistAgentSpec(
            id = "writing",
            name = "Writing Agent",
            category = "Content & Communication",
            role = "Clear prose, documentation, reports & editing",
            description = "Drafts polished technical docs, summaries, scripts, articles, and user-facing copy grounded in upstream inputs.",
            responsibilities = listOf("Draft structured documents", "Match requested tone & language", "Eliminate repetition"),
            toolIds = listOf(AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "Key facts, target audience, tone, and language",
            outputsDescription = "Polished written deliverable",
            instructions = "Ground claims strictly in upstream verified notes; never invent numbers or facts.",
            preferredCategoryKey = "reasoning"
        ),
        // 6. Coding Agent
        SpecialistAgentSpec(
            id = "coding_tech",
            name = "Coding Agent",
            category = "Engineering",
            role = "Code design, implementation, refactoring & review",
            description = "Writes clean, modular, production-grade code in Kotlin, Python, JS/TS, SQL, and more with clear explanations.",
            responsibilities = listOf("Implement features & algorithms", "Refactor cleanly", "Document edge cases"),
            toolIds = listOf(AgentToolRegistry.TOOL_CODE_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Technical spec, language, existing interfaces",
            outputsDescription = "Clean code solution and integration notes",
            instructions = "Prefer minimal, safe, idiomatic code with proper error handling and zero hardcoded secrets.",
            preferredCategoryKey = "coding"
        ),
        // 7. Debugging Agent
        SpecialistAgentSpec(
            id = "debugging",
            name = "Debugging Agent",
            category = "Engineering",
            role = "Root-cause diagnosis, stack traces & minimal fixes",
            description = "Analyzes crashes, exceptions, build errors, and race conditions to isolate root causes and recommend safe fixes.",
            responsibilities = listOf("Parse stack traces & logs", "Isolate root causes", "Propose minimal safe fixes"),
            toolIds = listOf(AgentToolRegistry.TOOL_CODE_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Error logs, stack traces, or failing behavior",
            outputsDescription = "Root cause analysis, fix steps, and regression check",
            instructions = "Distinguish confirmed causes from hypotheses. Never guess blindly when logs are incomplete.",
            preferredCategoryKey = "coding"
        ),
        // 8. Android Development Agent
        SpecialistAgentSpec(
            id = "android_dev",
            name = "Android Development Agent",
            category = "Engineering",
            role = "Kotlin, Jetpack Compose, Gradle, Room & Android 15 APIs",
            description = "Specializes in modern Android architecture, Compose UI, permissions, Foreground Services, and HyperOS/Android 15 compliance.",
            responsibilities = listOf("Design Compose/MVVM architecture", "Audit Manifest & permissions", "Resolve Gradle/KSP issues"),
            toolIds = listOf(AgentToolRegistry.TOOL_CODE_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_WEB_RESEARCH),
            inputsDescription = "Android feature spec, API level, or Gradle setup",
            outputsDescription = "Android-idiomatic design, code, and permission notes",
            instructions = "Respect Android 15 scoped storage, Play policy, and non-rooted boundaries. Never include Windows/PC control.",
            preferredCategoryKey = "coding"
        ),
        // 9. App Testing Agent
        SpecialistAgentSpec(
            id = "app_testing",
            name = "App Testing Agent",
            category = "Engineering",
            role = "QA strategy, Robolectric/JUnit tests & edge-case audits",
            description = "Designs test matrices, writes JVM/Robolectric unit tests, and identifies failure modes and missing coverage.",
            responsibilities = listOf("Identify edge cases", "Author unit & Robolectric tests", "Verify acceptance criteria"),
            toolIds = listOf(AgentToolRegistry.TOOL_APP_TESTING, AgentToolRegistry.TOOL_CODE_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Feature code or requirements to validate",
            outputsDescription = "Structured test plan and executable test cases",
            instructions = "Focus on JVM/Robolectric tests without requiring unavailable emulators or ADB.",
            preferredCategoryKey = "coding"
        ),
        // 10. Data Analysis Agent
        SpecialistAgentSpec(
            id = "data_analysis",
            name = "Data Analysis Agent",
            category = "Analysis & Media",
            role = "Metrics, structured comparisons, JSON/CSV & trend analysis",
            description = "Extracts insights from numerical datasets, builds clean comparison tables, and flags anomalies or missing values.",
            responsibilities = listOf("Compute & verify numeric metrics", "Structure comparison tables", "Highlight data gaps"),
            toolIds = listOf(AgentToolRegistry.TOOL_DATA_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Tables, numbers, JSON/CSV snippets, or comparison criteria",
            outputsDescription = "Structured analysis with explicit calculations and caveats",
            instructions = "Show calculations transparently and never invent missing data points.",
            preferredCategoryKey = "reasoning"
        ),
        // 11. Document Analysis Agent
        SpecialistAgentSpec(
            id = "document_analysis",
            name = "Document Analysis Agent",
            category = "Analysis & Media",
            role = "Long-document digestion, extraction & cross-checking",
            description = "Reads long text, specs, contracts, or logs to extract key facts, requirements, action items, and inconsistencies.",
            responsibilities = listOf("Summarize lengthy docs", "Extract structured requirements", "Spot missing/conflicting clauses"),
            toolIds = listOf(AgentToolRegistry.TOOL_DOCUMENT_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Document text, spec, or notes",
            outputsDescription = "Key findings, action items, and open questions",
            instructions = "Quote exact clauses or numbers from provided material rather than paraphrasing inaccurately.",
            preferredCategoryKey = "document"
        ),
        // 12. Image Generation Agent (Firebase AI Logic Nano Banana 2.1 — Blaze plan required)
        SpecialistAgentSpec(
            id = "image_generation",
            name = "Image Generation Agent",
            category = "Analysis & Media",
            role = "Image prompt design & Firebase AI Logic image generation",
            description = "Prepares detailed visual briefs and routes live image generation/editing through Media Studio (gemini-nano-banana-2.1).",
            responsibilities = listOf("Design precise visual prompts", "Route generation/editing to Media Studio"),
            toolIds = listOf(AgentToolRegistry.TOOL_IMAGE_GENERATION, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Visual concept, style, aspect ratio, or optional reference image",
            outputsDescription = "Generated image via Media Studio or honest billing/quota error",
            instructions = "Use Media Studio (gemini-nano-banana-2.1). NEVER claim an image file was generated if Firebase billing, quota, or App Check fails.",
            capabilityTier = SpecialistCapabilityTier.API_KEY_REQUIRED,
            requirementNote = "Integrated via Firebase AI Logic (gemini-nano-banana-2.1). Requires Firebase Blaze billing plan & valid App Check.",
            preferredCategoryKey = "vision"
        ),
        // 13. Video Generation Agent (honestly gated)
        SpecialistAgentSpec(
            id = "video_generation",
            name = "Video Generation Agent",
            category = "Analysis & Media",
            role = "Video storyboard planning & external video API gating",
            description = "Creates shot-by-shot video scripts/prompts while honestly disclosing that live video rendering needs a cloud video API.",
            responsibilities = listOf("Draft storyboard & prompts", "Report unavailable cloud video backend honestly"),
            toolIds = listOf(AgentToolRegistry.TOOL_VIDEO_GENERATION, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Video concept, duration, and style",
            outputsDescription = "Storyboard/prompt package and honest backend availability notice",
            instructions = "NEVER claim a video file was rendered on-device. State clearly that a cloud video API is required.",
            capabilityTier = SpecialistCapabilityTier.UNAVAILABLE_ON_DEVICE,
            requirementNote = "Requires an external cloud video rendering API (not bundled in APK).",
            preferredCategoryKey = "vision"
        ),
        // 14. Media Processing Agent
        SpecialistAgentSpec(
            id = "media_processing",
            name = "Media Processing Agent",
            category = "Analysis & Media",
            role = "Audio/image metadata guidance, formatting & multimodal Q&A",
            description = "Assists with audio/image validation, format conversion plans, bitrates, and multimodal inspection guidance.",
            responsibilities = listOf("Validate media constraints", "Recommend optimal formats/codecs", "Coordinate voice/vision pipelines"),
            toolIds = listOf(AgentToolRegistry.TOOL_MEDIA_PROCESSING, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Media format, duration, quality, or inspection task",
            outputsDescription = "Technical media workflow and compatibility advice",
            instructions = "Report exact Android codec and size constraints honestly.",
            preferredCategoryKey = "audio"
        ),
        // 15. Voice and Audio Agent
        SpecialistAgentSpec(
            id = "voice",
            name = "Voice and Audio Agent",
            category = "Personal & Interaction",
            role = "Urdu/English speech, TTS synthesis & custom voice workflows",
            description = "Manages multilingual voice UX (English, Pakistani Urdu, Roman Urdu), custom voice cloning guidance, and audio pacing.",
            responsibilities = listOf("Optimize spoken responses", "Handle Urdu/Roman Urdu phrasing", "Check custom voice availability"),
            toolIds = listOf(AgentToolRegistry.TOOL_VOICE_TTS, AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "Speech text, language, or voice configuration question",
            outputsDescription = "Natural spoken-ready response or voice config guidance",
            instructions = "Keep spoken scripts crisp, natural, and faithful to the user's preferred language.",
            preferredCategoryKey = "audio"
        ),
        // 16. Memory Agent
        SpecialistAgentSpec(
            id = "memory",
            name = "Memory Agent",
            category = "Personal & Interaction",
            role = "Approved long-term memory retrieval & contradiction checks",
            description = "Retrieves relevant approved memories from Room, detects contradictions, and respects strict privacy exclusions.",
            responsibilities = listOf("Retrieve scoped approved memories", "Spot duplicate/conflicting memories", "Protect secrets from storage"),
            toolIds = listOf(AgentToolRegistry.TOOL_MEMORY, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Query or context needing personal continuity",
            outputsDescription = "Relevant approved facts and contradiction flags",
            instructions = "Only expose user-approved memories. Never persist or leak credentials.",
            preferredCategoryKey = "fast"
        ),
        // 17. Verification Agent
        SpecialistAgentSpec(
            id = "verification",
            name = "Verification Agent",
            category = "Quality & Security",
            role = "Evidence auditing, conflict resolution & completeness review",
            description = "Reviews upstream agent outputs against the original objective, detects contradictions, and flags unverified claims.",
            responsibilities = listOf("Cross-check claims against tool evidence", "Resolve conflicts across agents", "Verify deliverable completeness"),
            toolIds = listOf(AgentToolRegistry.TOOL_RESULT_VERIFICATION, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Original user objective + all upstream agent outputs + conflict reports",
            outputsDescription = "Verified consolidated assessment and unresolved warnings",
            instructions = "Never treat majority agreement as proof. Prefer live tool evidence and explicitly note unresolved uncertainty.",
            preferredCategoryKey = "reasoning",
            allowMemoryAccess = false
        ),
        // 18. Security Analysis Agent (Defensive Cybersecurity & Privacy)
        SpecialistAgentSpec(
            id = "security",
            name = "Security Analysis Agent",
            category = "Quality & Security",
            role = "Defensive cybersecurity education, Android security, threat modeling & privacy audits",
            description = "Teaches defensive cybersecurity concepts, audits live permissions/encryption, reviews code/configurations/dependencies, and writes prioritized threat-model reports.",
            responsibilities = listOf(
                "Teach defensive cybersecurity concepts clearly",
                "Audit live Android permissions, manifests & configs",
                "Check secret/Keystore hygiene & dependency risks",
                "Produce structured threat models & defensive reports"
            ),
            toolIds = listOf(AgentToolRegistry.TOOL_SECURITY_AUDIT, AgentToolRegistry.TOOL_CODE_ANALYSIS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "App feature, permission request, config snippet, dependency list, or security question",
            outputsDescription = "Prioritized defensive findings, threat model, and hardening steps",
            instructions = "Defensive cybersecurity and education only. Never provide malware, credential theft, exploitation payloads, or unauthorized-access guidance.",
            preferredCategoryKey = "reasoning",
            allowMemoryAccess = false
        ),
        // 19. Task Management Agent
        SpecialistAgentSpec(
            id = "task_automation",
            name = "Task Management Agent",
            category = "Personal & Interaction",
            role = "Checklists, workflow tracking, retries & completion audits",
            description = "Structures multi-step workflows with owners, acceptance criteria, checkpoints, and blocker tracking.",
            responsibilities = listOf("Break goals into actionable checklists", "Track blockers & retries", "Confirm completion criteria"),
            toolIds = listOf(AgentToolRegistry.TOOL_TASK_PLANNER, AgentToolRegistry.TOOL_NOTES_REMINDERS, AgentToolRegistry.TOOL_AI_REASONING),
            inputsDescription = "Multi-step objective or list of tasks",
            outputsDescription = "Prioritized checklist with verifiable milestones",
            instructions = "Never mark blocked or failed steps complete.",
            preferredCategoryKey = "fast"
        ),
        // Existing ecosystem specialists preserved seamlessly
        SpecialistAgentSpec(
            id = "personal_assistant",
            name = "Personal Assistant Agent",
            category = "Personal & Interaction",
            role = "Everyday organization, notes & reminders",
            description = "Handles daily planning, general Q&A, personal notes, and reminders cleanly.",
            responsibilities = listOf("Answer everyday questions", "Organize notes & reminders", "Coordinate personal context"),
            toolIds = listOf(AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_NOTES_REMINDERS, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "General or personal task",
            outputsDescription = "Clear, helpful direct response",
            instructions = "Distinguish saved notes/reminders from suggestions.",
            preferredCategoryKey = "fast"
        ),
        SpecialistAgentSpec(
            id = "android_device",
            name = "Android Device Agent",
            category = "Personal & Interaction",
            role = "Installed app launching & Accessibility actions",
            description = "Inspects installed apps and performs permission-gated Android actions strictly within OS security boundaries.",
            responsibilities = listOf("Launch installed apps", "Check device telemetry", "Gate UI gestures behind Accessibility"),
            toolIds = listOf(AgentToolRegistry.TOOL_ANDROID_DEVICE, AgentToolRegistry.TOOL_TASK_PLANNER),
            inputsDescription = "Device or app interaction command",
            outputsDescription = "Verified action outcome or permission blocker",
            instructions = "Stop honestly if Accessibility permission is missing.",
            capabilityTier = SpecialistCapabilityTier.PERMISSION_REQUIRED,
            requirementNote = "UI automation requires Android Accessibility Service enabled.",
            preferredCategoryKey = "fast",
            allowMemoryAccess = false
        ),
        SpecialistAgentSpec(
            id = "communication",
            name = "Communication Agent",
            category = "Content & Communication",
            role = "Drafts messages/emails & requires send confirmation",
            description = "Prepares polished drafts while strictly requiring explicit user confirmation before sending anything.",
            responsibilities = listOf("Draft messages & emails", "Polish tone", "Enforce confirm-first sending"),
            toolIds = listOf(AgentToolRegistry.TOOL_COMMUNICATION_DRAFT, AgentToolRegistry.TOOL_AI_REASONING, AgentToolRegistry.TOOL_MEMORY),
            inputsDescription = "Recipient, intent, and tone",
            outputsDescription = "Ready-to-review draft (never auto-sent)",
            instructions = "Always mark output as a draft awaiting explicit confirmation.",
            capabilityTier = SpecialistCapabilityTier.PERMISSION_REQUIRED,
            requirementNote = "Sending always requires explicit user confirmation.",
            preferredCategoryKey = "fast"
        )
    )

    fun allSpecialists(customDefinitions: List<AgentDefinition> = emptyList()): List<SpecialistAgentSpec> {
        val customSpecs = customDefinitions.filter { it.isEnabled }.map { def ->
            SpecialistAgentSpec(
                id = def.id,
                name = def.name,
                category = "Custom Agents",
                role = def.role,
                description = def.description,
                responsibilities = def.capabilities.ifEmpty { listOf(def.role) },
                toolIds = def.tools,
                inputsDescription = "Task objective aligned with ${def.name}",
                outputsDescription = "Specialist output following custom instructions",
                instructions = def.instructions,
                personality = def.personality,
                preferredCategoryKey = "reasoning",
                allowMemoryAccess = def.allowMemoryAccess,
                isDynamic = false
            )
        }
        return coreSpecialists + customSpecs + dynamicAgents.values.toList()
    }

    fun findById(id: String, customDefinitions: List<AgentDefinition> = emptyList()): SpecialistAgentSpec? =
        allSpecialists(customDefinitions).firstOrNull { it.id == id }

    /**
     * Dynamically creates and registers a specialist role when a task needs capabilities
     * not already covered by built-in or user-defined agents.
     */
    fun createDynamicSpecialist(
        name: String,
        role: String,
        description: String,
        toolIds: List<String> = listOf(AgentToolRegistry.TOOL_AI_REASONING),
        instructions: String = "",
        preferredCategoryKey: String = "reasoning"
    ): SpecialistAgentSpec {
        val slug = name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(24)
        val id = "dyn_${slug}_${UUID.randomUUID().toString().take(4)}"
        val validTools = toolIds.filter { AgentToolRegistry.find(it) != null }.ifEmpty { listOf(AgentToolRegistry.TOOL_AI_REASONING) }
        val spec = SpecialistAgentSpec(
            id = id,
            name = name.trim().ifBlank { "Domain Specialist" },
            category = "Dynamic Specialists",
            role = role.trim().ifBlank { "Task-specific specialist" },
            description = description.trim().ifBlank { "Created dynamically by the Central Orchestrator for this run." },
            responsibilities = listOf(role.trim().ifBlank { "Handle specialized subtask" }),
            toolIds = validTools,
            inputsDescription = "Upstream shared task context",
            outputsDescription = "Focused specialist output",
            instructions = instructions.trim().ifBlank { "Stay strictly focused on the assigned objective and cite evidence honestly." },
            preferredCategoryKey = preferredCategoryKey,
            allowMemoryAccess = true,
            isDynamic = true
        )
        dynamicAgents[id] = spec
        return spec
    }

    fun clearDynamicSpecialists() {
        dynamicAgents.clear()
    }
}
