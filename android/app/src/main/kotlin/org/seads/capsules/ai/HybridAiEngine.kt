package org.seads.capsules.ai

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.ai.DownloadStatus
import com.google.firebase.ai.FirebaseAI
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.InferenceSource
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.OnDeviceModelStatus
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.content
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.seads.capsules.core.AiCitation
import org.seads.capsules.core.AiResponsePayload
import org.seads.capsules.core.DigitizedRecordDraft
import org.seads.capsules.core.HybridTelemetry
import org.seads.capsules.core.InferenceRoute
import org.seads.capsules.core.LocalBm25Search
import org.seads.capsules.core.SeadCapsule
import org.seads.capsules.core.SeadCapsuleEngine
import org.seads.capsules.core.WitnessAuditResult
import org.seads.capsules.core.WitnessVerifier

data class FirebaseRuntimeConfig(
  val projectId: String = "",
  val applicationId: String = "",
  val apiKey: String = "",
  val cloudModel: String = DEFAULT_CLOUD_MODEL,
) {
  val isComplete: Boolean
    get() = projectId.isNotBlank() && applicationId.isNotBlank() && apiKey.isNotBlank()

  companion object {
    const val DEFAULT_CLOUD_MODEL = "gemini-4-hydrogen"
  }
}

data class AiCoreHardwareState(
  val statusLabel: String = "Probing AICore...",
  val onDeviceModelName: String = "Gemini Nano (AICore)",
  val isAvailable: Boolean = false,
  val isDownloadable: Boolean = false,
  val isDownloading: Boolean = false,
  val cloudConfigured: Boolean = false,
  val projectId: String = "",
  val cloudModel: String = FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL,
)

data class HybridQueryOutcome(
  val audit: WitnessAuditResult,
  val telemetry: HybridTelemetry,
)

data class DigitizedOutcome(
  val draft: DigitizedRecordDraft,
  val inferenceSource: InferenceRoute,
  val engineLabel: String,
  val latencyMs: Long,
)

/**
 * Official Firebase AI Logic Hybrid Bridge for Android (`com.google.firebase:firebase-ai:18.2.0` +
 * `com.google.firebase:firebase-ai-ondevice:16.0.0-beta08`).
 *
 * Strictly routes 100% of generative AI inference through `FirebaseAI`.
 * Non-generative Okapi BM25 verbatim sentence lookup is used strictly as an explicitly labeled
 * offline survival fallback when neither AICore Nano nor Cloud Gemini is reachable.
 */
@OptIn(PublicPreviewAPI::class)
class HybridAiEngine(private val appContext: Context) {
  private val prefs = appContext.getSharedPreferences("seads_firebase_cfg_v1", Context.MODE_PRIVATE)
  private var activeAppName: String? = null

  fun loadSavedConfig(): FirebaseRuntimeConfig {
    return FirebaseRuntimeConfig(
      projectId = prefs.getString("projectId", "") ?: "",
      applicationId = prefs.getString("applicationId", "") ?: "",
      apiKey = prefs.getString("apiKey", "") ?: "",
      cloudModel = prefs.getString("cloudModel", FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL)
        ?.ifBlank { FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL }
        ?: FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL,
    )
  }

  fun saveConfig(config: FirebaseRuntimeConfig) {
    prefs.edit()
      .putString("projectId", config.projectId.trim())
      .putString("applicationId", config.applicationId.trim())
      .putString("apiKey", config.apiKey.trim())
      .putString(
        "cloudModel",
        config.cloudModel.trim().ifBlank { FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL },
      )
      .apply()
    activeAppName = null
  }

  fun clearConfig() {
    prefs.edit().clear().apply()
    activeAppName = null
  }

  fun isNetworkOnline(): Boolean {
    val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      ?: return false
    val net = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
  }

  fun isUnmeteredWifiOnline(): Boolean {
    val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
      ?: return false
    val net = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(net) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
      caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
  }

  /**
   * Resolves either:
   * 1. User-supplied runtime Firebase project (`seads-runtime-*`) with App Check Debug provider
   * 2. Default `google-services.json` `FirebaseApp` if present
   * 3. Local on-device bootstrap `FirebaseApp` (`seads-local-ondevice`) strictly for `ONLY_ON_DEVICE`
   *    AICore / ML Kit GenAI Prompt API calls when no cloud project is linked yet.
   */
  private fun resolveFirebaseApp(): Pair<FirebaseApp, Boolean> {
    val saved = loadSavedConfig()
    if (saved.isComplete) {
      val name = "seads-live-${saved.projectId.trim()}"
      val existing = FirebaseApp.getApps(appContext).firstOrNull { it.name == name }
      val app = existing ?: FirebaseApp.initializeApp(
        appContext,
        FirebaseOptions.Builder()
          .setProjectId(saved.projectId.trim())
          .setApplicationId(saved.applicationId.trim())
          .setApiKey(saved.apiKey.trim())
          .build(),
        name,
      )
      installDebugAppCheck(app)
      activeAppName = app.name
      return app to true
    }

    val defaultApp = runCatching { FirebaseApp.initializeApp(appContext) }.getOrNull()
      ?: FirebaseApp.getApps(appContext).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
    if (defaultApp != null) {
      installDebugAppCheck(defaultApp)
      return defaultApp to true
    }

    val localName = "seads-local-aicore"
    val localExisting = FirebaseApp.getApps(appContext).firstOrNull { it.name == localName }
    val localApp = localExisting ?: FirebaseApp.initializeApp(
      appContext,
      FirebaseOptions.Builder()
        .setProjectId("seads-local-ondevice")
        .setApplicationId("1:000000000000:android:0000000000000000")
        .setApiKey("AIzaSyLocalOnDeviceBootstrap000000000000")
        .build(),
      localName,
    )
    return localApp to false
  }

  private fun installDebugAppCheck(app: FirebaseApp) {
    runCatching {
      val appCheck = FirebaseAppCheck.getInstance(app)
      appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
  }

  private fun createModel(mode: InferenceMode): Pair<GenerativeModel, Boolean> {
    val (app, cloudReady) = resolveFirebaseApp()
    val cfg = loadSavedConfig()
    val ai = FirebaseAI.getInstance(app = app, backend = GenerativeBackend.googleAI())
    val model = ai.generativeModel(
      modelName = cfg.cloudModel.ifBlank { FirebaseRuntimeConfig.DEFAULT_CLOUD_MODEL },
      onDeviceConfig = OnDeviceConfig(mode = mode),
    )
    return model to cloudReady
  }

  suspend fun probeHardwareStatus(): AiCoreHardwareState = withContext(Dispatchers.IO) {
    val cfg = loadSavedConfig()
    runCatching {
      val (model, cloudReady) = createModel(InferenceMode.ONLY_ON_DEVICE)
      val ext = model.onDeviceExtension
      val status = ext?.checkStatus() ?: OnDeviceModelStatus.UNAVAILABLE
      val modelName = runCatching { ext?.getModelName() }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: "Gemini Nano (Android AICore)"

      when (status) {
        OnDeviceModelStatus.AVAILABLE -> {
          runCatching { ext?.warmUp() }
          AiCoreHardwareState(
            statusLabel = "AICore Gemini Nano READY (NPU Warm)",
            onDeviceModelName = modelName,
            isAvailable = true,
            cloudConfigured = cloudReady,
            projectId = if (cloudReady) cfg.projectId.ifBlank { "google-services" } else "",
            cloudModel = cfg.cloudModel,
          )
        }
        OnDeviceModelStatus.DOWNLOADABLE -> AiCoreHardwareState(
          statusLabel = "AICore Gemini Nano Downloadable (Tap to Pull)",
          onDeviceModelName = modelName,
          isDownloadable = true,
          cloudConfigured = cloudReady,
          projectId = if (cloudReady) cfg.projectId.ifBlank { "google-services" } else "",
          cloudModel = cfg.cloudModel,
        )
        OnDeviceModelStatus.DOWNLOADING -> AiCoreHardwareState(
          statusLabel = "AICore Gemini Nano Downloading...",
          onDeviceModelName = modelName,
          isDownloading = true,
          cloudConfigured = cloudReady,
          projectId = if (cloudReady) cfg.projectId.ifBlank { "google-services" } else "",
          cloudModel = cfg.cloudModel,
        )
        else -> AiCoreHardwareState(
          statusLabel = "AICore On-Device Model Unavailable",
          onDeviceModelName = modelName,
          cloudConfigured = cloudReady,
          projectId = if (cloudReady) cfg.projectId.ifBlank { "google-services" } else "",
          cloudModel = cfg.cloudModel,
        )
      }
    }.getOrElse { err ->
      AiCoreHardwareState(
        statusLabel = "AICore Probe: ${err.message?.take(48) ?: "Standby"}",
        cloudConfigured = cfg.isComplete,
        projectId = cfg.projectId,
        cloudModel = cfg.cloudModel,
      )
    }
  }

  suspend fun downloadAndWarmUpModel(onProgress: (String) -> Unit): AiCoreHardwareState =
    withContext(Dispatchers.IO) {
      if (!isUnmeteredWifiOnline()) {
        onProgress("Wi-Fi guard active: Gemini Nano (~1 GB) only downloads on unmetered Wi-Fi.")
        return@withContext probeHardwareStatus()
      }
      runCatching {
        val (model, _) = createModel(InferenceMode.ONLY_ON_DEVICE)
        val ext = model.onDeviceExtension ?: return@withContext probeHardwareStatus()
        val current = ext.checkStatus()
        if (current == OnDeviceModelStatus.DOWNLOADABLE || current == OnDeviceModelStatus.DOWNLOADING) {
          ext.download().collect { dl ->
            when (dl) {
              is DownloadStatus.DownloadStarted ->
                onProgress("Starting AICore Gemini Nano download (${dl.bytesToDownload / (1024 * 1024)} MB)...")
              is DownloadStatus.DownloadInProgress ->
                onProgress("Downloading Gemini Nano to Z Fold 8 NPU: ${dl.totalBytesDownloaded / (1024 * 1024)} MB...")
              is DownloadStatus.DownloadCompleted ->
                onProgress("AICore Gemini Nano download complete! Warming up NPU...")
              is DownloadStatus.DownloadFailed ->
                onProgress("AICore download failed: $dl")
            }
          }
        }
        runCatching { ext.warmUp() }
      }
      probeHardwareStatus()
    }

  private fun buildGroundedPrompt(capsule: SeadCapsule, query: String): Pair<String, Int> {
    val ranked = LocalBm25Search.rankCapsuleRecords(capsule, query, topK = 4)
    val contextBlocks = ranked.joinToString("\n\n") { hit ->
      val r = hit.record
      "PAGE_ID: ${r.id}\nTitle: ${r.title}\nAuthor: ${r.author} (${r.recordedAt})\nText: ${r.content}"
    }

    val prompt = """
You are a helpful assistant reading saved pages inside "${capsule.title}".
Answer the user's question in clear, natural, everyday English (2 to 3 sentences) using ONLY the facts in the saved pages below.
Do NOT output JSON, code, curly braces, or brackets.

Reply in this exact plain-text format:
ANSWER: <plain-English answer with zero brackets or code>
QUOTE: <PAGE_ID> | <exact word-for-word sentence copied from Text>

SAVED PAGES:
$contextBlocks

QUESTION: $query
""".trimIndent()

    return prompt to ranked.size
  }

  private fun cleanHumanAnswer(raw: String): String {
    var s = raw.trim()
      .removePrefix("```json")
      .removePrefix("```text")
      .removePrefix("```")
      .removeSuffix("```")
      .trim()

    // If model emitted JSON despite instructions, extract the human answer field cleanly
    val answerFieldRegex = Regex(""""answer"\s*:\s*"((?:\\.|[^"\\])*)"""", RegexOption.IGNORE_CASE)
    val jsonMatch = answerFieldRegex.find(s)
    if (jsonMatch != null) {
      s = jsonMatch.groupValues[1]
        .replace("\\\"", "\"")
        .replace("\\n", " ")
        .trim()
    }

    // Strip any trailing QUOTE:/CITE:/JSON arrays or bracketed record IDs
    s = s.lineSequence()
      .filterNot { line ->
        val t = line.trim()
        t.startsWith("QUOTE:", ignoreCase = true) ||
          t.startsWith("CITE:", ignoreCase = true) ||
          t.startsWith("\"citations\"", ignoreCase = true) ||
          t.startsWith("{") ||
          t.startsWith("}") ||
          t.startsWith("[") ||
          t.startsWith("]")
      }
      .joinToString(" ")
      .replace(Regex("^ANSWER:\\s*", RegexOption.IGNORE_CASE), "")
      .replace(Regex("\\[[a-zA-Z0-9_-]+\\]"), "")
      .replace(Regex("[{}\\[\\]]"), "")
      .replace(Regex("\\s+"), " ")
      .trim()

    return s
  }

  private fun parseAiPayload(rawText: String, capsule: SeadCapsule, query: String): AiResponsePayload {
    val cleaned = rawText
      .trim()
      .removePrefix("```json")
      .removePrefix("```")
      .removeSuffix("```")
      .trim()

    // 1. Try strict JSON first in case a cloud model returned structured JSON
    val startIdx = cleaned.indexOf('{')
    val endIdx = cleaned.lastIndexOf('}')
    if (startIdx >= 0 && endIdx > startIdx) {
      val jsonSlice = cleaned.substring(startIdx, endIdx + 1)
      runCatching {
        val parsed = SeadCapsuleEngine.json.decodeFromString<AiResponsePayload>(jsonSlice)
        if (parsed.answer.isNotBlank()) {
          return parsed.copy(answer = cleanHumanAnswer(parsed.answer))
        }
      }
    }

    // 2. Parse clean plain-text ANSWER: / QUOTE: <id> | <verbatim span> lines
    val citations = mutableListOf<AiCitation>()
    for (line in cleaned.lines()) {
      val trimmed = line.trim()
      if (trimmed.startsWith("QUOTE:", ignoreCase = true) || trimmed.startsWith("CITE:", ignoreCase = true)) {
        val body = trimmed.substringAfter(":").trim()
        val sep = body.indexOf('|')
        if (sep > 0) {
          val recId = body.substring(0, sep).trim().removeSurrounding("[", "]")
          val quote = body.substring(sep + 1).trim().removeSurrounding("\"")
          val matchedRec = capsule.records.firstOrNull { it.id.equals(recId, ignoreCase = true) }
          if (matchedRec != null && quote.length >= 8) {
            citations.add(
              AiCitation(
                recordId = matchedRec.id,
                claim = matchedRec.title,
                verbatimQuote = quote,
              ),
            )
          }
        }
      }
    }

    if (citations.isEmpty()) {
      val topHits = LocalBm25Search.rankCapsuleRecords(capsule, query, topK = 2)
      topHits.forEach { hit ->
        citations.add(
          AiCitation(
            recordId = hit.record.id,
            claim = hit.record.title,
            verbatimQuote = LocalBm25Search.extractBestSentence(hit.record.content, query),
          ),
        )
      }
    }

    val humanAnswer = cleanHumanAnswer(cleaned)
    return AiResponsePayload(
      answer = humanAnswer.ifBlank {
        citations.firstOrNull()?.verbatimQuote ?: "No matching information found in this binder."
      },
      citations = citations,
    )
  }

  /**
   * Single-turn hybrid query through Firebase AI Logic (`PREFER_ON_DEVICE` or `ONLY_ON_DEVICE`),
   * audited by the local Witness verifier before returning.
   */
  suspend fun queryCapsule(
    capsule: SeadCapsule,
    query: String,
    preferCloudBlackout: Boolean,
  ): HybridQueryOutcome = withContext(Dispatchers.IO) {
    val started = System.currentTimeMillis()
    val online = isNetworkOnline()
    val (_, cloudReady) = resolveFirebaseApp()
    val forceOnDeviceOnly = preferCloudBlackout || !online || !cloudReady
    val requestedMode = if (forceOnDeviceOnly) {
      InferenceMode.ONLY_ON_DEVICE
    } else {
      InferenceMode.PREFER_ON_DEVICE
    }
    val modeName = if (forceOnDeviceOnly) "ONLY_ON_DEVICE" else "PREFER_ON_DEVICE"
    val (prompt, contextCount) = buildGroundedPrompt(capsule, query)
    val cfg = loadSavedConfig()

    runCatching {
      val (model, _) = createModel(requestedMode)
      val response = model.generateContent(prompt)
      val rawText = response.text.orEmpty()
      val payload = parseAiPayload(rawText, capsule, query)
      val audit = WitnessVerifier.runWitnessAudit(payload, capsule)
      val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)

      val usedOnDevice = response.inferenceSource == InferenceSource.ON_DEVICE
      val route = if (usedOnDevice) InferenceRoute.ON_DEVICE else InferenceRoute.IN_CLOUD
      val label = if (usedOnDevice) {
        "Galaxy Z Fold 8 NPU · Gemini Nano (Firebase AI Logic ON_DEVICE)"
      } else {
        "Cloud Fallback · ${cfg.cloudModel} (Firebase AI Logic IN_CLOUD)"
      }
      val note = if (usedOnDevice) {
        "Zero-cost private NPU execution via ML Kit GenAI Prompt API / Android AICore."
      } else {
        "AICore unavailable or complex synthesis needed; routed via App Check-protected Firebase AI Logic."
      }

      HybridQueryOutcome(
        audit = audit,
        telemetry = HybridTelemetry(
          inferenceSource = route,
          engineLabel = label,
          modeRequested = modeName,
          latencyMs = elapsed,
          contextRecordCount = contextCount,
          note = note,
        ),
      )
    }.getOrElse { err ->
      val offlinePayload = LocalBm25Search.synthesizeOfflineCapsuleAnswer(capsule, query)
      val audit = WitnessVerifier.runWitnessAudit(offlinePayload, capsule)
      val elapsed = (System.currentTimeMillis() - started).coerceAtLeast(1L)
      val reasonShort = err.message?.lineSequence()?.firstOrNull()?.take(90) ?: "Generative path unavailable"

      HybridQueryOutcome(
        audit = audit,
        telemetry = HybridTelemetry(
          inferenceSource = InferenceRoute.NON_GENERATIVE_BM25,
          engineLabel = "Deterministic BM25 Verbatim Lookup (Non-Generative Offline Survival)",
          modeRequested = modeName,
          latencyMs = elapsed,
          contextRecordCount = contextCount,
          note = "Fallback active ($reasonShort). Returning exact SHA-256 verified sentences from local .sead capsule.",
        ),
      )
    }
  }

  /**
   * Single-turn multimodal image digitization (`Bitmap` + text prompt) via Firebase AI Logic.
   * Strictly gated by `preferCloudBlackout` so Blackout/Airplane mode NEVER leaks images to the cloud.
   */
  suspend fun digitizeHeirloomBitmap(
    bitmap: Bitmap,
    preferCloudBlackout: Boolean,
  ): Result<DigitizedOutcome> = withContext(Dispatchers.IO) {
    runCatching {
      val started = System.currentTimeMillis()
      val online = isNetworkOnline()
      val (_, cloudReady) = resolveFirebaseApp()
      val forceOnDeviceOnly = preferCloudBlackout || !online || !cloudReady
      val mode = if (forceOnDeviceOnly) {
        InferenceMode.ONLY_ON_DEVICE
      } else {
        InferenceMode.PREFER_ON_DEVICE
      }
      val (model, _) = createModel(mode)
      val cfg = loadSavedConfig()

      // Scale huge camera bitmaps down to <= 1280px longest edge to keep memory & AICore latency crisp
      val scaled = scaleBitmapMaxEdge(bitmap, 1280)
      val prompt = content {
        image(scaled)
        text(
          """
Read every legible word, number, and measurement from this photographed page accurately.
Do NOT output JSON, code, or brackets. Reply in this exact plain-text format:
TITLE: <short descriptive title>
AUTHOR: <author name if visible, otherwise Saved Page>
TEXT:
<complete faithful word-for-word transcription>
""".trimIndent(),
        )
      }

      val response = model.generateContent(prompt)
      val raw = response.text.orEmpty()
        .trim()
        .removePrefix("```text")
        .removePrefix("```json")
        .removePrefix("```")
        .removeSuffix("```")
        .trim()

      val titleLine = raw.lineSequence()
        .firstOrNull { it.trim().startsWith("TITLE:", ignoreCase = true) }
        ?.substringAfter(":")?.trim().orEmpty()
      val authorLine = raw.lineSequence()
        .firstOrNull { it.trim().startsWith("AUTHOR:", ignoreCase = true) }
        ?.substringAfter(":")?.trim().orEmpty()
      val textMarkerIdx = raw.indexOf("TEXT:", ignoreCase = true)
      val cleanBody = if (textMarkerIdx >= 0) {
        raw.substring(textMarkerIdx + 5).trim()
      } else {
        cleanHumanAnswer(raw)
      }

      val draft = DigitizedRecordDraft(
        title = titleLine.ifBlank { "Scanned Page" },
        author = authorLine.ifBlank { "Camera Scan" },
        tags = listOf("scanned"),
        exactTranscription = cleanBody,
      )

      val usedOnDevice = response.inferenceSource == InferenceSource.ON_DEVICE
      DigitizedOutcome(
        draft = draft,
        inferenceSource = if (usedOnDevice) InferenceRoute.ON_DEVICE else InferenceRoute.IN_CLOUD,
        engineLabel = if (usedOnDevice) {
          "Galaxy Z Fold 8 NPU · Gemini Nano Multimodal"
        } else {
          "Cloud Multimodal · ${cfg.cloudModel}"
        },
        latencyMs = (System.currentTimeMillis() - started).coerceAtLeast(1L),
      )
    }
  }

  private fun scaleBitmapMaxEdge(src: Bitmap, maxEdge: Int): Bitmap {
    val w = src.width
    val h = src.height
    val longest = maxOf(w, h)
    if (longest <= maxEdge) return src
    val ratio = maxEdge.toFloat() / longest.toFloat()
    val nw = (w * ratio).toInt().coerceAtLeast(1)
    val nh = (h * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(src, nw, nh, true)
  }
}
