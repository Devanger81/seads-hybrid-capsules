# SEADs for Android & Galaxy Z Fold 8 (`#BuildHybridAI` 2026)

**User-Owned Cryptographic Memory Capsules with On-Device Gemini Nano (AICore) & Witness Verification.**

SEADs Android (`org.seads.capsules`) is the native Kotlin + Jetpack Compose companion to [SEADs Web](../seads), engineered for foldable flagship hardware (**Samsung Galaxy Z Fold 8**) and standard Android phones (`minSdk = 26`).

Every `.sead` and AES-256-GCM encrypted `.sead.enc` capsule exported from the Web app opens natively on Android with **byte-for-byte identical SHA-256 leaf hashes and Merkle roots**, and vice versa.

## Why Hybrid AI Matters Here

1. **Private On-Device NPU Execution (`InferenceMode.PREFER_ON_DEVICE` / `ONLY_ON_DEVICE`):**
   - Uses the official **Firebase AI Logic Android Hybrid SDK** (`com.google.firebase:firebase-ai:18.2.0` + `com.google.firebase:firebase-ai-ondevice:16.0.0-beta08`) powered by Android **AICore / ML Kit GenAI Prompt API (Gemini Nano)**.
   - Family letters, heirloom recipes, and grid-down emergency manuals stay on-device at **$0 token cost** and keep working in **Airplane Mode**.
2. **Cloud Fallback When Needed (`gemini-4-hydrogen` + Firebase App Check):**
   - When AICore is unavailable or complex cross-archive synthesis/camera transcription exceeds local limits while online, `PREFER_ON_DEVICE` seamlessly falls back to `gemini-4-hydrogen` (no billing required) protected by **Firebase App Check**.
   - Every response displays the live `response.inferenceSource` badge (`ON_DEVICE`, `IN_CLOUD`, or `NON_GENERATIVE_BM25` deterministic survival lookup).
3. **Deterministic On-Device "Witness" Verification:**
   - Before any AI answer is sealed, `WitnessVerifier` checks every cited quote character-for-character against the SHA-256-locked `.sead` records, quarantining hallucinated or tampered quotes in `< 1 ms`.
4. **Adaptive Foldable UX:**
   - Unfolding the Galaxy Z Fold 8 (`2448×1848`) automatically expands SEADs into a dual-pane **Sovereign Vault + Witness Studio**; folding onto the cover screen transitions smoothly to a compact 3-tab layout.

## Build, Test & Run

```bash
# Run cross-platform SHA-256 Merkle parity, AES-256-GCM, and Witness JUnit tests
./gradlew testDebugUnitTest

# Assemble APK and install on connected Android device (e.g., Galaxy Z Fold 8)
./gradlew installDebug
```

## Connecting Firebase AI Logic & App Check (Optional for Cloud Fallback)

1. Create a Firebase project, enable **Firebase AI Logic** (Gemini Developer API — `$0` free tier), and register `org.seads.capsules` (either drop `app/google-services.json` locally—gitignored—or enter `projectId`, `mobilesdk_app_id`, and `apiKey` directly inside the in-app **Firebase AI Logic + App Check** gear dialog).
2. Read the local `DebugAppCheckProvider` secret from `adb logcat | grep DebugAppCheckProvider` and register it under **Firebase Console → App Check → Apps → Manage debug tokens** (never commit debug tokens or `google-services.json` to git).
