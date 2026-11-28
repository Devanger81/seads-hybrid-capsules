package org.seads.capsules.core

/**
 * On-Device "Witness" Verification Layer for Android.
 *
 * Audits every AI-generated citation and quote character-for-character against
 * the locked local `.sead` capsule records and their canonical SHA-256 hashes
 * BEFORE an answer is presented as sealed truth.
 */
object WitnessVerifier {
  private val smartSingleQuotes = Regex("[\u2018\u2019']")
  private val smartDoubleQuotes = Regex("[\u201C\u201D\"]")
  private val multiSpace = Regex("\\s+")
  private val outerQuotes = Regex("^[\"“”'‘’]+|[\"“”'‘’]+$")

  private fun normalizeForAnchorCheck(str: String): String {
    return str
      .lowercase()
      .replace(smartSingleQuotes, "'")
      .replace(smartDoubleQuotes, "\"")
      .replace(multiSpace, " ")
      .trim()
  }

  private fun stripOuterQuotes(str: String): String {
    return str.trim().replace(outerQuotes, "").trim()
  }

  fun verifySingleCitation(citation: AiCitation, recordMap: Map<String, SeadRecord>): VerifiedCitation {
    val recordId = citation.recordId.trim()
    val quoteRaw = stripOuterQuotes(citation.verbatimQuote)
    val claim = citation.claim.trim()
    val record = recordMap[recordId]

    if (record == null) {
      return VerifiedCitation(
        recordId = recordId,
        recordTitle = "Unknown Record",
        claim = claim,
        verbatimQuote = quoteRaw,
        status = WitnessStatus.WITNESS_REJECTED,
        reason = "Cited record \"${recordId.ifEmpty { "none" }}\" does not exist in this .sead capsule.",
        sha256Verified = false,
        recordSha256 = null,
      )
    }

    val recomputedHash = SeadCapsuleEngine.computeRecordHash(record)
    val sha256Verified = recomputedHash == record.sha256
    if (!sha256Verified) {
      return VerifiedCitation(
        recordId = recordId,
        recordTitle = record.title,
        claim = claim,
        verbatimQuote = quoteRaw,
        status = WitnessStatus.WITNESS_REJECTED,
        reason = "Underlying record failed SHA-256 integrity check (tampered source).",
        sha256Verified = false,
        recordSha256 = recomputedHash,
      )
    }

    if (quoteRaw.length < 6) {
      return VerifiedCitation(
        recordId = recordId,
        recordTitle = record.title,
        claim = claim,
        verbatimQuote = quoteRaw,
        status = WitnessStatus.WITNESS_REJECTED,
        reason = "Citation omitted a verifiable verbatim span (>= 6 chars required).",
        sha256Verified = true,
        recordSha256 = record.sha256,
      )
    }

    if (record.content.contains(quoteRaw)) {
      return VerifiedCitation(
        recordId = recordId,
        recordTitle = record.title,
        claim = claim,
        verbatimQuote = quoteRaw,
        status = WitnessStatus.VERIFIED_EXACT,
        reason = "Exact character-for-character substring verified against SHA-256 locked source.",
        sha256Verified = true,
        recordSha256 = record.sha256,
      )
    }

    val normSource = normalizeForAnchorCheck(record.content)
    val normQuote = normalizeForAnchorCheck(quoteRaw)
    if (normQuote.length >= 6 && normSource.contains(normQuote)) {
      return VerifiedCitation(
        recordId = recordId,
        recordTitle = record.title,
        claim = claim,
        verbatimQuote = quoteRaw,
        status = WitnessStatus.VERIFIED_NORMALIZED,
        reason = "Verified against locked source (whitespace/quote-mark normalized).",
        sha256Verified = true,
        recordSha256 = record.sha256,
      )
    }

    return VerifiedCitation(
      recordId = recordId,
      recordTitle = record.title,
      claim = claim,
      verbatimQuote = quoteRaw,
      status = WitnessStatus.WITNESS_REJECTED,
      reason = "Quote does NOT appear in the cited record — quarantined as hallucination or mutation.",
      sha256Verified = true,
      recordSha256 = record.sha256,
    )
  }

  fun runWitnessAudit(aiPayload: AiResponsePayload, capsule: SeadCapsule): WitnessAuditResult {
    val startedNs = System.nanoTime()
    val capsuleIntegrity = SeadCapsuleEngine.verifyCapsuleIntegrity(capsule)
    val recordMap = capsule.records.associateBy { it.id }
    val verifiedCitations = aiPayload.citations.map { verifySingleCitation(it, recordMap) }

    val exactCount = verifiedCitations.count { it.status == WitnessStatus.VERIFIED_EXACT }
    val normalizedCount = verifiedCitations.count { it.status == WitnessStatus.VERIFIED_NORMALIZED }
    val rejectedCount = verifiedCitations.count { it.status == WitnessStatus.WITNESS_REJECTED }
    val passedCount = exactCount + normalizedCount

    val verdict = when {
      !capsuleIntegrity.valid -> WitnessVerdict.CAPSULE_TAMPERED
      rejectedCount > 0 -> WitnessVerdict.HALLUCINATION_QUARANTINED
      passedCount == 0 -> WitnessVerdict.UNANCHORED_RESPONSE
      else -> WitnessVerdict.WITNESS_SEALED
    }

    val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000.0).coerceAtLeast(0.1)
    return WitnessAuditResult(
      overallVerdict = verdict,
      capsuleIntegrity = capsuleIntegrity,
      answer = aiPayload.answer.trim(),
      citations = verifiedCitations,
      stats = WitnessAuditStats(
        totalCitations = verifiedCitations.size,
        passedCount = passedCount,
        exactCount = exactCount,
        normalizedCount = normalizedCount,
        rejectedCount = rejectedCount,
        auditMs = Math.round(elapsedMs * 100.0) / 100.0,
      ),
    )
  }
}
