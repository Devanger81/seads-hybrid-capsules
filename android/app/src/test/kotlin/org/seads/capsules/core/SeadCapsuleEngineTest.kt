package org.seads.capsules.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SeadCapsuleEngineTest {

  @Test
  fun sampleCapsulesMatchWebMerkleRootsByteForByte() {
    val capsules = SampleCapsules.buildAll()
    assertEquals(3, capsules.size)

    val clara = capsules[0]
    assertEquals("804914df08ebf1b2b3c99c3cc1bca80815c5371b348b661837ee39c855d6b5bb", clara.records[0].sha256)
    assertEquals("6e3ad2f4be64a9f04d974293989fb750d8885d268db12a68ef53a9de41539db5", clara.merkleRoot)
    assertTrue(SeadCapsuleEngine.verifyCapsuleIntegrity(clara).valid)

    val aerospace = capsules[1]
    assertEquals("9053ed1cae74d348353c98564f6b745dbe2c1b0164db757c508cefad39ecb625", aerospace.records[0].sha256)
    assertEquals("c87474150416709e253affd284c4fb54c4d97f156b5cd078aa5918f5419585c7", aerospace.merkleRoot)
    assertTrue(SeadCapsuleEngine.verifyCapsuleIntegrity(aerospace).valid)

    val field = capsules[2]
    assertEquals("2d890aac838c929e77006a15645815e79da6cb8f7904cd4655ab9469afb7a4ee", field.records[0].sha256)
    assertEquals("77492f2868313078539383405a80ec5243ac8d1308792c11ef5883066a01daae", field.merkleRoot)
    assertTrue(SeadCapsuleEngine.verifyCapsuleIntegrity(field).valid)
  }

  @Test
  fun detectsSingleByteTamperInRecordAndMerkleRoot() {
    val clara = SampleCapsules.buildAll().first()
    val tamperedRecord = clara.records[0].copy(
      content = clara.records[0].content.replace("11 grams", "29 grams"),
    )
    val tamperedCapsule = clara.copy(
      records = listOf(tamperedRecord) + clara.records.drop(1),
    )

    val report = SeadCapsuleEngine.verifyCapsuleIntegrity(tamperedCapsule)
    assertFalse(report.valid)
    assertFalse(report.merkleMatch)
    assertEquals(listOf("clara-01"), report.tamperedRecordIds)
  }

  @Test
  fun aes256GcmPassphraseRoundtripPreservesMerkleIntegrity() {
    val original = SampleCapsules.buildAll().first()
    val encrypted = SeadCapsuleEngine.encryptCapsuleWithPassphrase(original, "fold8-sovereign-seed")
    assertEquals(SEAD_ENCRYPTED_VERSION, encrypted.format)

    val decrypted = SeadCapsuleEngine.decryptCapsuleWithPassphrase(encrypted, "fold8-sovereign-seed")
    assertEquals(original.merkleRoot, decrypted.merkleRoot)
    assertEquals(original.records.size, decrypted.records.size)
  }

  @Test
  fun witnessQuarantinesHallucinatedQuotesAndSealsExactOnes() {
    val clara = SampleCapsules.buildAll().first()

    val validPayload = AiResponsePayload(
      answer = "Use 11 grams of fine sea salt per 500 grams of flour.",
      citations = listOf(
        AiCitation(
          recordId = "clara-01",
          claim = "Exact hearth loaf salt ratio",
          verbatimQuote = "fold in exactly 11 grams of fine sea salt per 500 grams of flour",
        ),
      ),
    )
    val sealedAudit = WitnessVerifier.runWitnessAudit(validPayload, clara)
    assertEquals(WitnessVerdict.WITNESS_SEALED, sealedAudit.overallVerdict)
    assertEquals(1, sealedAudit.stats.exactCount)

    val hallucinatedPayload = AiResponsePayload(
      answer = "Add 3 tablespoons of instant commercial yeast and white sugar.",
      citations = listOf(
        AiCitation(
          recordId = "clara-01",
          claim = "Fabricated claim",
          verbatimQuote = "add three tablespoons of commercial rapid yeast and refined sugar",
        ),
      ),
    )
    val quarantinedAudit = WitnessVerifier.runWitnessAudit(hallucinatedPayload, clara)
    assertEquals(WitnessVerdict.HALLUCINATION_QUARANTINED, quarantinedAudit.overallVerdict)
    assertEquals(1, quarantinedAudit.stats.rejectedCount)
  }

  @Test
  fun offlineBm25SynthesisProducesWitnessSealedVerbatimQuotes() {
    val field = SampleCapsules.buildAll()[2]
    val offline = LocalBm25Search.synthesizeOfflineCapsuleAnswer(
      field,
      "How many drops of bleach purify clear emergency drinking water?",
    )
    val audit = WitnessVerifier.runWitnessAudit(offline, field)
    assertEquals(WitnessVerdict.WITNESS_SEALED, audit.overallVerdict)
    assertTrue(offline.answer.contains("8 drops"))
  }
}
