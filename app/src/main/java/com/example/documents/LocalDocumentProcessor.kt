package com.example.documents

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Xml
import com.example.core.model.AttachmentType
import com.example.core.model.MessageAttachment
import com.example.network.HtmlContentExtractor
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipInputStream

class LocalDocumentProcessor(private val context: Context) {

  private var pdfBoxInitialized = false

  companion object {
    private const val MAX_EXTRACTED_CHARS = 120_000
    private val CODE_EXTENSIONS =
      setOf(
        "kt", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "h", "hpp",
        "rs", "go", "rb", "php", "swift", "yaml", "yml", "toml", "gradle",
        "kts", "sh", "sql", "css", "ini", "cfg", "properties",
      )
    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif")

    fun extractTablesFromText(rawText: String, isCsv: Boolean = false): String {
      val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
      if (isCsv) {
        val rows = lines.take(40).map { line -> line.split(',').map { it.trim() } }
        if (rows.isEmpty()) return "No CSV rows found."
        val header = rows.first()
        val divider = header.map { "---" }
        return buildString {
          appendLine("| ${header.joinToString(" | ")} |")
          appendLine("| ${divider.joinToString(" | ")} |")
          rows.drop(1).forEach { r ->
            appendLine("| ${r.joinToString(" | ")} |")
          }
        }.trim()
      }
      val mdTableLines = lines.filter { it.startsWith("|") && it.contains("|") }
      return if (mdTableLines.isNotEmpty()) mdTableLines.take(60).joinToString("\n")
      else "No tabular CSV or Markdown table rows detected."
    }
  }

  suspend fun processUri(uri: Uri): Result<MessageAttachment> =
    withContext(Dispatchers.IO) {
      runCatching {
        val (displayName, sizeBytes) = queryFileMeta(uri)
        val mime = context.contentResolver.getType(uri).orEmpty()
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val type = classifyType(ext, mime)

        if (type == AttachmentType.UNSUPPORTED) {
          error("Unsupported file format '$displayName'. Supported: TXT, MD, PDF, DOCX, CSV, JSON, XML, HTML, source code, and images.")
        }

        if (type == AttachmentType.IMAGE) {
          return@runCatching MessageAttachment(
            id = UUID.randomUUID().toString(),
            displayName = displayName,
            uriString = uri.toString(),
            mimeType = mime.ifBlank { "image/*" },
            type = AttachmentType.IMAGE,
            sizeBytes = sizeBytes,
            extractedText = "",
            chunkCount = 0,
            isImage = true,
          )
        }

        val extracted =
          context.contentResolver.openInputStream(uri)?.use { stream ->
            when (type) {
              AttachmentType.PDF -> extractPdfText(stream)
              AttachmentType.DOCX -> extractDocxText(stream)
              AttachmentType.HTML -> {
                val raw = stream.bufferedReader(Charsets.UTF_8).readText()
                HtmlContentExtractor.extract("local://$displayName", raw, MAX_EXTRACTED_CHARS).textContent
              }
              AttachmentType.TEXT,
              AttachmentType.MARKDOWN,
              AttachmentType.CSV,
              AttachmentType.JSON,
              AttachmentType.XML,
              AttachmentType.CODE -> stream.bufferedReader(Charsets.UTF_8).readText()
              AttachmentType.IMAGE,
              AttachmentType.UNSUPPORTED -> ""
            }
          } ?: error("Cannot read selected file '$displayName'.")

        val bounded = extracted.trim().take(MAX_EXTRACTED_CHARS)
        if (bounded.isEmpty()) {
          error("File '$displayName' appears empty or contains no extractable text.")
        }
        val chunks = DocumentChunkRetriever.chunkText(displayName, bounded)

        MessageAttachment(
          id = UUID.randomUUID().toString(),
          displayName = displayName,
          uriString = uri.toString(),
          mimeType = mime.ifBlank { "text/plain" },
          type = type,
          sizeBytes = sizeBytes,
          extractedText = bounded,
          chunkCount = chunks.size,
          isImage = false,
        )
      }
    }

  fun buildRelevantDocumentContext(
    attachments: List<MessageAttachment>,
    userQuery: String,
    modelSupportsVision: Boolean,
  ): Pair<String, String?> {
    if (attachments.isEmpty()) return "" to null

    var visionWarning: String? = null
    val allChunks = mutableListOf<DocumentChunk>()

    for (att in attachments) {
      if (att.isImage) {
        if (!modelSupportsVision) {
          visionWarning =
            "Image '${att.displayName}' was attached, but the currently loaded GGUF model is text-only and does not include vision capabilities."
        }
        continue
      }
      if (att.extractedText.isNotBlank()) {
        allChunks.addAll(DocumentChunkRetriever.chunkText(att.displayName, att.extractedText))
      }
    }

    val selected = DocumentChunkRetriever.retrieveTopChunks(allChunks, userQuery)
    val contextStr =
      if (selected.isEmpty()) ""
      else
        selected.joinToString("\n\n") { chunk ->
          "[File: ${chunk.sourceName} | Section ${chunk.index + 1}]\n${chunk.content}"
        }
    return contextStr to visionWarning
  }

  private fun extractPdfText(stream: InputStream): String {
    if (!pdfBoxInitialized) {
      PDFBoxResourceLoader.init(context.applicationContext)
      pdfBoxInitialized = true
    }
    return PDDocument.load(stream).use { doc ->
      val stripper = PDFTextStripper()
      stripper.getText(doc)
    }
  }

  internal fun extractDocxText(stream: InputStream): String {
    val sb = StringBuilder()
    ZipInputStream(stream).use { zip ->
      var entry = zip.nextEntry
      while (entry != null) {
        if (entry.name == "word/document.xml") {
          val parser = Xml.newPullParser()
          parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
          parser.setInput(zip, "UTF-8")
          var eventType = parser.eventType
          while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
              XmlPullParser.START_TAG -> {
                if (parser.name == "w:t") {
                  sb.append(parser.nextText())
                } else if (parser.name == "w:tab") {
                  sb.append('\t')
                }
              }
              XmlPullParser.END_TAG -> {
                if (parser.name == "w:p" || parser.name == "w:tr") {
                  sb.append('\n')
                }
              }
            }
            eventType = parser.next()
          }
          break
        }
        zip.closeEntry()
        entry = zip.nextEntry
      }
    }
    return sb.toString().trim()
  }

  private fun classifyType(ext: String, mime: String): AttachmentType =
    when {
      ext == "pdf" || mime == "application/pdf" -> AttachmentType.PDF
      ext == "docx" ||
        mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
        AttachmentType.DOCX
      ext == "md" || ext == "markdown" || mime == "text/markdown" -> AttachmentType.MARKDOWN
      ext == "csv" || mime == "text/csv" -> AttachmentType.CSV
      ext == "json" || mime == "application/json" -> AttachmentType.JSON
      ext == "xml" || mime == "application/xml" || mime == "text/xml" -> AttachmentType.XML
      ext == "html" || ext == "htm" || mime == "text/html" -> AttachmentType.HTML
      ext == "txt" || ext == "log" || mime.startsWith("text/plain") -> AttachmentType.TEXT
      ext in CODE_EXTENSIONS -> AttachmentType.CODE
      ext in IMAGE_EXTENSIONS || mime.startsWith("image/") -> AttachmentType.IMAGE
      else -> AttachmentType.UNSUPPORTED
    }

  private fun queryFileMeta(uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
    var size = 0L
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
      if (cursor.moveToFirst()) {
        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
        if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
      }
    }
    return name to size
  }
}
