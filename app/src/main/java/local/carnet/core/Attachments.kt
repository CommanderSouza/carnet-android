package local.carnet.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Pictures in notes, kept the way Obsidian keeps them, so a vault stays the same in Obsidian,
 * desktop Carnet and this app: the file goes in the vault's attachment folder and the note embeds
 * it with Obsidian's link style. Settings come from the vault's .obsidian/app.json. A port of the
 * desktop's attachments.cpp; both apps must agree.
 */
object Attach {
    /**
     * The folder new pictures go to when the vault's app.json does not say: "Images" at the vault's
     * top, made on first use. (Obsidian's own default is the top level; set it explicitly as "/".)
     */
    const val DEFAULT_FOLDER = "Images"

    /**
     * [folder] is Obsidian's "Default location for new attachments": "/" the vault's top level,
     * "./" the note's folder, "./name" a folder beside the note, "name" a vault folder; unset in
     * app.json, [DEFAULT_FOLDER]. [markdownLinks] is "Use [[Wikilinks]]" turned off; [linkFormat]
     * is shortest, relative or absolute.
     */
    data class Settings(val folder: String = DEFAULT_FOLDER, val markdownLinks: Boolean = false, val linkFormat: String = "shortest")

    /** A width and optional height in pixels, from "300" or "300x200". */
    data class Size(val width: Int, val height: Int = 0)

    private const val maxPictureBytes = 100L * 1024 * 1024
    private val kinds = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif")

    fun readSettings(vault: Vault): Settings {
        val m = runCatching { Json.parse(vault.absolute(".obsidian/app.json").readText()) as? Map<*, *> }.getOrNull()
            ?: return Settings()
        return Settings(
            // Only an explicit setting moves pictures out of Images, an explicit "/" (top level) included.
            folder = (m["attachmentFolderPath"] as? String)?.ifEmpty { "/" } ?: DEFAULT_FOLDER,
            markdownLinks = m["useMarkdownLinks"] as? Boolean ?: false,
            linkFormat = m["newLinkFormat"] as? String ?: "shortest",
        )
    }

    /** png, jpg, jpeg, gif, webp, bmp, svg and avif, as Obsidian lists its image formats. */
    fun isImage(path: String): Boolean {
        val dot = path.lastIndexOf('.')
        if (dot < 0 || path.indexOf('/', dot) >= 0) return false
        return path.substring(dot + 1).lowercase() in kinds
    }

    /** "png" for PNG bytes, ... decided by the bytes, never a name; "" if they are no picture. */
    fun sniff(bytes: ByteArray): String {
        fun starts(vararg b: Int) = bytes.size >= b.size && b.indices.all { bytes[it] == b[it].toByte() }
        fun text(at: Int, s: String) = bytes.size >= at + s.length && s.indices.all { bytes[at + it] == s[it].code.toByte() }
        return when {
            starts(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "png"
            starts(0xFF, 0xD8, 0xFF) -> "jpg"
            text(0, "GIF87a") || text(0, "GIF89a") -> "gif"
            text(0, "RIFF") && text(8, "WEBP") -> "webp"
            text(0, "BM") && bytes.size > 26 -> "bmp"
            text(4, "ftypavif") || text(4, "ftypavis") -> "avif"
            else -> {
                val head = String(bytes, 0, minOf(bytes.size, 1024), Charsets.UTF_8).trimStart(' ', '\t', '\r', '\n', '\uFEFF')
                if ((head.startsWith("<svg") || head.startsWith("<?xml") || head.startsWith("<!--")) && "<svg" in head) "svg" else ""
            }
        }
    }

    fun parseSize(text: String): Size? {
        fun read(d: String) = if (d.isEmpty() || d.length > 5 || !d.all { it.isDigit() }) null else d.toInt().takeIf { it > 0 }
        val x = text.indexOf('x')
        val width = read(if (x < 0) text else text.substring(0, x)) ?: return null
        if (x < 0) return Size(width)
        return Size(width, read(text.substring(x + 1)) ?: return null)
    }

    private fun parentOf(path: String) = if ('/' in path) path.substringBeforeLast('/') else ""
    private fun join(folder: String, name: String) = if (folder.isEmpty()) name else "$folder/$name"

    /** Folds "a/./b/../c" to "a/c"; null if it climbs out of the vault. */
    private fun normal(path: String): String? {
        val parts = ArrayList<String>()
        for (p in path.split('/')) when (p) {
            "", "." -> Unit
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.size - 1)
            else -> parts.add(p)
        }
        return parts.joinToString("/")
    }

    /** The vault folder ("" for the top level) where a picture added to [note] goes. */
    fun folderFor(settings: Settings, note: String): String {
        val folder = settings.folder.trimEnd('/').ifEmpty { "/" }
        if (folder == "/") return ""
        if (folder == "." || folder.startsWith("./")) return normal(join(parentOf(note), folder.removePrefix(".").removePrefix("/"))) ?: ""
        return normal(folder.trimStart('/')) ?: ""
    }

    /** "Pasted image 20261221093015.png", the name Obsidian gives a pasted picture. */
    fun pastedName(extension: String, now: LocalDateTime = LocalDateTime.now()): String =
        "Pasted image ${now.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))}.$extension"

    /** A free path for [fileName] in [folder]: "a.png", or "a 1.png", "a 2.png", ... if taken. */
    fun freePath(vault: Vault, folder: String, fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val stem = if (dot > 0) fileName.substring(0, dot) else fileName
        val extension = if (dot > 0) fileName.substring(dot) else ""
        var i = 0
        while (true) {
            val path = join(folder, stem + (if (i > 0) " $i" else "") + extension)
            if (!vault.exists(path)) return path
            i++
        }
    }

    /** Characters Obsidian keeps out of file names, so links to them work. */
    fun safeName(name: String): String =
        name.map { if (it in "*\"\\/<>:|?#^[]" || it < ' ') '-' else it }.joinToString("").trimStart('.', ' ').ifEmpty { "image" }

    /** Saves [bytes] as a new picture for [note] and returns its vault path. The vault is rescanned. */
    fun store(vault: Vault, settings: Settings, note: String, fileName: String, bytes: ByteArray): String {
        if (bytes.size > maxPictureBytes) throw IOException("the picture is larger than 100 MB")
        val path = freePath(vault, folderFor(settings, note), safeName(fileName))
        val file = vault.absolute(path)
        file.parentFile?.mkdirs()
        // Through a hidden temporary file, so a sync never sees half a picture.
        val temp = File(file.parentFile, ".${file.name}.carnet-tmp")
        temp.writeBytes(bytes)
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
        vault.scan()
        return path
    }

    /** Percent-encoding for a Markdown link destination (spaces become %20), and back. */
    fun encode(path: String): String = buildString {
        for (b in path.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~/!$&'*+,;=:@") append(c) else append("%%%02X".format(b.toInt() and 0xFF))
        }
    }

    fun decode(path: String): String {
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < path.length) {
            val c = path[i]
            if (c == '%' && i + 2 < path.length && path.substring(i + 1, i + 3).all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                out.write(path.substring(i + 1, i + 3).toInt(16)); i += 3
            } else {
                out.write(c.toString().toByteArray(Charsets.UTF_8)); i++
            }
        }
        return out.toString(Charsets.UTF_8)
    }

    /** The embed to type for [file] in [note]: "![[name.png]]" or "![](name.png)", by the settings. */
    fun embed(vault: Vault, settings: Settings, note: String, file: String): String {
        val name = file.substringAfterLast('/')
        val link = when (settings.linkFormat) {
            "relative" -> relative(parentOf(note), file)
            "absolute" -> file
            // Shortest: the name alone while no other file in the vault has it.
            else -> if (vault.entries.count { !it.folder && fold(it.path.substringAfterLast('/')) == fold(name) } > 1) file else name
        }
        return if (settings.markdownLinks) "![](${encode(link)})" else "![[$link]]"
    }

    private fun relative(from: String, to: String): String {
        val a = if (from.isEmpty()) emptyList() else from.split('/')
        val b = to.split('/')
        var common = 0
        while (common < a.size && common < b.size - 1 && a[common] == b[common]) common++
        return (List(a.size - common) { ".." } + b.drop(common)).joinToString("/")
    }

    /**
     * Finds the file an image embed points at, relative to the note first, then from the vault's
     * top, then by file name anywhere. Never outside the vault; web addresses give nothing.
     */
    fun resolve(vault: Vault, note: String, target: String): String? {
        var wanted = target
        if (wanted.length > 1 && wanted.startsWith('<') && wanted.endsWith('>')) wanted = wanted.substring(1, wanted.length - 1)
        if (wanted.isEmpty() || "://" in wanted || wanted.startsWith("data:") || wanted.startsWith("mailto:")) return null
        wanted = decode(wanted)
        fun file(p: String?) = p?.takeIf { it.isNotEmpty() && vault.absolute(it).isFile }
        if (wanted.startsWith('/')) return file(normal(wanted))
        file(normal(join(parentOf(note), wanted)))?.let { return it }
        file(normal(wanted))?.let { return it }
        return vault.resolve(wanted)?.takeIf { isImage(it) }
    }
}
