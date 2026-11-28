/**
 * SEADs Cryptographic Capsule Engine (SEAD-CAPSULE/1.0)
 *
 * Implements user-owned, un-wipeable portable memory capsules with:
 * - Deterministic canonical SHA-256 record digests via WebCrypto (`crypto.subtle`)
 * - Pairwise SHA-256 Merkle Root over sorted record hashes
 * - Optional client-side AES-256-GCM + PBKDF2-SHA256 passphrase sealing (`.sead.enc`)
 */

const encoder = new TextEncoder();
const decoder = new TextDecoder();

export const SEAD_FORMAT_VERSION = "SEAD-CAPSULE/1.0";
export const SEAD_ENCRYPTED_VERSION = "SEAD-ENCRYPTED/1.0";

function bytesToHex(bytes) {
  return Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, "0")).join("");
}

function bytesToBase64(bytes) {
  const arr = new Uint8Array(bytes);
  if (typeof Buffer !== "undefined") {
    return Buffer.from(arr).toString("base64");
  }
  let bin = "";
  for (let i = 0; i < arr.length; i++) bin += String.fromCharCode(arr[i]);
  return btoa(bin);
}

function base64ToBytes(b64) {
  if (typeof Buffer !== "undefined") {
    return new Uint8Array(Buffer.from(b64, "base64"));
  }
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export async function sha256Hex(text) {
  const digest = await globalThis.crypto.subtle.digest("SHA-256", encoder.encode(String(text)));
  return bytesToHex(digest);
}

/**
 * Canonical string representation of a record so its SHA-256 is deterministic across platforms.
 */
export function canonicalRecordString(record) {
  const normalizedContent = String(record.content ?? "").replace(/\r\n/g, "\n").trim();
  const normalizedTitle = String(record.title ?? "").trim();
  const normalizedTags = Array.isArray(record.tags)
    ? [...record.tags].map((t) => String(t).trim().toLowerCase()).filter(Boolean).sort()
    : [];
  return JSON.stringify({
    id: String(record.id),
    title: normalizedTitle,
    author: String(record.author ?? "Unknown").trim(),
    recordedAt: String(record.recordedAt ?? ""),
    tags: normalizedTags,
    content: normalizedContent
  });
}

export async function computeRecordHash(record) {
  return sha256Hex(canonicalRecordString(record));
}

/**
 * Computes a deterministic pairwise SHA-256 Merkle root from record hashes sorted by record id.
 */
export async function computeMerkleRoot(records) {
  if (!Array.isArray(records) || records.length === 0) {
    return sha256Hex("SEAD_EMPTY_MERKLE_TREE");
  }
  const sorted = [...records].sort((a, b) => String(a.id).localeCompare(String(b.id)));
  let level = [];
  for (const rec of sorted) {
    const h = rec.sha256 || (await computeRecordHash(rec));
    level.push(`${rec.id}:${h}`);
  }
  level = await Promise.all(level.map((leaf) => sha256Hex(leaf)));

  while (level.length > 1) {
    const next = [];
    for (let i = 0; i < level.length; i += 2) {
      const left = level[i];
      const right = i + 1 < level.length ? level[i + 1] : left;
      next.push(await sha256Hex(`${left}:${right}`));
    }
    level = next;
  }
  return level[0];
}

/**
 * Seals an array of raw records + metadata into a verified SEAD-CAPSULE/1.0 object.
 */
export async function createSeadCapsule({ id, title, subtitle, steward, description, category, createdAt, records }) {
  const sealedRecords = [];
  for (const raw of records || []) {
    const clean = {
      id: String(raw.id || `rec-${sealedRecords.length + 1}`),
      title: String(raw.title || "Untitled Entry").trim(),
      author: String(raw.author || steward || "Capsule Steward").trim(),
      recordedAt: String(raw.recordedAt || new Date().toISOString().slice(0, 10)),
      tags: Array.isArray(raw.tags)
        ? [...new Set(raw.tags.map((t) => String(t).trim().toLowerCase()).filter(Boolean))].sort()
        : [],
      content: String(raw.content || "").replace(/\r\n/g, "\n").trim()
    };
    clean.sha256 = await computeRecordHash(clean);
    sealedRecords.push(clean);
  }

  const merkleRoot = await computeMerkleRoot(sealedRecords);
  return {
    format: SEAD_FORMAT_VERSION,
    id: String(id || `sead-${Date.now()}`),
    title: String(title || "Untitled SEAD Capsule").trim(),
    subtitle: String(subtitle || "").trim(),
    steward: String(steward || "Local Sovereign Owner").trim(),
    category: String(category || "heritage").trim(),
    description: String(description || "").trim(),
    createdAt: createdAt || new Date().toISOString(),
    recordCount: sealedRecords.length,
    merkleRoot,
    records: sealedRecords
  };
}

/**
 * Audits every record hash and the capsule Merkle root on-device.
 */
export async function verifyCapsuleIntegrity(capsule) {
  if (!capsule || capsule.format !== SEAD_FORMAT_VERSION || !Array.isArray(capsule.records)) {
    return {
      valid: false,
      merkleMatch: false,
      expectedMerkleRoot: capsule?.merkleRoot || null,
      actualMerkleRoot: null,
      tamperedRecordIds: [],
      error: "Invalid or unsupported .sead capsule format"
    };
  }

  const tamperedRecordIds = [];
  const recomputedRecords = [];

  for (const rec of capsule.records) {
    const actualHash = await computeRecordHash(rec);
    if (actualHash !== rec.sha256) {
      tamperedRecordIds.push(rec.id);
    }
    recomputedRecords.push({ ...rec, sha256: actualHash });
  }

  const actualMerkleRoot = await computeMerkleRoot(recomputedRecords);
  const merkleMatch = actualMerkleRoot === capsule.merkleRoot && tamperedRecordIds.length === 0;

  return {
    valid: merkleMatch,
    merkleMatch,
    expectedMerkleRoot: capsule.merkleRoot,
    actualMerkleRoot,
    tamperedRecordIds,
    recordCount: capsule.records.length
  };
}

async function deriveAesKey(passphrase, saltBytes) {
  const baseKey = await globalThis.crypto.subtle.importKey(
    "raw",
    encoder.encode(String(passphrase)),
    "PBKDF2",
    false,
    ["deriveKey"]
  );
  return globalThis.crypto.subtle.deriveKey(
    {
      name: "PBKDF2",
      salt: saltBytes,
      iterations: 250000,
      hash: "SHA-256"
    },
    baseKey,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"]
  );
}

/**
 * Encrypts a SEAD capsule client-side with AES-256-GCM + PBKDF2-SHA256.
 */
export async function encryptCapsuleWithPassphrase(capsule, passphrase) {
  if (!passphrase || String(passphrase).length < 4) {
    throw new Error("Passphrase must be at least 4 characters.");
  }
  const salt = globalThis.crypto.getRandomValues(new Uint8Array(16));
  const iv = globalThis.crypto.getRandomValues(new Uint8Array(12));
  const key = await deriveAesKey(passphrase, salt);
  const plaintext = encoder.encode(JSON.stringify(capsule));
  const ciphertext = await globalThis.crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, plaintext);

  return {
    format: SEAD_ENCRYPTED_VERSION,
    kdf: "PBKDF2-SHA256-250000",
    cipher: "AES-256-GCM",
    titleHint: capsule.title,
    merkleRootHint: capsule.merkleRoot,
    salt: bytesToBase64(salt),
    iv: bytesToBase64(iv),
    ciphertext: bytesToBase64(ciphertext)
  };
}

/**
 * Decrypts an AES-256-GCM encrypted SEAD capsule and immediately verifies its SHA-256 Merkle root.
 */
export async function decryptCapsuleWithPassphrase(encryptedEnvelope, passphrase) {
  if (!encryptedEnvelope || encryptedEnvelope.format !== SEAD_ENCRYPTED_VERSION) {
    throw new Error("Not an encrypted SEAD envelope.");
  }
  const salt = base64ToBytes(encryptedEnvelope.salt);
  const iv = base64ToBytes(encryptedEnvelope.iv);
  const ciphertext = base64ToBytes(encryptedEnvelope.ciphertext);
  const key = await deriveAesKey(passphrase, salt);

  let decryptedBuffer;
  try {
    decryptedBuffer = await globalThis.crypto.subtle.decrypt({ name: "AES-GCM", iv }, key, ciphertext);
  } catch {
    throw new Error("Decryption failed: wrong passphrase or corrupted ciphertext.");
  }

  const capsule = JSON.parse(decoder.decode(decryptedBuffer));
  const integrity = await verifyCapsuleIntegrity(capsule);
  if (!integrity.valid) {
    throw new Error("Decrypted capsule failed SHA-256 Merkle integrity check.");
  }
  return capsule;
}
