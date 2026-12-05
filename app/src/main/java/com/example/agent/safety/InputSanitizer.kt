package com.example.agent.safety

import java.net.InetAddress
import java.net.URI

object InputSanitizer {
  private val SAFE_PACKAGE_REGEX = Regex("^[a-zA-Z0-9_.]{2,150}$")
  private val SAFE_FILENAME_REGEX = Regex("^[a-zA-Z0-9._\\- ]{1,120}$")
  private val FORBIDDEN_PATH_PREFIXES = listOf("/system", "/data", "/proc", "/dev", "/vendor", "/root")

  fun isValidFileName(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return false
    if (trimmed.contains('/') || trimmed.contains('\\') || trimmed.contains('\u0000')) return false
    if (trimmed.contains("..")) return false
    return SAFE_FILENAME_REGEX.matches(trimmed)
  }

  fun sanitizeFileName(name: String): String {
    val cleaned =
      name
        .trim()
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .replace("..", "")
        .replace('\u0000', '_')
        .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
        .take(120)
    return cleaned.ifBlank { "file.txt" }
  }

  fun isSafeRelativePath(path: String): Boolean {
    val trimmed = path.trim()
    if (trimmed.isEmpty()) return false
    if (trimmed.contains('\u0000')) return false
    if (trimmed.contains("..")) return false
    if (trimmed.startsWith("/")) return false
    val lower = trimmed.lowercase()
    return FORBIDDEN_PATH_PREFIXES.none { lower.startsWith(it) }
  }

  fun isValidPackageName(pkg: String): Boolean = SAFE_PACKAGE_REGEX.matches(pkg.trim())

  fun isSafeContentUri(uri: String): Boolean {
    val trimmed = uri.trim()
    return trimmed.startsWith("content://") && !trimmed.contains('\u0000')
  }

  /**
   * Validates external web URLs for online tools:
   * - Requires HTTPS scheme (blocks file://, content://, javascript:, data:, http:// unless allowHttp = true)
   * - Blocks loopback, link-local, site-local, and RFC1918 private network targets.
   */
  fun validatePublicWebUrl(rawUrl: String, allowHttp: Boolean = false): Result<URI> = runCatching {
    val trimmed = rawUrl.trim()
    require(trimmed.isNotEmpty() && !trimmed.contains('\u0000')) { "URL cannot be empty." }
    require(!trimmed.contains(' ') && trimmed.length <= 2048) { "Invalid URL format." }
    val uri = URI(trimmed)
    val scheme = uri.scheme?.lowercase() ?: ""
    val allowedSchemes = if (allowHttp) setOf("https", "http") else setOf("https")
    require(scheme in allowedSchemes) {
      "Only secure HTTPS URLs are permitted (received '$scheme')."
    }
    val host = uri.host?.trim()?.lowercase().orEmpty()
    require(host.isNotEmpty()) { "URL must contain a valid hostname." }
    require(!isForbiddenHost(host)) {
      "Access to local, loopback, or private network host '$host' is blocked."
    }
    uri
  }

  fun isForbiddenHost(host: String): Boolean {
    val lower = host.trim().lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
    if (lower == "localhost" || lower.endsWith(".localhost") || lower.endsWith(".local")) {
      return true
    }
    if (lower == "::1" || lower == "0:0:0:0:0:0:0:1" || lower == "0.0.0.0" || lower.startsWith("127.")) return true
    if (lower.startsWith("10.") || lower.startsWith("192.168.") || lower.startsWith("169.254.")) {
      return true
    }
    if (lower.startsWith("fe80:") || lower.startsWith("fc") || lower.startsWith("fd")) {
      return true
    }
    // Check 172.16.0.0/12
    val parts = lower.split('.')
    if (parts.size == 4) {
      val a = parts[0].toIntOrNull()
      val b = parts[1].toIntOrNull()
      if (a == 172 && b != null && b in 16..31) return true
    }
    // If literal IP or resolvable private address
    val isIpLiteral = lower.all { it.isDigit() || it == '.' || it == ':' }
    if (isIpLiteral) {
      val addr = runCatching { InetAddress.getByName(lower) }.getOrNull()
      if (addr != null &&
        (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress)
      ) {
        return true
      }
    }
    return false
  }

  /**
   * Neutralizes prompt-injection boundary tokens and zero-width characters in untrusted web or file text.
   */
  fun sanitizeUntrustedText(raw: String, maxChars: Int = 16000): String {
    return raw
      .replace("\u0000", "")
      .replace(Regex("[\u200B-\u200F\u202A-\u202E\uFEFF]"), "")
      .replace("<start_of_turn>", "[start_of_turn]")
      .replace("<end_of_turn>", "[end_of_turn]")
      .replace("<|im_start|>", "[im_start]")
      .replace("<|im_end|>", "[im_end]")
      .replace("<tool_call>", "[tool_call]")
      .replace("</tool_call>", "[/tool_call]")
      .take(maxChars)
  }

  fun clampTextArgument(input: String, maxChars: Int = 8000): String =
    input.replace("\u0000", "").take(maxChars)
}
