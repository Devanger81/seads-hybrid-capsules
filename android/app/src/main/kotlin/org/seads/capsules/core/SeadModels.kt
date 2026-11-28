package org.seads.capsules.core

import kotlinx.serialization.Serializable

const val SEAD_FORMAT_VERSION = "SEAD-CAPSULE/1.0"
const val SEAD_ENCRYPTED_VERSION = "SEAD-ENCRYPTED/1.0"

@Serializable
data class SeadRecord(
  val id: String,
  val title: String,
  val author: String,
  val recordedAt: String,
  val tags: List<String> = emptyList(),
  val content: String,
  val sha256: String = "",
)

@Serializable
data class SeadCapsule(
  val format: String = SEAD_FORMAT_VERSION,
  val id: String,
  val title: String,
  val subtitle: String = "",
  val steward: String,
  val category: String = "heritage",
  val description: String = "",
  val createdAt: String,
  val recordCount: Int,
  val merkleRoot: String,
  val records: List<SeadRecord>,
)

@Serializable
data class SeadEncryptedEnvelope(
  val format: String = SEAD_ENCRYPTED_VERSION,
  val kdf: String = "PBKDF2-SHA256-250000",
  val cipher: String = "AES-256-GCM",
  val titleHint: String = "",
  val merkleRootHint: String = "",
  val salt: String,
  val iv: String,
  val ciphertext: String,
)

@Serializable
data class AiCitation(
  val recordId: String = "",
  val claim: String = "",
  val verbatimQuote: String = "",
)

@Serializable
data class AiResponsePayload(
  val answer: String = "",
  val citations: List<AiCitation> = emptyList(),
)

@Serializable
data class DigitizedRecordDraft(
  val title: String = "Digitized Heirloom Entry",
  val author: String = "Handwritten Witness",
  val tags: List<String> = listOf("digitized", "photo"),
  val exactTranscription: String = "",
)

enum class WitnessStatus {
  VERIFIED_EXACT,
  VERIFIED_NORMALIZED,
  WITNESS_REJECTED,
}

enum class WitnessVerdict {
  WITNESS_SEALED,
  HALLUCINATION_QUARANTINED,
  CAPSULE_TAMPERED,
  UNANCHORED_RESPONSE,
}

data class CapsuleIntegrityReport(
  val valid: Boolean,
  val merkleMatch: Boolean,
  val expectedMerkleRoot: String?,
  val actualMerkleRoot: String?,
  val tamperedRecordIds: List<String>,
  val recordCount: Int,
  val error: String? = null,
)

data class VerifiedCitation(
  val recordId: String,
  val recordTitle: String,
  val claim: String,
  val verbatimQuote: String,
  val status: WitnessStatus,
  val reason: String,
  val sha256Verified: Boolean,
  val recordSha256: String?,
)

data class WitnessAuditStats(
  val totalCitations: Int,
  val passedCount: Int,
  val exactCount: Int,
  val normalizedCount: Int,
  val rejectedCount: Int,
  val auditMs: Double,
)

data class WitnessAuditResult(
  val overallVerdict: WitnessVerdict,
  val capsuleIntegrity: CapsuleIntegrityReport,
  val answer: String,
  val citations: List<VerifiedCitation>,
  val stats: WitnessAuditStats,
)

enum class InferenceRoute {
  ON_DEVICE,
  IN_CLOUD,
  NON_GENERATIVE_BM25,
}

data class HybridTelemetry(
  val inferenceSource: InferenceRoute,
  val engineLabel: String,
  val modeRequested: String,
  val latencyMs: Long,
  val contextRecordCount: Int,
  val note: String,
)
