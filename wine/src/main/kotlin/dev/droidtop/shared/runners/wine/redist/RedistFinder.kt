package dev.droidtop.shared.runners.wine.redist

import java.io.File
import java.nio.file.Files
import java.nio.file.FileVisitResult
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * The redistributable installers a game ships, where the stores and engines put them (docs/SPEC.md 9, "Redistributable
 * installers"; mytop-project/tracker#916), as Steam and Heroic find them before a game's first start:
 * - Steam's `installscript.vdf`: its "Run Process" entries' `process N` paths (`%INSTALLDIR%` is the game's folder);
 * - Unreal's `Engine/Extras/Redist/<language>/`;
 * - Steam's `_CommonRedist/<product>/<version>/`;
 * - GOG's `__redist/<product>/`.
 * Only `.exe` files are taken (MSI packages come in a later slice), and each is then identified by [PeInfo] and
 * [RedistTable], never by its name or folder.
 */
object RedistFinder {
    private const val MAX_DEPTH = 4
    private const val MAX_FILES = 64
    private const val MAX_ENTRIES = 4096
    private const val MAX_SCRIPTS = 16
    private const val MAX_SCRIPT_BYTES = 512 * 1024

    /**
     * Read-only candidate discovery. Neither a returned path nor a metadata match authorizes launching an installer.
     * Callers must revalidate the exact file, trusted Authenticode signature, purpose and user consent before execution.
     */
    fun find(gameRoot: File): List<File> {
        val root = directoryRoot(gameRoot) ?: return emptyList()
        val found = LinkedHashSet<Path>()
        for (script in scan(root, 3, MAX_SCRIPTS) { it.fileName.toString().equals("installscript.vdf", ignoreCase = true) }) {
            val text = runCatching {
                Files.newInputStream(script, NOFOLLOW_LINKS).use { input ->
                    // InputStream.readNBytes is unavailable on Android before API 33.
                    // Read one extra byte so a growing/oversized script is rejected, not truncated.
                    val bytes = ByteArray(MAX_SCRIPT_BYTES + 1)
                    var used = 0
                    while (used < bytes.size) {
                        val count = input.read(bytes, used, bytes.size - used)
                        if (count < 0) break
                        if (count == 0) return@use null // A non-progressing stream is not a valid script.
                        used += count
                    }
                    if (used <= MAX_SCRIPT_BYTES) String(bytes, 0, used, Charsets.UTF_8) else null
                }
            }.getOrNull() ?: continue
            for (path in runProcessPaths(text).take(MAX_FILES)) {
                resolvePath(root, path, true)?.let { found.add(it) }
                if (found.size >= MAX_FILES) break
            }
            if (found.size >= MAX_FILES) break
        }
        for (dir in listOf("Engine/Extras/Redist", "_CommonRedist", "__redist", "redist", "Redist")) {
            if (found.size >= MAX_FILES) break
            val path = resolvePath(root, dir, false) ?: continue
            found.addAll(scan(path, MAX_DEPTH, MAX_FILES) { it.fileName.toString().endsWith(".exe", ignoreCase = true) })
        }
        return found.take(MAX_FILES).map(Path::toFile)
    }

    private fun directoryRoot(gameRoot: File): Path? = runCatching {
        val path = gameRoot.toPath()
        if (!Files.isDirectory(path, NOFOLLOW_LINKS)) null else path.toRealPath()
    }.getOrNull()

    /** Bounded walk, no symlink following, no eager filesystem-wide list. */
    private fun scan(root: Path, depth: Int, limit: Int, matches: (Path) -> Boolean): List<Path> {
        val out = ArrayList<Path>()
        var visited = 0
        runCatching {
            Files.walkFileTree(root, emptySet(), depth, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult =
                    if (++visited > MAX_ENTRIES) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (++visited > MAX_ENTRIES) return FileVisitResult.TERMINATE
                    if (attrs.isRegularFile && !attrs.isSymbolicLink && matches(file)) out.add(file)
                    return if (out.size >= limit) FileVisitResult.TERMINATE else FileVisitResult.CONTINUE
                }
            })
        }
        return out.sorted()
    }

    /** A script path must resolve unambiguously to a non-symlink executable inside the game root. */
    internal fun resolve(gameRoot: File, path: String): File? =
        directoryRoot(gameRoot)?.let { resolvePath(it, path, true)?.toFile() }

    private fun resolvePath(root: Path, path: String, file: Boolean): Path? = runCatching {
        if (path.length > 4096 || path.any { it.isISOControl() }) return null
        val relative = path.replace('\\', '/').replace(Regex("""(?i)^%INSTALLDIR%/?"""), "")
        val parts = relative.split('/').filter { it.isNotEmpty() }
        if (relative.contains(':') || relative.startsWith("/") || parts.isEmpty() || parts.size > 16 ||
            parts.any { it == ".." || it == "." }) return null
        var current = root
        for (part in parts) {
            var match: Path? = null
            var seen = 0
            Files.newDirectoryStream(current).use { entries ->
                for (entry in entries) {
                    if (++seen > MAX_ENTRIES) return null
                    if (!entry.fileName.toString().equals(part, ignoreCase = true)) continue
                    if (match != null || Files.isSymbolicLink(entry)) return null
                    match = entry
                }
            }
            current = match ?: return null
        }
        if (!current.toRealPath().startsWith(root)) return null
        if (file) current.takeIf {
            Files.isRegularFile(it, NOFOLLOW_LINKS) && it.fileName.toString().endsWith(".exe", ignoreCase = true)
        } else current.takeIf { Files.isDirectory(it, NOFOLLOW_LINKS) }
    }.getOrNull()

    /** The `process N` values of every entry under "Run Process" in an installscript.vdf's text. Pure. */
    internal fun runProcessPaths(vdf: String): List<String> {
        val root = Vdf.parse(vdf)
        fun find(node: Map<String, Any>, key: String): Map<String, Any>? {
            node.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.let { @Suppress("UNCHECKED_CAST") return it.value as? Map<String, Any> }
            for (child in node.values) {
                @Suppress("UNCHECKED_CAST")
                (child as? Map<String, Any>)?.let { find(it, key) }?.let { return it }
            }
            return null
        }
        val runProcess = find(root, "Run Process") ?: return emptyList()
        return runProcess.values.flatMap { entry ->
            @Suppress("UNCHECKED_CAST")
            (entry as? Map<String, Any>)?.entries.orEmpty()
                .filter { it.key.lowercase().matches(Regex("""process\s*\d+""")) }
                .mapNotNull { it.value as? String }
        }
    }
}

/** Valve's KeyValues text, as installscript.vdf uses it: quoted or bare keys, string values, `{}` blocks, `//` comments. */
internal object Vdf {
    fun parse(text: String): Map<String, Any> {
        if (text.length > 512 * 1024) return emptyMap()
        val tokens = tokens(text)
        if (tokens.size > 32768) return emptyMap()
        var i = 0
        fun block(depth: Int): Map<String, Any> {
            require(depth <= 32)
            val out = LinkedHashMap<String, Any>()
            while (i < tokens.size) {
                val key = tokens[i++]
                if (key == "}") break
                if (key == "{") continue
                if (i >= tokens.size) break
                val next = tokens[i++]
                if (next == "{") out[key] = block(depth + 1) else if (next != "}") out[key] = next else break
            }
            return out
        }
        return runCatching { block(0) }.getOrDefault(emptyMap())
    }

    private fun tokens(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.isWhitespace() -> i++
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> { while (i < text.length && text[i] != '\n') i++ }
                c == '{' || c == '}' -> { out += c.toString(); i++ }
                c == '"' -> {
                    val sb = StringBuilder()
                    i++
                    while (i < text.length && text[i] != '"') {
                        if (text[i] == '\\' && i + 1 < text.length && text[i + 1] in "\\\"") { sb.append(text[i + 1]); i += 2 } else sb.append(text[i++])
                    }
                    i++
                    out += sb.toString()
                }
                else -> {
                    val start = i
                    while (i < text.length && !text[i].isWhitespace() && text[i] !in "{}\"") i++
                    out += text.substring(start, i)
                }
            }
        }
        return out
    }
}
