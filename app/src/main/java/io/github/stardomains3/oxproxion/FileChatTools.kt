package io.github.stardomains3.oxproxion

import android.util.Log
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

// Tools that work on the files of the Download/oxproxion workspace.

internal val makeFileTool = ChatTool(
    name = "make_file",
    description = "Creates a text file (e.g., .txt, .md, .html, .json) and saves it to the Download/oxproxion workspace. Content should be plain text or structured text. **Important:** Use RAW, UNESCAPED content in the 'content' parameter - it gets written directly to disk as-is via OutputStream. No HTML entities, no escaping needed. Only use when the user specifically asks for a file to be made.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filename") {
                put("type", "string")
                put(
                    "description",
                    "The name of the text file to create, including extension (e.g., summary.txt, data.json)."
                )
            }
            putJsonObject("content") {
                put("type", "string")
                put(
                    "description",
                    "The plain text content for the file (e.g., summary or JSON data)."
                )
            }
            putJsonObject("mimetype") {
                put("type", "string")
                put(
                    "description",
                    "MIME type for the text file, e.g., text/plain, application/json, text/markdown."
                )
            }
            putJsonObject("subfolder") {
                put("type", "string")
                put(
                    "description",
                    "Optional subfolder inside the oxproxion workspace to save the file into (e.g., 'Skills', 'Notes'). Leave empty to save in the root oxproxion folder."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("filename"))
            add(JsonPrimitive("content"))
            add(JsonPrimitive("mimetype"))
        }
    },
    failure = { "Error creating file: ${it.message}" },
) { arguments ->
    val filename = arguments["filename"]?.jsonPrimitive?.content ?: ""
    val content = arguments["content"]?.jsonPrimitive?.content ?: ""
    val mimeType = arguments["mimetype"]?.jsonPrimitive?.content ?: "text/plain"
    val subfolder = arguments["subfolder"]?.jsonPrimitive?.contentOrNull ?: ""

    if (filename.isBlank() || content.isBlank()) {
        "Error: filename or content empty."
    } else {
        workspaceFiles.saveFile(filename, content, mimeType, subfolder)

        val displayPath =
            if (subfolder.isNotBlank()) "oxproxion/$subfolder/$filename" else "oxproxion/$filename"
        toolEvent("File saved to Downloads: $displayPath")
        "File “$filename” successfully created in Downloads/$displayPath."
    }
}

internal val createFolderTool = ChatTool(
    name = "create_folder",
    description = "Creates a new subfolder in the Download/oxproxion workspace. Use this when the user explicitly asks to create a folder or organize files into a new directory.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("folder_path") {
                put("type", "string")
                put(
                    "description",
                    "The name or relative path of the folder to create (e.g., 'Archives' or 'Projects/Web')."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("folder_path")) }
    },
    failure = { "Error creating folder: ${it.message}" },
) { arguments ->
    val folderPath = arguments["folder_path"]?.jsonPrimitive?.content
    if (folderPath != null) {
        workspaceFiles.createFolder(folderPath)
        "Folder '$folderPath' created successfully."
    } else {
        "Error: No folder_path provided."
    }
}

internal val listOxproxionFilesTool = ChatTool(
    name = "list_oxproxion_files",
    description = "Lists all files and subfolders in the Download/oxproxion folder or a specified subfolder. Returns names with relative paths (e.g., 'Skills/data.json'). Use this to find files before reading them.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("path") {
                put("type", "string")
                put(
                    "description",
                    "Optional subfolder path to list (e.g., 'Skills'). Leave empty or omit to list the root Download/oxproxion folder."
                )
            }
        }
        putJsonArray("required") {} // Path is optional
    },
    failure = { "Error listing files: ${it.message}" },
) { arguments ->
    val path = arguments["path"]?.jsonPrimitive?.contentOrNull ?: ""
    workspaceFiles.listFiles(path)
}

internal val readOxproxionFileTool = ChatTool(
    name = "read_oxproxion_file",
    description = "Reads the contents of a single text file from the Download/oxproxion workspace. Only reads text-based files (e.g., .txt, .md, .json). Use list_oxproxion_files first to see available files and their paths.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filepath") {
                put("type", "string")
                put(
                    "description",
                    "The relative path of the file to read (e.g., 'notes.txt' or 'Skills/data.json')."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("filepath")) }
    },
    failure = { "Error reading file: ${it.message}" },
) { arguments ->
    val filepath = arguments["filepath"]?.jsonPrimitive?.content
    if (filepath != null) {
        workspaceFiles.readFile(filepath)
    } else {
        "Error: No filepath provided."
    }
}

internal val editFileTool = ChatTool(
    name = "edit_file",
    description = "Overwrites an existing file in the Download/oxproxion workspace with new content. Use this when the user wants to update, modify, or edit an existing file. IMPORTANT: You must provide the COMPLETE new content of the file, not just the changes. The entire file will be replaced.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filepath") {
                put("type", "string")
                put(
                    "description",
                    "The relative path of the existing file to overwrite (e.g., 'notes.txt' or 'Skills/data.json')."
                )
            }
            putJsonObject("content") {
                put("type", "string")
                put("description", "The COMPLETE new content to write to the file.")
            }
            putJsonObject("mimetype") {
                put("type", "string")
                put(
                    "description",
                    "Optional MIME type (e.g., 'text/plain', 'application/json'). If omitted, it attempts to keep the original type or defaults to text/plain."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("filepath"))
            add(JsonPrimitive("content"))
        }
    },
    failure = { e ->
        Log.e("ToolCall", "Error executing edit_file", e)
        "Error editing file: ${e.message}"
    },
) { arguments ->
    val filepath = arguments["filepath"]?.jsonPrimitive?.contentOrNull
    val content = arguments["content"]?.jsonPrimitive?.contentOrNull
    val mimeType = arguments["mimetype"]?.jsonPrimitive?.contentOrNull

    if (filepath.isNullOrBlank() || content == null) {
        "Error: filepath and content are required."
    } else {
        // Pass null for mimeType if not provided; helper will detect or default
        workspaceFiles.editFile(filepath, content, mimeType)
    }
}

internal val copyFileTool = ChatTool(
    name = "copy_file",
    description = "Copies an existing file to a new location or renames it. You can use this to create backups. If the destination file already exists, a timestamp will be appended to the new filename to prevent overwriting (e.g., 'notes.bak' becomes 'notes_20231027_143000.bak').",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("source_filepath") {
                put("type", "string")
                put(
                    "description",
                    "The relative path of the existing file to copy/rename (e.g., 'sharelocation.md')."
                )
            }
            putJsonObject("destination_path") {
                put("type", "string")
                put(
                    "description",
                    "The desired new path. Can be a new filename (e.g., 'sharelocation.bak') or a path with subfolder (e.g., 'Backups/sharelocation.md')."
                )
            }
        }
        putJsonArray("required") {
            add(JsonPrimitive("source_filepath"))
            add(JsonPrimitive("destination_path"))
        }
    },
    failure = { e ->
        Log.e("ToolCall", "Error executing copy_file", e)
        "Error copying file: ${e.message}"
    },
) { arguments ->
    val sourcePath = arguments["source_filepath"]?.jsonPrimitive?.contentOrNull
    val destPath = arguments["destination_path"]?.jsonPrimitive?.contentOrNull

    if (sourcePath.isNullOrBlank() || destPath.isNullOrBlank()) {
        "Error: Both source_filepath and destination_path are required."
    } else {
        workspaceFiles.copyFile(sourcePath, destPath)
    }
}

internal val openFileTool = ChatTool(
    name = "open_file",
    description = "Opens an existing file from the Download/oxproxion workspace using the system's default app (e.g., opens PDFs in a PDF viewer, images in gallery). Use this when the user wants to view a file.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filepath") {
                put("type", "string")
                put(
                    "description",
                    "The relative path of the file to open (e.g., 'document.pdf' or 'Skills/image.png')."
                )
            }
            putJsonObject("mimetype") {
                put("type", "string")
                put(
                    "description",
                    "Optional MIME type hint (e.g., 'application/pdf', 'image/png'). If not provided, the system will infer from file extension."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("filepath")) }
    },
    failure = { "Error opening file: ${it.message}" },
) { arguments ->
    val filepath = arguments["filepath"]?.jsonPrimitive?.content
    val mimeType = arguments["mimetype"]?.jsonPrimitive?.content

    if (filepath != null) {
        workspaceFiles.openFile(filepath, mimeType)
    } else {
        "Error: No filepath provided."
    }
}

internal val deleteFilesTool = ChatTool(
    name = "delete_files",
    description = "Deletes one or more files(up to 9) from the Download/oxproxion workspace folder. Use this when the user wants to remove files.",
    parameters = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            putJsonObject("filepaths") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "string")
                }
                put(
                    "description",
                    "List of file paths to delete. Always provide as an array, even if deleting just one file. " +
                            "Paths must be relative to the workspace root (e.g. ['notes.txt', 'Skills/draft.json'])."
                )
            }
        }
        putJsonArray("required") { add(JsonPrimitive("filepaths")) }
    },
    failure = { "Error deleting files: ${it.message}" },
) { arguments ->
    val filepaths = parseFilepaths(arguments["filepaths"], json)

    if (filepaths.isNotEmpty()) {
        workspaceFiles.deleteFiles(filepaths) { summary ->
            toast(summary)
        }
    } else {
        "Error: No filepaths provided."
    }
}

/**
 * The paths of a `filepaths` argument. Models do not reliably send the array the schema asks
 * for: a single path as a string and an array written out inside a string both occur.
 */
internal fun parseFilepaths(element: JsonElement?, json: Json): List<String> {
    return when (element) {
        is JsonArray -> {
            element.mapNotNull { it.jsonPrimitive.contentOrNull?.trim() }
                .filter { it.isNotBlank() }
        }

        is JsonPrimitive -> {
            if (!element.isString) return emptyList()

            val content = element.content.trim()

            // Case 1: LLM sent a stringified JSON array like: ["file1.txt", "file2.txt"]
            if (content.startsWith("[") && content.endsWith("]")) {
                try {
                    json.decodeFromString<List<String>>(content)
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                } catch (e: Exception) {
                    // Fallback: treat as single path
                    listOf(content.removeSurrounding("\"").trim())
                }
            }
            // Case 2: Single filepath sent as string
            else {
                listOf(content)
            }
        }

        else -> emptyList()
    }
}
