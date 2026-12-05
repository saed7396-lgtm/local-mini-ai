package com.example.documents

data class DocumentChunk(
  val sourceName: String,
  val index: Int,
  val content: String,
)

/**
 * Splits large extracted documents into overlapping chunks and retrieves only the most relevant
 * excerpts for a user query so local context limits are respected.
 */
object DocumentChunkRetriever {

  fun chunkText(
    sourceName: String,
    text: String,
    chunkSize: Int = 900,
    overlap: Int = 120,
  ): List<DocumentChunk> {
    val normalized = text.trim()
    if (normalized.isEmpty()) return emptyList()
    if (normalized.length <= chunkSize) {
      return listOf(DocumentChunk(sourceName = sourceName, index = 0, content = normalized))
    }

    val chunks = mutableListOf<DocumentChunk>()
    var start = 0
    var idx = 0
    val step = (chunkSize - overlap).coerceAtLeast(100)
    while (start < normalized.length) {
      val end = (start + chunkSize).coerceAtMost(normalized.length)
      chunks.add(
        DocumentChunk(
          sourceName = sourceName,
          index = idx++,
          content = normalized.substring(start, end).trim(),
        )
      )
      if (end >= normalized.length) break
      start += step
    }
    return chunks
  }

  fun retrieveTopChunks(
    chunks: List<DocumentChunk>,
    query: String,
    maxChunks: Int = 4,
    maxTotalChars: Int = 3200,
  ): List<DocumentChunk> {
    if (chunks.isEmpty()) return emptyList()
    val queryTerms =
      query
        .lowercase()
        .split(Regex("[^a-z0-9_]+"))
        .filter { it.length > 2 }
        .toSet()

    val scored =
      if (queryTerms.isEmpty()) {
        chunks.mapIndexed { idx, c -> c to (chunks.size - idx).toDouble() }
      } else {
        chunks.map { chunk ->
          val lower = chunk.content.lowercase()
          val score =
            queryTerms.sumOf { term ->
              val occurrences = Regex.escape(term).toRegex().findAll(lower).count()
              if (occurrences > 0) 1.0 + kotlin.math.ln(1.0 + occurrences) else 0.0
            }
          chunk to score
        }
      }

    val ordered =
      scored
        .sortedWith(compareByDescending<Pair<DocumentChunk, Double>> { it.second }.thenBy { it.first.index })
        .map { it.first }

    val selected = mutableListOf<DocumentChunk>()
    var totalChars = 0
    for (chunk in ordered) {
      if (selected.size >= maxChunks) break
      if (totalChars + chunk.content.length > maxTotalChars && selected.isNotEmpty()) break
      selected.add(chunk)
      totalChars += chunk.content.length
    }
    return selected.sortedBy { it.index }
  }
}
