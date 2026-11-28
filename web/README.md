# SEADs — Un-Wipeable Portable Memory & Legacy Capsules

> **Built for `#BuildHybridAI` 2026 (Google Firebase AI Logic)**  
> *A memory capsule that survives when its cloud dies—powered by Firebase AI Logic Hybrid Inference (`PREFER_ON_DEVICE` Gemini Nano + `gemini-4-hydrogen` cloud fallback) and deterministic On-Device Witness Verification.*

---

## Why SEADs Exists

Families, elders, researchers, and rural communities entrust irreplaceable knowledge—oral histories, heirloom recipes, medical/homestead protocols, and primary texts—to cloud apps that can shut down, change pricing, lock accounts, or go unreachable during storms and outages. And when cloud LLMs summarize personal archives, a single hallucinated measurement or rewritten quote quietly corrupts the truth.

**SEADs (`SEAD-CAPSULE/1.0`)** solves both problems at the root:
1. **User-Owned Cryptographic Capsules (`.sead`):** Every memory record is canonically hashed (`SHA-256`) and sealed into a deterministic pairwise **Merkle Root** (with optional client-side **WebCrypto AES-256-GCM / PBKDF2-250k** passphrase encryption). You hold the file on your own device forever.
2. **True Hybrid AI (`firebase/ai` SDK):**
   - Uses `getGenerativeModel(ai, { mode: InferenceMode.PREFER_ON_DEVICE })` to run inference locally on **Chrome Built-in Gemini Nano** at `$0` cost and `0` network bytes whenever available.
   - Seamlessly falls back to **`gemini-4-hydrogen`** via `GoogleAIBackend` (free Gemini Developer API tier, no billing required) with unified structured JSON schemas (`responseSchema` + `responseConstraint`).
   - Respects Gemini Nano's **6,000-token on-device window** via fast local **Okapi BM25 context pruning** prior to prompt dispatch.
   - Includes a zero-dependency **Sovereign Local Engine** so even with Wi-Fi severed (`Simulate Cloud Blackout` toggle) and without Chrome Nano downloaded, your `.sead` capsule still searches, answers, and proves every quote offline.
3. **On-Device "Witness" Verifier:** Before any AI response (on-device or cloud) renders on screen, Witness recomputes the cited record's `SHA-256`, verifies the capsule Merkle root, and checks every `verbatimQuote` character-for-character against the locked source—quarantining any hallucinated or mutated span in `< 2 ms`.

---

## Quick Start (Local Development)

```bash
npm install
npm test          # Runs Vitest cryptographic, Witness & Blackout suite
npm run dev       # Starts local server at http://127.0.0.1:5179
npm run build     # Builds production bundle into dist/
```

### Enabling Live Firebase AI Logic + Firebase App Check + Chrome On-Device Gemini Nano
1. **Works Out-of-the-Box Offline:** Open `http://127.0.0.1:5179`—all three sample capsules, IndexedDB persistence, `.sead` / `.sead.enc` export & import, Blackout Drill (deterministic non-generative BM25 verbatim lookup), and the **Witness Hallucination Drill** work immediately with zero setup.
2. **Connect Firebase AI Logic + App Check:** Click **Connect Firebase AI Logic** in the top bar (or copy `.env.example` to `.env.local`—never committed to git) and provide:
   - Your Firebase Web App config JSON (`{ apiKey, authDomain, projectId, appId }`) from a Firebase project with **Firebase AI Logic (Gemini Developer API)** enabled (`npx firebase-tools@latest init ailogic`).
   - Your **reCAPTCHA Enterprise Site Key** for `firebase/app-check` (`ReCaptchaEnterpriseProvider`) and, for localhost testing/judging, your registered **App Check Debug Token** (stored strictly in local browser storage, never in git).
   - *Offline & App Check Behavior:* Every generative AI request goes strictly through `firebase/ai` (`single-turn generateContent`). On initial online launch, App Check caches its attestation token locally; if Wi-Fi drops mid-session (or `Simulate Cloud Blackout` is toggled), `InferenceMode.ONLY_ON_DEVICE` executes directly on Chrome's local Gemini Nano (`response.inferenceSource === "ON_DEVICE"`), and on cold-start airplane mode where Chrome Nano is absent, SEADs degrades cleanly to pure non-generative Okapi BM25 verbatim sentence lookup so your `.sead` capsule remains 100% readable.
3. **Optional Chrome Desktop Gemini Nano (`Chrome 139+`):** Enable `chrome://flags/#prompt-api-for-gemini-nano-multimodal-input` and restart Chrome so `InferenceMode.PREFER_ON_DEVICE` and `InferenceMode.ONLY_ON_DEVICE` execute directly on local Gemini Nano hardware.

---

## License

MIT License — see [LICENSE](./LICENSE).
