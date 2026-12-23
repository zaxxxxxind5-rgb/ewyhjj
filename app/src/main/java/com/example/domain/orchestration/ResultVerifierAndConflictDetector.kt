package com.example.domain.orchestration

/**
 * Deterministic evidence verifier, cross-agent conflict detector, and deliverable consolidator.
 * Never treats majority agreement as proof of truth and always surfaces unresolved uncertainty.
 */
object ResultVerifierAndConflictDetector {

    data class NodeVerificationResult(
        val isVerified: Boolean,
        val notes: String,
        val shouldRetry: Boolean = false
    )

    private val positiveVerdicts = listOf(
        "is supported", "are supported", "is compatible", "is recommended", "can be done", "is possible", "is safe"
    )
    private val negativeVerdicts = listOf(
        "is not supported", "are not supported", "not compatible", "unsupported", "cannot be done", "is not possible", "is unsafe", "prohibited"
    )

    fun verifyNodeOutput(
        node: TaskNode,
        output: String,
        hasToolEvidence: Boolean
    ): NodeVerificationResult {
        val clean = output.trim()
        if (clean.isBlank()) {
            return NodeVerificationResult(false, "Output was empty.", shouldRetry = true)
        }
        val lower = clean.lowercase()
        if (lower.length < 18 && (lower.contains("error") || lower.contains("failed"))) {
            return NodeVerificationResult(false, "Output appears to be a bare failure message.", shouldRetry = true)
        }
        if (node.agentId == "web_search" && !hasToolEvidence) {
            return NodeVerificationResult(
                isVerified = true,
                notes = "Honest result: live search returned no external URLs for this query."
            )
        }
        val evidenceTag = if (hasToolEvidence) "Backed by live tool evidence." else "Model synthesis (no external tool evidence attached)."
        return NodeVerificationResult(
            isVerified = true,
            notes = "Non-empty output (${clean.length} chars). $evidenceTag"
        )
    }

    /**
     * Detects real contradictions across completed sibling specialist outputs:
     * 1) Opposing polarity verdicts (e.g. "is supported" vs "is not supported")
     * 2) Divergent numeric answers referencing the same common unit/metric
     */
    fun detectConflicts(planId: String, completedNodes: List<TaskNode>): List<ConflictReport> {
        val candidates = completedNodes.filter {
            it.status == TaskNodeStatus.COMPLETED && !it.isVerificationNode && it.outputText.isNotBlank()
        }
        if (candidates.size < 2) return emptyList()

        val conflicts = mutableListOf<ConflictReport>()

        // 1. Opposing verdict detection across agent outputs
        val positives = candidates.filter { n ->
            val l = n.outputText.lowercase()
            positiveVerdicts.any { it in l } && negativeVerdicts.none { it in l }
        }
        val negatives = candidates.filter { n ->
            val l = n.outputText.lowercase()
            negativeVerdicts.any { it in l }
        }
        if (positives.isNotEmpty() && negatives.isNotEmpty()) {
            val pos = positives.first()
            val neg = negatives.first()
            val hasEvidencePos = pos.verificationNotes.contains("tool evidence", ignoreCase = true)
            val hasEvidenceNeg = neg.verificationNotes.contains("tool evidence", ignoreCase = true)
            val evidenceWinner = when {
                hasEvidencePos && !hasEvidenceNeg -> "${pos.agentName} (backed by live tool evidence)"
                hasEvidenceNeg && !hasEvidencePos -> "${neg.agentName} (backed by live tool evidence)"
                else -> "Unresolved automatically — Verification Agent & user review recommended."
            }
            conflicts += ConflictReport(
                planId = planId,
                nodeIds = listOf(pos.nodeId, neg.nodeId),
                topic = "Opposing feasibility / recommendation verdict",
                conflictingClaims = listOf(
                    "${pos.agentName}: indicates supported/recommended",
                    "${neg.agentName}: indicates unsupported/restricted/unsafe"
                ),
                resolution = "Flagged for verification; preferred source: $evidenceWinner",
                evidenceBasis = when {
                    hasEvidencePos && !hasEvidenceNeg -> pos.verificationNotes
                    hasEvidenceNeg && !hasEvidencePos -> neg.verificationNotes
                    else -> "No single output had stronger live tool evidence."
                },
                resolved = hasEvidencePos != hasEvidenceNeg
            )
        }

        // 2. Divergent percentage / MB / second figures
        val percentRegex = Regex("(\\d+(?:\\.\\d+)?)\\s*%")
        val percentByNode = candidates.mapNotNull { n ->
            val match = percentRegex.find(n.outputText)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            if (match != null) Triple(n, match, percentRegex.find(n.outputText)?.value.orEmpty()) else null
        }
        if (percentByNode.size >= 2) {
            val min = percentByNode.minByOrNull { it.second }!!
            val max = percentByNode.maxByOrNull { it.second }!!
            if (min.first.nodeId != max.first.nodeId && (max.second - min.second) >= 20.0) {
                conflicts += ConflictReport(
                    planId = planId,
                    nodeIds = listOf(min.first.nodeId, max.first.nodeId),
                    topic = "Divergent percentage values",
                    conflictingClaims = listOf(
                        "${min.first.agentName}: ${min.third}",
                        "${max.first.agentName}: ${max.third}"
                    ),
                    resolution = "Retained both figures with source attribution for user review.",
                    evidenceBasis = "Numeric spread of ${String.format("%.1f", max.second - min.second)}% detected across specialist outputs.",
                    resolved = false
                )
            }
        }

        return conflicts
    }

    fun buildVerificationPrompt(
        objective: String,
        nodes: List<TaskNode>,
        conflicts: List<ConflictReport>
    ): String = buildString {
        appendLine("You are the Verification & Synthesis Agent for NYVORA.")
        appendLine("Original User Objective: $objective")
        appendLine()
        appendLine("Review the specialist outputs below and produce ONE clear, accurate, non-repetitive final deliverable.")
        appendLine("Strict rules:")
        appendLine("- Never treat majority agreement as proof.")
        appendLine("- Prefer verified live tool evidence over unverified claims.")
        appendLine("- Explicitly note any blocked, failed, or unavailable capabilities.")
        if (conflicts.isNotEmpty()) {
            appendLine("- Explicitly address the detected conflict(s) below.")
        }
        appendLine()
        if (conflicts.isNotEmpty()) {
            appendLine("DETECTED CONFLICTS:")
            conflicts.forEach { c ->
                appendLine("- ${c.topic}: ${c.conflictingClaims.joinToString(" VS ")} | ${c.resolution}")
            }
            appendLine()
        }
        appendLine("SPECIALIST OUTPUTS:")
        nodes.filter { !it.isVerificationNode }.forEach { n ->
            appendLine("### ${n.agentName} — ${n.title} [${n.status.label}]")
            val body = when {
                n.outputText.isNotBlank() -> n.outputText.take(2000)
                !n.capabilityBlocker.isNullOrBlank() -> "Blocked: ${n.capabilityBlocker}"
                !n.errorMessage.isNullOrBlank() -> "Error: ${n.errorMessage}"
                else -> "No output produced."
            }
            appendLine(body)
            appendLine()
        }
    }

    fun buildFallbackConsolidatedDeliverable(
        objective: String,
        nodes: List<TaskNode>,
        conflicts: List<ConflictReport>
    ): String = buildString {
        val substantive = nodes.filter { !it.isVerificationNode }
        if (substantive.size == 1 && conflicts.isEmpty()) {
            val single = substantive.first()
            if (single.outputText.isNotBlank()) return single.outputText.trim()
            return single.capabilityBlocker ?: single.errorMessage ?: "Task ended with status: ${single.status.label}."
        }
        appendLine("### Consolidated Deliverable")
        appendLine("Objective: $objective")
        if (conflicts.isNotEmpty()) {
            appendLine()
            appendLine("**Conflicts Flagged (${conflicts.size}):**")
            conflicts.forEach { c ->
                appendLine("- ${c.topic}: ${c.conflictingClaims.joinToString(" vs ")} — ${c.resolution}")
            }
        }
        substantive.forEach { n ->
            appendLine()
            appendLine("#### ${n.agentName} • ${n.title} (${n.status.label})")
            when {
                n.outputText.isNotBlank() -> appendLine(n.outputText.trim())
                !n.capabilityBlocker.isNullOrBlank() -> appendLine("Blocked: ${n.capabilityBlocker}")
                !n.errorMessage.isNullOrBlank() -> appendLine("Failed: ${n.errorMessage}")
                else -> appendLine("No output recorded.")
            }
        }
    }.trim()
}
