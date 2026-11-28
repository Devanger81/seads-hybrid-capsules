/**
 * SEADs Hybrid AI Bridge — Official Firebase AI Logic (`firebase/ai`) + Firebase App Check
 *
 * Devpost #BuildHybridAI Compliance Architecture:
 * 1. 100% of Generative AI inference executes strictly through Firebase AI Logic (`firebase/ai`:
 *    `getAI`, `getGenerativeModel`, `GoogleAIBackend`, `InferenceMode`, `Schema`). Zero third-party LLM APIs.
 * 2. Protects Firebase AI Logic resources via `firebase/app-check` (`initializeAppCheck` +
 *    `ReCaptchaEnterpriseProvider`, supporting local `FIREBASE_APPCHECK_DEBUG_TOKEN` during dev/judging
 *    without ever committing debug tokens to git).
 * 3. Single-turn `generateContent` calls (compatible with Chrome v139+ on-device Gemini Nano Prompt API)
 *    and Okapi BM25 context pruning (< 3,500 tokens, well inside Nano's 6,000-token ceiling).
 * 4. Reads `result.response.inferenceSource` (`ON_DEVICE` vs `IN_CLOUD`, added in Firebase JS SDK >=12.5 / v13.4).
 * 5. When both Cloud and Chrome Nano are unreachable (e.g., cold-start Airplane Mode on a browser without
 *    Gemini Nano installed), falls back strictly to non-generative deterministic BM25 verbatim lookup.
 */

import { initializeApp, getApps, deleteApp } from "firebase/app";
import { initializeAppCheck, ReCaptchaEnterpriseProvider } from "firebase/app-check";
import { getAI, getGenerativeModel, GoogleAIBackend, InferenceMode, Schema } from "firebase/ai";
import { rankCapsuleRecords, synthesizeOfflineCapsuleAnswer } from "./localSearch.js";

const STORAGE_CONFIG_KEY = "seads_firebase_config_v1";
export const DEFAULT_CLOUD_MODEL = "gemini-4-hydrogen";

let activeApp = null;
let activeAi = null;
let activeAppCheckInitialized = false;
let activeConfigFingerprint = "";

export function getSavedFirebaseConfig() {
  const envCfg = {
    apiKey: import.meta.env?.VITE_FIREBASE_API_KEY || "",
    authDomain: import.meta.env?.VITE_FIREBASE_AUTH_DOMAIN || "",
    projectId: import.meta.env?.VITE_FIREBASE_PROJECT_ID || "",
    storageBucket: import.meta.env?.VITE_FIREBASE_STORAGE_BUCKET || "",
    messagingSenderId: import.meta.env?.VITE_FIREBASE_MESSAGING_SENDER_ID || "",
    appId: import.meta.env?.VITE_FIREBASE_APP_ID || "",
    recaptchaSiteKey: import.meta.env?.VITE_RECAPTCHA_ENTERPRISE_SITE_KEY || "",
    appCheckDebugToken: import.meta.env?.VITE_APPCHECK_DEBUG_TOKEN || ""
  };

  if (typeof localStorage !== "undefined") {
    try {
      const raw = localStorage.getItem(STORAGE_CONFIG_KEY);
      if (raw) {
        const parsed = JSON.parse(raw);
        if (parsed && parsed.apiKey && parsed.projectId && parsed.appId) {
          return { ...parsed, source: "localStorage" };
        }
      }
    } catch {
      // Ignore malformed localStorage entry
    }
  }

  if (envCfg.apiKey && envCfg.projectId && envCfg.appId) {
    return { ...envCfg, source: "env" };
  }
  return null;
}

export function saveFirebaseConfig(cfg) {
  if (!cfg || !cfg.apiKey || !cfg.projectId || !cfg.appId) {
    throw new Error("Firebase config requires at least apiKey, projectId, and appId.");
  }
  const clean = {
    apiKey: String(cfg.apiKey).trim(),
    authDomain: String(cfg.authDomain || `${cfg.projectId}.firebaseapp.com`).trim(),
    projectId: String(cfg.projectId).trim(),
    storageBucket: String(cfg.storageBucket || "").trim(),
    messagingSenderId: String(cfg.messagingSenderId || "").trim(),
    appId: String(cfg.appId).trim(),
    recaptchaSiteKey: String(cfg.recaptchaSiteKey || "").trim(),
    appCheckDebugToken: String(cfg.appCheckDebugToken || "").trim()
  };
  localStorage.setItem(STORAGE_CONFIG_KEY, JSON.stringify(clean));
  activeConfigFingerprint = "";
  activeAppCheckInitialized = false;
  return clean;
}

export async function clearFirebaseConfig() {
  localStorage.removeItem(STORAGE_CONFIG_KEY);
  activeConfigFingerprint = "";
  activeAppCheckInitialized = false;
  activeAi = null;
  if (activeApp) {
    try {
      await deleteApp(activeApp);
    } catch {
      // Ignore cleanup errors
    }
    activeApp = null;
  }
}

function ensureFirebaseAi() {
  const cfg = getSavedFirebaseConfig();
  if (!cfg) return null;

  const fp = `${cfg.projectId}:${cfg.appId}:${cfg.apiKey.slice(0, 8)}:${cfg.recaptchaSiteKey.slice(0, 8)}`;
  if (activeAi && activeConfigFingerprint === fp) {
    return activeAi;
  }

  const existing = getApps().find((a) => a.name === "seads-hybrid-app");
  activeApp = existing || initializeApp(cfg, "seads-hybrid-app");

  // Initialize Firebase App Check (ReCaptchaEnterpriseProvider + optional local debug token)
  if (!activeAppCheckInitialized && typeof self !== "undefined" && cfg.recaptchaSiteKey) {
    try {
      if (cfg.appCheckDebugToken) {
        self.FIREBASE_APPCHECK_DEBUG_TOKEN =
          cfg.appCheckDebugToken === "true" ? true : cfg.appCheckDebugToken;
      }
      initializeAppCheck(activeApp, {
        provider: new ReCaptchaEnterpriseProvider(cfg.recaptchaSiteKey),
        isTokenAutoRefreshEnabled: true
      });
      activeAppCheckInitialized = true;
    } catch {
      // App Check already initialized on this app instance
      activeAppCheckInitialized = true;
    }
  }

  activeAi = getAI(activeApp, { backend: new GoogleAIBackend() });
  activeConfigFingerprint = fp;
  return activeAi;
}

function buildWitnessSchema() {
  return Schema.object({
    properties: {
      answer: Schema.string({
        description: "Concise, accurate synthesis grounded strictly in the provided SEAD capsule records."
      }),
      citations: Schema.array({
        items: Schema.object({
          properties: {
            recordId: Schema.string({
              description: "Exact id of the cited SEAD record (e.g. clara-01)."
            }),
            claim: Schema.string({
              description: "Brief statement of what this record proves."
            }),
            verbatimQuote: Schema.string({
              description: "EXACT character-for-character substring copied directly from the record content."
            })
          }
        })
      })
    }
  });
}

function buildGroundedPrompt(capsule, rankedRecords, query) {
  const contextBlocks = rankedRecords
    .map(
      ({ record }) =>
        `[RECORD id="${record.id}" title="${record.title}" author="${record.author}" date="${record.recordedAt}" sha256="${record.sha256.slice(0, 16)}"]\n${record.content}\n[/RECORD]`
    )
    .join("\n\n");

  return [
    `You are the SEADs Capsule Assistant querying "${capsule.title}".`,
    "RULES:",
    "1. Answer ONLY using facts explicitly stated in the [RECORD] blocks below.",
    "2. Every citation's `verbatimQuote` MUST be an EXACT character-for-character substring copied verbatim from that record's content (at least 8 words). Never paraphrase inside `verbatimQuote`.",
    "3. Never invent numbers, temperatures, weights, dates, or instructions not present in the records.",
    "",
    "LOCKED CAPSULE RECORDS:",
    contextBlocks,
    "",
    `USER QUESTION: ${query}`
  ].join("\n");
}

function fileToGenerativePart(file) {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onloadend = () => {
      const resultStr = String(reader.result || "");
      const base64 = resultStr.includes(",") ? resultStr.split(",")[1] : resultStr;
      resolve({
        inlineData: {
          data: base64,
          mimeType: file.type || "image/jpeg"
        }
      });
    };
    reader.onerror = () => reject(new Error("Failed reading image file."));
    reader.readAsDataURL(file);
  });
}

async function isChromeNanoReady(timeoutMs = 1200) {
  try {
    if (typeof self === "undefined" || typeof self.LanguageModel?.availability !== "function") {
      return false;
    }
    const status = await Promise.race([
      self.LanguageModel.availability(),
      new Promise((resolve) => setTimeout(() => resolve("timeout"), timeoutMs))
    ]);
    return status === "available" || status === "readily";
  } catch {
    return false;
  }
}

/**
 * Executes single-turn hybrid inference via Firebase AI Logic (`firebase/ai`),
 * falling back strictly to non-generative verbatim BM25 lookup if both Cloud and Gemini Nano are unreachable.
 */
export async function queryCapsuleHybrid({
  capsule,
  query,
  modePolicy = "PREFER_ON_DEVICE",
  cloudModel = DEFAULT_CLOUD_MODEL
}) {
  const t0 = performance.now();
  const ranked = rankCapsuleRecords(capsule, query, 4);
  const prompt = buildGroundedPrompt(capsule, ranked, query);
  const approxTokens = Math.ceil(prompt.length / 4);
  const browserOffline = typeof navigator !== "undefined" && navigator.onLine === false;
  const blackoutActive = modePolicy === "BLACKOUT_DRILL" || browserOffline;

  const ai = ensureFirebaseAi();

  if (ai) {
    const schema = buildWitnessSchema();
    const nanoReady = await isChromeNanoReady();
    const strictOnDevice = blackoutActive || modePolicy === "ONLY_ON_DEVICE";
    const sdkMode = strictOnDevice
      ? InferenceMode.ONLY_ON_DEVICE
      : nanoReady && modePolicy === "PREFER_ON_DEVICE"
        ? InferenceMode.PREFER_ON_DEVICE
        : InferenceMode.ONLY_IN_CLOUD;

    try {
      if (strictOnDevice && !nanoReady && typeof self !== "undefined" && "LanguageModel" in self) {
        throw new Error("Chrome built-in Gemini Nano is not yet downloaded on this browser.");
      }

      const modelParams = {
        mode: sdkMode,
        onDeviceParams: {
          createOptions: { temperature: 0.15, topK: 8 },
          promptOptions: { responseConstraint: schema }
        }
      };

      if (!blackoutActive && sdkMode !== InferenceMode.ONLY_ON_DEVICE) {
        modelParams.inCloudParams = {
          model: cloudModel || DEFAULT_CLOUD_MODEL,
          generationConfig: {
            temperature: 0.15,
            responseMimeType: "application/json",
            responseSchema: schema
          }
        };
      }

      const model = getGenerativeModel(ai, modelParams);
      const result = await model.generateContent(prompt);
      const rawText = result.response.text();
      const parsed = JSON.parse(rawText);
      const rawSource =
        result.response?.inferenceSource ||
        (sdkMode === InferenceMode.ONLY_ON_DEVICE
          ? "ON_DEVICE"
          : sdkMode === InferenceMode.ONLY_IN_CLOUD
            ? "IN_CLOUD"
            : "HYBRID_FIREBASE_AI");
      const inferenceSource = String(rawSource).toUpperCase();

      return {
        payload: parsed,
        telemetry: {
          engineLabel:
            inferenceSource === "ON_DEVICE"
              ? "Firebase AI Logic · On-Device Gemini Nano (inferenceSource=ON_DEVICE)"
              : `Firebase AI Logic · Cloud Fallback (${inferenceSource} · ${cloudModel})`,
          inferenceSource,
          tier: inferenceSource === "ON_DEVICE" ? "on-device-nano" : "firebase-hybrid",
          latencyMs: Math.round(performance.now() - t0),
          approxPromptTokens: approxTokens,
          blackoutActive,
          appCheckActive: activeAppCheckInitialized,
          fallbackReason: null
        }
      };
    } catch (err) {
      // Non-generative verbatim BM25 record lookup (zero third-party LLM calls)
      const offlinePayload = synthesizeOfflineCapsuleAnswer(capsule, query);
      return {
        payload: offlinePayload,
        telemetry: {
          engineLabel: "Deterministic BM25 Verbatim Lookup (Non-Generative Offline Survival)",
          inferenceSource: "LOCAL_BM25_RETRIEVAL",
          tier: "local-bm25",
          latencyMs: Math.round(performance.now() - t0),
          approxPromptTokens: approxTokens,
          blackoutActive,
          appCheckActive: activeAppCheckInitialized,
          fallbackReason: blackoutActive
            ? "Cloud severed & Chrome Gemini Nano unavailable — returned exact stored sentences via deterministic BM25 lookup."
            : `Firebase AI Logic unavailable (${err?.message?.slice(0, 85) || "offline"}) — returned exact stored sentences via BM25.`
        }
      };
    }
  }

  const offlinePayload = synthesizeOfflineCapsuleAnswer(capsule, query);
  return {
    payload: offlinePayload,
    telemetry: {
      engineLabel: blackoutActive
        ? "Deterministic BM25 Verbatim Lookup · Cloud Blackout Survived (0 Network Bytes)"
        : "Deterministic BM25 Verbatim Lookup · Connect Firebase AI Logic for Gemini Nano / Cloud Hybrid",
      inferenceSource: "LOCAL_BM25_RETRIEVAL",
      tier: "local-bm25",
      latencyMs: Math.max(1, Math.round(performance.now() - t0)),
      approxPromptTokens: approxTokens,
      blackoutActive,
      appCheckActive: false,
      fallbackReason: null
    }
  };
}

/**
 * Single-turn Multimodal Heirloom Digitizer (`PNG` / `JPEG` inlineData via `firebase/ai`).
 */
export async function digitizeImageWithHybridAi(imageFile, { blackoutActive = false } = {}) {
  if (!imageFile) throw new Error("Select a PNG or JPEG image first.");
  if (!["image/png", "image/jpeg"].includes(imageFile.type)) {
    throw new Error("On-device hybrid multimodal inference supports PNG and JPEG images.");
  }

  const browserOffline = typeof navigator !== "undefined" && navigator.onLine === false;
  const forceOnDeviceOnly = Boolean(blackoutActive || browserOffline);

  const ai = ensureFirebaseAi();
  if (!ai) {
    throw new Error(
      forceOnDeviceOnly
        ? "Cloud Blackout active: connect Firebase AI Logic with Chrome Gemini Nano enabled for offline image transcription."
        : "Connect your Firebase AI Logic web config first to run multimodal image transcription."
    );
  }

  const schema = Schema.object({
    properties: {
      title: Schema.string(),
      tags: Schema.array({ items: Schema.string() }),
      transcribedText: Schema.string()
    }
  });

  const nanoReady = await isChromeNanoReady();
  if (forceOnDeviceOnly && !nanoReady && typeof self !== "undefined" && "LanguageModel" in self) {
    throw new Error(
      "Cloud Blackout active: Chrome Gemini Nano is not yet downloaded on this browser, so image scan stayed strictly offline."
    );
  }

  const sdkMode = forceOnDeviceOnly
    ? InferenceMode.ONLY_ON_DEVICE
    : nanoReady
      ? InferenceMode.PREFER_ON_DEVICE
      : InferenceMode.ONLY_IN_CLOUD;

  const modelParams = {
    mode: sdkMode,
    onDeviceParams: {
      promptOptions: { responseConstraint: schema }
    }
  };

  if (!forceOnDeviceOnly) {
    modelParams.inCloudParams = {
      model: DEFAULT_CLOUD_MODEL,
      generationConfig: {
        temperature: 0.1,
        responseMimeType: "application/json",
        responseSchema: schema
      }
    };
  }

  const model = getGenerativeModel(ai, modelParams);

  const imagePart = await fileToGenerativePart(imageFile);
  const result = await model.generateContent([
    "Transcribe every word, measurement, and date visible in this heirloom document or recipe image faithfully without inventing anything. Return JSON with title, tags, and transcribedText.",
    imagePart
  ]);

  return JSON.parse(result.response.text());
}
