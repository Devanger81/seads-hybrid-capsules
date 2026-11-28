/**
 * On-Device "Witness" Verification Layer
 *
 * Audits every AI-generated citation and quote character-for-character against
 * the locked local `.sead` capsule records and their canonical SHA-256 hashes
 * BEFORE an answer reaches the user.
 */

import { computeRecordHash, verifyCapsuleIntegrity } from "./seadCapsule.js";

function normalizeForAnchorCheck(str) {
  return String(str || "")
    .toLowerCase()
    .replace(/[\u2018\u2019']/g, "'")
    .replace(/[\u201C\u201D"]/g, '"')
    .replace(/\s+/g, " ")
    .trim();
}

function stripOuterQuotes(str) {
  return String(str || "")
    .trim()
    .replace(/^["“”'‘’]+|["“”'‘’]+$/g, "")
    .trim();
}

/**
 * Verifies a single AI citation `{ recordId, verbatimQuote, claim }` against its locked `.sead` record.
 */
export async function verifySingleCitation(citation, recordMap) {
  const recordId = String(citation?.recordId || "").trim();
  const quoteRaw = stripOuterQuotes(citation?.verbatimQuote || "");
  const claim = String(citation?.claim || "").trim();
  const record = recordMap.get(recordId);

  if (!record) {
    return {
      recordId,
      recordTitle: "Unknown Record",
      claim,
      verbatimQuote: quoteRaw,
      status: "WITNESS_REJECTED",
      reason: `Cited record "${recordId || "none"}" does not exist in this .sead capsule.`,
      sha256Verified: false,
      recordSha256: null
    };
  }

  const recomputedHash = await computeRecordHash(record);
  const sha256Verified = recomputedHash === record.sha256;

  if (!sha256Verified) {
    return {
      recordId,
      recordTitle: record.title,
      claim,
      verbatimQuote: quoteRaw,
      status: "WITNESS_REJECTED",
      reason: "Underlying record failed SHA-256 integrity check (tampered source).",
      sha256Verified: false,
      recordSha256: recomputedHash
    };
  }

  if (!quoteRaw || quoteRaw.length < 6) {
    return {
      recordId,
      recordTitle: record.title,
      claim,
      verbatimQuote: quoteRaw,
      status: "WITNESS_REJECTED",
      reason: "Citation omitted a verifiable verbatim span (>= 6 chars required).",
      sha256Verified: true,
      recordSha256: record.sha256
    };
  }

  const sourceText = String(record.content || "");
  if (sourceText.includes(quoteRaw)) {
    return {
      recordId,
      recordTitle: record.title,
      claim,
      verbatimQuote: quoteRaw,
      status: "VERIFIED_EXACT",
      reason: "Exact character-for-character substring verified against SHA-256 locked source.",
      sha256Verified: true,
      recordSha256: record.sha256
    };
  }

  const normSource = normalizeForAnchorCheck(sourceText);
  const normQuote = normalizeForAnchorCheck(quoteRaw);
  if (normQuote.length >= 6 && normSource.includes(normQuote)) {
    return {
      recordId,
      recordTitle: record.title,
      claim,
      verbatimQuote: quoteRaw,
      status: "VERIFIED_NORMALIZED",
      reason: "Verified against locked source (whitespace/quote-mark normalized).",
      sha256Verified: true,
      recordSha256: record.sha256
    };
  }

  return {
    recordId,
    recordTitle: record.title,
    claim,
    verbatimQuote: quoteRaw,
    status: "WITNESS_REJECTED",
    reason: "Quote does NOT appear in the cited record — quarantined as hallucination or mutation.",
    sha256Verified: true,
    recordSha256: record.sha256
  };
}

/**
 * Audits a complete structured AI response `{ answer, citations }` against a `.sead` capsule.
 */
export async function runWitnessAudit(aiPayload, capsule) {
  const started = performance.now();
  const capsuleIntegrity = await verifyCapsuleIntegrity(capsule);
  const recordMap = new Map((capsule?.records || []).map((r) => [r.id, r]));
  const rawCitations = Array.isArray(aiPayload?.citations) ? aiPayload.citations : [];

  const verifiedCitations = [];
  for (const c of rawCitations) {
    verifiedCitations.push(await verifySingleCitation(c, recordMap));
  }

  const exactCount = verifiedCitations.filter((c) => c.status === "VERIFIED_EXACT").length;
  const normalizedCount = verifiedCitations.filter((c) => c.status === "VERIFIED_NORMALIZED").length;
  const rejectedCount = verifiedCitations.filter((c) => c.status === "WITNESS_REJECTED").length;
  const passedCount = exactCount + normalizedCount;

  let overallVerdict = "WITNESS_SEALED";
  if (!capsuleIntegrity.valid) {
    overallVerdict = "CAPSULE_TAMPERED";
  } else if (rejectedCount > 0) {
    overallVerdict = "HALLUCINATION_QUARANTINED";
  } else if (passedCount === 0) {
    overallVerdict = "UNANCHORED_RESPONSE";
  }

  return {
    overallVerdict,
    capsuleIntegrity,
    answer: String(aiPayload?.answer || "").trim(),
    citations: verifiedCitations,
    stats: {
      totalCitations: verifiedCitations.length,
      passedCount,
      exactCount,
      normalizedCount,
      rejectedCount,
      auditMs: Math.max(0.1, Number((performance.now() - started).toFixed(2)))
    }
  };
}
