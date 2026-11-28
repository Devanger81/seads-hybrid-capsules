package org.seads.capsules.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import org.seads.capsules.ai.AiCoreHardwareState
import org.seads.capsules.ai.FirebaseRuntimeConfig
import org.seads.capsules.ai.HybridAiEngine
import org.seads.capsules.core.AiCitation
import org.seads.capsules.core.AiResponsePayload
import org.seads.capsules.core.CapsuleIntegrityReport
import org.seads.capsules.core.CapsuleVaultStorage
import org.seads.capsules.core.DigitizedRecordDraft
import org.seads.capsules.core.HybridTelemetry
import org.seads.capsules.core.InferenceRoute
import org.seads.capsules.core.SEAD_ENCRYPTED_VERSION
import org.seads.capsules.core.SampleCapsules
import org.seads.capsules.core.SeadCapsule
import org.seads.capsules.core.SeadCapsuleEngine
import org.seads.capsules.core.SeadEncryptedEnvelope
import org.seads.capsules.core.SeadRecord
import org.seads.capsules.core.WitnessAuditResult
import org.seads.capsules.core.WitnessVerifier

data class SeadsUiState(
  val capsules: List<SeadCapsule> = emptyList(),
  val selectedCapsuleId: String = "",
  val integrityReport: CapsuleIntegrityReport? = null,
  val isTamperSimulated: Boolean = false,
  val blackoutMode: Boolean = false,
  val hardwareState: AiCoreHardwareState = AiCoreHardwareState(),
  val firebaseConfig: FirebaseRuntimeConfig = FirebaseRuntimeConfig(),
  val queryInput: String = "",
  val isQuerying: Boolean = false,
  val isDigitizing: Boolean = false,
  val lastAudit: WitnessAuditResult? = null,
  val lastTelemetry: HybridTelemetry? = null,
  val bannerMessage: String? = null,
  val pendingEncryptedEnvelope: SeadEncryptedEnvelope? = null,
  val digitizedDraft: DigitizedRecordDraft? = null,
) {
  val activeCapsule: SeadCapsule?
    get() = capsules.firstOrNull { it.id == selectedCapsuleId } ?: capsules.firstOrNull()
}

class SeadsViewModel(application: Application) : AndroidViewModel(application) {
  private val vaultStorage = CapsuleVaultStorage(application.applicationContext)
  private val aiEngine = HybridAiEngine(application.applicationContext)
  private var cleanBackupBeforeTamper: SeadCapsule? = null

  private val _uiState = MutableStateFlow(
    SeadsUiState(firebaseConfig = aiEngine.loadSavedConfig()),
  )
  val uiState: StateFlow<SeadsUiState> = _uiState.asStateFlow()

  init {
    viewModelScope.launch {
      val loaded = vaultStorage.loadOrSeedVault()
      val first = loaded.firstOrNull()
      _uiState.update {
        it.copy(
          capsules = loaded,
          selectedCapsuleId = first?.id.orEmpty(),
          integrityReport = first?.let(SeadCapsuleEngine::verifyCapsuleIntegrity),
          queryInput = presetPromptsFor(first?.id).firstOrNull().orEmpty(),
        )
      }
      refreshHardwareStatus(autoPullOnWifi = true)
    }
  }

  fun presetPromptsFor(capsuleId: String?): List<String> = when (capsuleId) {
    "sead-clara-homestead-1958" -> listOf(
      "What exact rye sourdough starter ratio and sea salt weight did Clara record?",
      "How do we keep the north pasture well house from freezing below 15°F?",
      "Why did Clara warn against trusting rented cloud servers with family records?",
    )
    "sead-aerospace-turbine-sop" -> listOf(
      "What exact three-pass torque sequence and lockwire diameter apply to the gearbox flange?",
      "What nitrogen PSI pre-charge and temperature compensation apply at 70°F?",
      "Below what airframe temperature is standby battery charging inhibited?",
    )
    "sead-grid-down-field-manual" -> listOf(
      "How many drops of unscented bleach purify a gallon of clear vs cloudy storm water?",
      "How many running watts does a 95% AFUE gas furnace draw on an inverter generator?",
    )
    else -> listOf(
      "Summarize the core verified facts and exact ratios inside this capsule.",
    )
  }

  fun refreshHardwareStatus(autoPullOnWifi: Boolean = false) {
    viewModelScope.launch {
      val hw = aiEngine.probeHardwareStatus()
      _uiState.update {
        it.copy(
          hardwareState = hw,
          firebaseConfig = aiEngine.loadSavedConfig(),
        )
      }
      if (autoPullOnWifi && hw.isDownloadable && aiEngine.isUnmeteredWifiOnline()) {
        downloadOrWarmUpNano()
      }
    }
  }

  fun downloadOrWarmUpNano() {
    viewModelScope.launch {
      _uiState.update { it.copy(bannerMessage = "Contacting Android AICore for Gemini Nano...") }
      val updated = aiEngine.downloadAndWarmUpModel { msg ->
        _uiState.update { it.copy(bannerMessage = msg) }
      }
      _uiState.update {
        it.copy(
          hardwareState = updated,
          bannerMessage = updated.statusLabel,
        )
      }
    }
  }

  fun selectCapsule(id: String) {
    cleanBackupBeforeTamper = null
    val target = _uiState.value.capsules.firstOrNull { it.id == id } ?: return
    val presets = presetPromptsFor(target.id)
    _uiState.update {
      it.copy(
        selectedCapsuleId = target.id,
        isTamperSimulated = false,
        integrityReport = SeadCapsuleEngine.verifyCapsuleIntegrity(target),
        queryInput = presets.firstOrNull().orEmpty(),
        lastAudit = null,
        lastTelemetry = null,
        bannerMessage = null,
      )
    }
  }

  fun setQueryInput(text: String) {
    _uiState.update { it.copy(queryInput = text) }
  }

  fun toggleBlackoutMode(enabled: Boolean) {
    _uiState.update {
      it.copy(
        blackoutMode = enabled,
        bannerMessage = if (enabled) {
          "Cloud Blackout ACTIVE: Text & camera inference locked strictly to ONLY_ON_DEVICE."
        } else {
          "Hybrid Routing ACTIVE: PREFER_ON_DEVICE with App Check cloud fallback."
        },
      )
    }
  }

  fun dismissBanner() {
    _uiState.update { it.copy(bannerMessage = null) }
  }

  fun runQuery(overrideQuery: String? = null) {
    val capsule = _uiState.value.activeCapsule ?: return
    val q = (overrideQuery ?: _uiState.value.queryInput).trim()
    if (q.isEmpty()) return

    viewModelScope.launch {
      _uiState.update { it.copy(queryInput = q, isQuerying = true, bannerMessage = null) }
      val outcome = aiEngine.queryCapsule(
        capsule = capsule,
        query = q,
        preferCloudBlackout = _uiState.value.blackoutMode,
      )
      _uiState.update {
        it.copy(
          isQuerying = false,
          lastAudit = outcome.audit,
          lastTelemetry = outcome.telemetry,
          integrityReport = outcome.audit.capsuleIntegrity,
        )
      }
    }
  }

  /**
   * Adversarial demo control: injects a synthetic hallucinated citation so judges can see
   * Witness catch and quarantine a fabricated quote in < 1 ms.
   */
  fun runHallucinationQuarantineDemo() {
    val capsule = _uiState.value.activeCapsule ?: return
    val firstRec = capsule.records.firstOrNull() ?: return
    val fakePayload = AiResponsePayload(
      answer = "Demo Fake AI Answer: Claiming a made-up measurement that does NOT exist anywhere inside \"${firstRec.title}\". Notice how SEADs catches and blocks it below!",
      citations = listOf(
        AiCitation(
          recordId = firstRec.id,
          claim = "Made-up measurement injected to test protection",
          verbatimQuote = "dissolve 45 grams of iodized commercial packet yeast in boiling tap water",
        ),
      ),
    )
    val audit = WitnessVerifier.runWitnessAudit(fakePayload, capsule)
    _uiState.update {
      it.copy(
        lastAudit = audit,
        lastTelemetry = HybridTelemetry(
          inferenceSource = InferenceRoute.ON_DEVICE,
          engineLabel = "Witness Adversarial Quarantine Audit (Deterministic On-Device)",
          modeRequested = "ADVERSARIAL_AUDIT",
          latencyMs = 1L,
          contextRecordCount = capsule.records.size,
          note = "Synthetic fabricated quote injected intentionally — Witness quarantined it before sealing.",
        ),
        bannerMessage = "Witness QUARANTINED fabricated quote against SHA-256 record ${firstRec.id}!",
      )
    }
  }

  /**
   * Adversarial demo control: mutates 1 byte in the active capsule in memory without updating its
   * SHA-256 Merkle root so judges can watch Merkle tamper detection trigger immediately.
   */
  fun toggleTamperSimulation() {
    val current = _uiState.value.activeCapsule ?: return
    if (_uiState.value.isTamperSimulated) {
      val clean = cleanBackupBeforeTamper ?: SampleCapsules.buildAll().firstOrNull { it.id == current.id } ?: return
      cleanBackupBeforeTamper = null
      val restoredList = _uiState.value.capsules.map { if (it.id == clean.id) clean else it }
      _uiState.update {
        it.copy(
          capsules = restoredList,
          isTamperSimulated = false,
          integrityReport = SeadCapsuleEngine.verifyCapsuleIntegrity(clean),
          bannerMessage = "Restored clean capsule — SHA-256 Merkle root verified (${clean.merkleRoot.take(12)}...).",
        )
      }
    } else {
      val firstRec = current.records.firstOrNull() ?: return
      cleanBackupBeforeTamper = current
      val mutatedRec = firstRec.copy(content = firstRec.content + " [UNAUTHORIZED_CLOUD_EDIT]")
      val tamperedCapsule = current.copy(records = listOf(mutatedRec) + current.records.drop(1))
      val listWithTamper = _uiState.value.capsules.map { if (it.id == current.id) tamperedCapsule else it }
      _uiState.update {
        it.copy(
          capsules = listWithTamper,
          isTamperSimulated = true,
          integrityReport = SeadCapsuleEngine.verifyCapsuleIntegrity(tamperedCapsule),
          bannerMessage = "Tamper injected in ${firstRec.id}! Notice SHA-256 Merkle mismatch.",
        )
      }
    }
  }

  fun appendRecord(title: String, author: String, tagsCsv: String, content: String) {
    val current = _uiState.value.activeCapsule ?: return
    if (content.isBlank()) return
    viewModelScope.launch {
      val cleanBase = cleanBackupBeforeTamper ?: current
      cleanBackupBeforeTamper = null
      val newRec = SeadRecord(
        id = "${cleanBase.id.take(8)}-${cleanBase.records.size + 1}",
        title = title.ifBlank { "Field Witness Entry" },
        author = author.ifBlank { cleanBase.steward },
        recordedAt = LocalDate.now().toString(),
        tags = tagsCsv.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() },
        content = content.trim(),
      )
      val resealed = SeadCapsuleEngine.appendRecordToCapsule(cleanBase, newRec)
      val updatedList = _uiState.value.capsules.map { if (it.id == resealed.id) resealed else it }
      vaultStorage.saveVault(updatedList)
      _uiState.update {
        it.copy(
          capsules = updatedList,
          isTamperSimulated = false,
          digitizedDraft = null,
          integrityReport = SeadCapsuleEngine.verifyCapsuleIntegrity(resealed),
          bannerMessage = "Sealed \"${newRec.title}\" into Merkle root ${resealed.merkleRoot.take(12)}...",
        )
      }
    }
  }

  fun digitizeBitmap(bitmap: Bitmap) {
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isDigitizing = true,
          bannerMessage = "Scanning image via Firebase AI Logic (${if (it.blackoutMode) "ONLY_ON_DEVICE" else "PREFER_ON_DEVICE"})...",
        )
      }
      val res = aiEngine.digitizeHeirloomBitmap(bitmap, _uiState.value.blackoutMode)
      res.fold(
        onSuccess = { outcome ->
          _uiState.update {
            it.copy(
              isDigitizing = false,
              digitizedDraft = outcome.draft,
              bannerMessage = "Transcribed in ${outcome.latencyMs}ms via ${outcome.engineLabel}. Review & seal below.",
            )
          }
        },
        onFailure = { err ->
          _uiState.update {
            it.copy(
              isDigitizing = false,
              bannerMessage = "Multimodal scan halted: ${err.message?.take(110) ?: "Model unavailable in current mode"}",
            )
          }
        },
      )
    }
  }

  fun clearDigitizedDraft() {
    _uiState.update { it.copy(digitizedDraft = null) }
  }

  fun importRawJson(rawJson: String) {
    viewModelScope.launch {
      runCatching {
        if (rawJson.contains(SEAD_ENCRYPTED_VERSION)) {
          val env = SeadCapsuleEngine.json.decodeFromString<SeadEncryptedEnvelope>(rawJson)
          _uiState.update {
            it.copy(
              pendingEncryptedEnvelope = env,
              bannerMessage = "Encrypted .sead.enc envelope detected (${env.titleHint}). Enter passphrase to unlock.",
            )
          }
          return@launch
        }

        val imported = SeadCapsuleEngine.json.decodeFromString<SeadCapsule>(rawJson)
        val report = SeadCapsuleEngine.verifyCapsuleIntegrity(imported)
        if (!report.valid) {
          _uiState.update {
            it.copy(bannerMessage = "Import rejected: Capsule failed SHA-256 Merkle verification!")
          }
          return@launch
        }
        mergeImportedCapsule(imported)
      }.onFailure { err ->
        _uiState.update {
          it.copy(bannerMessage = "Failed to parse .sead file: ${err.message?.take(90)}")
        }
      }
    }
  }

  fun unlockPendingEnvelope(passphrase: String) {
    val env = _uiState.value.pendingEncryptedEnvelope ?: return
    viewModelScope.launch {
      runCatching {
        val unlocked = SeadCapsuleEngine.decryptCapsuleWithPassphrase(env, passphrase)
        _uiState.update { it.copy(pendingEncryptedEnvelope = null) }
        mergeImportedCapsule(unlocked)
      }.onFailure { err ->
        _uiState.update {
          it.copy(bannerMessage = err.message ?: "Passphrase decryption failed.")
        }
      }
    }
  }

  fun cancelUnlockEnvelope() {
    _uiState.update { it.copy(pendingEncryptedEnvelope = null) }
  }

  private suspend fun mergeImportedCapsule(imported: SeadCapsule) {
    val existing = _uiState.value.capsules.filterNot { it.id == imported.id }
    val updated = listOf(imported) + existing
    vaultStorage.saveVault(updated)
    _uiState.update {
      it.copy(
        capsules = updated,
        selectedCapsuleId = imported.id,
        isTamperSimulated = false,
        integrityReport = SeadCapsuleEngine.verifyCapsuleIntegrity(imported),
        bannerMessage = "Imported & SHA-256 Merkle-verified \"${imported.title}\" (${imported.recordCount} records).",
      )
    }
  }

  fun exportActivePlainJson(): Pair<String, String>? {
    val active = cleanBackupBeforeTamper ?: _uiState.value.activeCapsule ?: return null
    val filename = "${active.id}.sead.json"
    return filename to SeadCapsuleEngine.prettyJson.encodeToString(active)
  }

  fun exportActiveEncryptedJson(passphrase: String): Pair<String, String>? {
    val active = cleanBackupBeforeTamper ?: _uiState.value.activeCapsule ?: return null
    val envelope = SeadCapsuleEngine.encryptCapsuleWithPassphrase(active, passphrase)
    val filename = "${active.id}.sead.enc.json"
    return filename to SeadCapsuleEngine.prettyJson.encodeToString(envelope)
  }

  fun saveFirebaseConnection(config: FirebaseRuntimeConfig) {
    aiEngine.saveConfig(config)
    refreshHardwareStatus()
    _uiState.update {
      it.copy(
        firebaseConfig = aiEngine.loadSavedConfig(),
        bannerMessage = if (config.isComplete) {
          "Connected Firebase AI Logic project \"${config.projectId}\" (${config.cloudModel} + App Check Debug)."
        } else {
          "Cleared cloud config — running in local AICore / deterministic offline mode."
        },
      )
    }
  }
}
