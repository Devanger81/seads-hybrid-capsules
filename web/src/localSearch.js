/**
 * Zero-Dependency On-Device BM25 + Extractive Synthesis Engine
 *
 * Powers two critical layers:
 * 1. Context Window Pruning (<= 3,500 tokens) before invoking Firebase AI Logic
 *    `PREFER_ON_DEVICE` (which enforces a 6,000-token ceiling on Gemini Nano).
 * 2. 100% Air-Gapped / Offline Fallback Synthesis so a `.sead` capsule remains
 *    searchable and answer-capable even with Wi-Fi unplugged and zero cloud access.
 */

const STOP_WORDS = new Set([
  "a", "an", "and", "are", "as", "at", "be", "by", "can", "did", "do", "does",
  "for", "from", "had", "has", "have", "how", "i", "in", "into", "is", "it",
  "its", "me", "my", "of", "on", "or", "our", "should", "so", "tell", "that",
  "the", "their", "them", "then", "there", "these", "they", "this", "to", "was",
  "we", "were", "what", "when", "where", "which", "who", "why", "with", "you", "your"
]);

export function tokenize(text) {
  return String(text || "")
    .toLowerCase()
    .replace(/[^a-z0-9\s'-]/g, " ")
    .split(/\s+/)
    .map((t) => t.replace(/^'+|'+$/g, ""))
    .filter((t) => t.length > 1 && !STOP_WORDS.has(t));
}

function stemLight(token) {
  if (token.length > 5 && token.endsWith("ing")) return token.slice(0, -3);
  if (token.length > 4 && token.endsWith("ed")) return token.slice(0, -2);
  if (token.length > 4 && token.endsWith("es")) return token.slice(0, -2);
  if (token.length > 3 && token.endsWith("s")) return token.slice(0, -1);
  return token;
}

/**
 * Ranks capsule records against a natural-language query using Okapi BM25 + title/tag boosts.
 */
export function rankCapsuleRecords(capsule, query, topK = 4) {
  const records = capsule?.records || [];
  if (records.length === 0) return [];

  const rawQueryTokens = tokenize(query);
  const queryStems = [...new Set(rawQueryTokens.map(stemLight))];

  if (queryStems.length === 0) {
    return records.slice(0, topK).map((record, idx) => ({
      record,
      score: Number((1 - idx * 0.05).toFixed(3)),
      matchedTerms: []
    }));
  }

  const docs = records.map((record) => {
    const titleTokens = tokenize(record.title).map(stemLight);
    const tagTokens = (record.tags || []).flatMap((t) => tokenize(t)).map(stemLight);
    const bodyTokens = tokenize(record.content).map(stemLight);
    const allTokens = [...titleTokens, ...titleTokens, ...tagTokens, ...tagTokens, ...bodyTokens];
    const freq = new Map();
    for (const tok of allTokens) {
      freq.set(tok, (freq.get(tok) || 0) + 1);
    }
    return { record, length: allTokens.length || 1, freq };
  });

  const avgDocLen = docs.reduce((acc, d) => acc + d.length, 0) / docs.length;
  const docFreq = new Map();
  for (const q of queryStems) {
    let df = 0;
    for (const d of docs) {
      if (d.freq.has(q)) df += 1;
    }
    docFreq.set(q, df);
  }

  const k1 = 1.5;
  const b = 0.75;
  const N = docs.length;

  const scored = docs.map((d) => {
    let score = 0;
    const matchedTerms = [];
    for (const q of queryStems) {
      const tf = d.freq.get(q) || 0;
      if (tf === 0) continue;
      matchedTerms.push(q);
      const df = docFreq.get(q) || 0;
      const idf = Math.log(1 + (N - df + 0.5) / (df + 0.5));
      const denom = tf + k1 * (1 - b + b * (d.length / avgDocLen));
      score += idf * ((tf * (k1 + 1)) / denom);
    }
    return { record: d.record, score: Number(score.toFixed(4)), matchedTerms };
  });

  scored.sort((a, b) => b.score - a.score);
  const nonZero = scored.filter((s) => s.score > 0);
  return (nonZero.length > 0 ? nonZero : scored).slice(0, topK);
}

/**
 * Extracts the highest-scoring verbatim sentence from a record for deterministic offline grounding.
 */
export function extractBestSentence(content, query) {
  const sentences = String(content || "")
    .split(/(?<=[.!?])\s+|\n+/)
    .map((s) => s.trim())
    .filter((s) => s.length >= 12);

  if (sentences.length === 0) {
    return String(content || "").trim().slice(0, 220);
  }

  const qStems = new Set(tokenize(query).map(stemLight));
  if (qStems.size === 0) return sentences[0];

  let best = sentences[0];
  let bestHits = -1;
  for (const sentence of sentences) {
    const sTokens = tokenize(sentence).map(stemLight);
    let hits = 0;
    for (const tok of sTokens) {
      if (qStems.has(tok)) hits += 1;
    }
    if (hits > bestHits) {
      bestHits = hits;
      best = sentence;
    }
  }
  return best;
}

/**
 * Generates a 100% deterministic, zero-network grounded response directly from the `.sead` capsule.
 * Ensures the capsule always answers truthfully even when both Cloud and Chrome Nano are unavailable.
 */
export function synthesizeOfflineCapsuleAnswer(capsule, query) {
  const hits = rankCapsuleRecords(capsule, query, 3);
  if (hits.length === 0) {
    return {
      answer: "This capsule contains no records yet. Add a memory entry to seal and query it offline.",
      citations: []
    };
  }

  const citations = hits.map(({ record }) => {
    const verbatimQuote = extractBestSentence(record.content, query);
    return {
      recordId: record.id,
      claim: `From "${record.title}" (${record.recordedAt}, ${record.author})`,
      verbatimQuote
    };
  });

  const lead = citations[0];
  const answer =
    citations.length === 1
      ? `Anchored locally in "${hits[0].record.title}": ${lead.verbatimQuote}`
      : `Anchored across ${citations.length} sealed records in "${capsule.title}". Primary witness (${hits[0].record.title}): ${lead.verbatimQuote} Supporting context (${hits[1].record.title}): ${citations[1].verbatimQuote}`;

  return { answer, citations };
}
