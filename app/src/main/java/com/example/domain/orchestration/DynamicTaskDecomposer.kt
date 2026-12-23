package com.example.domain.orchestration

import com.example.domain.agents.AgentDefinition
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Dynamic universal task decomposer that:
 * 1) Uses a zero-overhead DIRECT single-node path for simple requests.
 * 2) Decomposes complex requests into a true acyclic dependency DAG (2, 5, 10+ nodes as genuinely needed).
 * 3) Supports AI-assisted structured JSON planning with reliable deterministic fallback.
 * 4) Can dynamically create new specialist agents when a required role isn't covered.
 * 5) Guarantees topological wave ordering with Kahn's algorithm cycle breaking.
 */
class DynamicTaskDecomposer(
    private val registry: SpecialistAgentRegistry
) {
    /**
     * Fast heuristic check so trivial/direct requests never pay multi-agent overhead.
     */
    fun isSimpleDirectRequest(objective: String, forceDirect: Boolean = false): Boolean {
        if (forceDirect) return true
        val trimmed = objective.trim()
        val lower = trimmed.lowercase()
        val multiSignals = listOf(
            " and ", " then ", " also ", " after that ", " step by step", " compare ",
            " research ", " build ", " architect ", " audit ", " test ", " security ",
            " roadmap", " plan ", " analyze ", " debug ", " fix ", " document ", " write a report",
            " generate image", " generate video", " plus ", " with ", " review "
        )
        val signalCount = multiSignals.count { it in lower }
        val wordCount = trimmed.split(Regex("\\s+")).count { it.isNotBlank() }
        return wordCount <= 14 && signalCount == 0
    }

    /**
     * Builds an [ExecutionPlan] using deterministic universal analysis.
     * Supports scaling naturally from 1 node (DIRECT) up to 12 nodes (DEEP) when genuinely needed.
     */
    fun buildDeterministicPlan(
        objective: String,
        customDefinitions: List<AgentDefinition> = emptyList(),
        forcedAgentId: String? = null,
        forceDirect: Boolean = false
    ): ExecutionPlan {
        val planId = "uplan_${UUID.randomUUID().toString().take(8)}"
        val clean = objective.trim()
        val lower = clean.lowercase()

        if (!forcedAgentId.isNullOrBlank()) {
            val chosen = registry.findById(forcedAgentId, customDefinitions)
                ?: registry.findById("personal_assistant", customDefinitions)!!
            val node = TaskNode(
                nodeId = "n1",
                planId = planId,
                title = chosen.name,
                objective = clean,
                agentId = chosen.id,
                agentName = chosen.name,
                selectionReason = "Explicitly selected by the user.",
                requiredToolIds = chosen.toolIds,
                priority = 9
            )
            return ExecutionPlan(
                planId = planId,
                objective = clean,
                complexity = TaskComplexity.DIRECT,
                expectedDeliverable = "Direct output from ${chosen.name}",
                rationale = "User forced a single specialist agent; bypassed decomposition.",
                nodes = listOf(node),
                usedDirectPath = true
            )
        }

        if (isSimpleDirectRequest(clean, forceDirect)) {
            val bestId = pickBestSingleAgentId(lower)
            val chosen = registry.findById(bestId, customDefinitions)
                ?: registry.findById("personal_assistant", customDefinitions)!!
            val node = TaskNode(
                nodeId = "n1",
                planId = planId,
                title = "Direct Response",
                objective = clean,
                agentId = chosen.id,
                agentName = chosen.name,
                selectionReason = "Simple single-intent request handled directly with zero multi-agent overhead.",
                requiredToolIds = chosen.toolIds,
                priority = 8
            )
            return ExecutionPlan(
                planId = planId,
                objective = clean,
                complexity = TaskComplexity.DIRECT,
                expectedDeliverable = "Direct answer from ${chosen.name}",
                rationale = "Direct execution path selected because the request is focused and single-step.",
                nodes = listOf(node),
                usedDirectPath = true
            )
        }

        val nodes = mutableListOf<TaskNode>()
        val dynamicCreated = mutableListOf<SpecialistAgentSpec>()
        val addedAgentIds = mutableSetOf<String>()

        fun addNode(
            agentId: String,
            title: String,
            subObjective: String,
            reason: String,
            dependsOn: List<String> = emptyList(),
            priority: Int = 6,
            isVerification: Boolean = false
        ): String? {
            if (!isVerification && agentId in addedAgentIds) return null
            val spec = registry.findById(agentId, customDefinitions) ?: return null
            val id = "n${nodes.size + 1}"
            nodes += TaskNode(
                nodeId = id,
                planId = planId,
                title = title,
                objective = subObjective,
                agentId = spec.id,
                agentName = spec.name,
                selectionReason = reason,
                requiredToolIds = spec.toolIds,
                dependsOn = dependsOn,
                priority = priority,
                isVerificationNode = isVerification
            )
            addedAgentIds += agentId
            return id
        }

        // Phase 1: Parallel Discovery & Context Gathering
        val webNodeId = if (hasAny(lower, "latest", "web", "search", "news", "current", "online", "url", "source", "trend", "2025", "2026")) {
            addNode(
                "web_search",
                "Live Web Search",
                "Search live external sources and collect verifiable links/snippets for: $clean",
                "Request asks for current or source-backed external information.",
                priority = 9
            )
        } else null

        val memoryNodeId = if (hasAny(lower, "remember", "memory", "my previous", "last time", "my preference", "what do you know about")) {
            addNode(
                "memory",
                "Retrieve Approved Memory",
                "Retrieve relevant approved personal context for: $clean",
                "Request references past context or personal preferences.",
                priority = 8
            )
        } else null

        val docNodeId = if (hasAny(lower, "document", "contract", "pdf", "spec", "report text", "summarize this", "extract from")) {
            addNode(
                "document_analysis",
                "Document Analysis",
                "Extract key requirements, facts, and open questions for: $clean",
                "Request involves analyzing or digesting document content.",
                priority = 8
            )
        } else null

        val dataNodeId = if (hasAny(lower, "data", "csv", "json", "metric", "statistics", "table", "chart", "numbers", "benchmark", "dataset")) {
            addNode(
                "data_analysis",
                "Data Analysis",
                "Structure metrics, comparisons, and quantitative insights for: $clean",
                "Request involves quantitative data, comparisons, or metrics.",
                priority = 7
            )
        } else null

        val mediaNodeId = if (hasAny(lower, "audio", "codec", "format", "bitrate", "video file", "convert media", "image size", "media processing")) {
            addNode(
                "media_processing",
                "Media Processing Guidance",
                "Analyze media constraints, codecs, and processing steps for: $clean",
                "Request involves media formatting or processing requirements.",
                priority = 6
            )
        } else null

        val imageNodeId = if (hasAny(lower, "generate image", "create image", "make an image", "draw ", "illustration", "poster", "logo design")) {
            addNode(
                "image_generation",
                "Image Generation Request",
                "Prepare visual prompt brief and check image-generation API availability for: $clean",
                "Request asks for visual asset or image generation.",
                priority = 7
            )
        } else null

        val videoNodeId = if (hasAny(lower, "generate video", "create video", "make a video", "animate clip", "storyboard")) {
            addNode(
                "video_generation",
                "Video Generation Request",
                "Draft storyboard/prompt package and report cloud video API availability for: $clean",
                "Request asks for video generation or storyboarding.",
                priority = 7
            )
        } else null

        val gatherDeps = listOfNotNull(webNodeId, memoryNodeId, docNodeId, dataNodeId)

        // Phase 2: Deep Analysis / Research / Domain Execution (runs after relevant discovery)
        val researchNodeId = if (hasAny(lower, "research", "study", "compare", "deep dive", "overview", "investigate", "market", "alternatives")) {
            addNode(
                "research",
                "Research Synthesis",
                "Synthesize credible findings and trade-offs for: $clean",
                "Request needs synthesized multi-source research.",
                dependsOn = listOfNotNull(webNodeId, memoryNodeId, docNodeId),
                priority = 8
            )
        } else null

        val reasoningNodeId = if (hasAny(lower, "why", "analyze", "trade-off", "tradeoff", "pros and cons", "decide", "evaluate", "architecture", "strategy", "complex")) {
            addNode(
                "reasoning",
                "Logical & Trade-Off Analysis",
                "Evaluate reasoning, assumptions, edge cases, and trade-offs for: $clean",
                "Request demands structured reasoning or decision framing.",
                dependsOn = gatherDeps,
                priority = 8
            )
        } else null

        val planNodeId = if (hasAny(lower, "plan", "roadmap", "milestone", "phase", "schedule", "strategy", "step by step", "design")) {
            addNode(
                "planning",
                "Structured Plan & Milestones",
                "Build a phased execution plan with dependencies and risks for: $clean",
                "Request requires a roadmap, milestone sequence, or structured plan.",
                dependsOn = listOfNotNull(researchNodeId, reasoningNodeId, memoryNodeId),
                priority = 7
            )
        } else null

        val androidDevNodeId = if (hasAny(lower, "android", "kotlin", "compose", "gradle", "manifest", "room", "hyperos", "apk", "play store", "accessibility")) {
            addNode(
                "android_dev",
                "Android Engineering",
                "Provide Android 15 / Kotlin / Compose architecture and compliance guidance for: $clean",
                "Request specifically involves Android development or platform APIs.",
                dependsOn = listOfNotNull(researchNodeId, memoryNodeId),
                priority = 8
            )
        } else null

        val codingNodeId = if (hasAny(lower, "code", "implement", "function", "refactor", "algorithm", "script", "python", "sql", "api", "backend", "class")) {
            addNode(
                "coding_tech",
                "Code & Implementation",
                "Design and draft clean, safe implementation details for: $clean",
                "Request requires software coding or technical implementation.",
                dependsOn = listOfNotNull(planNodeId, reasoningNodeId),
                priority = 8
            )
        } else null

        val debugNodeId = if (hasAny(lower, "bug", "debug", "crash", "exception", "error", "stack trace", "failing", "fix ", "broken", "leak")) {
            addNode(
                "debugging",
                "Root-Cause Debugging",
                "Isolate probable root causes and propose minimal safe fixes for: $clean",
                "Request involves diagnosing errors, crashes, or regressions.",
                dependsOn = listOfNotNull(androidDevNodeId, codingNodeId),
                priority = 8
            )
        } else null

        val testingNodeId = if (hasAny(lower, "test", "qa", "unit test", "robolectric", "verify", "edge case", "regression", "coverage")) {
            addNode(
                "app_testing",
                "Testing & QA Strategy",
                "Design JVM/Robolectric test coverage and edge-case checks for: $clean",
                "Request requires testing, QA verification, or edge-case coverage.",
                dependsOn = listOfNotNull(codingNodeId, androidDevNodeId, debugNodeId),
                priority = 7
            )
        } else null

        val securityNodeId = if (hasAny(lower, "security", "privacy", "permission", "encrypt", "keystore", "audit", "vulnerability", "safe", "threat", "oauth")) {
            addNode(
                "security",
                "Defensive Security Audit",
                "Audit permissions, secret hygiene, privacy, and defensive risks for: $clean",
                "Request touches security, privacy, permissions, or sensitive data.",
                dependsOn = listOfNotNull(androidDevNodeId, codingNodeId, docNodeId),
                priority = 8
            )
        } else null

        val voiceNodeId = if (hasAny(lower, "urdu", "voice", "tts", "speech", "pronounce", "speak", "read aloud", "custom voice", "cloning")) {
            addNode(
                "voice",
                "Voice & Multilingual Guidance",
                "Address Urdu/English voice UX, speech phrasing, or TTS settings for: $clean",
                "Request involves speech, Urdu/multilingual voice, or TTS.",
                priority = 6
            )
        } else null

        val deviceNodeId = if (hasAny(lower, "open app", "launch app", "battery", "device status", "tap ", "scroll ", "screen read")) {
            addNode(
                "android_device",
                "Android Device Check",
                "Check Android permissions and perform only authorized device steps for: $clean",
                "Request asks to inspect or act on the Android device.",
                priority = 7
            )
        } else null

        val commNodeId = if (hasAny(lower, "email", "message", "whatsapp", "sms", "reply", "draft", "send to", "mail")) {
            addNode(
                "communication",
                "Draft Communication",
                "Prepare a safe reviewable draft (never send without confirmation) for: $clean",
                "Request requires drafting a message or email safely.",
                dependsOn = listOfNotNull(researchNodeId, memoryNodeId),
                priority = 6
            )
        } else null

        val taskMgmtNodeId = if (hasAny(lower, "checklist", "todo", "to-do", "remind", "workflow", "track", "automate", "manage tasks", "organize")) {
            addNode(
                "task_automation",
                "Checklist & Workflow Tracking",
                "Convert deliverables into clear actionable tasks and checkpoints for: $clean",
                "Request benefits from structured task tracking or automation.",
                dependsOn = listOfNotNull(planNodeId, testingNodeId, securityNodeId),
                priority = 6
            )
        } else null

        // Check if an explicit uncovered specialty was requested (e.g. "act as a finance/legal/fitness specialist")
        val specialistMatch = Regex("(?:as a|specialist for|expert in)\\s+([a-z][a-z\\s]{2,24})").find(lower)
        if (specialistMatch != null && nodes.size < 10) {
            val domainPhrase = specialistMatch.groupValues[1].trim()
                .split(" ").take(3).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            val alreadyCovered = registry.allSpecialists(customDefinitions).any {
                it.name.lowercase().contains(domainPhrase.lowercase()) || it.role.lowercase().contains(domainPhrase.lowercase())
            }
            if (!alreadyCovered) {
                val dyn = registry.createDynamicSpecialist(
                    name = "$domainPhrase Specialist",
                    role = "Dynamic task specialist for $domainPhrase",
                    description = "Dynamically created for the user's request involving $domainPhrase."
                )
                dynamicCreated += dyn
                nodes += TaskNode(
                    nodeId = "n${nodes.size + 1}",
                    planId = planId,
                    title = dyn.name,
                    objective = clean,
                    agentId = dyn.id,
                    agentName = dyn.name,
                    selectionReason = "Created dynamically because no existing specialist covered '$domainPhrase'.",
                    requiredToolIds = dyn.toolIds,
                    dependsOn = gatherDeps,
                    priority = 7
                )
            }
        }

        // Phase 3: Writing Deliverable if user explicitly wants prose/doc/report/article
        val writingDeps = listOfNotNull(
            researchNodeId, reasoningNodeId, planNodeId, dataNodeId, docNodeId,
            androidDevNodeId, codingNodeId, securityNodeId, testingNodeId
        )
        val writingNodeId = if (hasAny(lower, "write", "report", "article", "summary", "document", "proposal", "presentation", "guide", "explain")) {
            addNode(
                "writing",
                "Compose Deliverable",
                "Write a clear, structured final document grounded strictly in upstream outputs for: $clean",
                "Request asks for polished written output or documentation.",
                dependsOn = writingDeps,
                priority = 7
            )
        } else null

        // Guarantee at least one specialist node exists
        if (nodes.isEmpty()) {
            val fallback = registry.findById("reasoning", customDefinitions)!!
            nodes += TaskNode(
                nodeId = "n1",
                planId = planId,
                title = "Analyze Request",
                objective = clean,
                agentId = fallback.id,
                agentName = fallback.name,
                selectionReason = "General multi-aspect request assigned to Reasoning Agent.",
                requiredToolIds = fallback.toolIds,
                priority = 7
            )
        }

        // Add Verification Agent whenever 2+ substantive nodes collaborated
        val substantiveIds = nodes.map { it.nodeId }
        if (substantiveIds.size >= 2) {
            val verifySpec = registry.findById("verification", customDefinitions)
            if (verifySpec != null) {
                nodes += TaskNode(
                    nodeId = "n${nodes.size + 1}",
                    planId = planId,
                    title = "Verify & Consolidate",
                    objective = "Verify completeness, check conflicts, prefer live evidence, and synthesize final answer for: $clean",
                    agentId = verifySpec.id,
                    agentName = verifySpec.name,
                    selectionReason = "Added automatically to cross-check multi-agent outputs and resolve conflicts.",
                    requiredToolIds = verifySpec.toolIds,
                    dependsOn = substantiveIds.takeLast(minOf(substantiveIds.size, 8)),
                    priority = 10,
                    isVerificationNode = true
                )
            }
        }

        val validatedNodes = sanitizeDependencies(nodes)
        val complexity = classifyComplexity(validatedNodes.size)
        return ExecutionPlan(
            planId = planId,
            objective = clean,
            complexity = complexity,
            expectedDeliverable = if (writingNodeId != null) "Structured written report verified by ${if (validatedNodes.any { it.isVerificationNode }) "Verification Agent" else "Orchestrator"}"
            else "Verified coordinated output from ${validatedNodes.count { !it.isVerificationNode }} specialist(s)",
            rationale = "Selected ${validatedNodes.size} node(s) (${complexity.label}) based on task scope, dependencies, and parallel execution opportunities.",
            nodes = validatedNodes,
            dynamicAgentsCreated = dynamicCreated,
            usedDirectPath = validatedNodes.size == 1
        )
    }

    /**
     * Attempts to parse an AI-generated structured JSON plan into a validated acyclic DAG.
     * Returns null on malformed JSON or empty nodes so the caller safely falls back to deterministic planning.
     */
    fun parseAiPlanJson(
        planId: String,
        objective: String,
        rawJson: String,
        customDefinitions: List<AgentDefinition> = emptyList()
    ): ExecutionPlan? = runCatching {
        val cleaned = when {
            rawJson.contains("```json") -> rawJson.substringAfter("```json").substringBeforeLast("```").trim()
            rawJson.contains("```") -> rawJson.substringAfter("```").substringBeforeLast("```").trim()
            else -> rawJson.trim()
        }
        val obj = JSONObject(cleaned)
        val nodesArr = obj.optJSONArray("nodes") ?: return null
        if (nodesArr.length() == 0) return null

        val dynamicCreated = mutableListOf<SpecialistAgentSpec>()
        val parsedNodes = mutableListOf<TaskNode>()
        val validIds = mutableSetOf<String>()

        for (i in 0 until nodesArr.length().coerceAtMost(12)) {
            val n = nodesArr.optJSONObject(i) ?: continue
            val nodeId = n.optString("id", "n${i + 1}").ifBlank { "n${i + 1}" }
            val requestedAgentId = n.optString("agent_id", "reasoning").trim()
            val title = n.optString("title", "Subtask ${i + 1}").ifBlank { "Subtask ${i + 1}" }
            val subObj = n.optString("objective", objective).ifBlank { objective }
            val reason = n.optString("reason", "Selected by Central Orchestrator.")
            val priority = n.optInt("priority", 6).coerceIn(1, 10)
            val isVerify = n.optBoolean("is_verification", requestedAgentId == "verification")

            val spec = registry.findById(requestedAgentId, customDefinitions) ?: run {
                val dynName = n.optString("dynamic_agent_name", requestedAgentId.replace('_', ' ')
                    .split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } })
                registry.createDynamicSpecialist(
                    name = dynName,
                    role = n.optString("dynamic_agent_role", title),
                    description = reason
                ).also { dynamicCreated += it }
            }

            val depsArr = n.optJSONArray("depends_on") ?: JSONArray()
            val deps = buildList {
                for (j in 0 until depsArr.length()) {
                    val d = depsArr.optString(j).trim()
                    if (d.isNotBlank() && d != nodeId) add(d)
                }
            }
            parsedNodes += TaskNode(
                nodeId = nodeId,
                planId = planId,
                title = title,
                objective = subObj,
                agentId = spec.id,
                agentName = spec.name,
                selectionReason = reason,
                requiredToolIds = spec.toolIds,
                dependsOn = deps,
                priority = priority,
                isVerificationNode = isVerify
            )
            validIds += nodeId
        }

        if (parsedNodes.isEmpty()) return null
        val sanitized = sanitizeDependencies(parsedNodes.map { node ->
            node.copy(dependsOn = node.dependsOn.filter { it in validIds && it != node.nodeId }.distinct())
        })
        val complexity = classifyComplexity(sanitized.size)
        ExecutionPlan(
            planId = planId,
            objective = objective,
            complexity = complexity,
            expectedDeliverable = obj.optString("expected_deliverable", "Verified coordinated deliverable"),
            rationale = obj.optString("rationale", "AI-decomposed dependency DAG with ${sanitized.size} node(s)."),
            nodes = sanitized,
            dynamicAgentsCreated = dynamicCreated,
            usedDirectPath = sanitized.size == 1
        )
    }.getOrNull()

    fun buildAiPlannerPrompt(objective: String, customDefinitions: List<AgentDefinition> = emptyList()): String {
        val availableList = registry.allSpecialists(customDefinitions)
            .joinToString("\n") { "- ${it.id}: ${it.name} (${it.role}) [tier=${it.capabilityTier.name}]" }
        return """
            You are NYVORA's Central AI Orchestrator. Decompose the user's request into the SMALLEST effective acyclic dependency DAG.
            Rules:
            - Simple requests: return exactly 1 node.
            - Complex requests: return 2 to 10 specialist nodes; put independent nodes with empty depends_on so they run in parallel.
            - Never create unnecessary agents just to increase count.
            - For 2+ substantive nodes, include a final verification node ("agent_id":"verification","is_verification":true) depending on them.
            - Respond with STRICT JSON ONLY (no markdown prose):
            {"rationale":"...","expected_deliverable":"...","nodes":[{"id":"n1","agent_id":"...","title":"...","objective":"...","reason":"...","depends_on":[],"priority":8,"is_verification":false}]}

            AVAILABLE SPECIALISTS:
            $availableList

            USER REQUEST:
            $objective
        """.trimIndent()
    }

    /**
     * Breaks any accidental cycle so execution waves always terminate cleanly using Kahn's algorithm.
     */
    internal fun sanitizeDependencies(nodes: List<TaskNode>): List<TaskNode> {
        val byId = nodes.associateBy { it.nodeId }.toMutableMap()
        val validIds = byId.keys
        // Strip missing/self deps
        for ((id, node) in byId.entries.toList()) {
            byId[id] = node.copy(dependsOn = node.dependsOn.filter { it in validIds && it != id }.distinct())
        }

        // Iteratively peel zero-in-degree nodes; if any remain, break cycle by clearing their back-edge deps
        val resolved = mutableSetOf<String>()
        val remaining = byId.keys.toMutableSet()
        while (remaining.isNotEmpty()) {
            val ready = remaining.filter { id ->
                byId[id]!!.dependsOn.all { it in resolved }
            }
            if (ready.isEmpty()) {
                val breakTarget = remaining.first()
                byId[breakTarget] = byId[breakTarget]!!.copy(
                    dependsOn = byId[breakTarget]!!.dependsOn.filter { it in resolved }
                )
            } else {
                resolved.addAll(ready)
                remaining.removeAll(ready.toSet())
            }
        }
        return nodes.map { byId[it.nodeId]!! }
    }

    /**
     * Computes parallel execution waves in strict topological order.
     */
    fun computeExecutionWaves(nodes: List<TaskNode>): List<List<TaskNode>> {
        val safe = sanitizeDependencies(nodes)
        val remaining = safe.toMutableList()
        val completed = mutableSetOf<String>()
        val waves = mutableListOf<List<TaskNode>>()
        while (remaining.isNotEmpty()) {
            val wave = remaining.filter { n -> n.dependsOn.all { it in completed } }
                .sortedByDescending { it.priority }
            if (wave.isEmpty()) {
                waves += remaining.toList()
                break
            }
            waves += wave
            wave.forEach {
                completed += it.nodeId
                remaining.remove(it)
            }
        }
        return waves
    }

    private fun pickBestSingleAgentId(lower: String): String = when {
        hasAny(lower, "kotlin", "java", "compose", "gradle", "android") -> "android_dev"
        hasAny(lower, "bug", "crash", "error", "exception", "debug") -> "debugging"
        hasAny(lower, "code", "python", "sql", "function", "script") -> "coding_tech"
        hasAny(lower, "urdu", "voice", "tts", "speak") -> "voice"
        hasAny(lower, "remember", "memory") -> "memory"
        hasAny(lower, "security", "privacy", "permission") -> "security"
        hasAny(lower, "email", "message", "whatsapp", "draft") -> "communication"
        hasAny(lower, "open ", "launch ", "battery") -> "android_device"
        hasAny(lower, "generate image", "draw ") -> "image_generation"
        hasAny(lower, "generate video") -> "video_generation"
        else -> "personal_assistant"
    }

    private fun classifyComplexity(nodeCount: Int): TaskComplexity = when {
        nodeCount <= 1 -> TaskComplexity.DIRECT
        nodeCount <= 3 -> TaskComplexity.STANDARD
        nodeCount <= 7 -> TaskComplexity.COMPLEX
        else -> TaskComplexity.DEEP
    }

    private fun hasAny(text: String, vararg terms: String): Boolean = terms.any { it in text }
}
