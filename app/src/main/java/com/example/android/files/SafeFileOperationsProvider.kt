package com.example.android.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.agent.safety.InputSanitizer
import com.example.data.repositories.AgentRepository
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
data class SafeFileEntry(
  val name: String,
  val uriString: String,
  val isDirectory: Boolean,
  val sizeBytes: Long,
  val mimeType: String,
)

class SafeFileOperationsProvider(
  private val context: Context,
  private val agentRepository: AgentRepository,
) {

  suspend fun persistTreePermission(treeUri: Uri): Result<String> = runCatching {
    val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    context.contentResolver.takePersistableUriPermission(treeUri, flags)
    val doc = DocumentFile.fromTreeUri(context, treeUri)
      ?: error("Unable to open selected folder.")
    val name = doc.name ?: treeUri.lastPathSegment ?: "Authorized Folder"
    agentRepository.addAuthorizedFolder(treeUri.toString(), name)
    name
  }

  suspend fun listAuthorizedRootFolders(): List<SafeFileEntry> {
    val folders = agentRepository.getAuthorizedFolders()
    return folders.mapNotNull { folder ->
      val uri = runCatching { Uri.parse(folder.treeUri) }.getOrNull() ?: return@mapNotNull null
      val doc = DocumentFile.fromTreeUri(context, uri)
      if (doc != null && doc.exists()) {
        SafeFileEntry(
          name = doc.name ?: folder.displayName,
          uriString = folder.treeUri,
          isDirectory = true,
          sizeBytes = 0L,
          mimeType = "vnd.android.document/directory",
        )
      } else {
        null
      }
    }
  }

  suspend fun browseFolder(treeOrDocUriString: String): Result<List<SafeFileEntry>> = runCatching {
    val folder = resolveAuthorizedFolder(treeOrDocUriString)
    folder.listFiles().take(100).map { child ->
      SafeFileEntry(
        name = child.name ?: "Unnamed",
        uriString = child.uri.toString(),
        isDirectory = child.isDirectory,
        sizeBytes = child.length(),
        mimeType = child.type ?: "",
      )
    }
  }

  suspend fun searchAuthorizedFiles(query: String, limit: Int = 30): List<SafeFileEntry> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    val results = mutableListOf<SafeFileEntry>()
    val roots = agentRepository.getAuthorizedFolders()
    for (root in roots) {
      val uri = runCatching { Uri.parse(root.treeUri) }.getOrNull() ?: continue
      val doc = DocumentFile.fromTreeUri(context, uri) ?: continue
      searchRecursive(doc, q, results, limit, depth = 0)
      if (results.size >= limit) break
    }
    return results
  }

  private fun searchRecursive(
    dir: DocumentFile,
    query: String,
    out: MutableList<SafeFileEntry>,
    limit: Int,
    depth: Int,
  ) {
    if (depth > 3 || out.size >= limit) return
    dir.listFiles().forEach { child ->
      if (out.size >= limit) return
      val name = child.name ?: ""
      if (name.lowercase().contains(query)) {
        out.add(
          SafeFileEntry(
            name = name,
            uriString = child.uri.toString(),
            isDirectory = child.isDirectory,
            sizeBytes = child.length(),
            mimeType = child.type ?: "",
          )
        )
      }
      if (child.isDirectory) {
        searchRecursive(child, query, out, limit, depth + 1)
      }
    }
  }

  suspend fun readTextFile(fileUriString: String, maxChars: Int = 16000): Result<String> = runCatching {
    val file = resolveAuthorizedDocument(fileUriString)
    require(!file.isDirectory) { "Target is a folder, not a file." }
    context.contentResolver.openInputStream(file.uri)?.use { input ->
      input.bufferedReader().readText().take(maxChars)
    } ?: error("Cannot read file stream.")
  }

  suspend fun createTextFile(
    folderUriString: String,
    fileName: String,
    content: String,
  ): Result<SafeFileEntry> = runCatching {
    val safeName = InputSanitizer.sanitizeFileName(fileName)
    val folder = resolveAuthorizedFolder(folderUriString)
    val mime = if (safeName.endsWith(".md")) "text/markdown" else "text/plain"
    val created = folder.createFile(mime, safeName)
      ?: error("Could not create '$safeName' in the selected folder.")
    context.contentResolver.openOutputStream(created.uri)?.use { out ->
      out.write(content.toByteArray(Charsets.UTF_8))
    } ?: error("Cannot write to newly created file.")
    SafeFileEntry(
      name = created.name ?: safeName,
      uriString = created.uri.toString(),
      isDirectory = false,
      sizeBytes = created.length(),
      mimeType = mime,
    )
  }

  suspend fun renameFile(fileUriString: String, newName: String): Result<String> = runCatching {
    val safeName = InputSanitizer.sanitizeFileName(newName)
    val doc = resolveAuthorizedDocument(fileUriString)
    val ok = doc.renameTo(safeName)
    if (!ok) error("Android storage provider rejected renaming to '$safeName'.")
    "Renamed to $safeName."
  }

  suspend fun copyFile(sourceUriString: String, targetFolderUriString: String): Result<SafeFileEntry> =
    runCatching {
      val source = resolveAuthorizedDocument(sourceUriString)
      val targetFolder = resolveAuthorizedFolder(targetFolderUriString)
      val name = InputSanitizer.sanitizeFileName(source.name ?: "copied_file")
      val mime = source.type ?: "application/octet-stream"
      val dest = targetFolder.createFile(mime, name)
        ?: error("Unable to create destination file '$name'.")
      context.contentResolver.openInputStream(source.uri)?.use { input ->
        context.contentResolver.openOutputStream(dest.uri)?.use { output ->
          input.copyTo(output)
        }
      } ?: error("Failed copying file stream.")
      SafeFileEntry(
        name = dest.name ?: name,
        uriString = dest.uri.toString(),
        isDirectory = false,
        sizeBytes = dest.length(),
        mimeType = mime,
      )
    }

  suspend fun moveFile(sourceUriString: String, targetFolderUriString: String): Result<SafeFileEntry> =
    runCatching {
      val copied = copyFile(sourceUriString, targetFolderUriString).getOrThrow()
      val source = resolveAuthorizedDocument(sourceUriString)
      val deleted = source.delete()
      if (!deleted) {
        error("Copied to destination, but could not delete original file.")
      }
      copied
    }

  suspend fun deleteFile(fileUriString: String): Result<String> = runCatching {
    val doc = resolveAuthorizedDocument(fileUriString)
    val name = doc.name ?: fileUriString
    val ok = doc.delete()
    if (!ok) error("Failed to delete '$name'.")
    "Deleted '$name'."
  }

  fun exportToAppExports(fileName: String, content: String): File {
    val dir = File(context.filesDir, "exports").apply { mkdirs() }
    val safeName = InputSanitizer.sanitizeFileName(fileName)
    val target = File(dir, safeName)
    require(target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
      "Invalid export path."
    }
    target.writeText(content, Charsets.UTF_8)
    return target
  }

  fun listAppWorkspaceFiles(): List<String> {
    val dir = File(context.filesDir, "workspace").apply { mkdirs() }
    return dir.listFiles()?.filter { it.isFile }?.map { "${it.name} (${it.length()} bytes)" }?.sorted()
      ?: emptyList()
  }

  fun saveAppWorkspaceFile(fileName: String, content: String): Result<String> = runCatching {
    val dir = File(context.filesDir, "workspace").apply { mkdirs() }
    val safeName = InputSanitizer.sanitizeFileName(fileName)
    val target = File(dir, safeName)
    require(target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
      "Target path escaped app workspace."
    }
    target.writeText(content, Charsets.UTF_8)
    "Saved app-owned file '$safeName' (${target.length()} bytes)."
  }

  fun readAppWorkspaceFile(fileName: String, maxChars: Int = 16000): Result<String> = runCatching {
    val dir = File(context.filesDir, "workspace").apply { mkdirs() }
    val safeName = InputSanitizer.sanitizeFileName(fileName)
    val target = File(dir, safeName)
    require(target.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
      "Target path escaped app workspace."
    }
    require(target.exists() && target.isFile) { "App file '$safeName' does not exist." }
    target.readText(Charsets.UTF_8).take(maxChars)
  }

  private suspend fun resolveAuthorizedFolder(uriString: String): DocumentFile {
    require(InputSanitizer.isSafeContentUri(uriString)) { "Invalid content URI." }
    val authorizedRoots = agentRepository.getAuthorizedFolders().map { it.treeUri }
    val uri = Uri.parse(uriString)
    // Verify URI matches a persisted SAF tree or is a child within one
    val isPersisted =
      authorizedRoots.any { it == uriString } ||
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    val doc = DocumentFile.fromTreeUri(context, uri) ?: DocumentFile.fromSingleUri(context, uri)
    require(doc != null && doc.exists() && doc.isDirectory) {
      "Folder is missing or not authorized. Add a folder under Agent Tools > Authorized Folders first."
    }
    if (!isPersisted && authorizedRoots.none { uriString.startsWith(it.substringBefore("%2F")) }) {
      // Check authority matches an authorized tree
      val authAuthority = authorizedRoots.mapNotNull { Uri.parse(it).authority }.toSet()
      require(uri.authority in authAuthority) {
        "Folder is outside user-authorized SAF locations."
      }
    }
    return doc
  }

  private suspend fun resolveAuthorizedDocument(uriString: String): DocumentFile {
    require(InputSanitizer.isSafeContentUri(uriString)) { "Invalid document URI." }
    val authorizedRoots = agentRepository.getAuthorizedFolders().map { it.treeUri }
    require(authorizedRoots.isNotEmpty()) {
      "No user-authorized SAF folders configured. Grant a folder in Agent Tools first."
    }
    val uri = Uri.parse(uriString)
    val allowedAuthorities = authorizedRoots.mapNotNull { Uri.parse(it).authority }.toSet()
    require(uri.authority in allowedAuthorities) {
      "File URI is outside user-authorized folders."
    }
    val doc = DocumentFile.fromSingleUri(context, uri)
    require(doc != null && doc.exists()) { "Authorized document does not exist or permission expired." }
    return doc
  }
}
