package com.example.network

import com.example.agent.safety.InputSanitizer
import kotlinx.serialization.Serializable
import java.net.URI

@Serializable
data class ExtractedWebLink(
  val text: String,
  val url: String,
)

@Serializable
data class ExtractedWebPage(
  val url: String,
  val title: String,
  val description: String,
  val textContent: String,
  val links: List<ExtractedWebLink>,
)

/**
 * Extracts readable text, metadata, and safe links from untrusted HTML documents
 * while stripping scripts, styles, hidden tags, and prompt-injection tokens.
 */
object HtmlContentExtractor {

  private val COMMENT_REGEX = Regex("<!--.*?-->", setOf(RegexOption.DOT_MATCHES_ALL))
  private val STRIP_BLOCK_TAGS =
    Regex("<(script|style|noscript|svg|iframe|object|embed|template)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val TITLE_REGEX = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val META_DESC_REGEX =
    Regex("<meta[^>]+name=[\"']description[\"'][^>]+content=[\"'](.*?)[\"'][^>]*>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val LINK_REGEX =
    Regex("<a\\s+[^>]*href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
  private val BLOCK_BREAK_REGEX =
    Regex("</?(p|div|section|article|main|header|footer|h[1-6]|li|tr|br|hr|blockquote|pre|td|th)[^>]*>", RegexOption.IGNORE_CASE)
  private val ANY_TAG_REGEX = Regex("<[^>]+>")
  private val NUMERIC_ENTITY_REGEX = Regex("&#(\\d+);")
  private val HEX_ENTITY_REGEX = Regex("&#x([0-9a-fA-F]+);")

  fun extract(baseUrl: String, html: String, maxChars: Int = 8000): ExtractedWebPage {
    val cleanHtml = html.replace(COMMENT_REGEX, " ").replace(STRIP_BLOCK_TAGS, " ")
    val title =
      TITLE_REGEX.find(cleanHtml)?.groupValues?.getOrNull(1)
        ?.let { decodeEntities(it.replace(ANY_TAG_REGEX, " ")).trim() }
        .orEmpty()
    val description =
      META_DESC_REGEX.find(cleanHtml)?.groupValues?.getOrNull(1)
        ?.let { decodeEntities(it).trim() }
        .orEmpty()

    val baseUri = runCatching { URI(baseUrl) }.getOrNull()
    val links =
      LINK_REGEX.findAll(cleanHtml)
        .mapNotNull { match ->
          val rawHref = match.groupValues[1].trim()
          val anchorText = decodeEntities(match.groupValues[2].replace(ANY_TAG_REGEX, " "))
            .replace(Regex("\\s+"), " ")
            .trim()
          if (rawHref.startsWith("#") || rawHref.startsWith("javascript:", true) || rawHref.startsWith("mailto:", true)) {
            return@mapNotNull null
          }
          val resolved =
            runCatching { baseUri?.resolve(rawHref)?.toString() ?: rawHref }.getOrNull()
              ?: return@mapNotNull null
          if (InputSanitizer.validatePublicWebUrl(resolved).isFailure) return@mapNotNull null
          ExtractedWebLink(
            text = InputSanitizer.sanitizeUntrustedText(anchorText.ifBlank { resolved }, 120),
            url = resolved,
          )
        }
        .distinctBy { it.url }
        .take(25)
        .toList()

    val withBreaks = cleanHtml.replace(BLOCK_BREAK_REGEX, "\n")
    val stripped = withBreaks.replace(ANY_TAG_REGEX, " ")
    val decoded = decodeEntities(stripped)
    val collapsedLines =
      decoded
        .lines()
        .map { it.replace(Regex("[ \\t]+"), " ").trim() }
        .filter { it.isNotEmpty() }
        .joinToString("\n")

    val safeTitle = InputSanitizer.sanitizeUntrustedText(title, 240)
    val safeDesc = InputSanitizer.sanitizeUntrustedText(description, 500)
    val safeText = InputSanitizer.sanitizeUntrustedText(collapsedLines, maxChars)

    return ExtractedWebPage(
      url = baseUrl,
      title = safeTitle,
      description = safeDesc,
      textContent = safeText,
      links = links,
    )
  }

  fun searchWithinText(text: String, query: String, maxMatches: Int = 6): List<String> {
    val terms = query.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }
    if (terms.isEmpty()) return emptyList()
    val paragraphs = text.split("\n").map { it.trim() }.filter { it.length >= 20 }
    return paragraphs
      .mapNotNull { p ->
        val lower = p.lowercase()
        val hits = terms.count { lower.contains(it) }
        if (hits > 0) p to hits else null
      }
      .sortedByDescending { it.second }
      .take(maxMatches)
      .map { it.first.take(600) }
  }

  fun decodeEntities(raw: String): String {
    var out =
      raw
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&#39;", "'")
        .replace("&nbsp;", " ")
        .replace("&mdash;", "—")
        .replace("&ndash;", "–")
        .replace("&hellip;", "...")
    out =
      NUMERIC_ENTITY_REGEX.replace(out) { m ->
        val code = m.groupValues[1].toIntOrNull()
        if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else " "
      }
    out =
      HEX_ENTITY_REGEX.replace(out) { m ->
        val code = m.groupValues[1].toIntOrNull(16)
        if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else " "
      }
    return out
  }
}
