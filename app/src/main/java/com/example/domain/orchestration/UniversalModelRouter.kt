package com.example.domain.orchestration

import com.example.data.ai.ProviderApiFormat
import com.example.data.ai.ProviderRuntimeState
import java.util.concurrent.ConcurrentHashMap

data class ModelRouteDecision(
    val primaryProviderId: String,
    val primaryProviderName: String,
    val primaryModelId: String,
    val fallbackChain: List<Pair<String, String>>, // (providerId, modelId)
    val rationale: String
)

data class ProviderHealthSnapshot(
    val providerId: String,
    val consecutiveFailures: Int,
    val inCooldown: Boolean,
    val lastError: String
)

/**
 * Capability-, speed-, cost-, and health-aware Smart Model Router with per-provider
 * cooldown/circuit-breaking on rate limits (429), timeouts, and transient server errors.
 * Builds directly on top of existing [ProviderRuntimeState] and [ProviderApiFormat].
 */
class UniversalModelRouter(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private data class ProviderHealth(
        val consecutiveFailures: Int = 0,
        val cooldownUntilMs: Long = 0L,
        val lastError: String = ""
    )

    private val healthByProvider = ConcurrentHashMap<String, ProviderHealth>()

    fun recordSuccess(providerId: String) {
        healthByProvider.remove(providerId)
    }

    fun recordFailure(providerId: String, error: String, isRateLimit: Boolean = false) {
        val prev = healthByProvider[providerId] ?: ProviderHealth()
        val fails = prev.consecutiveFailures + 1
        val cooldownMs = when {
            isRateLimit -> 60_000L
            fails >= 2 -> (15_000L * fails).coerceAtMost(90_000L)
            else -> 0L
        }
        healthByProvider[providerId] = ProviderHealth(
            consecutiveFailures = fails,
            cooldownUntilMs = if (cooldownMs > 0L) clockMs() + cooldownMs else 0L,
            lastError = error.take(120)
        )
    }

    fun isInCooldown(providerId: String): Boolean {
        val h = healthByProvider[providerId] ?: return false
        return h.cooldownUntilMs > clockMs()
    }

    fun routeForNode(
        specialist: SpecialistAgentSpec?,
        categoryKey: String,
        availableStates: List<ProviderRuntimeState>,
        preferredProviderId: String = "firebase_gemini",
        preferSpeed: Boolean = false
    ): ModelRouteDecision {
        val usable = availableStates.filter { st ->
            st.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI ||
                (st.hasKeyConfigured && st.isEnabled && st.isTestedConnected)
        }
        if (usable.isEmpty()) {
            return ModelRouteDecision(
                primaryProviderId = "firebase_gemini",
                primaryProviderName = "Google Gemini (Firebase AI Logic)",
                primaryModelId = "gemini-4-hydrogen",
                fallbackChain = listOf("firebase_gemini" to "gemini-3.5-flash-lite"),
                rationale = "Defaulting to built-in Firebase Gemini (no external providers verified)."
            )
        }

        val scored = usable.flatMap { state ->
            val healthyPenalty = if (isInCooldown(state.spec.id)) -25 else 0
            val preferredBonus = if (state.spec.id == preferredProviderId) 3 else 0
            state.spec.models.map { model ->
                var score = healthyPenalty + preferredBonus
                val effectiveCategory = specialist?.preferredCategoryKey ?: categoryKey
                when (effectiveCategory) {
                    "coding" -> {
                        if (model.supportsReasoning) score += 6
                        if (model.contextWindowTokens >= 128_000) score += 3
                    }
                    "reasoning" -> {
                        if (model.supportsReasoning) score += 8
                        if (model.contextWindowTokens >= 128_000) score += 2
                    }
                    "research" -> {
                        if (model.supportsWebSearch) score += 10
                        if (model.supportsReasoning) score += 4
                    }
                    "vision" -> if (model.supportsVision) score += 10 else score -= 20
                    "audio" -> if (model.supportsAudio) score += 10 else score -= 20
                    "document" -> {
                        if (model.contextWindowTokens >= 200_000) score += 8
                        else if (model.contextWindowTokens >= 128_000) score += 5
                    }
                    "fast" -> if (model.isFastTier) score += 7
                }
                if (preferSpeed && model.isFastTier) score += 5
                if (state.selectedModelId == model.modelId) score += 2
                if (state.spec.apiFormat == ProviderApiFormat.FIREBASE_GEMINI) score += 2
                Triple(state, model, score)
            }
        }.sortedByDescending { it.third }

        val top = scored.first()
        val fallbacks = scored
            .drop(1)
            .distinctBy { "${it.first.spec.id}::${it.second.modelId}" }
            .take(3)
            .map { it.first.spec.id to it.second.modelId }

        val cooldownNote = if (isInCooldown(top.first.spec.id)) " (all others unavailable; retrying cooldown provider)" else ""
        return ModelRouteDecision(
            primaryProviderId = top.first.spec.id,
            primaryProviderName = top.first.spec.name,
            primaryModelId = top.second.modelId,
            fallbackChain = fallbacks,
            rationale = "Routed ${specialist?.name ?: categoryKey} → ${top.first.spec.name} (${top.second.modelId}) [score=${top.third}]$cooldownNote"
        )
    }

    fun healthSnapshot(): List<ProviderHealthSnapshot> {
        val now = clockMs()
        return healthByProvider.entries.map { (providerId, h) ->
            ProviderHealthSnapshot(
                providerId = providerId,
                consecutiveFailures = h.consecutiveFailures,
                inCooldown = h.cooldownUntilMs > now,
                lastError = h.lastError
            )
        }.sortedBy { it.providerId }
    }

    fun clearHealthState() {
        healthByProvider.clear()
    }
}
