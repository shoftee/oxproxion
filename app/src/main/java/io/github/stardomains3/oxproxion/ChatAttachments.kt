package io.github.stardomains3.oxproxion

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.widget.PopupMenu
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.stardomains3.oxproxion.databinding.FragmentChatBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/** A text file whose content goes into the next message. */
data class AttachedFile(
    val fileName: String,
    val content: String,
    val size: Long
)

/**
 * What is attached to the message being written. The screen keeps it, so it lasts as long
 * as the screen does; [ChatAttachmentsController] fills it and shows it.
 */
class PendingAttachments {
    /** The image as it will be sent, with the MIME type its data URL needs. */
    var imageBytes: ByteArray? = null
    var imageMime: String? = null

    var audioBytes: ByteArray? = null
    var audioFormat: String? = null

    val files = mutableListOf<AttachedFile>()

    /** The PNG a PDF page was rendered to; the sent message's bubble shows it from this file. */
    var tempImageFile: File? = null

    /** Where the camera app was asked to write the photo that is being taken. */
    var cameraUri: Uri? = null

    /** [prompt] preceded by the attached text files; [prompt] itself when there are none. */
    fun promptWithFiles(prompt: String): String {
        if (files.isEmpty()) return prompt
        val fileSections = files.mapIndexed { index, file ->
            val cleanContent = file.content.trim()
            if (cleanContent.isNotBlank()) {
                "File ${index + 1} (${file.fileName}):\n\n```text\n$cleanContent\n```"
            } else {
                "File ${index + 1} (${file.fileName}): (empty file)"
            }
        }.joinToString("\n\n")
        return if (prompt.isNotBlank()) {
            "$fileSections\n\n**User message:**\n$prompt"
        } else {
            "$fileSections\n\nPlease analyze these attached files."
        }
    }

    /** The attached image as a data URL, or null when there is none. */
    fun imageDataUrl(): String? {
        val bytes = imageBytes ?: return null
        return "data:$imageMime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}"
    }
}

/** The system pickers and permission prompts attaching needs. The screen registers them. */
class AttachmentLaunchers(
    val textFiles: ActivityResultLauncher<String>,
    val audio: ActivityResultLauncher<Array<String>>,
    val image: ActivityResultLauncher<Intent>,
    val pdf: ActivityResultLauncher<Array<String>>,
    val camera: ActivityResultLauncher<Intent>,
    val cameraPermission: ActivityResultLauncher<String>,
)

/**
 * The paperclip menu and everything it leads to: picking text files, an audio file, an image
 * or a PDF page, taking a photo, and the preview of what is attached. Lives as long as the
 * view; the attachments themselves are in [pending].
 *
 * @param scope cancelled with the view, since reading a picked file ends in showing it.
 */
class ChatAttachmentsController(
    private val binding: FragmentChatBinding,
    private val pending: PendingAttachments,
    private val launchers: AttachmentLaunchers,
    private val viewModel: ChatViewModel,
    private val scope: CoroutineScope,
    private val hideKeyboard: () -> Unit,
) {
    private val context: Context = binding.root.context

    init {
        binding.attachButton.setOnClickListener { showAttachMenu() }
        binding.removeAttachmentButton.setOnClickListener { removePreviewedAttachment() }
    }

    private fun toast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        Toast.makeText(context, message, duration).show()
    }

    private fun hidePreview() {
        binding.attachmentPreviewContainer.visibility = View.GONE
    }

    private fun showPreview() {
        binding.attachmentPreviewContainer.visibility = View.VISIBLE
    }

    private fun removePreviewedAttachment() {
        pending.imageBytes = null
        pending.imageMime = null
        pending.audioBytes = null
        pending.audioFormat = null
        hidePreview()
        viewModel.setPendingUserImageUri(null)
        binding.previewImageView.setImageBitmap(null)
        pending.tempImageFile?.delete()
        pending.tempImageFile = null
        toast("Attachment removed")
    }

    /** Drops the image, as when the message it would have gone with is being rewritten. */
    fun discardImage() {
        pending.imageBytes = null
        pending.imageMime = null
        hidePreview()
        viewModel.setPendingUserImageUri(null)
    }

    /** The audio has been sent for transcription. */
    fun clearSentAudio() {
        pending.audioBytes = null
        pending.audioFormat = null
        hidePreview()
    }

    /** The message has been sent with its image and files. */
    fun clearSentMessageAttachments() {
        pending.imageBytes = null
        pending.imageMime = null
        hidePreview()
        pending.files.clear()
        updateAttachmentButton()
    }

    /** Drops what [model], now the chat's model, cannot take. */
    fun onModelChanged(model: String) {
        if (pending.imageBytes != null && !viewModel.isVisionModel(model)) {
            pending.imageBytes = null
            pending.imageMime = null
            hidePreview()
            toast("Image removed: selected model doesn't support images.")
        }
        if (pending.audioBytes != null && !viewModel.isTranscriptionModel(model)) {
            pending.audioBytes = null
            pending.audioFormat = null
            hidePreview()
            toast("Audio removed: selected model doesn't support transcription.")
        }
    }

    /**
     * Everything that can be attached to the next message, in one menu on the paperclip:
     * what the current model accepts, followed by what is already attached (tap to remove).
     */
    private fun showAttachMenu() {
        hideKeyboard()
        val model = viewModel.activeChatModel.value
        val vision = model != null && viewModel.isVisionModel(model)
        val transcription = model != null && viewModel.isTranscriptionModel(model)

        PopupMenu(context, binding.attachButton).apply {
            menu.add("Text files").setOnMenuItemClickListener {
                // Broad MIME type; the picker result is filtered to text-like files.
                launchers.textFiles.launch("*/*"); true
            }
            if (transcription) {
                menu.add("Audio file").setOnMenuItemClickListener {
                    launchers.audio.launch(arrayOf("audio/*")); true
                }
            }
            if (vision) {
                menu.add("Take a photo").setOnMenuItemClickListener {
                    if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        launchers.cameraPermission.launch(Manifest.permission.CAMERA)
                    } else {
                        launchCamera()
                    }
                    true
                }
                menu.add("Image from gallery").setOnMenuItemClickListener {
                    val allowedMimeTypes: Array<String> = when {
                        model.lowercase().contains("grok") -> arrayOf("image/jpeg", "image/png")
                        else -> arrayOf("image/jpeg", "image/png", "image/webp")
                    }
                    launchers.image.launch(Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "image/*"
                        putExtra(Intent.EXTRA_MIME_TYPES, allowedMimeTypes)
                    })
                    true
                }
                menu.add("PDF page").setOnMenuItemClickListener {
                    launchers.pdf.launch(arrayOf("application/pdf")); true
                }
            }

            val hasImage = pending.imageBytes != null
            if (pending.files.isNotEmpty() || hasImage) {
                menu.add("Attached").isEnabled = false
                // Snapshot: the list can change while the menu is open.
                pending.files.toList().forEach { file ->
                    menu.add("Remove ${file.fileName} (${formatFileSize(file.size)})")
                        .setOnMenuItemClickListener {
                            pending.files.remove(file)
                            updateAttachmentButton()
                            true
                        }
                }
                if (hasImage) {
                    menu.add("Remove image").setOnMenuItemClickListener {
                        binding.removeAttachmentButton.performClick(); true
                    }
                }
                if (pending.files.size > 1) {
                    menu.add("Remove all files").setOnMenuItemClickListener {
                        pending.files.clear()
                        updateAttachmentButton()
                        true
                    }
                }
            }
        }.show()
    }

    private fun updateAttachmentButton() {
        binding.attachButton.isSelected = pending.files.isNotEmpty()
    }

    private fun formatFileSize(bytes: Long): String {
        val locale = Locale.getDefault(Locale.Category.FORMAT)
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> String.format(locale, "%.1fKB", bytes / 1024f)
            else -> String.format(locale, "%.1fMB", bytes / 1024f / 1024f)
        }
    }

    // ---- Camera ----

    fun onCameraPermissionResult(isGranted: Boolean) {
        if (isGranted) {
            launchCamera()
        } else {
            toast("Camera permission needed to take photo")
        }
    }

    private fun launchCamera() {
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "oxproxion_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
        }

        val uri = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues
        )
        uri?.let { imageUri ->
            // Kept because not every camera app returns the URI it was given.
            pending.cameraUri = imageUri
            val cameraIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, imageUri)
                // The camera app writes the photo, and some also read the file back.
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            if (cameraIntent.resolveActivity(context.packageManager) != null) {
                launchers.camera.launch(cameraIntent)
            } else {
                toast("No camera app available")
                context.contentResolver.delete(imageUri, null, null)
                pending.cameraUri = null
            }
        } ?: run {
            toast("Could not create image entry")
        }
    }

    fun onCameraResult(result: ActivityResult) {
        val imageUri = pending.cameraUri ?: run {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                result.data?.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                result.data?.getParcelableExtra<Uri>(MediaStore.EXTRA_OUTPUT)
            }
        } ?: result.data?.data

        if (result.resultCode == Activity.RESULT_OK && imageUri != null) {
            try {
                val rawBytes = context.contentResolver.openInputStream(imageUri)
                    ?.use { stream ->
                        stream.readBytes()
                    } ?: run {
                    toast("Failed to read image")
                    return
                }

                if (rawBytes.size > MAX_IMAGE_BYTES) {
                    toast("Image too large (max 12MB)")
                    context.contentResolver.delete(imageUri, null, null)
                    return
                }

                // The file's own bytes are sent, so its EXIF data stays intact; the preview
                // is loaded from the URI, which applies the orientation.
                pending.imageBytes = rawBytes
                pending.imageMime = "image/jpeg"
                binding.previewImageView.setImageURI(imageUri)
                showPreview()
                toast("Photo saved to gallery")

                // A MediaStore URI stays readable, so the sent message can show the photo from it.
                viewModel.setPendingUserImageUri(imageUri.toString())

                // Lets gallery apps pick up the new photo.
                context.contentResolver.notifyChange(imageUri, null)
            } catch (e: Exception) {
                toast("Failed to process photo")
                context.contentResolver.delete(imageUri, null, null)
            }
        } else {
            toast(if (result.resultCode == Activity.RESULT_CANCELED) "Capture canceled" else "Capture failed")
            // Remove the empty entry that was created for the photo.
            imageUri?.let { uri -> context.contentResolver.delete(uri, null, null) }
        }
        pending.cameraUri = null
    }

    // ---- Image from the gallery ----

    fun onImagePicked(result: ActivityResult) {
        if (result.resultCode != Activity.RESULT_OK) return
        val uri: Uri = result.data?.data ?: return
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val bytes = stream.readBytes()
            if (bytes.size > MAX_IMAGE_BYTES) {
                toast("Image too large (max 12MB)")
                return@use
            }
            val mime = context.contentResolver.getType(uri)
            when (mime) {
                "image/jpeg", "image/png", "image/webp" -> Unit
                else -> {
                    toast("Unsupported image format")
                    return@use
                }
            }
            pending.imageBytes = bytes
            pending.imageMime = mime
            binding.previewImageView.setImageURI(uri)
            showPreview()

            // Keep read access so the sent message can show the image from its URI later.
            try {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, takeFlags)
                viewModel.setPendingUserImageUri(uri.toString())
            } catch (e: SecurityException) {
                // Without it the message still shows the image, from the bytes that were sent.
                toast("Image access limited; tap won't open full file")
            }
        }
    }

    // ---- Audio file ----

    fun onAudioPicked(uri: Uri?) {
        uri?.let { processAudioUri(it) }
    }

    private fun processAudioUri(uri: Uri) {
        scope.launch {
            try {
                val mimeType = context.contentResolver.getType(uri)
                val extension = uri.lastPathSegment?.substringAfterLast('.')?.lowercase() ?: "wav"

                val supportedFormats =
                    setOf("wav", "mp3", "flac", "m4a", "ogg", "webm", "aac", "opus")
                val formatFromMime = when (mimeType) {
                    "audio/wav", "audio/x-wav" -> "wav"
                    "audio/mpeg", "audio/mp3" -> "mp3"
                    "audio/flac" -> "flac"
                    "audio/mp4", "audio/x-m4a" -> "m4a"
                    "audio/ogg" -> "ogg"
                    "audio/webm" -> "webm"
                    "audio/aac" -> "aac"
                    "audio/opus", "application/ogg" -> "opus"
                    else -> extension
                }

                if (formatFromMime !in supportedFormats && extension !in supportedFormats) {
                    toast("Unsupported audio format")
                    return@launch
                }

                val audioFormat =
                    if (formatFromMime in supportedFormats) formatFromMime else extension

                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                }

                if (bytes == null || bytes.size > 25_000_000) {
                    toast("Audio too large (max 25MB)")
                    return@launch
                }

                pending.audioBytes = bytes
                pending.audioFormat = audioFormat

                binding.previewImageView.setImageResource(android.R.drawable.ic_media_play)
                showPreview()
                toast("Audio attached")
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                toast("Failed to read audio: ${e.message}")
            }
        }
    }

    // ---- PDF page ----

    fun onPdfPicked(uri: Uri?) {
        uri?.let { processPdfUri(it) }
    }

    // The descriptor is closed in the finally below, or by the page dialog it is handed to.
    // Lint does not follow it out of the withContext block that opens it.
    @SuppressLint("Recycle")
    private fun processPdfUri(pdfUri: Uri) {
        scope.launch {
            var parcelFd: ParcelFileDescriptor? = null
            var tempPdfFile: File? = null
            try {
                parcelFd = withContext(Dispatchers.IO) {
                    context.contentResolver.openFileDescriptor(pdfUri, "r")
                } ?: run {
                    val inputStream = context.contentResolver.openInputStream(pdfUri)
                        ?: run {
                            toast("No read access to PDF.")
                            return@launch
                        }

                    tempPdfFile = File(
                        context.cacheDir,
                        "temp_pdf_${System.currentTimeMillis()}.pdf"
                    )
                    withContext(Dispatchers.IO) {
                        inputStream.use { input ->
                            FileOutputStream(tempPdfFile).use { output -> input.copyTo(output) }
                        }
                    }
                    ParcelFileDescriptor.open(tempPdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                }

                val pdfRenderer = PdfRenderer(parcelFd)
                when (val pageCount = pdfRenderer.pageCount) {
                    0 -> {
                        toast("PDF has no pages.")
                        pdfRenderer.close()
                        parcelFd.close()
                    }

                    1 -> {
                        val bitmap = renderPdfPageToBitmap(pdfRenderer, 0)
                        processPdfBitmap(bitmap, "Page 1 of 1")
                        pdfRenderer.close()
                        parcelFd.close()
                        tempPdfFile?.delete()
                    }

                    else -> {
                        // The dialog takes over the renderer, the descriptor and the temp file,
                        // and closes them. Forgetting them here keeps a later failure from
                        // closing them a second time.
                        showPageSelectionDialog(pdfRenderer, parcelFd!!, pageCount, tempPdfFile)
                        parcelFd = null
                        tempPdfFile = null
                    }
                }
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                toast("Failed to process PDF: ${e.message}")
            } finally {
                // Unless the dialog has it, the descriptor is still this function's to close,
                // whether the work failed or was cancelled. Closing it twice does nothing.
                closeQuietly(parcelFd)
            }
        }
    }

    private fun closeQuietly(descriptor: ParcelFileDescriptor?) {
        try {
            descriptor?.close()
        } catch (_: Exception) {
        }
    }

    private suspend fun renderPdfPageToBitmap(renderer: PdfRenderer, pageIndex: Int): Bitmap {
        return withContext(Dispatchers.IO) {
            val page = renderer.openPage(pageIndex)
            val scale = 2f
            val width = (page.width * scale).toInt()
            val height = (page.height * scale).toInt()
            val bounds = Rect(0, 0, width, height)

            // Pass 1: tiny probe render to determine polarity
            val probeW = 64
            val probeH = (64f * height / width).toInt().coerceAtLeast(1)
            val probe = createBitmap(probeW, probeH)
            page.render(
                probe,
                Rect(0, 0, probeW, probeH),
                null,
                PdfRenderer.Page.RENDER_MODE_FOR_PRINT
            )

            var darkPixels = 0
            var totalOpaque = 0
            val pixels = IntArray(probeW * probeH)
            probe.getPixels(pixels, 0, probeW, 0, 0, probeW, probeH)
            for (px in pixels) {
                val alpha = (px ushr 24) and 0xFF
                if (alpha > 32) {                       // only count actual ink
                    totalOpaque++
                    val lum = (0.299f * ((px shr 16) and 0xFF) +
                            0.587f * ((px shr 8) and 0xFF) +
                            0.114f * (px and 0xFF))
                    if (lum < 128) darkPixels++
                }
            }
            probe.recycle()

            // Mostly-dark ink → light theme page → white bg.
            // Mostly-light ink → dark theme page → black bg.
            val bgColor =
                if (totalOpaque == 0 || darkPixels > totalOpaque / 2) Color.WHITE else Color.BLACK

            // Pass 2: full render on chosen background
            val bitmap = createBitmap(width, height)
            bitmap.eraseColor(bgColor)
            page.render(bitmap, bounds, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
            page.close()
            bitmap
        }
    }

    private suspend fun processPdfBitmap(bitmap: Bitmap, description: String) {
        // Compressing and copying a page-sized bitmap is too slow for the main thread.
        val [bytes, previewBmp] = withContext(Dispatchers.IO) {
            val byteArrayOutputStream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, byteArrayOutputStream)
            byteArrayOutputStream.toByteArray() to bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }

        if (bytes.size > MAX_IMAGE_BYTES) {
            toast("PDF page too large (max 12MB). Try a different page.")
            previewBmp.recycle()
            bitmap.recycle()
            return
        }

        pending.imageBytes = bytes
        pending.imageMime = "image/png"

        // The sent message's bubble shows the page from a file, like any other image.
        val tempPngFile = File(context.cacheDir, "pdf_page_${System.currentTimeMillis()}.png")
        withContext(Dispatchers.IO) {
            tempPngFile.outputStream().use { out ->
                out.write(bytes)
            }
        }
        pending.tempImageFile = tempPngFile

        val pngUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            tempPngFile
        )
        viewModel.setPendingUserImageUri(pngUri.toString())

        binding.previewImageView.setImageBitmap(previewBmp)
        showPreview()

        toast("$description converted to image")

        bitmap.recycle()
    }

    private fun showPageSelectionDialog(
        pdfRenderer: PdfRenderer,
        parcelFd: ParcelFileDescriptor,
        pageCount: Int,
        tempPdfFile: File?
    ) {
        val pageTitles = (1..pageCount).map { "Page $it" }.toTypedArray()
        var selectedPage = 0

        MaterialAlertDialogBuilder(context)
            .setTitle("Select PDF Page")
            .setSingleChoiceItems(pageTitles, 0) { _, which -> selectedPage = which }
            .setPositiveButton("Convert") { _, _ ->
                scope.launch {
                    try {
                        val bitmap = renderPdfPageToBitmap(pdfRenderer, selectedPage)
                        processPdfBitmap(bitmap, "Page ${selectedPage + 1} of $pageCount")
                    } catch (e: Exception) {
                        e.rethrowIfCancelled()
                        toast("Render failed: ${e.message}")
                    } finally {
                        pdfRenderer.close()
                        parcelFd.close()
                        tempPdfFile?.delete()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .setOnCancelListener {
                pdfRenderer.close()
                parcelFd.close()
                tempPdfFile?.delete()
            }
            .show()
    }

    // ---- Text files ----

    fun onTextFilesPicked(uris: List<Uri>) {
        // Each file reports its own result; reading them is asynchronous.
        uris.forEach { uri -> processTextFile(uri) }
    }

    private fun displayName(uri: Uri): String = try {
        context.contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1) it.getString(nameIndex) else "unknown.txt"
            } else "unknown.txt"
        } ?: "unknown.txt"
    } catch (e: Exception) {
        "unknown.txt"
    }

    private fun processTextFile(uri: Uri) {
        scope.launch {
            try {
                val fileName = displayName(uri)
                val mimeType = context.contentResolver.getType(uri)
                val extension = fileName.substringAfterLast('.', "").lowercase()

                // Many providers report source files as octet-stream or give no type at all,
                // so a file whose type is not a known text type is judged by its extension.
                val isAllowed = (mimeType != null && TEXT_MIME_TYPES.contains(mimeType)) ||
                        TEXT_FILE_EXTENSIONS.contains(extension)

                if (!isAllowed) {
                    toast(
                        "Unsupported file: $fileName ($mimeType). Please select text/code files.",
                        Toast.LENGTH_LONG
                    )
                    return@launch
                }

                // Taken before the read: files picked together are read concurrently.
                val currentTotalSize = pending.files.sumOf { it.size }

                val content = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.use { reader ->
                            val contentBuilder = StringBuilder()
                            val buffer = CharArray(8192)
                            var charsRead: Int
                            while (reader.read(buffer).also { charsRead = it } > 0) {
                                contentBuilder.append(buffer, 0, charsRead)
                            }
                            contentBuilder.toString()
                        }
                } ?: throw Exception("Could not read file")

                val fileSize = content.toByteArray().size.toLong()

                if (fileSize > MAX_SINGLE_FILE_SIZE) {
                    toast("File too large: $fileName (max ${MAX_SINGLE_FILE_SIZE / 1024 / 1024}MB per file)")
                    return@launch
                }

                if (currentTotalSize + fileSize > MAX_FILE_SIZE) {
                    toast(
                        "Total attachments exceed limit: $fileName would make " +
                                "${(currentTotalSize + fileSize) / 1024 / 1024}MB " +
                                "(max ${MAX_FILE_SIZE / 1024 / 1024}MB total)"
                    )
                    return@launch
                }

                pending.files.add(AttachedFile(fileName, content, fileSize))

                updateAttachmentButton()
                toast("File attached: $fileName")
            } catch (e: Exception) {
                e.rethrowIfCancelled()
                toast("Failed to read file: ${e.message}")
            }
        }
    }

    private companion object {
        const val MAX_IMAGE_BYTES = 12_000_000

        /** All attached text files together. */
        const val MAX_FILE_SIZE = 3 * 1024 * 1024
        const val MAX_SINGLE_FILE_SIZE = 1024 * 1024

        val TEXT_MIME_TYPES = setOf(
            "text/plain",
            "text/html",
            "text/css",
            "text/javascript",
            "application/javascript",
            "application/json",
            "application/xml",
            "text/yaml",
            "application/toml",
            "text/csv",
            "application/sql",
            "text/markdown",
            "image/svg+xml"
        )

        val TEXT_FILE_EXTENSIONS = setOf(
            "kt", "java", "py", "js", "ts", "cpp", "c", "h", "cs", "php", "rb", "go", "rs", "swift",
            "html", "css", "json", "xml", "yaml", "yml", "md", "txt", "sh", "sql", "csv", "log"
        )
    }
}
