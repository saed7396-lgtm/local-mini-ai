package com.example.data.repositories

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.ai.inference.GgufInspector
import com.example.core.model.LocalModelInfo
import com.example.core.model.ModelCompatibilityStatus
import com.example.data.database.LocalModelDao
import com.example.data.database.LocalModelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

class ModelRepository(
  private val context: Context,
  private val localModelDao: LocalModelDao,
) {
  private val modelsDir: File
    get() = File(context.filesDir, "models").apply { mkdirs() }

  fun observeModels(): Flow<List<LocalModelInfo>> =
    localModelDao.observeAll().map { list ->
      list.map { entity ->
        val fileExists = File(entity.localPath).exists()
        val domain = entity.toDomain()
        if (!fileExists) {
          domain.copy(
            compatibilityStatus = ModelCompatibilityStatus.MISSING_FILE,
            compatibilityReason = "Model file missing from app storage.",
          )
        } else {
          domain
        }
      }
    }

  suspend fun getModels(): List<LocalModelInfo> =
    localModelDao.getAll().map { it.toDomain() }

  suspend fun getModelById(id: String): LocalModelInfo? =
    localModelDao.getById(id)?.toDomain()

  suspend fun importModelFromUri(
    uri: Uri,
    onProgress: (Float) -> Unit = {},
  ): Result<LocalModelInfo> =
    withContext(Dispatchers.IO) {
      runCatching {
        val resolver = context.contentResolver
        val (displayName, reportedSize) = queryDisplayNameAndSize(uri)
        val safeName = sanitizeModelFileName(displayName)
        require(safeName.endsWith(".gguf", ignoreCase = true)) {
          "Unsupported file format. Please select a .gguf model file."
        }

        val modelId = UUID.randomUUID().toString()
        val destFile = File(modelsDir, "${modelId}_$safeName")

        resolver.openInputStream(uri)?.use { input ->
          FileOutputStream(destFile).use { output ->
            val buffer = ByteArray(256 * 1024)
            var copied = 0L
            while (true) {
              val read = input.read(buffer)
              if (read <= 0) break
              output.write(buffer, 0, read)
              copied += read
              if (reportedSize > 0) {
                onProgress((copied.toFloat() / reportedSize.toFloat()).coerceIn(0f, 1f))
              }
            }
          }
        } ?: error("Cannot open selected model file.")

        val inspection = GgufInspector.inspectFile(destFile, context)
        if (inspection.compatibilityStatus == ModelCompatibilityStatus.INCOMPATIBLE_FORMAT) {
          destFile.delete()
          error(inspection.compatibilityReason)
        }

        val shaPrefix = computeSha256Prefix(destFile)
        val info =
          LocalModelInfo(
            id = modelId,
            displayName =
              inspection.modelName.ifBlank {
                safeName.removeSuffix(".gguf").replace('-', ' ').replace('_', ' ')
              },
            fileName = safeName,
            localPath = destFile.absolutePath,
            sourceUri = uri.toString(),
            sizeBytes = destFile.length(),
            architecture = inspection.architecture,
            quantization = inspection.quantization,
            parameterCountLabel = inspection.parameterCountLabel,
            contextLengthMax = inspection.maxContextLength,
            supportsVision = inspection.supportsVision,
            compatibilityStatus = inspection.compatibilityStatus,
            compatibilityReason = inspection.compatibilityReason,
            importedAt = System.currentTimeMillis(),
            lastUsedAt = 0L,
          )
        localModelDao.upsert(info.toEntity())
        info
      }
    }

  suspend fun discoverLocalModels(): Int =
    withContext(Dispatchers.IO) {
      val existingPaths = localModelDao.getAll().map { it.localPath }.toSet()
      var discovered = 0
      modelsDir.listFiles()?.forEach { file ->
        if (file.isFile && file.name.endsWith(".gguf", ignoreCase = true) && file.absolutePath !in existingPaths) {
          val inspection = GgufInspector.inspectFile(file, context)
          val info =
            LocalModelInfo(
              id = UUID.randomUUID().toString(),
              displayName = inspection.modelName.ifBlank { file.nameWithoutExtension },
              fileName = file.name,
              localPath = file.absolutePath,
              sizeBytes = file.length(),
              architecture = inspection.architecture,
              quantization = inspection.quantization,
              parameterCountLabel = inspection.parameterCountLabel,
              contextLengthMax = inspection.maxContextLength,
              supportsVision = inspection.supportsVision,
              compatibilityStatus = inspection.compatibilityStatus,
              compatibilityReason = inspection.compatibilityReason,
              importedAt = System.currentTimeMillis(),
            )
          localModelDao.upsert(info.toEntity())
          discovered++
        }
      }
      discovered
    }

  suspend fun markModelUsed(modelId: String) {
    val existing = localModelDao.getById(modelId) ?: return
    localModelDao.upsert(existing.copy(lastUsedAt = System.currentTimeMillis()))
  }

  suspend fun deleteModel(modelId: String) {
    withContext(Dispatchers.IO) {
      val existing = localModelDao.getById(modelId)
      if (existing != null) {
        runCatching { File(existing.localPath).delete() }
        localModelDao.deleteById(modelId)
      }
    }
  }

  private fun queryDisplayNameAndSize(uri: Uri): Pair<String, Long> {
    var name = "model.gguf"
    var size = -1L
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

  private fun sanitizeModelFileName(raw: String): String {
    val clean = raw.substringAfterLast('/').substringAfterLast('\\')
    return clean.replace(Regex("[^a-zA-Z0-9._-]"), "_")
  }

  private fun computeSha256Prefix(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
      val buf = ByteArray(8192)
      val read = input.read(buf)
      if (read > 0) digest.update(buf, 0, read)
    }
    return digest.digest().take(6).joinToString("") { "%02x".format(it) }
  }

  private fun LocalModelEntity.toDomain(): LocalModelInfo =
    LocalModelInfo(
      id = id,
      displayName = displayName,
      fileName = fileName,
      localPath = localPath,
      sourceUri = sourceUri,
      sizeBytes = sizeBytes,
      architecture = architecture,
      quantization = quantization,
      parameterCountLabel = parameterCountLabel,
      contextLengthMax = contextLengthMax,
      supportsVision = supportsVision,
      compatibilityStatus = compatibilityStatus,
      compatibilityReason = compatibilityReason,
      importedAt = importedAt,
      lastUsedAt = lastUsedAt,
    )

  private fun LocalModelInfo.toEntity(): LocalModelEntity =
    LocalModelEntity(
      id = id,
      displayName = displayName,
      fileName = fileName,
      localPath = localPath,
      sourceUri = sourceUri,
      sizeBytes = sizeBytes,
      architecture = architecture,
      quantization = quantization,
      parameterCountLabel = parameterCountLabel,
      contextLengthMax = contextLengthMax,
      supportsVision = supportsVision,
      compatibilityStatus = compatibilityStatus,
      compatibilityReason = compatibilityReason,
      importedAt = importedAt,
      lastUsedAt = lastUsedAt,
    )
}
