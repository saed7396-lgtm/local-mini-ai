package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.model.SearchProviderOption
import com.example.data.database.OfflineChatDatabase
import com.example.data.preferences.SecureKeyStore
import com.example.data.repositories.AgentRepository
import com.example.network.WebSearchService
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WebToolsAndNetworkTest {

  private lateinit var ctx: Context
  private lateinit var db: OfflineChatDatabase
  private lateinit var keyStore: SecureKeyStore
  private lateinit var agentRepo: AgentRepository

  @Before
  fun setUp() {
    ctx = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(ctx, OfflineChatDatabase::class.java).allowMainThreadQueries().build()
    keyStore = SecureKeyStore(ctx)
    agentRepo = AgentRepository(db.toolConfigDao(), db.agentLogDao(), db.authorizedFolderDao())
  }

  @After
  fun tearDown() = runTest {
    keyStore.clearAllKeys()
    db.close()
  }

  private fun mockService(handler: (okhttp3.Request) -> Pair<Int, String>): WebSearchService {
    val client =
      OkHttpClient.Builder()
        .addInterceptor(
          Interceptor { chain ->
            val req = chain.request()
            val (code, body) = handler(req)
            Response.Builder()
              .request(req)
              .protocol(Protocol.HTTP_1_1)
              .code(code)
              .message(if (code == 200) "OK" else "Error")
              .body(body.toResponseBody("text/html; charset=utf-8".toMediaType()))
              .build()
          }
        )
        .build()
    return WebSearchService(ctx, keyStore, agentRepo, client = client)
  }

  @Test
  fun `duckduckgo and wikipedia free search returns parsed https results without api key`() = runTest {
    val ddgHtml =
      """
      <html><body>
        <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fdocs%2Freleases.html">Kotlin Releases</a>
        <div class="result__snippet">Latest stable Kotlin releases and compiler notes 2025.</div>
      </body></html>
      """.trimIndent()
    val wikiJson =
      """["kotlin",["Kotlin (programming language)"],["Cross-platform statically typed language 2024"],["https://en.wikipedia.org/wiki/Kotlin_(programming_language)"]]"""

    val service =
      mockService { req ->
        when {
          req.url.host.contains("duckduckgo.com") -> 200 to ddgHtml
          req.url.host.contains("wikipedia.org") -> 200 to wikiJson
          else -> 404 to "not found"
        }
      }

    val res = service.search("kotlin releases", providerOption = SearchProviderOption.DUCKDUCKGO_WIKI).getOrThrow()
    assertEquals(2, res.results.size)
    assertEquals("https://kotlinlang.org/docs/releases.html", res.results[0].url)
    assertEquals("https://en.wikipedia.org/wiki/Kotlin_(programming_language)", res.results[1].url)
  }

  @Test
  fun `brave provider uses stored api key header and rejects missing key cleanly`() = runTest {
    val service =
      mockService { req ->
        val token = req.header("X-Subscription-Token")
        if (token == "brave-secret-123") {
          200 to """{"web":{"results":[{"title":"Android Developers","url":"https://developer.android.com","description":"Official Android docs."}]}}"""
        } else {
          401 to "unauthorized"
        }
      }

    val missingRes = service.search("android", providerOption = SearchProviderOption.BRAVE)
    assertTrue(missingRes.isFailure)

    keyStore.saveKey(SecureKeyStore.KEY_BRAVE_SEARCH, "brave-secret-123")
    val okRes = service.search("android", providerOption = SearchProviderOption.BRAVE).getOrThrow()
    assertEquals("Brave Search API", okRes.providerUsed)
    assertEquals(1, okRes.results.size)
    assertEquals("https://developer.android.com", okRes.results.first().url)
  }

  @Test
  fun `followLinkFromPage and researchTopic synthesize pages and detect year differences`() = runTest {
    val ddgHtml =
      """
      <html><body>
        <a class="result__a" href="https://example.org/a">Report A</a>
        <div class="result__snippet">Summary A</div>
        <a class="result__a" href="https://example.org/b">Report B</a>
        <div class="result__snippet">Summary B</div>
      </body></html>
      """.trimIndent()
    val service =
      mockService { req ->
        when (req.url.toString()) {
          "https://example.org/start" ->
            200 to """<html><body><a href="/a">Release Notes 2025</a></body></html>"""
          "https://example.org/a" ->
            200 to """<html><head><title>Source A</title></head><body><p>Published in 2024 with metric 42.</p></body></html>"""
          "https://example.org/b" ->
            200 to """<html><head><title>Source B</title></head><body><p>Updated in 2025 with metric 45.</p></body></html>"""
          else ->
            if (req.url.host.contains("duckduckgo.com")) 200 to ddgHtml else 404 to "missing"
        }
      }

    val followed = service.followLinkFromPage("https://example.org/start", "Release Notes").getOrThrow()
    assertEquals("Source A", followed.title)

    val report =
      service.researchTopic(
        query = "metric comparison",
        providerOption = SearchProviderOption.DUCKDUCKGO_WIKI,
        maxSources = 2,
      ).getOrThrow()
    assertEquals(2, report.sources.size)
    assertTrue(report.potentialConflicts.any { it.contains("2024") && it.contains("2025") })
  }

  @Test
  fun `fetchWebpage returns error on non-2xx HTTP status`() = runTest {
    val service = mockService { _ -> 503 to "Service Unavailable" }
    val res = service.fetchWebpage("https://example.org/down")
    assertTrue(res.isFailure)
    assertTrue(res.exceptionOrNull()?.message?.contains("503") == true)
  }
}
