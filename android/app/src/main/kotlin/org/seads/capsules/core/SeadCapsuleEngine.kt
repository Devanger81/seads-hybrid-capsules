package org.seads.capsules.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Cross-platform SEAD-CAPSULE/1.0 cryptographic engine.
 *
 * Produces byte-for-byte identical canonical SHA-256 record hashes, pairwise SHA-256 Merkle roots,
 * and AES-256-GCM + PBKDF2-SHA256-250000 encrypted `.sead.enc` envelopes as the Web SEADs app.
 */
object SeadCapsuleEngine {
  val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  val prettyJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
  }

  fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(digest.size * 2)
    for (b in digest) {
      sb.append(String.format("%02x", b.toInt() and 0xff))
    }
    return sb.toString()
  }

  /**
   * Matches Web `canonicalRecordString(record)` byte-for-byte:
   * `{"id":...,"title":...,"author":...,"recordedAt":...,"tags":[...],"content":...}`
   */
  fun canonicalRecordString(record: SeadRecord): String {
    val normalizedContent = record.content.replace("\r\n", "\n").trim()
    val normalizedTitle = record.title.trim()
    val normalizedAuthor = record.author.ifBlank { "Unknown" }.trim()
    val normalizedTags = record.tags
      .map { it.trim().lowercase() }
      .filter { it.isNotEmpty() }
      .sorted()

    return buildJsonObject {
      put("id", record.id)
      put("title", normalizedTitle)
      put("author", normalizedAuthor)
      put("recordedAt", record.recordedAt)
      putJsonArray("tags") {
        normalizedTags.forEach { add(it) }
      }
      put("content", normalizedContent)
    }.toString()
  }

  fun computeRecordHash(record: SeadRecord): String = sha256Hex(canonicalRecordString(record))

  /**
   * Computes a deterministic pairwise SHA-256 Merkle root from record hashes sorted by record id.
   */
  fun computeMerkleRoot(records: List<SeadRecord>): String {
    if (records.isEmpty()) {
      return sha256Hex("SEAD_EMPTY_MERKLE_TREE")
    }
    val sorted = records.sortedBy { it.id }
    var level = sorted.map { rec ->
      val h = rec.sha256.ifBlank { computeRecordHash(rec) }
      sha256Hex("${rec.id}:$h")
    }

    while (level.size > 1) {
      val next = ArrayList<String>((level.size + 1) / 2)
      var i = 0
      while (i < level.size) {
        val left = level[i]
        val right = if (i + 1 < level.size) level[i + 1] else left
        next.add(sha256Hex("$left:$right"))
        i += 2
      }
      level = next
    }
    return level[0]
  }

  fun createSeadCapsule(
    id: String,
    title: String,
    subtitle: String = "",
    steward: String = "Local Sovereign Owner",
    category: String = "heritage",
    description: String = "",
    createdAt: String = Instant.now().toString(),
    rawRecords: List<SeadRecord>,
  ): SeadCapsule {
    val sealedRecords = rawRecords.mapIndexed { idx, raw ->
      val cleanTags = raw.tags
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .distinct()
        .sorted()
      val base = SeadRecord(
        id = raw.id.ifBlank { "rec-${idx + 1}" },
        title = raw.title.ifBlank { "Untitled Entry" }.trim(),
        author = raw.author.ifBlank { steward.ifBlank { "Capsule Steward" } }.trim(),
        recordedAt = raw.recordedAt.ifBlank { LocalDate.now().toString() },
        tags = cleanTags,
        content = raw.content.replace("\r\n", "\n").trim(),
      )
      base.copy(sha256 = computeRecordHash(base))
    }

    val merkleRoot = computeMerkleRoot(sealedRecords)
    return SeadCapsule(
      format = SEAD_FORMAT_VERSION,
      id = id.ifBlank { "sead-${System.currentTimeMillis()}" },
      title = title.ifBlank { "Untitled SEAD Capsule" }.trim(),
      subtitle = subtitle.trim(),
      steward = steward.ifBlank { "Local Sovereign Owner" }.trim(),
      category = category.ifBlank { "heritage" }.trim(),
      description = description.trim(),
      createdAt = createdAt,
      recordCount = sealedRecords.size,
      merkleRoot = merkleRoot,
      records = sealedRecords,
    )
  }

  fun appendRecordToCapsule(capsule: SeadCapsule, newRecord: SeadRecord): SeadCapsule {
    return createSeadCapsule(
      id = capsule.id,
      title = capsule.title,
      subtitle = capsule.subtitle,
      steward = capsule.steward,
      category = capsule.category,
      description = capsule.description,
      createdAt = capsule.createdAt,
      rawRecords = capsule.records + newRecord,
    )
  }

  fun verifyCapsuleIntegrity(capsule: SeadCapsule): CapsuleIntegrityReport {
    if (capsule.format != SEAD_FORMAT_VERSION) {
      return CapsuleIntegrityReport(
        valid = false,
        merkleMatch = false,
        expectedMerkleRoot = capsule.merkleRoot,
        actualMerkleRoot = null,
        tamperedRecordIds = emptyList(),
        recordCount = capsule.records.size,
        error = "Invalid or unsupported .sead capsule format: ${capsule.format}",
      )
    }

    val tamperedIds = mutableListOf<String>()
    val recomputedRecords = capsule.records.map { rec ->
      val actualHash = computeRecordHash(rec)
      if (actualHash != rec.sha256) {
        tamperedIds.add(rec.id)
      }
      rec.copy(sha256 = actualHash)
    }

    val actualMerkleRoot = computeMerkleRoot(recomputedRecords)
    val merkleMatch = actualMerkleRoot == capsule.merkleRoot && tamperedIds.isEmpty()

    return CapsuleIntegrityReport(
      valid = merkleMatch,
      merkleMatch = merkleMatch,
      expectedMerkleRoot = capsule.merkleRoot,
      actualMerkleRoot = actualMerkleRoot,
      tamperedRecordIds = tamperedIds,
      recordCount = capsule.records.size,
    )
  }

  private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(passphrase.toCharArray(), salt, 250_000, 256)
    val secret = factory.generateSecret(spec).encoded
    spec.clearPassword()
    return SecretKeySpec(secret, "AES")
  }

  /**
   * Encrypts a `.sead` capsule using AES-256-GCM (128-bit tag, 12-byte IV) + PBKDF2-SHA256 (250k iterations).
   * Compatible with WebCrypto `.sead.enc` envelopes.
   */
  fun encryptCapsuleWithPassphrase(capsule: SeadCapsule, passphrase: String): SeadEncryptedEnvelope {
    require(passphrase.length >= 4) { "Passphrase must be at least 4 characters." }
    val rng = SecureRandom()
    val salt = ByteArray(16).also { rng.nextBytes(it) }
    val iv = ByteArray(12).also { rng.nextBytes(it) }
    val key = deriveAesKey(passphrase, salt)

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
    val plaintext = json.encodeToString(capsule).toByteArray(Charsets.UTF_8)
    val ciphertext = cipher.doFinal(plaintext)
    val encoder = Base64.getEncoder()

    return SeadEncryptedEnvelope(
      format = SEAD_ENCRYPTED_VERSION,
      kdf = "PBKDF2-SHA256-250000",
      cipher = "AES-256-GCM",
      titleHint = capsule.title,
      merkleRootHint = capsule.merkleRoot,
      salt = encoder.encodeToString(salt),
      iv = encoder.encodeToString(iv),
      ciphertext = encoder.encodeToString(ciphertext),
    )
  }

  /**
   * Decrypts a `.sead.enc` envelope and immediately verifies its SHA-256 Merkle root.
   */
  fun decryptCapsuleWithPassphrase(envelope: SeadEncryptedEnvelope, passphrase: String): SeadCapsule {
    require(envelope.format == SEAD_ENCRYPTED_VERSION) { "Not an encrypted SEAD envelope." }
    val decoder = Base64.getDecoder()
    val salt = decoder.decode(envelope.salt)
    val iv = decoder.decode(envelope.iv)
    val ciphertext = decoder.decode(envelope.ciphertext)
    val key = deriveAesKey(passphrase, salt)

    val decryptedBytes = try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
      cipher.doFinal(ciphertext)
    } catch (e: Exception) {
      throw IllegalArgumentException("Decryption failed: wrong passphrase or corrupted ciphertext.", e)
    }

    val capsule = json.decodeFromString<SeadCapsule>(String(decryptedBytes, Charsets.UTF_8))
    val integrity = verifyCapsuleIntegrity(capsule)
    check(integrity.valid) { "Decrypted capsule failed SHA-256 Merkle integrity check." }
    return capsule
  }
}
