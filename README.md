# SEADs — Un-Wipeable Portable Memory & SOP Capsules (`#BuildHybridAI` 2026)

**Live Web Demo:** https://seads-hybrid-2026.web.app  
**Platforms:** Native Android (**Samsung Galaxy Z Fold 8**, Kotlin + Jetpack Compose) & Web (Vite + IndexedDB + WebCrypto)  
**License:** MIT

---

## Overview

Cloud assistants fail in two critical moments:
1. **When connectivity dies** — inside RF-shielded aircraft hangars, offshore rigs, rural storms, or after a SaaS shutdown.
2. **When an LLM guesses** — inventing a bolt torque spec, hydraulic PSI value, emergency water-purification dose, or heirloom recipe ratio.

**SEADs (`SEAD-CAPSULE/1.0`)** pairs user-owned cryptographic `.sead` capsules with **Google Firebase AI Logic Hybrid Inference** and deterministic **On-Device Witness Verification**:

- **Cross-Platform Cryptographic Parity (`Web` ↔ `Android`):** Every record is canonically hashed with `SHA-256` and sealed into a pairwise **Merkle Root** (plus optional `AES-256-GCM` + `PBKDF2-SHA256-250k` passphrase encryption). Test suites on both Web (`Vitest`) and Android (`JUnit`) verify byte-for-byte identical Merkle roots and encrypted `.sead.enc` envelopes.
- **True Hybrid AI via Official Firebase AI Logic SDKs:**
  - **Android (`android/`):** Uses `com.google.firebase:firebase-ai:18.2.0` + `com.google.firebase:firebase-ai-ondevice:16.0.0-beta08` (`OnDeviceConfig(mode = InferenceMode.PREFER_ON_DEVICE)` and `ONLY_ON_DEVICE`) to execute **Gemini Nano v4** directly on the **Samsung Galaxy Z Fold 8 NPU** via Android **AICore / ML Kit GenAI Prompt API** (`~1.7s` latency, `$0` cost, `0` network bytes), seamlessly falling back to `gemini-4-hydrogen` protected by **Firebase App Check**.
  - **Web (`web/`):** Uses `firebase/ai` (`firebase@13.4.0`) with `InferenceMode.PREFER_ON_DEVICE` (Chrome Built-in Gemini Nano) and `gemini-4-hydrogen` cloud fallback protected by `firebase/app-check` (`ReCaptchaEnterpriseProvider`).
  - **Honest Offline Survival Fallback:** If both Cloud and on-device Gemini Nano are unavailable on a device, SEADs degrades cleanly to a non-generative **Okapi BM25 verbatim sentence lookup**, explicitly labeled in the live telemetry badge so the UI never misrepresents which engine answered.
- **Zero-Hallucination "Witness" Verifier:** Before any answer is sealed on screen, SEADs checks every cited quote character-for-character against the `SHA-256`-locked source pages, immediately quarantining fabricated or mutated claims in `< 2 ms`.

---

## Repository Structure

| Directory | Platform | Stack |
| :--- | :--- | :--- |
| [`android/`](./android) | Native Android & Foldable (`minSdk 26`) | Kotlin, Jetpack Compose, `firebase-ai:18.2.0`, `firebase-ai-ondevice:16.0.0-beta08`, AICore |
| [`web/`](./web) | Web SPA + Firebase Hosting | Vanilla ES Modules, Vite, `firebase@13.4.0` (`firebase/ai` + `firebase/app-check`), WebCrypto, IndexedDB |

---

## Quick Start

### 1. Web App (`web/`)
```bash
cd web
npm install
npm test        # 6/6 Vitest cryptographic, Witness & Blackout tests
npm run dev     # http://127.0.0.1:5179
```

### 2. Android & Galaxy Z Fold 8 App (`android/`)
```bash
cd android
./gradlew testDebugUnitTest   # 5/5 JUnit cross-platform SHA-256 Merkle parity & Witness tests
./gradlew installDebug        # Installs org.seads.capsules onto connected Android device
```
*(No `google-services.json` is required to compile or run on-device AICore / offline survival tests; connect your own Firebase AI Logic project via the in-app settings dialog or drop a local gitignored `app/google-services.json` for cloud fallback.)*
