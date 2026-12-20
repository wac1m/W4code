package dev.myagent.app.agent

import dev.myagent.app.data.Workspace
import java.io.File
import java.nio.charset.StandardCharsets

private const val MAX_READ_LINES = 2_000
private const val MAX_OUTPUT_CHARS = 20_000
private const val MAX_GREP_MATCHES = 100
private const val MAX_GREP_FILE_BYTES = 1_000_000L
private val SKIP_DIRS = setOf(".git", "node_modules", "build", ".gradle", ".idea", "dist", "__pycache__", ".venv")

/** Line-count delta between two versions of a file, as "+A -D". */
internal fun diffStat(old: String?, new: String): String {
    if (old == null) return "+${new.lines().size}"
    val oldCounts = old.lines().groupingBy { it }.eachCount()
    val newCounts = new.lines().groupingBy { it }.eachCount()
    var added = 0
    var removed = 0
    for (key in oldCounts.keys + newCounts.keys) {
        val a = newCounts[key] ?: 0
        val r = oldCounts[key] ?: 0
        if (a > r) added += a - r else removed += r - a
    }
    return "+$added -$removed"
}

internal fun countOccurrences(haystack: String, needle: String): Int {
    if (needle.isEmpty()) return 0
    var count = 0
    var idx = haystack.indexOf(needle)
    while (idx >= 0) {
        count++
        idx = haystack.indexOf(needle, idx + needle.length)
    }
    return count
}

private fun isBinary(f: File): Boolean {
    return try {
        f.inputStream().use { input ->
            val buf = ByteArray(8192)
            val n = input.read(buf)
            for (i in 0 until n) if (buf[i] == 0.toByte()) return true
        }
        false
    } catch (_: Exception) {
        true
    }
}

class ReadFileTool(private val root: () -> File) : Tool {
    override val name = "read_file"
    override val writes = false
    override val description =
        "Read a text file from the project. Paths are relative to the project root (e.g. repo/src/main.kt). Returns numbered lines."
    override val parameters = schema(
        "path" to prop("string", "File path relative to the project root"),
        "offset" to prop("integer", "First line to return (1-based). Optional."),
        "limit" to prop("integer", "Maximum number of lines to return. Optional."),
        required = listOf("path"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult =
        try {
            runInner(args)
        } catch (e: IllegalArgumentException) {
            ToolResult(false, "Error: ${e.message ?: "invalid path"}")
        }

    private suspend fun runInner(args: Map<String, String>): ToolResult {
        val path = args["path"] ?: return ToolResult(false, "Missing 'path'")
        val f = Workspace.resolveWithin(root(), path)
        if (!f.exists()) return ToolResult(false, "File not found: $path")
        if (f.isDirectory) return ToolResult(false, "$path is a directory; use list_dir")
        if (f.length() > 2_000_000L) return ToolResult(false, "File too large (${f.length()} bytes): $path")
        if (isBinary(f)) return ToolResult(false, "Binary file: $path")
        val lines = f.readText().lines()
        val offset = (args["offset"]?.toIntOrNull() ?: 1).coerceAtLeast(1)
        val limit = (args["limit"]?.toIntOrNull() ?: MAX_READ_LINES).coerceIn(1, MAX_READ_LINES)
        val slice = lines.drop(offset - 1).take(limit)
        val numbered = slice.mapIndexed { i, l -> "%5d\t%s".format(offset + i, l.take(2000)) }.joinToString("\n")
        val truncated = offset - 1 + slice.size < lines.size
        val body = (numbered.ifEmpty { "(empty file)" } +
            if (truncated) "\n[truncated: showing lines $offset-${offset + slice.size - 1} of ${lines.size}]" else "")
        return ToolResult(true, body.take(MAX_OUTPUT_CHARS))
    }
}

class ListDirTool(private val root: () -> File) : Tool {
    override val name = "list_dir"
    override val writes = false
    override val description = "List entries in a project directory. Directories end with '/'. Paths are relative to the project root."
    override val parameters = schema(
        "path" to prop("string", "Directory path relative to the project root. Defaults to '.'"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult =
        try {
            runInner(args)
        } catch (e: IllegalArgumentException) {
            ToolResult(false, "Error: ${e.message ?: "invalid path"}")
        }

    private suspend fun runInner(args: Map<String, String>): ToolResult {
        val path = args["path"]?.ifBlank { "." } ?: "."
        val dir = Workspace.resolveWithin(root(), path)
        if (!dir.exists()) return ToolResult(false, "Directory not found: $path")
        if (!dir.isDirectory) return ToolResult(false, "$path is a file; use read_file")
        val entries = dir.listFiles()?.sortedWith(compareBy({ !it.isDirectory }, { it.name })) ?: emptyList()
        if (entries.isEmpty()) return ToolResult(true, "(empty directory)")
        val lines = entries.take(500).map { if (it.isDirectory) "${it.name}/" else it.name }
        val suffix = if (entries.size > 500) "\n[${entries.size - 500} more entries]" else ""
        return ToolResult(true, (lines.joinToString("\n") + suffix).take(MAX_OUTPUT_CHARS))
    }
}

class GrepTool(private val root: () -> File) : Tool {
    override val name = "grep"
    override val writes = false
    override val description =
        "Search project files for a regular expression. Returns path:line: text. Skips .git, node_modules, build and binary files."
    override val parameters = schema(
        "pattern" to prop("string", "Regular expression (Java/Kotlin regex syntax)"),
        "path" to prop("string", "Directory or file to search, relative to the project root. Defaults to '.'"),
        "glob" to prop("string", "Optional filename filter: a wildcard like *.kt or a plain substring"),
        required = listOf("pattern"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult =
        try {
            runInner(args)
        } catch (e: IllegalArgumentException) {
            ToolResult(false, "Error: ${e.message ?: "invalid path"}")
        }

    private suspend fun runInner(args: Map<String, String>): ToolResult {
        val pattern = args["pattern"] ?: return ToolResult(false, "Missing 'pattern'")
        val regex = try {
            Regex(pattern)
        } catch (e: Exception) {
            return ToolResult(false, "Invalid regex: ${e.message}")
        }
        val base = Workspace.resolveWithin(root(), args["path"]?.ifBlank { "." } ?: ".")
        if (!base.exists()) return ToolResult(false, "Path not found: ${args["path"]}")
        val glob = args["glob"]?.takeIf { it.isNotBlank() }
        val matches = mutableListOf<String>()
        var truncated = false
        val rootPath = root().canonicalFile

        fun matchesGlob(name: String): Boolean {
            if (glob == null) return true
            if (!glob.contains('*') && !glob.contains('?')) return name.contains(glob)
            val rx = Regex("^" + Regex.escape(glob).replace("\\*", ".*").replace("\\?", ".") + "$")
            return rx.matches(name)
        }

        fun scan(file: File) {
            if (truncated) return
            val name = file.name
            if (file.isDirectory) {
                if (name in SKIP_DIRS) return
                file.listFiles()?.sortedBy { it.name }?.forEach { scan(it) }
                return
            }
            if (!file.isFile || !matchesGlob(name)) return
            if (file.length() > MAX_GREP_FILE_BYTES) return
            if (isBinary(file)) return
            val rel = try {
                file.canonicalFile.relativeTo(rootPath).path
            } catch (_: Exception) {
                file.name
            }
            file.readLines().forEachIndexed { i, line ->
                if (matches.size >= MAX_GREP_MATCHES) {
                    truncated = true
                    return
                }
                if (regex.containsMatchIn(line)) matches += "$rel:${i + 1}: ${line.trim().take(240)}"
            }
        }

        scan(base)
        if (matches.isEmpty()) return ToolResult(true, "No matches")
        val out = matches.joinToString("\n") + if (truncated) "\n[stopped after $MAX_GREP_MATCHES matches]" else ""
        return ToolResult(true, out.take(MAX_OUTPUT_CHARS))
    }
}

class WriteFileTool(private val root: () -> File) : Tool {
    override val name = "write_file"
    override val writes = true
    override val description =
        "Create or overwrite a text file in the project. Paths are relative to the project root (e.g. repo/README.md)."
    override val parameters = schema(
        "path" to prop("string", "File path relative to the project root"),
        "content" to prop("string", "Full file content to write"),
        required = listOf("path", "content"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult =
        try {
            runInner(args)
        } catch (e: IllegalArgumentException) {
            ToolResult(false, "Error: ${e.message ?: "invalid path"}")
        }

    private suspend fun runInner(args: Map<String, String>): ToolResult {
        val path = args["path"] ?: return ToolResult(false, "Missing 'path'")
        val content = args["content"] ?: return ToolResult(false, "Missing 'content'")
        val f = Workspace.resolveWithin(root(), path)
        if (f.isDirectory) return ToolResult(false, "$path is a directory")
        val existed = f.exists()
        val old = if (existed) f.readText() else null
        f.parentFile?.mkdirs()
        f.writeText(content, StandardCharsets.UTF_8)
        val action = if (existed) "Overwrote" else "Created"
        return ToolResult(
            ok = true,
            content = "$action $path (${content.toByteArray().size} bytes, ${content.lines().size} lines)",
            diff = diffStat(old, content),
        )
    }
}

class EditFileTool(private val root: () -> File) : Tool {
    override val name = "edit_file"
    override val writes = true
    override val description =
        "Replace one exact, unique occurrence of old_string with new_string in an existing text file. Include enough surrounding context that old_string matches exactly once."
    override val parameters = schema(
        "path" to prop("string", "File path relative to the project root"),
        "old_string" to prop("string", "Exact text to replace (must occur exactly once)"),
        "new_string" to prop("string", "Replacement text"),
        required = listOf("path", "old_string", "new_string"),
    )

    override suspend fun run(args: Map<String, String>): ToolResult =
        try {
            runInner(args)
        } catch (e: IllegalArgumentException) {
            ToolResult(false, "Error: ${e.message ?: "invalid path"}")
        }

    private suspend fun runInner(args: Map<String, String>): ToolResult {
        val path = args["path"] ?: return ToolResult(false, "Missing 'path'")
        val oldString = args["old_string"] ?: return ToolResult(false, "Missing 'old_string'")
        val newString = args["new_string"] ?: return ToolResult(false, "Missing 'new_string'")
        if (oldString.isEmpty()) return ToolResult(false, "old_string must not be empty")
        val f = Workspace.resolveWithin(root(), path)
        if (!f.exists()) return ToolResult(false, "File not found: $path")
        if (f.isDirectory) return ToolResult(false, "$path is a directory; use write_file")
        if (isBinary(f)) return ToolResult(false, "Binary file: $path")
        val old = f.readText()
        val count = countOccurrences(old, oldString)
        if (count == 0) return ToolResult(false, "old_string not found in $path")
        if (count > 1) return ToolResult(false, "old_string matches $count times in $path; include more surrounding context to make it unique")
        val new = old.replaceFirst(oldString, newString)
        f.writeText(new, StandardCharsets.UTF_8)
        return ToolResult(
            ok = true,
            content = "Edited $path (${diffStat(old, new)})",
            diff = diffStat(old, new),
        )
    }
}
