package io.github.stardomains3.oxproxion

import android.content.Context
import android.content.DialogInterface
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.stardomains3.oxproxion.databinding.DialogSaveFileBinding

/** The file extension to propose for [content]: a fenced code block's language, else what the text looks like. */
fun detectFileExtension(content: String): String {
    return when {
        // === PRIORITY 1: Markdown code fences (explicit language tags) ===
        content.contains("```html", ignoreCase = true) ||
                content.contains("```htm", ignoreCase = true) -> "html"

        content.contains("```kotlin", ignoreCase = true) ||
                content.contains("```kt", ignoreCase = true) -> "kt"

        content.contains("```javascript", ignoreCase = true) ||
                content.contains("```js", ignoreCase = true) -> "js"

        content.contains("```python", ignoreCase = true) ||
                content.contains("```py", ignoreCase = true) -> "py"

        content.contains("```css", ignoreCase = true) -> "css"
        content.contains("```json", ignoreCase = true) -> "json"
        content.contains("```java", ignoreCase = true) -> "java"
        content.contains("```xml", ignoreCase = true) -> "xml"
        content.contains("```sql", ignoreCase = true) -> "sql"
        content.contains("```cpp", ignoreCase = true) ||
                content.contains("```c++", ignoreCase = true) -> "cpp"

        // === PRIORITY 2: Content-based detection (plain text without fences) ===
        // HTML FIRST (before JS) because HTML files often contain <script> tags with const/let
        content.contains("<!DOCTYPE html>", ignoreCase = true) ||
                content.contains("<html", ignoreCase = true) -> "html"

        // Kotlin
        content.contains(" fun ", ignoreCase = true) ||
                (content.contains("class ", ignoreCase = true) && content.contains("{")) -> "kt"

        // JavaScript - only if NOT HTML (avoid matching const/let inside <script> tags)
        !content.contains("<html", ignoreCase = true) &&
                (content.contains("const ", ignoreCase = true) || content.contains(
                    "let ",
                    ignoreCase = true
                )) &&
                content.contains("{") -> "js"

        // Python
        content.contains("def ", ignoreCase = true) ||
                content.contains("import ", ignoreCase = true) && content.contains(":") -> "py"

        else -> "txt"
    }
}

/**
 * Asks for a file name and extension for [content]; [onSave] gets both once they are given.
 * Save stays disabled until a name has been typed.
 */
fun showSaveFileDialog(
    context: Context,
    inflater: LayoutInflater,
    content: String,
    onSave: (fileName: String, extension: String) -> Unit,
) {
    val dialogBinding = DialogSaveFileBinding.inflate(inflater)
    val fileNameInput = dialogBinding.fileNameInput
    val fileExtensionInput = dialogBinding.fileExtensionInput
    fileExtensionInput.setText(detectFileExtension(content))

    val dialog = MaterialAlertDialogBuilder(context)
        .setTitle("Save As File")
        .setView(dialogBinding.root)
        .setPositiveButton("Save") { _, _ ->
            val fileName = fileNameInput.text?.toString()?.trim() ?: ""
            val extension = fileExtensionInput.text?.toString()?.trim() ?: ""

            if (fileName.isNotEmpty() && extension.isNotEmpty()) {
                onSave(fileName, extension)
            } else {
                Toast.makeText(
                    context,
                    "Please enter both file name and extension",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        .setNegativeButton("Cancel", null)
        .show()

    val saveButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
    fileNameInput.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            saveButton.isEnabled = !s.isNullOrBlank()
        }
    })
    saveButton.isEnabled = false
}
