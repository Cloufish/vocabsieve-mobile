package app.vsmobile.dict.local

/** Plain text to HTML: escapes `&`, `<`, `>` and turns line breaks into `<br>`. */
internal fun textToHtml(text: String): String =
    text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\r\n", "\n").replace('\r', '\n').replace("\n", "<br>")

internal fun fileBaseName(fileName: String): String =
    fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { fileName }
