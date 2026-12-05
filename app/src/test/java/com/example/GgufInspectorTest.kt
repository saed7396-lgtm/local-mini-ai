package com.example

import com.example.ai.inference.GgufInspector
import com.example.core.model.ModelCompatibilityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class GgufInspectorTest {

  private fun intLE(v: Int): ByteArray =
    ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()

  private fun longLE(v: Long): ByteArray =
    ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()

  private fun writeGgufString(out: DataOutputStream, s: String) {
    val bytes = s.toByteArray(Charsets.UTF_8)
    out.write(longLE(bytes.size.toLong()))
    out.write(bytes)
  }

  @Test
  fun `inspectStream parses valid gemma2 GGUF header`() {
    val baos = ByteArrayOutputStream()
    val out = DataOutputStream(baos)
    out.write(intLE(0x46554747)) // GGUF
    out.write(intLE(3)) // version 3
    out.write(longLE(100L)) // tensor_count
    out.write(longLE(4L)) // kv_count

    writeGgufString(out, "general.architecture")
    out.write(intLE(8))
    writeGgufString(out, "gemma2")

    writeGgufString(out, "general.name")
    out.write(intLE(8))
    writeGgufString(out, "gemma-2-2b-it")

    writeGgufString(out, "general.file_type")
    out.write(intLE(4))
    out.write(intLE(15)) // Q4_K_M

    writeGgufString(out, "gemma2.context_length")
    out.write(intLE(4))
    out.write(intLE(8192))

    val bytes = baos.toByteArray()
    val res =
      GgufInspector.inspectStream(
        dis = DataInputStream(bytes.inputStream()),
        fileName = "gemma-2-2b-it-Q4_K_M.gguf",
        fileSizeBytes = 1500L * 1024L * 1024L,
        availableRamMb = 4500L,
        totalRamMb = 8192L,
      )

    assertTrue(res.isValidGguf)
    assertEquals("gemma2", res.architecture)
    assertEquals("gemma-2-2b-it", res.modelName)
    assertEquals("Q4_K_M", res.quantization)
    assertEquals(8192, res.maxContextLength)
    assertEquals(ModelCompatibilityStatus.COMPATIBLE, res.compatibilityStatus)
  }

  @Test
  fun `inspectStream rejects non-GGUF file`() {
    val badBytes = "NOT_A_GGUF_MODEL_FILE_HEADER_12345678".toByteArray()
    val res =
      GgufInspector.inspectStream(
        dis = DataInputStream(badBytes.inputStream()),
        fileName = "fake.gguf",
        fileSizeBytes = badBytes.size.toLong(),
        availableRamMb = 4096L,
        totalRamMb = 8192L,
      )
    assertFalse(res.isValidGguf)
    assertEquals(ModelCompatibilityStatus.INCOMPATIBLE_FORMAT, res.compatibilityStatus)
  }

  @Test
  fun `inspectStream supports gemma4 GGUF architecture`() {
    val baos = ByteArrayOutputStream()
    val out = DataOutputStream(baos)
    out.write(intLE(0x46554747))
    out.write(intLE(3))
    out.write(longLE(120L))
    out.write(longLE(2L))

    writeGgufString(out, "general.architecture")
    out.write(intLE(8))
    writeGgufString(out, "gemma4")

    writeGgufString(out, "general.name")
    out.write(intLE(8))
    writeGgufString(out, "gemma-4-e2b-it")

    val bytes = baos.toByteArray()
    val res =
      GgufInspector.inspectStream(
        dis = DataInputStream(bytes.inputStream()),
        fileName = "gemma-4-e2b-it-Q4_K_M.gguf",
        fileSizeBytes = 1400L * 1024L * 1024L,
        availableRamMb = 5000L,
        totalRamMb = 8192L,
      )
    assertTrue(res.isValidGguf)
    assertEquals("gemma4", res.architecture)
    assertEquals(ModelCompatibilityStatus.COMPATIBLE, res.compatibilityStatus)
  }
}
