package org.seads.capsules.core

import kotlin.math.ln

/**
 * Zero-dependency on-device Okapi BM25 context pruner and deterministic offline lookup.
 *
 * 1. Keeps single-turn prompts strictly under Android AICore's 4,000-token ceiling.
 * 2. Provides an explicitly labeled non-generative verbatim sentence lookup when both
 *    cloud connectivity and AICore Gemini Nano are unavailable.
 */
object LocalBm25Search {
  private val stopWords = setOf(
    "a", "an", "and", "are", "as", "at", "be", "by", "can", "did", "do", "does",
    "for", "from", "had", "has", "have", "how", "i", "in", "into", "is", "it",
    "its", "me", "my", "of", "on", "or", "our", "should", "so", "tell", "that",
    "the", "their", "them", "then", "there", "these", "they", "this", "to", "was",
    "we", "were", "what", "when", "where", "which", "who", "why", "with", "you", "your",
  )

  private val nonWordRegex = Regex("[^a-z0-9\\s'-]")
  private val whitespaceRegex = Regex("\\s+")
  private val edgeQuoteRegex = Regex("^'+|'+$")
  private val sentenceSplitRegex = Regex("(?<=[.!?])\\s+|\\n+")

  data class RankedRecord(
    val record: SeadRecord,
    val score: Double,
    val matchedTerms: List<String>,
  )

  fun tokenize(text: String): List<String> {
    return text
      .lowercase()
      .replace(nonWordRegex, " ")
      .split(whitespaceRegex)
      .map { it.replace(edgeQuoteRegex, "") }
      .filter { it.length > 1 && it !in stopWords }
  }

  private fun stemLight(token: String): String = when {
    token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
    token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
    token.length > 4 && token.endsWith("es") -> token.dropLast(2)
    token.length > 3 && token.endsWith("s") -> token.dropLast(1)
    else -> token
  }

  fun rankCapsuleRecords(capsule: SeadCapsule, query: String, topK: Int = 4): List<RankedRecord> {
    val records = capsule.records
    if (records.isEmpty()) return emptyList()

    val queryStems = tokenize(query).map(::stemLight).distinct()
    if (queryStems.isEmpty()) {
      return records.take(topK).mapIndexed { idx, rec ->
        RankedRecord(rec, 1.0 - idx * 0.05, emptyList())
      }
    }

    data class DocStats(val record: SeadRecord, val length: Int, val freq: Map<String, Int>)

    val docs = records.map { rec ->
      val titleTokens = tokenize(rec.title).map(::stemLight)
      val tagTokens = rec.tags.flatMap(::tokenize).map(::stemLight)
      val bodyTokens = tokenize(rec.content).map(::stemLight)
      val allTokens = titleTokens + titleTokens + tagTokens + tagTokens + bodyTokens
      val freq = HashMap<String, Int>()
      for (tok in allTokens) {
        freq[tok] = (freq[tok] ?: 0) + 1
      }
      DocStats(rec, allTokens.size.coerceAtLeast(1), freq)
    }

    val avgDocLen = docs.sumOf { it.length }.toDouble() / docs.size
    val docFreq = queryStems.associateWith { q -> docs.count { q in it.freq } }

    val k1 = 1.5
    val b = 0.75
    val n = docs.size.toDouble()

    val scored = docs.map { d ->
      var score = 0.0
      val matched = mutableListOf<String>()
      for (q in queryStems) {
        val tf = d.freq[q] ?: 0
        if (tf == 0) continue
        matched.add(q)
        val df = (docFreq[q] ?: 0).toDouble()
        val idf = ln(1.0 + (n - df + 0.5) / (df + 0.5))
        val denom = tf + k1 * (1.0 - b + b * (d.length / avgDocLen))
        score += idf * ((tf * (k1 + 1.0)) / denom)
      }
      RankedRecord(d.record, score, matched)
    }.sortedByDescending { it.score }

    val nonZero = scored.filter { it.score > 0.0 }
    return (if (nonZero.isNotEmpty()) nonZero else scored).take(topK)
  }

  fun extractBestSentence(content: String, query: String): String {
    val sentences = content
      .split(sentenceSplitRegex)
      .map { it.trim() }
      .filter { it.length >= 12 }

    if (sentences.isEmpty()) return content.trim().take(220)
    val qStems = tokenize(query).map(::stemLight).toSet()
    if (qStems.isEmpty()) return sentences.first()

    var best = sentences.first()
    var bestHits = -1
    for (sentence in sentences) {
      val hits = tokenize(sentence).map(::stemLight).count { it in qStems }
      if (hits > bestHits) {
        bestHits = hits
        best = sentence
      }
    }
    return best
  }

  /**
   * Non-generative deterministic verbatim lookup when both Cloud and AICore Nano are unavailable.
   */
  fun synthesizeOfflineCapsuleAnswer(capsule: SeadCapsule, query: String): AiResponsePayload {
    val hits = rankCapsuleRecords(capsule, query, topK = 3)
    if (hits.isEmpty()) {
      return AiResponsePayload(
        answer = "This capsule contains no records yet. Add or scan a memory entry to seal and query it offline.",
        citations = emptyList(),
      )
    }

    val citations = hits.map { hit ->
      AiCitation(
        recordId = hit.record.id,
        claim = "From \"${hit.record.title}\" (${hit.record.recordedAt}, ${hit.record.author})",
        verbatimQuote = extractBestSentence(hit.record.content, query),
      )
    }

    val lead = citations.first()
    val answer = if (citations.size == 1) {
      "Anchored locally in \"${hits[0].record.title}\": ${lead.verbatimQuote}"
    } else {
      "Anchored across ${citations.size} sealed records in \"${capsule.title}\". " +
        "Primary witness (${hits[0].record.title}): ${lead.verbatimQuote} " +
        "Supporting context (${hits[1].record.title}): ${citations[1].verbatimQuote}"
    }

    return AiResponsePayload(answer = answer, citations = citations)
  }
}
