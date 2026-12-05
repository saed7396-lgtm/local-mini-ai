package com.example.network

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.agent.safety.InputSanitizer
import com.example.core.model.SearchProviderOption
import com.example.data.preferences.SecureKeyStore
import com.example.data.repositories.AgentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ConnectionSpec
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

@Serializable
data class WebSearchResultItem(
  val title: String,
  val url: String,
  val snippet: String,
  val provider: String,
)

@Serializable
data class WebSearchResponse(
  val query: String,
  val providerUsed: String,
  val results: List<WebSearchResultItem>,
  val note: String = "",
)

@Serializable
data class ResearchSourceDigest(
  val title: String,
  val url: String,
  val snippet: String,
  val extractedExcerpt: String,
  val retrievedAtIso: String,
)

@Serializable
data class ResearchReportBundle(
  val query: String,
  val sources: List<ResearchSourceDigest>,
  val potentialConflicts: List<String>,
  val synthesisGuidance: String,
)

class WebSearchService(
  private val context: Context,
  private val secureKeyStore: SecureKeyStore,
  private val agentRepository: AgentRepository,
  private val client: OkHttpClient = defaultSecureClient(),
  internal val allowHttpForTesting: Boolean = false,
) {
  private val json = Json { ignoreUnknownKeys = true }

  companion object {
    private const val USER_AGENT = "OfflineChat-Android/1.0 (+local-assistant)"
    private const val MAX_HTML_BYTES = 1_500_000
    private const val MAX_API_BYTES = 256_000
    private const val MAX_DOWNLOAD_BYTES = 15_000_000

    fun defaultSecureClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .addNetworkInterceptor { chain ->
          val url = chain.request().url.toString()
          InputSanitizer.validatePublicWebUrl(url).getOrElse { err ->
            throw java.io.IOException("Blocked unsafe network destination: ${err.message}")
          }
          chain.proceed(chain.request())
        }
        .build()
  }

  suspend fun search(
    query: String,
    category: String = "general",
    providerOption: SearchProviderOption = SearchProviderOption.AUTO,
    maxResults: Int = 6,
  ): Result<WebSearchResponse> = withContext(Dispatchers.IO) {
    runCatching {
      val cleanQuery = InputSanitizer.clampTextArgument(query.trim(), 300)
      require(cleanQuery.isNotEmpty()) { "Search query cannot be empty." }
      val scopedQuery =
        when (category.lowercase()) {
          "tech_docs", "docs" -> "$cleanQuery official documentation"
          "news" -> "$cleanQuery latest news"
          else -> cleanQuery
        }

      val braveKey = secureKeyStore.getKey(SecureKeyStore.KEY_BRAVE_SEARCH)
      val tavilyKey = secureKeyStore.getKey(SecureKeyStore.KEY_TAVILY)
      val serperKey = secureKeyStore.getKey(SecureKeyStore.KEY_SERPER)

      when (providerOption) {
        SearchProviderOption.BRAVE -> {
          require(!braveKey.isNullOrBlank()) {
            "Brave Search API key is not configured. Add it under Settings > Web Search & API Keys or switch Search Provider to Auto."
          }
          searchBrave(scopedQuery, braveKey, maxResults)
        }
        SearchProviderOption.TAVILY -> {
          require(!tavilyKey.isNullOrBlank()) {
            "Tavily API key is not configured. Add it under Settings > Web Search & API Keys or switch Search Provider to Auto."
          }
          searchTavily(scopedQuery, tavilyKey, maxResults)
        }
        SearchProviderOption.SERPER -> {
          require(!serperKey.isNullOrBlank()) {
            "Serper API key is not configured. Add it under Settings > Web Search & API Keys or switch Search Provider to Auto."
          }
          searchSerper(scopedQuery, serperKey, maxResults)
        }
        SearchProviderOption.DUCKDUCKGO_WIKI -> searchFreePublic(scopedQuery, cleanQuery, maxResults)
        SearchProviderOption.AUTO -> {
          when {
            !tavilyKey.isNullOrBlank() ->
              runCatching { searchTavily(scopedQuery, tavilyKey, maxResults) }
                .getOrElse { searchFreePublic(scopedQuery, cleanQuery, maxResults) }
            !braveKey.isNullOrBlank() ->
              runCatching { searchBrave(scopedQuery, braveKey, maxResults) }
                .getOrElse { searchFreePublic(scopedQuery, cleanQuery, maxResults) }
            !serperKey.isNullOrBlank() ->
              runCatching { searchSerper(scopedQuery, serperKey, maxResults) }
                .getOrElse { searchFreePublic(scopedQuery, cleanQuery, maxResults) }
            else -> searchFreePublic(scopedQuery, cleanQuery, maxResults)
          }
        }
      }
    }
  }

  suspend fun fetchWebpage(url: String, maxChars: Int = 6500): Result<ExtractedWebPage> =
    withContext(Dispatchers.IO) {
      runCatching {
        InputSanitizer.validatePublicWebUrl(url, allowHttp = allowHttpForTesting).getOrThrow()
        val rawBody = executeGetText(url, MAX_HTML_BYTES)
        HtmlContentExtractor.extract(url, rawBody, maxChars)
      }
    }

  suspend fun fetchPublicApi(url: String, maxChars: Int = 8000): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        InputSanitizer.validatePublicWebUrl(url, allowHttp = allowHttpForTesting).getOrThrow()
        val body = executeGetText(url, MAX_API_BYTES)
        InputSanitizer.sanitizeUntrustedText(body, maxChars)
      }
    }

  suspend fun followLinkFromPage(
    sourceUrl: String,
    linkQuery: String,
    maxChars: Int = 5500,
  ): Result<ExtractedWebPage> = withContext(Dispatchers.IO) {
    runCatching {
      val page = fetchWebpage(sourceUrl, 4000).getOrThrow()
      val terms = linkQuery.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
      val target =
        page.links.firstOrNull { link ->
          val hay = "${link.text} ${link.url}".lowercase()
          terms.all { hay.contains(it) }
        } ?: page.links.firstOrNull { link ->
          val hay = "${link.text} ${link.url}".lowercase()
          terms.any { hay.contains(it) }
        } ?: error("No matching link for '$linkQuery' found on $sourceUrl.")
      fetchWebpage(target.url, maxChars).getOrThrow()
    }
  }

  suspend fun researchTopic(
    query: String,
    category: String = "general",
    providerOption: SearchProviderOption = SearchProviderOption.AUTO,
    maxSources: Int = 3,
  ): Result<ResearchReportBundle> = withContext(Dispatchers.IO) {
    runCatching {
      val searchRes = search(query, category, providerOption, maxResults = maxSources + 3).getOrThrow()
      val selected = searchRes.results.distinctBy { it.url }.take(maxSources.coerceIn(1, 4))
      val digests =
        selected.map { item ->
          val page = runCatching { fetchWebpage(item.url, 3200).getOrNull() }.getOrNull()
          val excerpt =
            page?.textContent?.take(2200)
              ?: item.snippet
          ResearchSourceDigest(
            title = page?.title?.ifBlank { item.title } ?: item.title,
            url = item.url,
            snippet = item.snippet,
            extractedExcerpt = InputSanitizer.sanitizeUntrustedText(excerpt, 2200),
            retrievedAtIso = Instant.now().toString(),
          )
        }
      val conflicts = detectPotentialConflicts(digests)
      ResearchReportBundle(
        query = query,
        sources = digests,
        potentialConflicts = conflicts,
        synthesisGuidance =
          "Synthesize these retrieved sources with citations, explicitly separate current web findings from offline model knowledge, and highlight any conflicting details.",
      )
    }
  }

  suspend fun downloadFileToAuthorizedFolder(
    url: String,
    folderUriString: String,
    fileName: String,
  ): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      InputSanitizer.validatePublicWebUrl(url, allowHttp = allowHttpForTesting).getOrThrow()
      require(InputSanitizer.isSafeContentUri(folderUriString)) { "Invalid authorized folder URI." }
      val authorized = agentRepository.getAuthorizedFolders().map { it.treeUri }
      require(authorized.any { it == folderUriString }) {
        "Target folder is not authorized. Add the folder under Agent Tools > Authorized Folders first."
      }
      val folderUri = Uri.parse(folderUriString)
      val folder = DocumentFile.fromTreeUri(context, folderUri)
        ?: error("Unable to open authorized SAF folder.")
      val safeName = InputSanitizer.sanitizeFileName(fileName)

      val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
      client.newCall(request).execute().use { resp ->
        if (!resp.isSuccessful) {
          error("Download failed with HTTP ${resp.code}.")
        }
        val body = resp.body ?: error("Empty download response.")
        val contentLength = body.contentLength()
        if (contentLength > MAX_DOWNLOAD_BYTES) {
          error("File exceeds 15 MB safety download limit.")
        }
        val bytes =
          body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream()
            var total = 0
            while (true) {
              val read = input.read(buffer)
              if (read <= 0) break
              total += read
              if (total > MAX_DOWNLOAD_BYTES) {
                error("Downloaded stream exceeded 15 MB safety limit.")
              }
              out.write(buffer, 0, read)
            }
            out.toByteArray()
          }

        val mime = resp.header("Content-Type")?.substringBefore(';')?.trim() ?: "application/octet-stream"
        val dest = folder.createFile(mime, safeName)
          ?: error("Could not create '$safeName' in authorized folder.")
        context.contentResolver.openOutputStream(dest.uri)?.use { os ->
          os.write(bytes)
        } ?: error("Cannot write downloaded bytes to SAF file.")

        "Downloaded '${dest.name ?: safeName}' (${bytes.size} bytes) to authorized folder."
      }
    }
  }

  private fun searchFreePublic(scopedQuery: String, baseQuery: String, maxResults: Int): WebSearchResponse {
    val combined = mutableListOf<WebSearchResultItem>()

    // 1) DuckDuckGo HTML Lite (no API key required)
    runCatching {
      val encoded = URLEncoder.encode(scopedQuery, "UTF-8")
      val url = "https://html.duckduckgo.com/html/?q=$encoded"
      val html = executeGetText(url, MAX_HTML_BYTES)
      combined += parseDuckDuckGoHtml(html, maxResults)
    }

    // 2) Wikipedia OpenSearch public REST API (reliable fallback / encyclopedia enrichment)
    if (combined.size < maxResults) {
      runCatching {
        val encoded = URLEncoder.encode(baseQuery, "UTF-8")
        val wikiUrl =
          "https://en.wikipedia.org/w/api.php?action=opensearch&search=$encoded&limit=${maxResults.coerceAtMost(5)}&namespace=0&format=json"
        val raw = executeGetText(wikiUrl, MAX_API_BYTES)
        combined += parseWikipediaOpenSearch(raw)
      }
    }

    val deduped = combined.distinctBy { it.url }.take(maxResults)
    if (deduped.isEmpty()) {
      error("No web search results retrieved. Verify internet connectivity or configure a search API key in Settings.")
    }
    return WebSearchResponse(
      query = baseQuery,
      providerUsed = "Public Web Search (DuckDuckGo + Wikipedia)",
      results = deduped,
    )
  }

  private fun searchBrave(query: String, apiKey: String, maxResults: Int): WebSearchResponse {
    val encoded = URLEncoder.encode(query, "UTF-8")
    val url = "https://api.search.brave.com/res/v1/web/search?q=$encoded&count=${maxResults.coerceIn(1, 10)}"
    val req =
      Request.Builder()
        .url(url)
        .header("Accept", "application/json")
        .header("X-Subscription-Token", apiKey)
        .header("User-Agent", USER_AGENT)
        .get()
        .build()
    val raw = executeRequestText(req, MAX_API_BYTES)
    val root = json.parseToJsonElement(raw).jsonObject
    val items =
      root["web"]?.jsonObject?.get("results")?.jsonArray?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val itemUrl = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        if (InputSanitizer.validatePublicWebUrl(itemUrl).isFailure) return@mapNotNull null
        WebSearchResultItem(
          title = InputSanitizer.sanitizeUntrustedText(obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), 160),
          url = itemUrl,
          snippet = InputSanitizer.sanitizeUntrustedText(obj["description"]?.jsonPrimitive?.contentOrNull.orEmpty(), 400),
          provider = "Brave Search",
        )
      }.orEmpty().take(maxResults)
    return WebSearchResponse(query = query, providerUsed = "Brave Search API", results = items)
  }

  private fun searchTavily(query: String, apiKey: String, maxResults: Int): WebSearchResponse {
    val payload =
      JsonObject(
        mapOf(
          "api_key" to kotlinx.serialization.json.JsonPrimitive(apiKey),
          "query" to kotlinx.serialization.json.JsonPrimitive(query),
          "max_results" to kotlinx.serialization.json.JsonPrimitive(maxResults.coerceIn(1, 10)),
        )
      ).toString()
    val req =
      Request.Builder()
        .url("https://api.tavily.com/search")
        .header("User-Agent", USER_AGENT)
        .post(payload.toRequestBody("application/json".toMediaType()))
        .build()
    val raw = executeRequestText(req, MAX_API_BYTES)
    val root = json.parseToJsonElement(raw).jsonObject
    val items =
      root["results"]?.jsonArray?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val itemUrl = obj["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        if (InputSanitizer.validatePublicWebUrl(itemUrl).isFailure) return@mapNotNull null
        WebSearchResultItem(
          title = InputSanitizer.sanitizeUntrustedText(obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), 160),
          url = itemUrl,
          snippet = InputSanitizer.sanitizeUntrustedText(obj["content"]?.jsonPrimitive?.contentOrNull.orEmpty(), 400),
          provider = "Tavily",
        )
      }.orEmpty().take(maxResults)
    return WebSearchResponse(query = query, providerUsed = "Tavily Search API", results = items)
  }

  private fun searchSerper(query: String, apiKey: String, maxResults: Int): WebSearchResponse {
    val payload =
      JsonObject(
        mapOf(
          "q" to kotlinx.serialization.json.JsonPrimitive(query),
          "num" to kotlinx.serialization.json.JsonPrimitive(maxResults.coerceIn(1, 10)),
        )
      ).toString()
    val req =
      Request.Builder()
        .url("https://google.serper.dev/search")
        .header("X-API-KEY", apiKey)
        .header("User-Agent", USER_AGENT)
        .post(payload.toRequestBody("application/json".toMediaType()))
        .build()
    val raw = executeRequestText(req, MAX_API_BYTES)
    val root = json.parseToJsonElement(raw).jsonObject
    val items =
      root["organic"]?.jsonArray?.mapNotNull { el ->
        val obj = el as? JsonObject ?: return@mapNotNull null
        val itemUrl = obj["link"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        if (InputSanitizer.validatePublicWebUrl(itemUrl).isFailure) return@mapNotNull null
        WebSearchResultItem(
          title = InputSanitizer.sanitizeUntrustedText(obj["title"]?.jsonPrimitive?.contentOrNull.orEmpty(), 160),
          url = itemUrl,
          snippet = InputSanitizer.sanitizeUntrustedText(obj["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty(), 400),
          provider = "Serper",
        )
      }.orEmpty().take(maxResults)
    return WebSearchResponse(query = query, providerUsed = "Serper Search API", results = items)
  }

  internal fun parseDuckDuckGoHtml(html: String, maxResults: Int): List<WebSearchResultItem> {
    val linkPattern =
      Regex("<a[^>]+class=[\"'][^\"']*result__a[^\"']*[\"'][^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val snippetPattern =
      Regex("class=[\"'][^\"']*result__snippet[^\"']*[\"'][^>]*>(.*?)</(?:a|div|span)>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    val tagStrip = Regex("<[^>]+>")

    val links = linkPattern.findAll(html).toList()
    val snippets = snippetPattern.findAll(html).map {
      HtmlContentExtractor.decodeEntities(it.groupValues[1].replace(tagStrip, " ")).replace(Regex("\\s+"), " ").trim()
    }.toList()

    return links.mapIndexedNotNull { idx, m ->
      val rawUrl = m.groupValues[1].trim()
      val unwrappedUrl = unwrapDuckDuckGoRedirect(rawUrl)
      if (InputSanitizer.validatePublicWebUrl(unwrappedUrl).isFailure) return@mapIndexedNotNull null
      val title = HtmlContentExtractor.decodeEntities(m.groupValues[2].replace(tagStrip, " "))
        .replace(Regex("\\s+"), " ")
        .trim()
      val snippet = snippets.getOrElse(idx) { "" }
      WebSearchResultItem(
        title = InputSanitizer.sanitizeUntrustedText(title, 160),
        url = unwrappedUrl,
        snippet = InputSanitizer.sanitizeUntrustedText(snippet, 400),
        provider = "DuckDuckGo",
      )
    }.take(maxResults)
  }

  internal fun parseWikipediaOpenSearch(jsonRaw: String): List<WebSearchResultItem> {
    val arr = json.parseToJsonElement(jsonRaw) as? JsonArray ?: return emptyList()
    if (arr.size < 4) return emptyList()
    val titles = arr[1] as? JsonArray ?: return emptyList()
    val descriptions = arr[2] as? JsonArray ?: JsonArray(emptyList())
    val urls = arr[3] as? JsonArray ?: return emptyList()
    return titles.indices.mapNotNull { i ->
      val url = urls.getOrNull(i)?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
      if (InputSanitizer.validatePublicWebUrl(url).isFailure) return@mapNotNull null
      val title = titles[i].jsonPrimitive.contentOrNull.orEmpty()
      val desc = descriptions.getOrNull(i)?.jsonPrimitive?.contentOrNull.orEmpty()
      WebSearchResultItem(
        title = InputSanitizer.sanitizeUntrustedText(title, 160),
        url = url,
        snippet = InputSanitizer.sanitizeUntrustedText(desc.ifBlank { "Wikipedia article: $title" }, 400),
        provider = "Wikipedia",
      )
    }
  }

  private fun unwrapDuckDuckGoRedirect(raw: String): String {
    val normalized = if (raw.startsWith("//")) "https:$raw" else raw
    val idx = normalized.indexOf("uddg=")
    if (idx < 0) return normalized
    val encoded = normalized.substring(idx + 5).substringBefore('&')
    return runCatching { java.net.URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(normalized)
  }

  internal fun detectPotentialConflicts(digests: List<ResearchSourceDigest>): List<String> {
    if (digests.size < 2) return emptyList()
    val conflicts = mutableListOf<String>()
    val yearRegex = Regex("\\b(19\\d{2}|20\\d{2})\\b")
    val yearsBySource =
      digests.associate { it.title.take(32) to yearRegex.findAll(it.extractedExcerpt).map { m -> m.value }.toSet() }
    val allYears = yearsBySource.values.flatten().toSet()
    if (allYears.size > 1) {
      conflicts.add("Sources reference multiple years (${allYears.sorted().joinToString(", ")}); verify dates carefully.")
    }
    return conflicts
  }

  private fun executeGetText(url: String, maxBytes: Int): String {
    val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).get().build()
    return executeRequestText(req, maxBytes)
  }

  private fun executeRequestText(request: Request, maxBytes: Int): String {
    client.newCall(request).execute().use { resp ->
      if (!resp.isSuccessful) {
        error("HTTP request failed with status ${resp.code} for ${request.url.host}.")
      }
      val body = resp.body ?: error("Empty response body from ${request.url.host}.")
      val raw =
        body.byteStream().use { stream ->
          val buffer = ByteArray(8192)
          val out = java.io.ByteArrayOutputStream()
          var total = 0
          while (true) {
            val n = stream.read(buffer)
            if (n <= 0) break
            val toWrite = n.coerceAtMost(maxBytes - total)
            if (toWrite > 0) {
              out.write(buffer, 0, toWrite)
              total += toWrite
            }
            if (total >= maxBytes) break
          }
          out.toString(Charsets.UTF_8.name())
        }
      return raw
    }
  }
}
