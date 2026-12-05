package com.example.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CodeBlockBgDark
import com.example.ui.theme.CodeBlockBgLight
import com.example.ui.theme.JetBrainsMono

private sealed class MarkdownBlock {
  data class Heading(val level: Int, val text: String) : MarkdownBlock()
  data class Paragraph(val text: String) : MarkdownBlock()
  data class BulletItem(val text: String) : MarkdownBlock()
  data class NumberedItem(val number: String, val text: String) : MarkdownBlock()
  data class BlockQuote(val text: String) : MarkdownBlock()
  data class CodeBlock(val language: String, val code: String) : MarkdownBlock()
  data class TableBlock(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock()
  data object Divider : MarkdownBlock()
}

@Composable
fun MarkdownRenderer(
  markdown: String,
  modifier: Modifier = Modifier,
  onCodeCopied: () -> Unit = {},
) {
  val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
  SelectionContainer(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      blocks.forEach { block ->
        when (block) {
          is MarkdownBlock.Heading -> {
            val style =
              when (block.level) {
                1 -> MaterialTheme.typography.headlineMedium
                2 -> MaterialTheme.typography.titleLarge
                else -> MaterialTheme.typography.titleMedium
              }
            Text(
              text = parseInlineMarkdown(block.text),
              style = style.copy(fontWeight = FontWeight.SemiBold),
              color = MaterialTheme.colorScheme.onBackground,
            )
          }
          is MarkdownBlock.Paragraph -> {
            Text(
              text = parseInlineMarkdown(block.text),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onBackground,
            )
          }
          is MarkdownBlock.BulletItem -> {
            Row(modifier = Modifier.fillMaxWidth()) {
              Text(
                text = "•",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp),
              )
              Text(
                text = parseInlineMarkdown(block.text),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
          is MarkdownBlock.NumberedItem -> {
            Row(modifier = Modifier.fillMaxWidth()) {
              Text(
                text = "${block.number}.",
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = 8.dp),
              )
              Text(
                text = parseInlineMarkdown(block.text),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
          is MarkdownBlock.BlockQuote -> {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(8.dp))
                  .background(MaterialTheme.colorScheme.surfaceContainer)
                  .padding(10.dp)
            ) {
              Box(
                modifier =
                  Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .background(MaterialTheme.colorScheme.primary)
              )
              Spacer(Modifier.width(10.dp))
              Text(
                text = parseInlineMarkdown(block.text),
                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          is MarkdownBlock.CodeBlock -> {
            CodeBlockCard(
              language = block.language,
              code = block.code,
              onCopied = onCodeCopied,
            )
          }
          is MarkdownBlock.TableBlock -> {
            MarkdownTable(headers = block.headers, rows = block.rows)
          }
          MarkdownBlock.Divider -> {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
          }
        }
      }
    }
  }
}

@Composable
private fun CodeBlockCard(
  language: String,
  code: String,
  onCopied: () -> Unit,
) {
  val clipboard = LocalClipboardManager.current
  var copied by remember { mutableStateOf(false) }
  val isDark = MaterialTheme.colorScheme.background.red < 0.3f || isSystemInDarkTheme()
  val bgColor = if (isDark) CodeBlockBgDark else CodeBlockBgLight

  Surface(
    shape = RoundedCornerShape(12.dp),
    color = bgColor,
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
  ) {
    Column {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = language.ifBlank { "code" },
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          fontFamily = JetBrainsMono,
        )
        TextButton(
          onClick = {
            clipboard.setText(AnnotatedString(code))
            copied = true
            onCopied()
          }
        ) {
          Icon(
            imageVector = if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy,
            contentDescription = "Copy code",
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text(if (copied) "Copied" else "Copy code", style = MaterialTheme.typography.labelMedium)
        }
      }

      val highlighted = remember(code, isDark) { highlightCode(code, isDark) }
      Text(
        text = highlighted,
        fontFamily = JetBrainsMono,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        modifier =
          Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(12.dp),
      )
    }
  }
}

@Composable
private fun MarkdownTable(
  headers: List<String>,
  rows: List<List<String>>,
) {
  val colCount = headers.size.coerceAtLeast(1)
  Surface(
    shape = RoundedCornerShape(10.dp),
    color = MaterialTheme.colorScheme.surface,
    modifier =
      Modifier
        .fillMaxWidth()
        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
  ) {
    Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
      Row(
        modifier =
          Modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(vertical = 8.dp, horizontal = 10.dp)
      ) {
        headers.forEach { header ->
          Text(
            text = header.trim(),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(140.dp).padding(end = 8.dp),
          )
        }
      }
      rows.forEach { row ->
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp)) {
          for (i in 0 until colCount) {
            Text(
              text = row.getOrNull(i)?.trim().orEmpty(),
              style = MaterialTheme.typography.bodyMedium,
              modifier = Modifier.width(140.dp).padding(end = 8.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun parseInlineMarkdown(text: String): AnnotatedString {
  val codeBg = MaterialTheme.colorScheme.surfaceVariant
  val codeColor = MaterialTheme.colorScheme.primary
  return buildAnnotatedString {
    var i = 0
    while (i < text.length) {
      when {
        text.startsWith("**", i) -> {
          val end = text.indexOf("**", i + 2)
          if (end > i + 2) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
              append(text.substring(i + 2, end))
            }
            i = end + 2
          } else {
            append(text[i++])
          }
        }
        text[i] == '`' -> {
          val end = text.indexOf('`', i + 1)
          if (end > i + 1) {
            withStyle(
              SpanStyle(
                fontFamily = FontFamily.Monospace,
                background = codeBg,
                color = codeColor,
              )
            ) {
              append(" ${text.substring(i + 1, end)} ")
            }
            i = end + 1
          } else {
            append(text[i++])
          }
        }
        text[i] == '*' -> {
          val end = text.indexOf('*', i + 1)
          if (end > i + 1) {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
              append(text.substring(i + 1, end))
            }
            i = end + 1
          } else {
            append(text[i++])
          }
        }
        else -> append(text[i++])
      }
    }
  }
}

private fun highlightCode(code: String, isDark: Boolean): AnnotatedString {
  val baseColor = if (isDark) Color(0xFFE6EDF3) else Color(0xFF1F2328)
  val keywordColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
  val stringColor = if (isDark) Color(0xFFA5D6FF) else Color(0xFF0A3069)
  val commentColor = if (isDark) Color(0xFF8B949E) else Color(0xFF6E7781)
  val numberColor = if (isDark) Color(0xFF79C0FF) else Color(0xFF0550AE)

  val keywords =
    setOf(
      "fun", "val", "var", "class", "object", "interface", "return", "if", "else", "when",
      "for", "while", "import", "package", "private", "public", "suspend", "data", "sealed",
      "def", "async", "await", "const", "let", "function", "true", "false", "null", "None",
      "SELECT", "FROM", "WHERE", "INSERT", "UPDATE", "DELETE",
    )

  return buildAnnotatedString {
    val lines = code.lines()
    lines.forEachIndexed { lineIdx, line ->
      val trimmed = line.trimStart()
      if (trimmed.startsWith("//") || trimmed.startsWith("#")) {
        withStyle(SpanStyle(color = commentColor, fontStyle = FontStyle.Italic)) { append(line) }
      } else {
        val tokenRegex = Regex("""("[^"]*"|'[^']*'|\b\d+(?:\.\d+)?\b|\b[A-Za-z_][A-Za-z0-9_]*\b)""")
        var cursor = 0
        for (match in tokenRegex.findAll(line)) {
          if (match.range.first > cursor) {
            withStyle(SpanStyle(color = baseColor)) {
              append(line.substring(cursor, match.range.first))
            }
          }
          val tok = match.value
          val style =
            when {
              tok.startsWith("\"") || tok.startsWith("'") -> SpanStyle(color = stringColor)
              tok in keywords -> SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold)
              tok[0].isDigit() -> SpanStyle(color = numberColor)
              else -> SpanStyle(color = baseColor)
            }
          withStyle(style) { append(tok) }
          cursor = match.range.last + 1
        }
        if (cursor < line.length) {
          withStyle(SpanStyle(color = baseColor)) { append(line.substring(cursor)) }
        }
      }
      if (lineIdx < lines.lastIndex) append('\n')
    }
  }
}

private fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
  val lines = input.lines()
  val result = mutableListOf<MarkdownBlock>()
  var i = 0
  val paragraphBuf = StringBuilder()

  fun flushParagraph() {
    val text = paragraphBuf.toString().trim()
    if (text.isNotEmpty()) result.add(MarkdownBlock.Paragraph(text))
    paragraphBuf.clear()
  }

  while (i < lines.size) {
    val line = lines[i]
    val trimmed = line.trim()

    // Fenced code block
    if (trimmed.startsWith("```")) {
      flushParagraph()
      val lang = trimmed.removePrefix("```").trim()
      val codeBuf = StringBuilder()
      i++
      while (i < lines.size && !lines[i].trim().startsWith("```")) {
        if (codeBuf.isNotEmpty()) codeBuf.append('\n')
        codeBuf.append(lines[i])
        i++
      }
      result.add(MarkdownBlock.CodeBlock(lang, codeBuf.toString()))
      i++
      continue
    }

    // Markdown table detection
    if (trimmed.startsWith("|") && i + 1 < lines.size && lines[i + 1].trim().contains("---")) {
      flushParagraph()
      val headers = trimmed.trim('|').split("|")
      i += 2
      val rows = mutableListOf<List<String>>()
      while (i < lines.size && lines[i].trim().startsWith("|")) {
        rows.add(lines[i].trim().trim('|').split("|"))
        i++
      }
      result.add(MarkdownBlock.TableBlock(headers, rows))
      continue
    }

    when {
      trimmed.isEmpty() -> flushParagraph()
      trimmed == "---" || trimmed == "***" -> {
        flushParagraph()
        result.add(MarkdownBlock.Divider)
      }
      trimmed.startsWith("### ") -> {
        flushParagraph()
        result.add(MarkdownBlock.Heading(3, trimmed.removePrefix("### ").trim()))
      }
      trimmed.startsWith("## ") -> {
        flushParagraph()
        result.add(MarkdownBlock.Heading(2, trimmed.removePrefix("## ").trim()))
      }
      trimmed.startsWith("# ") -> {
        flushParagraph()
        result.add(MarkdownBlock.Heading(1, trimmed.removePrefix("# ").trim()))
      }
      trimmed.startsWith("> ") -> {
        flushParagraph()
        result.add(MarkdownBlock.BlockQuote(trimmed.removePrefix("> ").trim()))
      }
      trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
        flushParagraph()
        result.add(MarkdownBlock.BulletItem(trimmed.drop(2).trim()))
      }
      Regex("""^\d+\.\s+.*""").matches(trimmed) -> {
        flushParagraph()
        val dot = trimmed.indexOf('.')
        result.add(
          MarkdownBlock.NumberedItem(
            trimmed.substring(0, dot),
            trimmed.substring(dot + 1).trim(),
          )
        )
      }
      else -> {
        if (paragraphBuf.isNotEmpty()) paragraphBuf.append('\n')
        paragraphBuf.append(line)
      }
    }
    i++
  }
  flushParagraph()
  return result
}
