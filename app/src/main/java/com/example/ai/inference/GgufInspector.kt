package com.example.ai.inference

import android.app.ActivityManager
import android.content.Context
import com.example.core.model.ModelCompatibilityStatus
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufInspectionResult(
  val isValidGguf: Boolean,
  val version: Int,
  val tensorCount: Long,
  val modelName: String,
  val architecture: String,
  val quantization: String,
  val parameterCountLabel: String,
  val maxContextLength: Int,
  val supportsVision: Boolean,
  val estimatedRamMb: Long,
  val compatibilityStatus: ModelCompatibilityStatus,
  val compatibilityReason: String,
)

/**
 * Real binary GGUF header and metadata parser.
 * Safely reads magic, version, and initial metadata KV entries without loading model weights into memory.
 */
object GgufInspector {
  private const val GGUF_MAGIC = 0x46554747 // "GGUF" little-endian
  private const val MAX_STRING_BYTES = 64 * 1024
  private const val MAX_KV_SCAN = 256

  private val SUPPORTED_ARCHITECTURES =
    setOf("gemma", "gemma2", "gemma3", "gemma4", "llama", "qwen2", "qwen3", "phi3", "mistral", "smollm")

  fun inspectFile(file: File, context: Context? = null): GgufInspectionResult {
    if (!file.exists() || !file.isFile) {
      return invalidResult("Model file does not exist.")
    }
    if (file.length() < 24L) {
      return invalidResult("File is too small to be a valid GGUF model.")
    }

    val availableRamMb = context?.let { readAvailableRamMb(it) } ?: 4096L
    val totalRamMb = context?.let { readTotalRamMb(it) } ?: 8192L

    return runCatching {
      FileInputStream(file).use { fis ->
        DataInputStream(BufferedInputStream(fis, 32 * 1024)).use { dis ->
          inspectStream(dis, file.name, file.length(), availableRamMb, totalRamMb)
        }
      }
    }.getOrElse { err ->
      invalidResult("Could not read GGUF header: ${err.message ?: "corrupted file"}")
    }
  }

  internal fun inspectStream(
    dis: DataInputStream,
    fileName: String,
    fileSizeBytes: Long,
    availableRamMb: Long,
    totalRamMb: Long,
  ): GgufInspectionResult {
    val magic = readUInt32LE(dis)
    if (magic != GGUF_MAGIC) {
      return invalidResult("Invalid file header: missing GGUF magic bytes.")
    }

    val version = readUInt32LE(dis)
    if (version !in 1..4) {
      return invalidResult("Unsupported GGUF format version: $version.")
    }

    val tensorCount = if (version >= 2) readUInt64LE(dis) else readUInt32LE(dis).toLong()
    val kvCount = if (version >= 2) readUInt64LE(dis) else readUInt32LE(dis).toLong()

    var architecture = ""
    var modelName = ""
    var fileTypeCode = -1
    var contextLength = 4096
    var supportsVision = false

    val toScan = kvCount.coerceAtMost(MAX_KV_SCAN.toLong()).toInt()
    for (i in 0 until toScan) {
      val key = readGgufString(dis) ?: break
      val valueType = readUInt32LE(dis)
      when {
        key == "general.architecture" && valueType == 8 -> {
          architecture = readGgufString(dis).orEmpty()
        }
        key == "general.name" && valueType == 8 -> {
          modelName = readGgufString(dis).orEmpty()
        }
        key == "general.file_type" && (valueType == 4 || valueType == 5) -> {
          fileTypeCode = readUInt32LE(dis)
        }
        key.endsWith(".context_length") && (valueType == 4 || valueType == 5) -> {
          contextLength = readUInt32LE(dis).coerceIn(512, 131072)
        }
        key.startsWith("clip.vision.") || key.contains("vision_tower") -> {
          supportsVision = true
          if (!skipGgufValue(dis, valueType)) break
        }
        else -> {
          if (!skipGgufValue(dis, valueType)) break
        }
      }
    }

    val resolvedArch = architecture.ifBlank { inferArchitectureFromName(fileName) }
    val quant = mapFileTypeToQuantization(fileTypeCode, fileName)
    val paramLabel = inferParameterCount(modelName + " " + fileName)
    // Estimated runtime RAM: file size + ~350MB KV cache & runtime overhead
    val estimatedRamMb = (fileSizeBytes / (1024L * 1024L)) + 350L

    val (status, reason) =
      evaluateCompatibility(
        architecture = resolvedArch,
        estimatedRamMb = estimatedRamMb,
        availableRamMb = availableRamMb,
        totalRamMb = totalRamMb,
      )

    return GgufInspectionResult(
      isValidGguf = true,
      version = version,
      tensorCount = tensorCount,
      modelName = modelName.ifBlank { fileName.removeSuffix(".gguf") },
      architecture = resolvedArch,
      quantization = quant,
      parameterCountLabel = paramLabel,
      maxContextLength = contextLength,
      supportsVision = supportsVision,
      estimatedRamMb = estimatedRamMb,
      compatibilityStatus = status,
      compatibilityReason = reason,
    )
  }

  private fun evaluateCompatibility(
    architecture: String,
    estimatedRamMb: Long,
    availableRamMb: Long,
    totalRamMb: Long,
  ): Pair<ModelCompatibilityStatus, String> {
    val archLower = architecture.lowercase()
    if (archLower.isNotBlank() && archLower != "unknown" && archLower !in SUPPORTED_ARCHITECTURES) {
      return ModelCompatibilityStatus.WARNING_HIGH_RAM to
        "Architecture '$architecture' is untested; Gemma GGUF models are recommended."
    }
    if (estimatedRamMb > totalRamMb * 0.85) {
      return ModelCompatibilityStatus.WARNING_HIGH_RAM to
        "Model requires ~${estimatedRamMb} MB RAM, which may exceed device capacity (${totalRamMb} MB total)."
    }
    if (estimatedRamMb > availableRamMb * 0.95) {
      return ModelCompatibilityStatus.WARNING_HIGH_RAM to
        "Low free RAM (${availableRamMb} MB free vs ~${estimatedRamMb} MB needed). Consider smaller context length or closing other apps."
    }
    return ModelCompatibilityStatus.COMPATIBLE to
      "Ready for local llama.cpp inference (~${estimatedRamMb} MB RAM estimated)."
  }

  private fun inferArchitectureFromName(name: String): String {
    val lower = name.lowercase()
    return when {
      "gemma-4" in lower || "gemma4" in lower -> "gemma4"
      "gemma-3" in lower || "gemma3" in lower -> "gemma3"
      "gemma-2" in lower || "gemma2" in lower -> "gemma2"
      "gemma" in lower -> "gemma"
      "qwen" in lower -> "qwen2"
      "phi" in lower -> "phi3"
      "llama" in lower -> "llama"
      else -> "unknown"
    }
  }

  private fun inferParameterCount(label: String): String {
    val match = Regex("""(\d+(?:\.\d+)?)\s*[bB]\b""").find(label)
    return match?.groupValues?.getOrNull(1)?.let { "${it}B" } ?: ""
  }

  private fun mapFileTypeToQuantization(code: Int, fileName: String): String {
    val fromCode =
      when (code) {
        0 -> "F32"
        1 -> "F16"
        2 -> "Q4_0"
        3 -> "Q4_1"
        7 -> "Q8_0"
        10 -> "Q2_K"
        12 -> "Q3_K_M"
        14 -> "Q4_K_S"
        15 -> "Q4_K_M"
        16 -> "Q5_K_S"
        17 -> "Q5_K_M"
        18 -> "Q6_K"
        19 -> "IQ2_XXS"
        20 -> "IQ2_XS"
        23 -> "IQ3_XXS"
        24 -> "IQ1_S"
        25 -> "IQ4_NL"
        26 -> "IQ3_S"
        29 -> "IQ4_XS"
        else -> null
      }
    if (fromCode != null) return fromCode
    val match = Regex("""(Q\d_[A-Z0-9_]+|IQ\d_[A-Z0-9_]+|F16|BF16)""", RegexOption.IGNORE_CASE).find(fileName)
    return match?.value?.uppercase() ?: "GGUF"
  }

  private fun readAvailableRamMb(context: Context): Long {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 4096L
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return info.availMem / (1024L * 1024L)
  }

  private fun readTotalRamMb(context: Context): Long {
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 8192L
    val info = ActivityManager.MemoryInfo()
    am.getMemoryInfo(info)
    return info.totalMem / (1024L * 1024L)
  }

  private fun readUInt32LE(dis: DataInputStream): Int {
    val b = ByteArray(4)
    dis.readFully(b)
    return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).int
  }

  private fun readUInt64LE(dis: DataInputStream): Long {
    val b = ByteArray(8)
    dis.readFully(b)
    return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).long
  }

  private fun readGgufString(dis: DataInputStream): String? {
    val len = readUInt64LE(dis)
    if (len < 0 || len > MAX_STRING_BYTES) return null
    val bytes = ByteArray(len.toInt())
    dis.readFully(bytes)
    return String(bytes, Charsets.UTF_8)
  }

  private fun skipGgufValue(dis: DataInputStream, type: Int): Boolean {
    return when (type) {
      0, 1, 7 -> { dis.skipBytes(1); true } // uint8, int8, bool
      2, 3 -> { dis.skipBytes(2); true } // uint16, int16
      4, 5, 6 -> { dis.skipBytes(4); true } // uint32, int32, float32
      10, 11, 12 -> { dis.skipBytes(8); true } // uint64, int64, float64
      8 -> readGgufString(dis) != null // string
      9 -> { // array
        val elemType = readUInt32LE(dis)
        val count = readUInt64LE(dis)
        if (count < 0 || count > 1_000_000L) return false
        for (i in 0 until count.toInt()) {
          if (!skipGgufValue(dis, elemType)) return false
        }
        true
      }
      else -> false
    }
  }

  private fun invalidResult(reason: String): GgufInspectionResult =
    GgufInspectionResult(
      isValidGguf = false,
      version = 0,
      tensorCount = 0L,
      modelName = "",
      architecture = "unknown",
      quantization = "Unknown",
      parameterCountLabel = "",
      maxContextLength = 0,
      supportsVision = false,
      estimatedRamMb = 0L,
      compatibilityStatus = ModelCompatibilityStatus.INCOMPATIBLE_FORMAT,
      compatibilityReason = reason,
    )
}
