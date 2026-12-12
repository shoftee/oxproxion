package io.github.stardomains3.oxproxion

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Workspace paths use forward slashes only and may not climb out of the folder. */
internal fun isUnsafeWorkspacePath(path: String): Boolean =
    path.contains("\\") || path.contains("..")

/**
 * [desiredName] with [timestamp] put before its extension, plus a counter for as long as
 * [isTaken] reports a collision. Example: "notes.txt" -> "notes_20231027_143000.txt"
 */
internal fun timestampedFilename(
    desiredName: String,
    timestamp: String,
    isTaken: (String) -> Boolean
): String {
    val baseName = desiredName.substringBeforeLast(".")
    val extension = desiredName.substringAfterLast(".", "")

    var candidateName = if (extension.isNotEmpty()) {
        "${baseName}_$timestamp.$extension"
    } else {
        "${baseName}_$timestamp"
    }

    // Safety loop: In the extremely rare case of a collision within the same second
    var counter = 1
    while (isTaken(candidateName)) {
        candidateName = if (extension.isNotEmpty()) {
            "${baseName}_${timestamp}_$counter.$extension"
        } else {
            "${baseName}_${timestamp}_$counter"
        }
        counter++
    }

    return candidateName
}

/**
 * The file tools the model can call. Listing, reading, opening, editing, copying and deleting
 * work inside the folder the user picked through the Storage Access Framework; creating files
 * and folders goes through MediaStore into Downloads/oxproxion.
 */
internal class WorkspaceFiles(
    private val context: Context,
    private val prefs: SharedPreferencesHelper,
) {
    /** Where a walk down the workspace tree ended. */
    private sealed interface Walk {
        class Reached(val dir: DocumentFile) : Walk
        class MissingDirectory(val name: String) : Walk
    }

    /** What sits at a file path below the workspace root. */
    private sealed interface Lookup {
        class Entry(val file: DocumentFile?) : Lookup
        class MissingDirectory(val name: String) : Lookup
    }

    private fun workspaceRoot(uriString: String): DocumentFile? =
        DocumentFile.fromTreeUri(context, uriString.toUri())

    /** Follows [dirNames] down from [from]; blank names (doubled or leading slashes) are skipped. */
    private fun descend(from: DocumentFile, dirNames: List<String>): Walk {
        var currentDir = from
        for (dirName in dirNames) {
            if (dirName.isBlank()) continue
            val nextDir = currentDir.findFile(dirName)
            if (nextDir == null || !nextDir.isDirectory) {
                return Walk.MissingDirectory(dirName)
            }
            currentDir = nextDir
        }
        return Walk.Reached(currentDir)
    }

    /**
     * Looks up [filepath] below [root]: every segment but the last must be an existing
     * directory. The entry itself may be absent or a directory; callers word that themselves.
     */
    private fun resolveInWorkspace(root: DocumentFile, filepath: String): Lookup {
        val pathParts = filepath.split("/")
        return when (val walk = descend(root, pathParts.dropLast(1))) {
            is Walk.MissingDirectory -> Lookup.MissingDirectory(walk.name)
            is Walk.Reached -> Lookup.Entry(walk.dir.findFile(pathParts.last()))
        }
    }

    suspend fun listFiles(path: String = ""): String {
        return withContext(Dispatchers.IO) {
            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: App does not have permission to read the folder yet. Tell the user to tap the 'Select Folder' button in the app settings to grant access."

            try {
                var currentDir = workspaceRoot(uriString)
                    ?: return@withContext "Error: Could not access the workspace folder."

                // Navigate to subfolder if a path was provided
                if (path.isNotBlank()) {
                    if (isUnsafeWorkspacePath(path)) {
                        return@withContext "Error: Invalid path characters."
                    }
                    currentDir = when (val walk = descend(currentDir, path.trim('/').split("/"))) {
                        is Walk.MissingDirectory -> return@withContext "Error: Subfolder '${walk.name}' not found."
                        is Walk.Reached -> walk.dir
                    }
                }

                if (!currentDir.canRead()) {
                    return@withContext "Error: Lost access to the folder. Ask the user to re-select it."
                }

                val fileList = mutableListOf<String>()
                val basePath = if (path.isNotBlank()) path.trimEnd('/') + "/" else ""

                for (doc in currentDir.listFiles()) {
                    val name = doc.name ?: continue
                    if (doc.isDirectory) {
                        // Mark directories so the AI knows it can navigate into them
                        fileList.add("[Folder] $basePath$name/")
                    } else if (doc.isFile) {
                        fileList.add("$basePath$name")
                    }
                }

                if (fileList.isEmpty()) {
                    "No files or folders found in '${if (path.isBlank()) "root" else path}'."
                } else {
                    "Available items:\n${fileList.joinToString("\n")}"
                }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error accessing folder: ${e.message}"
            }
        }
    }

    suspend fun readFile(filepath: String): String {
        return withContext(Dispatchers.IO) {
            if (isUnsafeWorkspacePath(filepath)) {
                return@withContext "Error: Invalid filepath. Backslashes and parent directories (..) are not allowed."
            }

            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: Folder permission not granted. Ask the user to grant folder access."

            try {
                val root = workspaceRoot(uriString)
                    ?: return@withContext "Error: Could not access the workspace folder."

                val targetFile = when (val found = resolveInWorkspace(root, filepath)) {
                    is Lookup.MissingDirectory -> return@withContext "Error: Directory '${found.name}' not found in path."
                    is Lookup.Entry -> found.file
                } ?: return@withContext "Error: File '$filepath' not found."

                if (!targetFile.isFile) return@withContext "Error: '$filepath' is not a file."

                // Limit size to ~10MB
                if (targetFile.length() > 10 * 1024 * 1024) {
                    return@withContext "Error: File is too large (max 10MB)."
                }

                context.contentResolver.openInputStream(targetFile.uri)?.use { inputStream ->
                    val content = inputStream.bufferedReader().readText()

                    // Check for binary by looking for null bytes
                    if (content.contains('\u0000')) {
                        return@withContext "Error: Binary files cannot be read. Only text files are supported."
                    }

                    return@withContext "File: $filepath\n\n$content"
                } ?: return@withContext "Error: Could not open input stream."

            } catch (e: Exception) {
                e.rethrowIfCancelled()
                return@withContext "Error reading file: ${e.message}"
            }
        }
    }

    suspend fun openFile(filepath: String, mimeType: String?): String {
        return withContext(Dispatchers.IO) {
            if (isUnsafeWorkspacePath(filepath)) {
                return@withContext "Error: Invalid filepath. Backslashes and parent directories (..) are not allowed."
            }

            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: Folder permission not granted. Ask the user to grant folder access."

            try {
                val root = workspaceRoot(uriString)
                    ?: return@withContext "Error: Could not access the workspace folder."

                val targetFile = when (val found = resolveInWorkspace(root, filepath)) {
                    is Lookup.MissingDirectory -> return@withContext "Error: Directory '${found.name}' not found in path."
                    is Lookup.Entry -> found.file
                } ?: return@withContext "Error: File '$filepath' not found."

                if (!targetFile.isFile) return@withContext "Error: '$filepath' is not a file."

                // Use the DocumentFile's URI directly - SAF grants us persistent access
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(
                        targetFile.uri,
                        mimeType ?: targetFile.type ?: "*/*"
                    )
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }

                // Check if any app can handle this
                if (intent.resolveActivity(context.packageManager) != null) {
                    context.startActivity(intent)
                    "Opening '$filepath'..."
                } else {
                    "Error: No app found to open this file type."
                }

            } catch (e: Exception) {
                e.rethrowIfCancelled()
                "Error opening file: ${e.message}"
            }
        }
    }

    suspend fun editFile(
        filepath: String,
        newContent: String,
        mimeType: String?
    ): String {
        return withContext(Dispatchers.IO) {
            if (isUnsafeWorkspacePath(filepath)) {
                return@withContext "Error: Invalid filepath. Backslashes and parent directories (..) are not allowed."
            }

            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: Folder permission not granted."

            try {
                val root = workspaceRoot(uriString)
                    ?: return@withContext "Error: Could not access workspace."

                val targetFile = when (val found = resolveInWorkspace(root, filepath)) {
                    is Lookup.MissingDirectory -> return@withContext "Error: Directory '${found.name}' not found in path."
                    is Lookup.Entry -> found.file
                }
                if (targetFile == null || !targetFile.isFile) {
                    return@withContext "Error: File '$filepath' does not exist. Use 'make_file' to create new files."
                }

                // "w" mode truncates the file before writing
                context.contentResolver.openOutputStream(targetFile.uri, "w")?.use { outputStream ->
                    outputStream.write(newContent.toByteArray(Charsets.UTF_8))
                    outputStream.flush()
                } ?: return@withContext "Error: Could not open file for writing."

                "File '$filepath' successfully updated."

            } catch (e: Exception) {
                e.rethrowIfCancelled()
                Log.e("EditFile", "Error editing file", e)
                "Error editing file: ${e.message}"
            }
        }
    }

    suspend fun copyFile(sourcePath: String, destinationPath: String): String {
        return withContext(Dispatchers.IO) {
            if (isUnsafeWorkspacePath(sourcePath) || isUnsafeWorkspacePath(destinationPath)) {
                return@withContext "Error: Invalid paths. Backslashes and parent directories (..) are not allowed."
            }

            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: Folder permission not granted. Ask the user to grant folder access."

            try {
                val rootDocumentFile = workspaceRoot(uriString)
                    ?: return@withContext "Error: Could not access the workspace folder."

                val sourceFile = when (val found = resolveInWorkspace(rootDocumentFile, sourcePath)) {
                    is Lookup.MissingDirectory -> return@withContext "Error: Source directory '${found.name}' not found in path '$sourcePath'."
                    is Lookup.Entry -> found.file
                }
                if (sourceFile == null || !sourceFile.isFile) {
                    return@withContext "Error: Source file '$sourcePath' not found."
                }

                val destParts = destinationPath.split("/")
                val desiredDestFilename = destParts.last()

                // Unlike the source side, missing destination folders are created on the way down.
                var destParentDir = rootDocumentFile
                if (destParts.size > 1) {
                    for (i in 0 until destParts.size - 1) {
                        val dirName = destParts[i]
                        if (dirName.isBlank()) continue

                        var nextDir = destParentDir.findFile(dirName)
                        if (nextDir == null) {
                            nextDir = destParentDir.createDirectory(dirName)
                            if (nextDir == null) {
                                return@withContext "Error: Could not create destination directory '$dirName'."
                            }
                        } else if (!nextDir.isDirectory) {
                            return@withContext "Error: Destination path component '$dirName' exists but is not a directory."
                        }
                        destParentDir = nextDir
                    }
                }

                // An existing file is never overwritten; the copy gets a timestamped name instead.
                var finalDestFilename = desiredDestFilename
                val existingFile = destParentDir.findFile(desiredDestFilename)

                if (existingFile != null && existingFile.isFile) {
                    finalDestFilename = generateUniqueFilename(destParentDir, desiredDestFilename)
                }

                val mimeType = sourceFile.type ?: "application/octet-stream"

                val newDestFile = destParentDir.createFile(mimeType, finalDestFilename)

                if (newDestFile == null) {
                    return@withContext "Error: Failed to create destination file '$finalDestFilename'."
                }

                context.contentResolver.openInputStream(sourceFile.uri)?.use { input ->
                    context.contentResolver.openOutputStream(newDestFile.uri)?.use { output ->
                        input.copyTo(output)
                    }
                } ?: throw Exception("Failed to open streams for copy operation.")

                val actualPath = if (destParts.size > 1) {
                    destParts.dropLast(1).joinToString("/") + "/" + finalDestFilename
                } else {
                    finalDestFilename
                }

                "Successfully copied '$sourcePath' to '$actualPath'."

            } catch (e: Exception) {
                e.rethrowIfCancelled()
                Log.e("CopyFile", "Error copying file", e)
                "Error copying file: ${e.message}"
            }
        }
    }

    private fun generateUniqueFilename(
        parentDir: DocumentFile,
        desiredName: String
    ): String {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return timestampedFilename(desiredName, timestamp) { parentDir.findFile(it) != null }
    }

    /**
     * Deletes each of [filepaths] and returns one result line per path. [onSummary] gets the
     * short version meant for the user, from the IO dispatcher, once every path was tried.
     */
    suspend fun deleteFiles(filepaths: List<String>, onSummary: (String) -> Unit): String {
        return withContext(Dispatchers.IO) {
            val uriString = prefs.getSafFolderUri()
                ?: return@withContext "Error: Folder permission not granted. Please grant workspace access first."

            val rootDocumentFile = workspaceRoot(uriString)
                ?: return@withContext "Error: Could not access the workspace folder."

            if (filepaths.size > 9) {
                return@withContext "Error: Too many files (maximum 15 per request)."
            }

            val results = mutableListOf<String>()
            var successCount = 0

            for (filepath in filepaths) {
                if (isUnsafeWorkspacePath(filepath) || filepath.isBlank()) {
                    results.add("'$filepath': Invalid or dangerous path")
                    continue
                }

                val pathParts = filepath.split("/").filter { it.isNotBlank() }
                if (pathParts.isEmpty()) {
                    results.add("'$filepath': Invalid path")
                    continue
                }

                val filename = pathParts.last()
                val currentDir = when (val walk = descend(rootDocumentFile, pathParts.dropLast(1))) {
                    is Walk.MissingDirectory -> {
                        results.add("'$filepath': Directory '${walk.name}' not found")
                        continue
                    }

                    is Walk.Reached -> walk.dir
                }

                val targetFile = currentDir.findFile(filename)
                if (targetFile == null || !targetFile.isFile) {
                    results.add("'$filepath': File not found")
                } else {
                    val deleted = targetFile.delete()
                    if (deleted) {
                        results.add("'$filepath': Successfully deleted")
                        successCount++
                    } else {
                        results.add("'$filepath': Delete operation failed")
                    }
                }
            }

            val summary = if (filepaths.size == 1) {
                results.first()
            } else {
                "Deleted $successCount of ${filepaths.size} files."
            }

            onSummary(summary)
            results.joinToString("\n")
        }
    }

    fun saveFile(
        filename: String,
        content: String,
        mimeType: String,
        subfolder: String = ""
    ) {
        // Sanitize the subfolder path (remove leading slashes, prevent directory traversal)
        val safeSubfolder = subfolder.trim().removePrefix("/").removeSuffix("/")
        if (safeSubfolder.contains("..")) {
            throw Exception("Invalid path: Directory traversal not allowed.")
        }

        // Construct the relative path (e.g., "Downloads/oxproxion" or "Downloads/oxproxion/Skills")
        val relativePath = if (safeSubfolder.isNotBlank()) {
            "${Environment.DIRECTORY_DOWNLOADS}/oxproxion/$safeSubfolder"
        } else {
            "${Environment.DIRECTORY_DOWNLOADS}/oxproxion"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }

        // Check if file already exists in that path to prevent MediaStore crash on duplicate names
        // MediaStore throws an error if you insert a file with the exact same name in the same folder.
        val baseName = filename.substringBeforeLast(".")
        val extension = filename.substringAfterLast(".", "")
        var finalFilename = filename

        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        val selection =
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val selectionArgs = arrayOf(filename, "%$relativePath%")

        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                // File exists, append timestamp to make it unique
                val timestamp =
                    SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
                finalFilename = if (extension.isNotBlank()) {
                    "${baseName}_$timestamp.$extension"
                } else {
                    "${baseName}_$timestamp"
                }
            }
        }

        // Update the values with the final filename (in case it was renamed)
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, finalFilename)

        val uri = context.contentResolver
            .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw Exception("MediaStore insert failed")

        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(content.toByteArray())
        } ?: throw Exception("Cannot open output stream")
    }

    fun createFolder(folderPath: String) {
        if (isUnsafeWorkspacePath(folderPath)) {
            throw Exception("Invalid path: Backslashes and parent directories (..) are not allowed.")
        }

        val safeFolderPath = folderPath.trim().removePrefix("/").removeSuffix("/")
        if (safeFolderPath.isBlank()) {
            throw Exception("Folder path cannot be empty.")
        }

        // Construct the relative path (e.g., "Downloads/oxproxion/Archives")
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/oxproxion/$safeFolderPath"

        // Quirk: MediaStore only creates folders when a file is created inside them.
        // So, we create a temporary dummy file, then delete it. The folder remains!
        val dummyFilename = ".folder_placeholder_temp"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, dummyFilename)
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }

        val uri = context.contentResolver
            .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw Exception("Failed to create folder (MediaStore insert failed)")

        // Immediately delete the dummy file
        context.contentResolver.delete(uri, null, null)
    }
}
