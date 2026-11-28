import { describe, expect, it } from "vitest";
import { GoogleAIBackend, InferenceMode, Schema, getAI, getGenerativeModel } from "firebase/ai";
import { initializeAppCheck, ReCaptchaEnterpriseProvider } from "firebase/app-check";
import {
  SEAD_CAPSULE,
  computeMerkleRoot,
  createSeadCapsule,
  decryptCapsuleWithPassphrase,
  encryptCapsuleWithPassphrase,
  verifyCapsuleIntegrity
} from "../src/seadCapsule.js";
import { runWitnessAudit } from "../src/witnessVerifier.js";
import { rankCapsuleRecords, synthesizeOfflineCapsuleAnswer } from "../src/localSearch.js";
import { getSampleCapsules } from "../src/sampleCapsules.js";
import { queryCapsuleHybrid } from "../src/hybridAiBridge.js";

describe("SEADs Cryptographic Capsule & Hybrid AI Suite", () => {
  it("verifies official firebase/ai Hybrid SDK and firebase/app-check exports exist", () => {
    expect(typeof getAI).toBe("function");
    expect(typeof getGenerativeModel).toBe("function");
    expect(typeof GoogleAIBackend).toBe("function");
    expect(typeof Schema.object).toBe("function");
    expect(typeof initializeAppCheck).toBe("function");
    expect(typeof ReCaptchaEnterpriseProvider).toBe("function");
    expect(InferenceMode.PREFER_ON_DEVICE).toBeDefined();
    expect(InferenceMode.ONLY_ON_DEVICE).toBeDefined();
    expect(InferenceMode.PREFER_IN_CLOUD).toBeDefined();
    expect(InferenceMode.ONLY_IN_CLOUD).toBeDefined();
  });

  it("seals sample capsules with deterministic SHA-256 record hashes and intact Merkle roots", async () => {
    const capsules = await getSampleCapsules();
    expect(capsules.length).toBeGreaterThanOrEqual(3);

    for (const cap of capsules) {
      const check = await verifyCapsuleIntegrity(cap);
      expect(check.valid).toBe(true);
      expect(check.merkleMatch).toBe(true);
      expect(check.tamperedRecordIds).toEqual([]);

      // Reversed record order must yield identical deterministic Merkle root
      const reversedRoot = await computeMerkleRoot([...cap.records].reverse());
      expect(reversedRoot).toBe(cap.merkleRoot);
    }
  });

  it("detects a single-character record mutation via verifyCapsuleIntegrity", async () => {
    const [clara] = await getSampleCapsules();
    const tampered = structuredClone(clara);
    tampered.records[0].content = tampered.records[0].content.replace("11 grams", "99 grams");

    const check = await verifyCapsuleIntegrity(tampered);
    expect(check.valid).toBe(false);
    expect(check.tamperedRecordIds).toContain("clara-01");
  });

  it("encrypts and decrypts a capsule client-side with AES-256-GCM + PBKDF2-SHA256", async () => {
    const [clara] = await getSampleCapsules();
    const encrypted = await encryptCapsuleWithPassphrase(clara, "winter-root-cellar-1958");
    expect(encrypted.cipher).toBe("AES-256-GCM");
    expect(encrypted.ciphertext).toBeTruthy();

    const restored = await decryptCapsuleWithPassphrase(encrypted, "winter-root-cellar-1958");
    expect(restored.merkleRoot).toBe(clara.merkleRoot);
    expect(restored.records.length).toBe(clara.records.length);

    await expect(decryptCapsuleWithPassphrase(encrypted, "wrong-passphrase")).rejects.toThrow(/Decryption failed/);
  });

  it("verifies exact quotes in Witness and quarantines hallucinated/mutated quotes", async () => {
    const [clara] = await getSampleCapsules();
    const offlineAnswer = synthesizeOfflineCapsuleAnswer(
      clara,
      "How many grams of sea salt go into the rye sourdough?"
    );

    const cleanAudit = await runWitnessAudit(offlineAnswer, clara);
    expect(cleanAudit.overallVerdict).toBe("WITNESS_SEALED");
    expect(cleanAudit.stats.rejectedCount).toBe(0);
    expect(cleanAudit.stats.passedCount).toBeGreaterThanOrEqual(1);

    // Inject a 1-word hallucination into citation 0
    const hallucinated = structuredClone(offlineAnswer);
    hallucinated.citations[0].verbatimQuote =
      "fold in exactly 99 tablespoons of iodized salt per 500 grams of flour";

    const caughtAudit = await runWitnessAudit(hallucinated, clara);
    expect(caughtAudit.overallVerdict).toBe("HALLUCINATION_QUARANTINED");
    expect(caughtAudit.stats.rejectedCount).toBe(1);
    expect(caughtAudit.citations[0].status).toBe("WITNESS_REJECTED");
  });

  it("survives Blackout Drill (100% offline query execution) with Witness-verified citations", async () => {
    const capsules = await getSampleCapsules();
    const gridManual = capsules.find((c) => c.id === "sead-grid-down-field-manual");

    const ranked = rankCapsuleRecords(gridManual, "drops of bleach per gallon of clear water", 2);
    expect(ranked[0].record.id).toBe("field-01");

    const { payload, telemetry } = await queryCapsuleHybrid({
      capsule: gridManual,
      query: "How many drops of bleach per gallon of clear water?",
      modePolicy: "BLACKOUT_DRILL"
    });

    expect(telemetry.blackoutActive).toBe(true);
    expect(payload.answer).toContain("8 drops");

    const audit = await runWitnessAudit(payload, gridManual);
    expect(audit.overallVerdict).toBe("WITNESS_SEALED");
  });
});
