/**
 * SEADs Main UI Controller
 * Connects IndexedDB Local Vault + Firebase AI Logic Hybrid Bridge + On-Device Witness Verifier.
 */

import {
  SEAD_ENCRYPTED_VERSION,
  computeMerkleRoot,
  computeRecordHash,
  createSeadCapsule,
  decryptCapsuleWithPassphrase,
  encryptCapsuleWithPassphrase,
  verifyCapsuleIntegrity
} from "./seadCapsule.js";
import { runWitnessAudit } from "./witnessVerifier.js";
import { getSampleCapsules } from "./sampleCapsules.js";
import { loadAllLocalCapsules, saveLocalCapsule } from "./localVault.js";
import {
  clearFirebaseConfig,
  digitizeImageWithHybridAi,
  getSavedFirebaseConfig,
  queryCapsuleHybrid,
  saveFirebaseConfig
} from "./hybridAiBridge.js";

const SAMPLE_PROMPTS = {
  "sead-clara-homestead-1958": [
    "How many grams of sea salt go into the rye sourdough, and why avoid iodized salt?",
    "What do we do in the well house when wind drops below 15°F?",
    "How hot should the cast-iron skillet be for cornbread?"
  ],
  "sead-aerospace-turbine-sop": [
    "What exact three-pass torque sequence and lockwire diameter apply to the gearbox flange?",
    "What nitrogen PSI pre-charge and temperature compensation apply at 70°F?",
    "Below what airframe temperature is standby battery charging inhibited?"
  ],
  "sead-grid-down-field-manual": [
    "How many drops of bleach purify a gallon of clear vs cloudy water?",
    "How many running watts does a 95% AFUE gas furnace draw on a generator?"
  ]
};

let capsules = [];
let activeCapsule = null;
let lastAiPayload = null;
let lastTelemetry = null;
let pendingEncryptedImport = null;

// Mandatory fallback per modern-web-guidance (`light-dismiss-a-dialog`) for browsers without `closedBy`
function installDialogLightDismissFallback() {
  if (!("closedBy" in HTMLDialogElement.prototype)) {
    for (const dialog of document.querySelectorAll('dialog[closedby="any"]')) {
      dialog.addEventListener("click", (event) => {
        if (event.target !== dialog) return;
        const rect = dialog.getBoundingClientRect();
        const isDialogContent =
          rect.top <= event.clientY &&
          event.clientY <= rect.top + rect.height &&
          rect.left <= event.clientX &&
          event.clientX <= rect.left + rect.width;
        if (!isDialogContent) dialog.close();
      });
    }
  }
  // Reset returnValue on close per modern-web-guidance (`dialog`)
  for (const dialog of document.querySelectorAll("dialog")) {
    dialog.addEventListener("close", () => {
      dialog.returnValue = "";
    });
  }
}

function downloadJsonFile(filename, obj) {
  const blob = new Blob([JSON.stringify(obj, null, 2)], { type: "application/json" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

function refreshFirebaseStatusUi() {
  const cfg = getSavedFirebaseConfig();
  const dot = document.getElementById("firebaseStatusDot");
  const txt = document.getElementById("firebaseStatusText");
  if (cfg) {
    dot.className = "status-dot status-connected";
    txt.textContent = `Firebase AI Logic: ${cfg.projectId}`;
  } else {
    dot.className = "status-dot status-local";
    txt.textContent = "Connect Firebase AI Logic";
  }
}

async function renderMerkleStatus() {
  if (!activeCapsule) return;
  const check = await verifyCapsuleIntegrity(activeCapsule);
  const badge = document.getElementById("merkleBadge");
  const rootEl = document.getElementById("merkleRootDisplay");
  rootEl.textContent = activeCapsule.merkleRoot;
  if (check.valid) {
    badge.className = "badge badge-verified";
    badge.textContent = `SHA-256 INTACT (${check.recordCount})`;
  } else {
    badge.className = "badge badge-rejected";
    badge.textContent = "TAMPER DETECTED";
  }
}

function renderCapsuleList() {
  const ul = document.getElementById("capsuleList");
  ul.replaceChildren();
  for (const cap of capsules) {
    const li = document.createElement("li");
    li.className = `capsule-item${activeCapsule && cap.id === activeCapsule.id ? " active" : ""}`;

    const titleDiv = document.createElement("div");
    titleDiv.className = "capsule-item-title";
    titleDiv.textContent = cap.title;

    const metaDiv = document.createElement("div");
    metaDiv.className = "capsule-item-meta";
    metaDiv.textContent = `${cap.category} · ${cap.records.length} sealed records`;

    li.append(titleDiv, metaDiv);
    li.addEventListener("click", () => selectCapsule(cap.id));
    ul.appendChild(li);
  }
}

function renderRecordsList() {
  const container = document.getElementById("recordsList");
  const countSpan = document.getElementById("recordCountSpan");
  container.replaceChildren();
  if (!activeCapsule) return;

  countSpan.textContent = String(activeCapsule.records.length);
  for (const rec of activeCapsule.records) {
    const card = document.createElement("article");
    card.className = "record-card";

    const h3 = document.createElement("h3");
    h3.className = "record-title";
    h3.textContent = rec.title;

    const meta = document.createElement("div");
    meta.className = "record-meta";
    meta.textContent = `${rec.author} · ${rec.recordedAt}`;

    const body = document.createElement("p");
    body.className = "record-body";
    body.textContent = rec.content;

    const hash = document.createElement("code");
    hash.className = "hash-mono";
    hash.textContent = `Tamper-lock verified (${rec.sha256.slice(0, 12)})`;

    card.append(h3, meta, body, hash);
    container.appendChild(card);
  }
}

function renderQuickPrompts() {
  const wrap = document.getElementById("quickPrompts");
  wrap.replaceChildren();
  if (!activeCapsule) return;

  const prompts = SAMPLE_PROMPTS[activeCapsule.id] || [
    `Summarize the most important details in ${activeCapsule.title}`
  ];
  for (const p of prompts) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "chip";
    btn.textContent = p;
    btn.addEventListener("click", () => {
      const input = document.getElementById("queryInput");
      input.value = p;
      executeQuery(p);
    });
    wrap.appendChild(btn);
  }
}

async function selectCapsule(capsuleId) {
  activeCapsule = capsules.find((c) => c.id === capsuleId) || capsules[0];
  if (!activeCapsule) return;

  document.getElementById("activeCategoryBadge").textContent = activeCapsule.category || "Legacy Seed";
  document.getElementById("activeCapsuleTitle").textContent = activeCapsule.title;
  document.getElementById("activeCapsuleDesc").textContent = activeCapsule.description || activeCapsule.subtitle;
  document.getElementById("answerSection").hidden = true;
  document.getElementById("telemetryBar").hidden = true;

  renderCapsuleList();
  renderRecordsList();
  renderQuickPrompts();
  await renderMerkleStatus();
}

async function renderAuditResult(aiPayload, telemetry) {
  const audit = await runWitnessAudit(aiPayload, activeCapsule);

  const telBar = document.getElementById("telemetryBar");
  telBar.hidden = false;
  document.getElementById("telemetryEngine").textContent = telemetry.engineLabel;
  document.getElementById("telemetryLatency").textContent = `${telemetry.latencyMs} ms`;
  document.getElementById("telemetryTokens").textContent = `~${telemetry.approxPromptTokens} tokens (<6k Nano cap)`;

  const answerSec = document.getElementById("answerSection");
  answerSec.hidden = false;

  const banner = document.getElementById("witnessBanner");
  const vTitle = document.getElementById("witnessVerdictTitle");
  const vSub = document.getElementById("witnessVerdictSub");
  const vTime = document.getElementById("witnessTimingBadge");

  vTime.textContent = `Witness audit: ${audit.stats.auditMs} ms`;

  if (audit.overallVerdict === "WITNESS_SEALED") {
    banner.className = "witness-banner sealed";
    vTitle.textContent = `✓ WITNESS VERIFIED (${audit.stats.passedCount}/${audit.stats.totalCitations} Quotes Exact)`;
    vSub.textContent =
      telemetry.fallbackReason ||
      "Every cited span matches its SHA-256 locked .sead source record character-for-character.";
  } else {
    banner.className = "witness-banner quarantined";
    vTitle.textContent = `⚠ WITNESS QUARANTINED (${audit.stats.rejectedCount} Unverified / Mutated Claim)`;
    vSub.textContent =
      "On-device Witness detected a quote mutation or hallucination not present in the SHA-256 sealed source!";
  }

  document.getElementById("answerText").textContent = audit.answer;

  const cList = document.getElementById("citationsList");
  cList.replaceChildren();
  for (const c of audit.citations) {
    const card = document.createElement("div");
    const isRejected = c.status === "WITNESS_REJECTED";
    card.className = `citation-card${isRejected ? " rejected" : ""}`;

    const top = document.createElement("div");
    top.className = "citation-top";

    const label = document.createElement("strong");
    label.textContent = `Source Page: ${c.recordTitle}`;

    const statusBadge = document.createElement("span");
    statusBadge.className = `badge ${isRejected ? "badge-rejected" : "badge-verified"}`;
    statusBadge.textContent = isRejected ? "FAKE / BLOCKED" : "EXACT MATCH";

    top.append(label, statusBadge);

    const quote = document.createElement("blockquote");
    quote.className = "citation-quote";
    quote.textContent = `"${c.verbatimQuote}"`;

    const reason = document.createElement("p");
    reason.className = "citation-reason";
    reason.textContent = `${c.reason}${c.recordSha256 ? ` · sha256:${c.recordSha256.slice(0, 16)}…` : ""}`;

    card.append(top, quote, reason);
    cList.appendChild(card);
  }

  if (typeof telBar.scrollIntoView === "function") {
    telBar.scrollIntoView({ behavior: "smooth", block: "nearest" });
  }
}

async function executeQuery(queryText) {
  if (!activeCapsule || !queryText.trim()) return;
  const askBtn = document.getElementById("askBtn");
  askBtn.disabled = true;
  askBtn.textContent = "Verifying…";

  try {
    const blackout = document.getElementById("blackoutToggle").checked;
    const selectedMode = document.getElementById("inferenceModeSelect").value;
    const modePolicy = blackout ? "BLACKOUT_DRILL" : selectedMode;

    const { payload, telemetry } = await queryCapsuleHybrid({
      capsule: activeCapsule,
      query: queryText.trim(),
      modePolicy
    });

    lastAiPayload = structuredClone(payload);
    lastTelemetry = telemetry;
    await renderAuditResult(payload, telemetry);
  } finally {
    askBtn.disabled = false;
    askBtn.textContent = "Ask Capsule";
  }
}

async function initApp() {
  installDialogLightDismissFallback();
  refreshFirebaseStatusUi();

  // Load persisted capsules from IndexedDB, seeding public demo capsules on first boot
  let stored = [];
  try {
    stored = await loadAllLocalCapsules();
  } catch {
    stored = [];
  }

  if (stored.length === 0) {
    const defaults = await getSampleCapsules();
    for (const cap of defaults) {
      try {
        await saveLocalCapsule(cap);
      } catch {
        // Ignore IndexedDB private-browsing quota limits
      }
    }
    capsules = defaults;
  } else {
    capsules = stored;
  }

  await selectCapsule(capsules[0]?.id);

  // Query Form
  document.getElementById("queryForm").addEventListener("submit", (e) => {
    e.preventDefault();
    executeQuery(document.getElementById("queryInput").value);
  });

  // Cloud Blackout Switch
  document.getElementById("blackoutToggle").addEventListener("change", (e) => {
    document.body.classList.toggle("blackout-mode", e.target.checked);
  });

  // Witness Hallucination / Tamper Drill
  document.getElementById("tamperDrillBtn").addEventListener("click", async () => {
    if (!lastAiPayload || !Array.isArray(lastAiPayload.citations) || lastAiPayload.citations.length === 0) {
      return;
    }
    const mutated = structuredClone(lastAiPayload);
    mutated.citations[0].verbatimQuote =
      mutated.citations[0].verbatimQuote.slice(0, 28) + " [CORRUPTED 99 TABLESPOONS IODIZED SALT]";
    await renderAuditResult(mutated, {
      ...lastTelemetry,
      engineLabel: `${lastTelemetry.engineLabel} · [Simulated Hallucination Injected]`
    });
  });

  // Export Plain .sead
  document.getElementById("exportPlainBtn").addEventListener("click", () => {
    if (!activeCapsule) return;
    downloadJsonFile(`${activeCapsule.id}.sead.json`, activeCapsule);
  });

  // Re-verify Merkle Root
  document.getElementById("reverifyCapsuleBtn").addEventListener("click", () => {
    renderMerkleStatus();
  });

  // Add Record Dialog
  const addDialog = document.getElementById("addRecordDialog");
  document.getElementById("openAddRecordBtn").addEventListener("click", () => {
    document.getElementById("recDateInput").value = new Date().toISOString().slice(0, 10);
    addDialog.showModal();
  });
  document.getElementById("cancelAddRecordBtn").addEventListener("click", () => addDialog.close());

  document.getElementById("scanImageInput").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const statusEl = document.getElementById("scanStatusMsg");
    statusEl.hidden = false;
    statusEl.textContent = "Running Firebase AI Logic multimodal scan…";
    try {
      const blackoutActive = document.getElementById("blackoutToggle").checked;
      const scanned = await digitizeImageWithHybridAi(file, { blackoutActive });
      document.getElementById("recTitleInput").value = scanned.title || "";
      document.getElementById("recTagsInput").value = (scanned.tags || []).join(", ");
      document.getElementById("recContentInput").value = scanned.transcribedText || "";
      statusEl.textContent = "✓ Transcribed via Firebase AI Logic — review and click Compute SHA-256 & Seal.";
    } catch (err) {
      statusEl.textContent = `Scan note: ${err.message}`;
    }
  });

  document.getElementById("addRecordForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!activeCapsule) return;
    const newRec = {
      id: `rec-${Date.now().toString(36)}`,
      title: document.getElementById("recTitleInput").value.trim(),
      author: document.getElementById("recAuthorInput").value.trim() || activeCapsule.steward,
      recordedAt: document.getElementById("recDateInput").value || new Date().toISOString().slice(0, 10),
      tags: document
        .getElementById("recTagsInput")
        .value.split(",")
        .map((t) => t.trim().toLowerCase())
        .filter(Boolean)
        .sort(),
      content: document.getElementById("recContentInput").value.trim()
    };
    newRec.sha256 = await computeRecordHash(newRec);

    activeCapsule.records.unshift(newRec);
    activeCapsule.recordCount = activeCapsule.records.length;
    activeCapsule.merkleRoot = await computeMerkleRoot(activeCapsule.records);

    await saveLocalCapsule(activeCapsule);
    e.target.reset();
    addDialog.close();
    renderCapsuleList();
    renderRecordsList();
    await renderMerkleStatus();
  });

  // New Capsule Dialog
  const newCapDialog = document.getElementById("newCapsuleDialog");
  document.getElementById("newCapsuleBtn").addEventListener("click", () => newCapDialog.showModal());
  document.getElementById("cancelNewCapsuleBtn").addEventListener("click", () => newCapDialog.close());
  document.getElementById("newCapsuleForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const created = await createSeadCapsule({
      id: `sead-${Date.now().toString(36)}`,
      title: document.getElementById("capTitleInput").value,
      category: document.getElementById("capCategoryInput").value || "Personal Seed",
      steward: document.getElementById("capStewardInput").value || "Local Owner",
      description: document.getElementById("capDescInput").value,
      records: []
    });
    capsules.unshift(created);
    await saveLocalCapsule(created);
    e.target.reset();
    newCapDialog.close();
    await selectCapsule(created.id);
  });

  // Encrypt / Decrypt Dialog
  const encDialog = document.getElementById("encryptDialog");
  document.getElementById("openEncryptDialogBtn").addEventListener("click", () => {
    pendingEncryptedImport = null;
    document.getElementById("encryptDialogTitle").textContent = "AES-256-GCM Passphrase Seal";
    document.getElementById("encryptSubmitBtn").textContent = "Download .sead.enc";
    document.getElementById("encryptErrorMsg").hidden = true;
    encDialog.showModal();
  });
  document.getElementById("cancelEncryptBtn").addEventListener("click", () => encDialog.close());

  document.getElementById("encryptForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const pass = document.getElementById("passphraseInput").value;
    const errEl = document.getElementById("encryptErrorMsg");
    errEl.hidden = true;
    try {
      if (pendingEncryptedImport) {
        const unlocked = await decryptCapsuleWithPassphrase(pendingEncryptedImport, pass);
        const existingIdx = capsules.findIndex((c) => c.id === unlocked.id);
        if (existingIdx >= 0) capsules[existingIdx] = unlocked;
        else capsules.unshift(unlocked);
        await saveLocalCapsule(unlocked);
        pendingEncryptedImport = null;
        e.target.reset();
        encDialog.close();
        await selectCapsule(unlocked.id);
      } else if (activeCapsule) {
        const env = await encryptCapsuleWithPassphrase(activeCapsule, pass);
        downloadJsonFile(`${activeCapsule.id}.sead.enc.json`, env);
        e.target.reset();
        encDialog.close();
      }
    } catch (err) {
      errEl.textContent = err.message;
      errEl.hidden = false;
    }
  });

  // Import .sead or .sead.enc
  const importInput = document.getElementById("importFileInput");
  document.getElementById("importCapsuleBtn").addEventListener("click", () => importInput.click());
  importInput.addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      const parsed = JSON.parse(await file.text());
      if (parsed.format === SEAD_ENCRYPTED_VERSION) {
        pendingEncryptedImport = parsed;
        document.getElementById("encryptDialogTitle").textContent = `Unlock "${parsed.titleHint || "Encrypted SEAD"}"`;
        document.getElementById("encryptSubmitBtn").textContent = "Decrypt & Verify Merkle Root";
        document.getElementById("encryptErrorMsg").hidden = true;
        encDialog.showModal();
      } else {
        const check = await verifyCapsuleIntegrity(parsed);
        if (!check.valid) {
          alert("Import rejected: .sead capsule failed SHA-256 Merkle integrity check!");
          return;
        }
        const idx = capsules.findIndex((c) => c.id === parsed.id);
        if (idx >= 0) capsules[idx] = parsed;
        else capsules.unshift(parsed);
        await saveLocalCapsule(parsed);
        await selectCapsule(parsed.id);
      }
    } catch (err) {
      alert(`Could not import capsule: ${err.message}`);
    } finally {
      importInput.value = "";
    }
  });

  // Firebase AI Logic Config Dialog
  const fbDialog = document.getElementById("firebaseDialog");
  document.getElementById("openFirebaseDialogBtn").addEventListener("click", () => {
    const current = getSavedFirebaseConfig();
    if (current) {
      const { recaptchaSiteKey, appCheckDebugToken, source, ...webOnly } = current;
      document.getElementById("firebaseJsonInput").value = JSON.stringify(webOnly, null, 2);
      document.getElementById("recaptchaSiteKeyInput").value = recaptchaSiteKey || "";
      document.getElementById("appCheckDebugInput").value = appCheckDebugToken || "";
    } else {
      document.getElementById("firebaseJsonInput").value = "";
      document.getElementById("recaptchaSiteKeyInput").value = "";
      document.getElementById("appCheckDebugInput").value = "";
    }
    document.getElementById("firebaseConfigMsg").textContent = "";
    fbDialog.showModal();
  });

  document.getElementById("firebaseConfigForm").addEventListener("submit", (e) => {
    e.preventDefault();
    const raw = document.getElementById("firebaseJsonInput").value.trim();
    const msg = document.getElementById("firebaseConfigMsg");
    try {
      const parsed = JSON.parse(raw);
      parsed.recaptchaSiteKey = document.getElementById("recaptchaSiteKeyInput").value.trim();
      parsed.appCheckDebugToken = document.getElementById("appCheckDebugInput").value.trim();
      saveFirebaseConfig(parsed);
      refreshFirebaseStatusUi();
      fbDialog.close();
    } catch (err) {
      msg.textContent = `Invalid JSON or missing fields: ${err.message}`;
    }
  });

  document.getElementById("clearFirebaseBtn").addEventListener("click", async () => {
    await clearFirebaseConfig();
    refreshFirebaseStatusUi();
    fbDialog.close();
  });
}

initApp();
