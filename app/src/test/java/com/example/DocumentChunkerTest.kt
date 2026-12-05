package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.documents.DocumentChunkRetriever
import com.example.documents.LocalDocumentProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DocumentChunkerTest {

  @Test
  fun `chunkText and retrieveTopChunks selects relevant section`() {
    val doc =
      "Section one discusses gardening and soil nutrients for tomatoes.\n".repeat(12) +
        "\nSection two explains Kotlin coroutines, Dispatchers.IO, and StateFlow architecture.\n".repeat(4) +
        "\nSection three describes baking sourdough bread at home.\n".repeat(12)

    val chunks = DocumentChunkRetriever.chunkText("notes.md", doc, chunkSize = 350, overlap = 50)
    assertTrue(chunks.size >= 3)

    val top = DocumentChunkRetriever.retrieveTopChunks(chunks, "Explain Kotlin StateFlow", maxChunks = 1)
    assertEquals(1, top.size)
    assertTrue(top.first().content.contains("StateFlow"))
  }

  @Test
  fun `extractDocxText parses word document xml locally`() {
    val ctx = ApplicationProvider.getApplicationContext<Context>()
    val processor = LocalDocumentProcessor(ctx)

    val baos = ByteArrayOutputStream()
    ZipOutputStream(baos).use { zip ->
      zip.putNextEntry(ZipEntry("word/document.xml"))
      val xml =
        """<?xml version="1.0" encoding="UTF-8"?>
          <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
            <w:body>
              <w:p><w:r><w:t>Hello Offline DOCX</w:t></w:r></w:p>
              <w:p><w:r><w:t>Second paragraph</w:t></w:r></w:p>
            </w:body>
          </w:document>""".trimIndent()
      zip.write(xml.toByteArray(Charsets.UTF_8))
      zip.closeEntry()
    }

    val extracted = processor.extractDocxText(baos.toByteArray().inputStream())
    assertTrue(extracted.contains("Hello Offline DOCX"))
    assertTrue(extracted.contains("Second paragraph"))
  }
}
