package com.example.domain.agent

import com.example.domain.models.ConversationTaskContext
import com.example.domain.models.DecomposedTaskStep
import com.example.domain.models.TaskClarificationResult
import com.example.domain.models.TaskExecutionMethod

data class DecomposedWorkflowPlan(
    val goalSummary: String,
    val steps: List<DecomposedTaskStep>
)

/**
 * Fast (<20ms), deterministic universal task decomposition & ambiguity-detection engine.
 * - Supports English, Urdu, Pakistani Urdu, Roman Urdu, and mixed-language phrasing.
 * - Works for ANY dynamically discovered app name (no hardcoded app list as max supported).
 * - Uses ConversationTaskContext to resolve follow-ups and corrections cleanly.
 */
object TaskDecompositionEngine {

    private val AMBIGUOUS_PERSON_PATTERNS = listOf(
        Regex("\\b(?:send|message|text|msg|reply|call|dm)\\s+(?:to\\s+)?(?:him|her|them|that person|this person|that guy|that girl|someone|unhein|usko|usse)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:message|send)\\s+(?:to\\s+)?(?:this|that)\\s+(?:person|contact|user|friend)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(?:usko|unhein|unko)\\s+(?:message|msg|call|email)\\s+(?:bhejo|karo|kardo|kar do)\\b", RegexOption.IGNORE_CASE)
    )

    private val AMBIGUOUS_VIDEO_PATTERNS = listOf(
        Regex("^(?:open|play|watch|start)\\s+(?:this|that|the)\\s+video(?:\\s+now)?$", RegexOption.IGNORE_CASE),
        Regex("^(?:open\\s+\\w+\\s+and\\s+)?(?:play|open|watch)\\s+(?:this|that)\\s+video$", RegexOption.IGNORE_CASE),
        Regex("^(?:ye|woh|yeh|wo)\\s+video\\s+(?:kholo|chalao|khol do|chala do)$", RegexOption.IGNORE_CASE)
    )

    private val AMBIGUOUS_SETTING_PATTERNS = listOf(
        Regex("\\b(?:change|toggle|open|update|turn on|turn off|fix|adjust)\\s+(?:this|that)\\s+setting\\b", RegexOption.IGNORE_CASE),
        Regex("^(?:ye|woh|yeh|wo)\\s+setting\\s+(?:badlo|kholo|khol do)$", RegexOption.IGNORE_CASE)
    )

    private val AMBIGUOUS_APP_PATTERNS = listOf(
        Regex("^(?:open|launch|close|uninstall)\\s+(?:this|that)\\s+app$", RegexOption.IGNORE_CASE),
        Regex("^(?:ye|woh|yeh|wo)\\s+app\\s+(?:kholo|band karo|uninstall karo)$", RegexOption.IGNORE_CASE)
    )

    private val APP_SEARCH_PLAY_CLEANUP_TAIL = Regex(
        ",?\\s*(?:and\\s+(?:then\\s+)?)?(?:open\\s+and\\s+)?play\\s+(?:the\\s+)?(?:selected|first|top|relevant|most\\s+relevant)?\\s*(?:result|video)?\\s*$",
        RegexOption.IGNORE_CASE
    )

    private val CORRECTION_PREFIX_REGEX = Regex(
        "^(?:no|nahi|nai|nahin|actually|instead|sorry|wait)[,\\s]+(?:please\\s+)?",
        RegexOption.IGNORE_CASE
    )

    fun isCorrectionPhrase(prompt: String): Boolean {
        return CORRECTION_PREFIX_REGEX.containsMatchIn(prompt.trim())
    }

    fun stripCorrectionPrefix(prompt: String): String {
        return prompt.trim().replace(CORRECTION_PREFIX_REGEX, "").trim()
    }

    fun detectAmbiguity(prompt: String, context: ConversationTaskContext? = null): TaskClarificationResult {
        val clean = prompt.trim().replace(Regex("\\s+"), " ").trimEnd('.', '!', '?')
        if (clean.isEmpty()) return TaskClarificationResult(false)

        if (AMBIGUOUS_PERSON_PATTERNS.any { it.containsMatchIn(clean) }) {
            // If conversation context already holds a clear recent recipient, resolve instead of re-asking
            if (!context?.lastRecipient.isNullOrBlank()) {
                return TaskClarificationResult(false)
            }
            return TaskClarificationResult(
                needsClarification = true,
                question = "Which person do you mean?",
                ambiguousReference = "person"
            )
        }
        if (AMBIGUOUS_VIDEO_PATTERNS.any { it.containsMatchIn(clean) }) {
            return TaskClarificationResult(
                needsClarification = true,
                question = "Which video would you like me to open?",
                ambiguousReference = "video"
            )
        }
        if (AMBIGUOUS_SETTING_PATTERNS.any { it.containsMatchIn(clean) }) {
            return TaskClarificationResult(
                needsClarification = true,
                question = "Which device setting would you like to change?",
                ambiguousReference = "setting"
            )
        }
        if (AMBIGUOUS_APP_PATTERNS.any { it.containsMatchIn(clean) }) {
            if (!context?.lastTargetApp.isNullOrBlank()) {
                return TaskClarificationResult(false)
            }
            return TaskClarificationResult(
                needsClarification = true,
                question = "Which app would you like me to use?",
                ambiguousReference = "app"
            )
        }
        return TaskClarificationResult(false)
    }

    /**
     * Splits compound instructions cleanly across sequential connectors ("and then", ", then", "then",
     * "aur phir", "phir", Urdu "پھر") while keeping quoted message text intact.
     */
    fun splitSequentialClauses(prompt: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inSingleQuote = false
        var inDoubleQuote = false
        var i = 0
        while (i < prompt.length) {
            val ch = prompt[i]
            if (ch == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote
                current.append(ch)
                i++
                continue
            }
            val prevIsWord = i > 0 && prompt[i - 1].isLetterOrDigit()
            val nextIsWord = i + 1 < prompt.length && prompt[i + 1].isLetterOrDigit()
            if (ch == '\'' && !inDoubleQuote && !(prevIsWord && nextIsWord)) {
                if (!inSingleQuote && !prevIsWord) {
                    inSingleQuote = true
                } else if (inSingleQuote && !nextIsWord) {
                    inSingleQuote = false
                }
                current.append(ch)
                i++
                continue
            }
            if (!inSingleQuote && !inDoubleQuote) {
                val sub = prompt.substring(i)
                val sepMatch = Regex(
                    "^(?:,?\\s+and\\s+then\\s+|,\\s*then\\s+|\\s+then\\s+|,?\\s+aur\\s+phir\\s+|\\s+phir\\s+|\\s+پھر\\s+|;\\s*)",
                    RegexOption.IGNORE_CASE
                ).find(sub)
                if (sepMatch != null) {
                    val token = current.toString().trim().trimEnd(',', ';')
                    if (token.isNotEmpty()) parts.add(token)
                    current.clear()
                    i += sepMatch.value.length
                    continue
                }
            }
            current.append(ch)
            i++
        }
        val tail = current.toString().trim().trimEnd('.', '!', '?', ',')
        if (tail.isNotEmpty()) parts.add(tail)
        return parts
    }

    fun decompose(
        prompt: String,
        context: ConversationTaskContext? = null
    ): DecomposedWorkflowPlan? {
        val clean = stripCorrectionPrefix(prompt)
        if (clean.isEmpty()) return null

        val clauses = splitSequentialClauses(clean)
        val steps = mutableListOf<DecomposedTaskStep>()
        var lastTargetApp: String? = context?.lastTargetApp

        clauses.forEachIndexed { clauseIdx, clause ->
            val clauseSteps = decomposeClause(clause, clauseIdx, lastTargetApp, context)
            if (clauseSteps.isEmpty()) {
                // Fall back to Gemini planner for genuinely open-ended natural language
                return null
            }
            clauseSteps.lastOrNull { !it.targetApp.isNullOrBlank() }?.targetApp?.let {
                lastTargetApp = it
            }
            steps.addAll(clauseSteps)
        }

        if (steps.isEmpty()) return null
        return DecomposedWorkflowPlan(
            goalSummary = clean.take(140),
            steps = steps
        )
    }

    private fun decomposeClause(
        clause: String,
        clauseIdx: Int,
        activeAppHint: String?,
        context: ConversationTaskContext?
    ): List<DecomposedTaskStep> {
        val normalized = clause.trim().replace(Regex("\\s+"), " ").trimEnd('.', '!', '?')
        val lower = normalized.lowercase()

        // 0. Explicit media playback controls (English + Roman Urdu + Urdu)
        val mediaAction = detectMediaControlAction(lower)
        if (mediaAction != null && ("video" !in lower || mediaAction in setOf("pause", "resume", "stop", "next", "previous"))) {
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_media_$mediaAction",
                    label = "Media: ${mediaAction.replace('_', ' ')}",
                    targetApp = activeAppHint,
                    params = mapOf("action" to mediaAction),
                    executionMethod = TaskExecutionMethod.MEDIA_CONTROL,
                    expectedResult = "Media command '$mediaAction' applied and state checked",
                    verificationMethod = "media_state_readback",
                    timeoutMs = 3_000L
                )
            )
        }

        // 0b. Explicit app management (open info / uninstall / force-stop distinguished honestly!)
        val uninstallMatch = Regex("^(?:please\\s+)?uninstall\\s+(.+)$", RegexOption.IGNORE_CASE).find(normalized)
            ?: Regex("^(.+?)\\s+(?:uninstall|remove)\\s+(?:karo|kar do|kardo)$", RegexOption.IGNORE_CASE).find(normalized)
        if (uninstallMatch != null) {
            val targetApp = uninstallMatch.groupValues[1].trim()
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_uninstall",
                    label = "Request uninstall for $targetApp",
                    targetApp = targetApp,
                    params = mapOf("operation" to "uninstall", "app" to targetApp),
                    executionMethod = TaskExecutionMethod.APP_MANAGEMENT,
                    expectedResult = "System uninstall confirmation dialog opened for $targetApp",
                    verificationMethod = "intent_dispatched",
                    timeoutMs = 4_000L,
                    requiresConfirmation = true
                )
            )
        }
        val forceStopMatch = Regex("^(?:please\\s+)?(?:force\\s+stop|force\\s+close|kill)\\s+(.+)$", RegexOption.IGNORE_CASE).find(normalized)
        if (forceStopMatch != null) {
            val targetApp = forceStopMatch.groupValues[1].trim()
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_force_stop",
                    label = "Explain Force Stop & open App Info for $targetApp",
                    targetApp = targetApp,
                    params = mapOf("operation" to "force_stop", "app" to targetApp),
                    executionMethod = TaskExecutionMethod.APP_MANAGEMENT,
                    expectedResult = "Honest Android 14/15 limitation reported and App Info opened",
                    verificationMethod = "honest_limitation",
                    timeoutMs = 3_500L
                )
            )
        }

        // 1. Compound "Open <ANY App> and scroll [up/down/left/right]"
        val openAndScroll = Regex(
            "^(?:please\\s+)?(?:open|launch|start)\\s+([a-z0-9\\s.+_-]+?)(?:,|\\s+and|\\s+then|\\s+to)?\\s+scroll(?:\\s+to)?\\s*(.*)$",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (openAndScroll != null) {
            val appName = openAndScroll.groupValues[1].trim()
            val scrollTarget = openAndScroll.groupValues[2].trim().lowercase()
            val direction = parseScrollDirection(scrollTarget)
            return listOf(
                buildOpenAppStep(clauseIdx, appName),
                buildWaitForegroundStep(clauseIdx, appName),
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_scroll",
                    label = if (scrollTarget.isNotBlank()) "Scroll $direction ($scrollTarget)" else "Scroll $direction",
                    targetApp = appName,
                    params = mapOf("direction" to direction, "targetHint" to scrollTarget),
                    preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                    executionMethod = TaskExecutionMethod.ACCESSIBILITY_SCROLL,
                    expectedResult = "Feed scrolled $direction and visible content updated",
                    verificationMethod = "screen_changed",
                    timeoutMs = 3_500L
                )
            )
        }

        // 2. Universal app search & optional play — works for ANY app name dynamically!
        val genericAppSearchMatch = Regex(
            "^(?:please\\s+)?(?:open|launch)\\s+([a-z0-9][a-z0-9\\s.+_-]{1,30}?)[,\\s]+(?:and\\s+)?(.+)$",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (genericAppSearchMatch != null) {
            val appName = genericAppSearchMatch.groupValues[1].trim()
            val tail = genericAppSearchMatch.groupValues[2].trim()
            val searchIdx = Regex("(?:search(?:\\s+for)?|find|look\\s+up|dhundo|talash)\\s+", RegexOption.IGNORE_CASE).find(tail)
            val playIdx = Regex("\\b(?:play|chalao)\\s+", RegexOption.IGNORE_CASE).find(tail)
            if (searchIdx != null || playIdx != null) {
                val shouldPlay = playIdx != null
                val rawQuery = when {
                    searchIdx != null -> {
                        val afterSearch = tail.substring(searchIdx.range.last + 1)
                        afterSearch.replace(APP_SEARCH_PLAY_CLEANUP_TAIL, "").trim()
                    }
                    playIdx != null -> {
                        val afterPlay = tail.substring(playIdx.range.last + 1)
                        afterPlay
                            .replace(Regex("^(?:the\\s+)?(?:selected|first|top|relevant)\\s+(?:result|video)$", RegexOption.IGNORE_CASE), "")
                            .trim()
                    }
                    else -> ""
                }
                val cleanQuery = cleanEntityQuery(rawQuery)
                if (cleanQuery.isNotBlank()) {
                    val out = mutableListOf(
                        DecomposedTaskStep(
                            actionId = "c${clauseIdx}_search",
                            label = "Open $appName and search \"$cleanQuery\"",
                            targetApp = appName,
                            params = mapOf("app" to appName, "query" to cleanQuery),
                            preconditions = listOf("app_installed:$appName"),
                            executionMethod = TaskExecutionMethod.APP_SEARCH_INTENT,
                            expectedResult = "$appName displays results for \"$cleanQuery\"",
                            verificationMethod = "foreground_package:$appName",
                            timeoutMs = 5_000L
                        ),
                        DecomposedTaskStep(
                            actionId = "c${clauseIdx}_wait_results",
                            label = "Wait for $appName results",
                            targetApp = appName,
                            params = mapOf("app" to appName, "query" to cleanQuery),
                            preconditions = listOf("accessibility_connected"),
                            executionMethod = TaskExecutionMethod.WAIT_FOREGROUND,
                            expectedResult = "Search results visible inside $appName",
                            verificationMethod = "ui_nodes_present",
                            timeoutMs = 4_500L
                        )
                    )
                    if (shouldPlay) {
                        out.add(
                            DecomposedTaskStep(
                                actionId = "c${clauseIdx}_play",
                                label = "Select and play \"$cleanQuery\"",
                                targetApp = appName,
                                params = mapOf("app" to appName, "query" to cleanQuery),
                                preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                                executionMethod = TaskExecutionMethod.ACCESSIBILITY_PLAY_VIDEO,
                                expectedResult = "Playback screen active for \"$cleanQuery\"",
                                verificationMethod = "playback_verified",
                                timeoutMs = 4_500L
                            )
                        )
                    }
                    return out
                }
            }
        }

        // 3. Universal messaging workflow — works for ANY messaging app dynamically!
        val msgMatch = Regex(
            "^(?:please\\s+)?(?:open|launch)\\s+([a-z0-9][a-z0-9\\s.+_-]{1,28}?)\\s*(?:,|\\s+and|\\s+to)?\\s*(?:message|send\\s+(?:a\\s+)?message\\s+to|text|dm|email)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (msgMatch != null) {
            val appName = msgMatch.groupValues[1].trim()
            val rest = msgMatch.groupValues[2].trim()
            val (recipient, body) = parseRecipientAndMessage(rest)
            if (recipient.isNotBlank()) {
                val steps = mutableListOf(
                    buildOpenAppStep(clauseIdx, appName),
                    buildWaitForegroundStep(clauseIdx, appName),
                    DecomposedTaskStep(
                        actionId = "c${clauseIdx}_find_contact",
                        label = "Locate chat with $recipient",
                        targetApp = appName,
                        params = mapOf("recipient" to recipient, "app" to appName),
                        preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                        executionMethod = TaskExecutionMethod.ACCESSIBILITY_FIND_CONTACT,
                        expectedResult = "Opened chat thread for $recipient",
                        verificationMethod = "screen_changed",
                        timeoutMs = 5_000L
                    )
                )
                if (body.isNotBlank()) {
                    steps.add(
                        DecomposedTaskStep(
                            actionId = "c${clauseIdx}_type_msg",
                            label = "Prepare exact message \"$body\" for $recipient",
                            targetApp = appName,
                            params = mapOf("text" to body, "recipient" to recipient, "hint" to "Message"),
                            preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                            executionMethod = TaskExecutionMethod.ACCESSIBILITY_INPUT,
                            expectedResult = "Message drafted in compose box",
                            verificationMethod = "input_present",
                            timeoutMs = 3_500L
                        )
                    )
                    steps.add(
                        DecomposedTaskStep(
                            actionId = "c${clauseIdx}_send_msg",
                            label = "Confirm and send message to $recipient",
                            targetApp = appName,
                            params = mapOf("recipient" to recipient, "text" to body),
                            preconditions = listOf("accessibility_connected", "user_confirmed"),
                            executionMethod = TaskExecutionMethod.ACCESSIBILITY_SEND_MESSAGE,
                            expectedResult = "Message delivered in chat thread",
                            verificationMethod = "message_verified",
                            timeoutMs = 4_000L,
                            requiresConfirmation = true
                        )
                    )
                }
                return steps
            }
        }

        // 4. Standalone SMS / Email compose workflow ("Send SMS to Ali saying hello", "Email a@b.com saying test")
        val smsEmailMatch = Regex(
            "^(?:please\\s+)?(?:send\\s+(?:an?\\s+)?(sms|text|email|mail)\\s+to|(email|mail|sms|text))\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(normalized)
        if (smsEmailMatch != null) {
            val channelRaw = (smsEmailMatch.groupValues[1].ifBlank { smsEmailMatch.groupValues[2] }).lowercase()
            val channel = if (channelRaw == "mail") "email" else if (channelRaw == "text") "sms" else channelRaw
            val (recipient, body) = parseRecipientAndMessage(smsEmailMatch.groupValues[3].trim())
            if (recipient.isNotBlank()) {
                return listOf(
                    DecomposedTaskStep(
                        actionId = "c${clauseIdx}_comm_prepare",
                        label = "Prepare $channel draft to $recipient",
                        params = mapOf("channel" to channel, "recipient" to recipient, "text" to body),
                        executionMethod = TaskExecutionMethod.COMMUNICATION_PREPARE,
                        expectedResult = "$channel draft opened with exact message awaiting user confirmation",
                        verificationMethod = "intent_dispatched",
                        timeoutMs = 4_000L
                    )
                )
            }
        }

        // 5. Explicit browser URL / search ("open https://example.com", "search web for ...")
        val urlMatch = Regex("^(?:please\\s+)?(?:open|visit|go\\s+to|browse)\\s+(https?://\\S+|(?:www\\.)?[a-z0-9-]+\\.[a-z]{2,}(?:/\\S*)?)$", RegexOption.IGNORE_CASE)
            .find(normalized)
        if (urlMatch != null) {
            val url = urlMatch.groupValues[1].trim()
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_browse_url",
                    label = "Open URL $url",
                    params = mapOf("action" to "open_url", "url" to url),
                    executionMethod = TaskExecutionMethod.BROWSER_ACTION,
                    expectedResult = "Validated URL opened in browser",
                    verificationMethod = "intent_dispatched",
                    timeoutMs = 4_000L
                )
            )
        }
        val webSearchMatch = Regex("^(?:please\\s+)?(?:search\\s+(?:the\\s+)?web\\s+for|google|browser\\s+search)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(normalized)
        if (webSearchMatch != null) {
            val query = webSearchMatch.groupValues[1].trim()
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_browse_search",
                    label = "Search web for \"$query\"",
                    params = mapOf("action" to "search", "query" to query),
                    executionMethod = TaskExecutionMethod.BROWSER_ACTION,
                    expectedResult = "Browser opened with search results for \"$query\"",
                    verificationMethod = "intent_dispatched",
                    timeoutMs = 4_000L
                )
            )
        }

        // 6. Standalone scroll (English + Roman Urdu + Urdu)
        val scrollOnly = Regex("^(?:please\\s+)?scroll(?:\\s+to)?\\s*(.*)$", RegexOption.IGNORE_CASE).find(normalized)
            ?: Regex("^(neeche|upar|oopar|left|right)\\s+scroll\\s*(?:karo|kar do|kardo)?$", RegexOption.IGNORE_CASE).find(normalized)
        if (scrollOnly != null) {
            val target = scrollOnly.groupValues[1].trim().lowercase()
            val direction = parseScrollDirection(target)
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_scroll_only",
                    label = "Scroll $direction${if (activeAppHint != null) " in $activeAppHint" else ""}",
                    targetApp = activeAppHint,
                    params = mapOf("direction" to direction, "targetHint" to target),
                    preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                    executionMethod = TaskExecutionMethod.ACCESSIBILITY_SCROLL,
                    expectedResult = "Feed scrolled $direction",
                    verificationMethod = "screen_changed",
                    timeoutMs = 3_500L
                )
            )
        }

        // 6b. Back / Home / Recents global navigation (must run BEFORE generic "open <App>" so "open recents" never matches as an app name!)
        when {
            lower in setOf("go back", "back", "wapas jao", "peeche jao", "back karo") -> {
                return listOf(
                    DecomposedTaskStep(
                        actionId = "c${clauseIdx}_back",
                        label = "Navigate Back",
                        preconditions = listOf("accessibility_connected"),
                        executionMethod = TaskExecutionMethod.GLOBAL_NAVIGATION,
                        params = mapOf("action" to "back"),
                        expectedResult = "Returned to previous screen",
                        verificationMethod = "screen_changed",
                        timeoutMs = 2_500L
                    )
                )
            }
            lower in setOf("go home", "home", "home screen", "home pe jao", "open home") -> {
                return listOf(
                    DecomposedTaskStep(
                        actionId = "c${clauseIdx}_home",
                        label = "Navigate Home",
                        executionMethod = TaskExecutionMethod.GLOBAL_NAVIGATION,
                        params = mapOf("action" to "home"),
                        expectedResult = "Returned to device Home screen",
                        verificationMethod = "intent_dispatched",
                        timeoutMs = 2_500L
                    )
                )
            }
            lower in setOf("recents", "open recents", "recent apps", "show recents") -> {
                return listOf(
                    DecomposedTaskStep(
                        actionId = "c${clauseIdx}_recents",
                        label = "Open Recent Apps",
                        preconditions = listOf("accessibility_connected"),
                        executionMethod = TaskExecutionMethod.GLOBAL_NAVIGATION,
                        params = mapOf("action" to "recents"),
                        expectedResult = "Recent apps overview displayed",
                        verificationMethod = "intent_dispatched",
                        timeoutMs = 2_500L
                    )
                )
            }
        }

        // 7. Simple "open <App>" (English + Roman Urdu + Urdu)
        val simpleOpen = Regex("^(?:please\\s+)?(?:open|launch|switch\\s+to)\\s+([a-z0-9\\s.+_-]+)$", RegexOption.IGNORE_CASE)
            .find(normalized)
            ?: Regex("^(.+?)\\s+(?:khol\\s+do|kholo|kholdo|chala\\s+do|chalao|کھول\\s+دو|کھولو)$", RegexOption.IGNORE_CASE)
                .find(normalized)
        if (simpleOpen != null) {
            val appName = simpleOpen.groupValues[1].trim()
                .removePrefix("yaar ").removePrefix("mujhe ").trim()
            if (appName.isNotBlank() && !appName.contains(" and ", ignoreCase = true)) {
                return listOf(buildOpenAppStep(clauseIdx, appName))
            }
        }

        // 8. Follow-up Play action on active app ("play the selected result", or contextual correction)
        if (("play " in lower || "chalao" in lower) && activeAppHint != null) {
            val q = normalized.replace(Regex("^(?:play|open)\\s*", RegexOption.IGNORE_CASE), "")
                .replace(Regex("^(?:the\\s+)?(?:selected|first|top|relevant)\\s+(?:result|video)$", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s*(?:chalao|chala do)$", RegexOption.IGNORE_CASE), "")
                .ifBlank { context?.lastSearchQuery.orEmpty() }
                .trim()
            return listOf(
                DecomposedTaskStep(
                    actionId = "c${clauseIdx}_play_followup",
                    label = "Play result in $activeAppHint",
                    targetApp = activeAppHint,
                    params = mapOf("app" to activeAppHint, "query" to q),
                    preconditions = listOf("accessibility_connected", "not_sensitive_screen"),
                    executionMethod = TaskExecutionMethod.ACCESSIBILITY_PLAY_VIDEO,
                    expectedResult = "Playback active in $activeAppHint",
                    verificationMethod = "playback_verified",
                    timeoutMs = 4_500L
                )
            )
        }

        return emptyList()
    }

    private fun detectMediaControlAction(lower: String): String? {
        return when {
            lower in setOf("pause", "pause music", "pause media", "pause video", "rok do", "roko", "band karo music") -> "pause"
            lower in setOf("resume", "resume music", "resume media", "continue playing", "dobara chalao") -> "resume"
            lower in setOf("stop music", "stop media", "stop playback", "music band karo") -> "stop"
            lower in setOf("next", "next song", "next track", "skip", "skip track", "agla gaana") -> "next"
            lower in setOf("previous", "prev", "previous song", "previous track", "pichla gaana") -> "previous"
            lower in setOf("what is playing", "now playing", "media status", "kya chal raha hai") -> "status"
            else -> null
        }
    }

    private fun parseScrollDirection(target: String): String = when {
        "up" in target || "previous" in target || "upar" in target || "oopar" in target -> "UP"
        "left" in target -> "LEFT"
        "right" in target -> "RIGHT"
        else -> "DOWN"
    }

    private fun buildOpenAppStep(clauseIdx: Int, appName: String) = DecomposedTaskStep(
        actionId = "c${clauseIdx}_open",
        label = "Open $appName",
        targetApp = appName,
        params = mapOf("app" to appName),
        preconditions = listOf("app_installed:$appName"),
        executionMethod = TaskExecutionMethod.PACKAGE_LAUNCH,
        expectedResult = "$appName launches",
        verificationMethod = "foreground_package:$appName",
        timeoutMs = 5_000L
    )

    private fun buildWaitForegroundStep(clauseIdx: Int, appName: String) = DecomposedTaskStep(
        actionId = "c${clauseIdx}_wait",
        label = "Wait for $appName ready",
        targetApp = appName,
        params = mapOf("app" to appName),
        preconditions = listOf("accessibility_connected"),
        executionMethod = TaskExecutionMethod.WAIT_FOREGROUND,
        expectedResult = "$appName UI nodes loaded",
        verificationMethod = "ui_nodes_present",
        timeoutMs = 4_500L
    )

    private fun cleanEntityQuery(raw: String): String {
        return raw
            .replace(Regex("'s\\s+video$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+video$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^(?:for|about)\\s+", RegexOption.IGNORE_CASE), "")
            .trim()
            .trim('"', '\'')
    }

    private fun parseRecipientAndMessage(rest: String): Pair<String, String> {
        val quoted = Regex("^(.+?)\\s+(?:saying|with|message|likho|:)?\\s*[\"'](.+?)[\"']$", RegexOption.IGNORE_CASE).find(rest)
        if (quoted != null) {
            return quoted.groupValues[1].trim() to quoted.groupValues[2].trim()
        }
        val saying = Regex("^(.+?)\\s+(?:saying|that|message|likho)\\s+(.+)$", RegexOption.IGNORE_CASE).find(rest)
        if (saying != null) {
            return saying.groupValues[1].trim() to saying.groupValues[2].trim()
        }
        return rest.trim() to ""
    }
}
