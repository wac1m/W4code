package dev.myagent.app.github

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

private const val MAX_GITHUB_FILE_BYTES = 95L * 1024 * 1024

data class LocalFile(val path: String, val bytes: ByteArray)

data class SyncPlan(
    val uploads: List<LocalFile>,
    val deletes: List<String>,
    val unchanged: Int,
) {
    val isEmpty: Boolean get() = uploads.isEmpty() && deletes.isEmpty()
    val changedPaths: List<String> get() = uploads.map { it.path } + deletes
}

data class RepoScan(
    val files: Map<String, LocalFile>,
    val matcher: IgnoreMatcher,
) {
    fun isIgnoredRemote(path: String): Boolean = matcher.isIgnoredOrUnder(path)
}

/** Git's object id for a blob: SHA-1 of "blob <byte size>\0<content>". */
fun gitBlobSha(bytes: ByteArray): String {
    val md = MessageDigest.getInstance("SHA-1")
    md.update("blob ${bytes.size}".toByteArray(Charsets.UTF_8))
    md.update(0.toByte())
    md.update(bytes)
    return md.digest().joinToString("") { "%02x".format(it) }
}

/**
 * Small gitignore matcher covering the common cases: comments, blank lines, negation, trailing
 * slash directory rules, leading/embedded slash anchoring, `*`, `**`, `?` and `[...]` classes.
 * Nested .gitignore files are supported by scoping each rule to the directory that declared it.
 */
class IgnoreMatcher {
    private data class Rule(val base: String, val regex: Regex, val negated: Boolean, val dirOnly: Boolean)

    private val rules = mutableListOf<Rule>()

    fun addFile(baseDir: String, content: String) {
        val base = baseDir.trim('/')
        content.lineSequence().forEach { raw ->
            var line = raw.trimEnd()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            var negated = false
            if (line.startsWith("!")) {
                negated = true
                line = line.substring(1)
            }
            if (line.startsWith("\\#") || line.startsWith("\\!")) line = line.substring(1)
            var dirOnly = false
            if (line.endsWith("/")) {
                dirOnly = true
                line = line.trimEnd('/')
            }
            if (line.isEmpty()) return@forEach
            val anchored = line.startsWith("/") || line.contains('/')
            if (line.startsWith("/")) line = line.substring(1)
            val glob = globToRegex(line)
            val regex = if (anchored) Regex("^$glob$") else Regex("(^|/)$glob$")
            rules += Rule(base, regex, negated, dirOnly)
        }
    }

    /** Whether [relPath] itself is ignored. */
    fun isIgnored(relPath: String, isDir: Boolean): Boolean {
        var ignored = false
        for (rule in rules) {
            val sub = when {
                rule.base.isEmpty() -> relPath
                relPath.startsWith(rule.base + "/") -> relPath.removePrefix(rule.base + "/")
                else -> continue
            }
            if (rule.dirOnly && !isDir) continue
            if (rule.regex.containsMatchIn(sub)) ignored = !rule.negated
        }
        return ignored
    }

    /** Whether [relPath] is ignored directly or sits under a directory that is ignored. */
    fun isIgnoredOrUnder(relPath: String): Boolean {
        if (isIgnored(relPath, false)) return true
        var slash = relPath.indexOf('/')
        while (slash > 0) {
            if (isIgnored(relPath.substring(0, slash), true)) return true
            slash = relPath.indexOf('/', slash + 1)
        }
        return false
    }

    private fun globToRegex(glob: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < glob.length) {
            val c = glob[i]
            when (c) {
                '*' -> {
                    if (i + 1 < glob.length && glob[i + 1] == '*') {
                        while (i + 1 < glob.length && glob[i + 1] == '*') i++
                        if (i + 1 < glob.length && glob[i + 1] == '/') {
                            sb.append("(?:.*/)?")
                            i++
                        } else {
                            sb.append(".*")
                        }
                    } else {
                        sb.append("[^/]*")
                    }
                }
                '?' -> sb.append("[^/]")
                '[' -> {
                    val end = glob.indexOf(']', i + 1)
                    if (end > i + 1) {
                        var cls = glob.substring(i + 1, end)
                        if (cls.startsWith("!")) cls = "^" + cls.substring(1)
                        sb.append('[').append(cls).append(']')
                        i = end
                    } else {
                        sb.append("\\[")
                    }
                }
                else -> {
                    if (c in "\\.+()^$|{}") sb.append('\\')
                    sb.append(c)
                }
            }
            i++
        }
        return sb.toString()
    }
}

/** Walks [root], applying nested .gitignore files and skipping .git / symlinks / non-regular files. */
fun scanRepo(root: File): RepoScan {
    val base = root.canonicalFile
    require(base.isDirectory) { "Project repo folder not found: ${root.path}" }
    val matcher = IgnoreMatcher()
    val files = sortedMapOf<String, LocalFile>()

    fun walk(dir: File, relDir: String) {
        val gitignore = File(dir, ".gitignore")
        if (gitignore.isFile) {
            try {
                matcher.addFile(relDir, gitignore.readText())
            } catch (_: Exception) {
                // An unreadable .gitignore shouldn't make the whole scan fail.
            }
        }
        val entries = dir.listFiles()?.sortedBy { it.name } ?: return
        for (f in entries) {
            val name = f.name
            if (name == ".git") continue
            val rel = if (relDir.isEmpty()) name else "$relDir/$name"
            if (Files.isSymbolicLink(f.toPath())) continue
            val isDir = f.isDirectory
            if (matcher.isIgnored(rel, isDir)) continue
            if (isDir) {
                walk(f, rel)
                continue
            }
            if (!f.isFile) continue
            val canonical = try {
                f.canonicalFile
            } catch (_: Exception) {
                continue
            }
            if (!canonical.path.startsWith(base.path + File.separator)) continue
            if (f.length() > MAX_GITHUB_FILE_BYTES) {
                throw IllegalArgumentException("File too large for GitHub (>95 MB): $rel")
            }
            val bytes = try {
                f.readBytes()
            } catch (e: Exception) {
                throw IllegalArgumentException("Could not read $rel: ${e.message ?: e}")
            }
            files[rel] = LocalFile(rel, bytes)
        }
    }

    walk(base, "")
    return RepoScan(files, matcher)
}

/**
 * Compares the local snapshot with the remote blob tree. Remote files that are ignored locally are
 * left alone so an ignored-but-tracked file isn't deleted just because the scanner skipped it.
 */
fun planSync(
    local: Map<String, LocalFile>,
    remote: List<RemoteTreeEntry>,
    ignoredRemote: (String) -> Boolean = { false },
): SyncPlan {
    val remoteBlobs = remote.asSequence().filter { it.type == "blob" }.associateBy { it.path }
    val uploads = local.values
        .filter { file -> remoteBlobs[file.path]?.sha != gitBlobSha(file.bytes) }
        .sortedBy { it.path }
    val localPaths = local.keys
    // The scanner skips symlinks, so never delete remote symlinks just because they are absent locally.
    val deletes = remoteBlobs.values
        .filter { entry -> entry.path !in localPaths && entry.mode != "120000" && !ignoredRemote(entry.path) }
        .map { it.path }
        .sorted()
    return SyncPlan(uploads, deletes, local.size - uploads.size)
}

/** Parses https, ssh and git@ GitHub remote URLs into owner/name. */
fun parseGitHubRemote(url: String): GitHubRepoSlug? {
    val s = url.trim().trimEnd('/')
    val https = Regex(
        "^https?://(?:[^@/]+@)?github\\.com/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?$",
        RegexOption.IGNORE_CASE,
    ).matchEntire(s)
    if (https != null) return GitHubRepoSlug(https.groupValues[1], https.groupValues[2])
    val ssh = Regex(
        "^(?:ssh://)?git@github\\.com[:/]([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\\.git)?$",
        RegexOption.IGNORE_CASE,
    ).matchEntire(s)
    if (ssh != null) return GitHubRepoSlug(ssh.groupValues[1], ssh.groupValues[2])
    return null
}

/** Current branch from .git/HEAD, if this folder is a git working tree. */
fun currentBranch(repoRoot: File): String? {
    val head = File(repoRoot, ".git/HEAD").takeIf { it.isFile }?.readText()?.trim() ?: return null
    if (!head.startsWith("ref: refs/heads/")) return null
    return head.removePrefix("ref: refs/heads/").trim().takeIf { it.isNotEmpty() }
}

/** origin URL from .git/config, if present. */
fun remoteOrigin(repoRoot: File): String? {
    val cfg = File(repoRoot, ".git/config").takeIf { it.isFile }?.readLines() ?: return null
    var inOrigin = false
    for (raw in cfg) {
        val line = raw.trim()
        if (line.startsWith("[") && line.endsWith("]")) {
            inOrigin = Regex("^\\[remote\\s+\"origin\"]$").matches(line)
            continue
        }
        if (inOrigin) {
            val m = Regex("^url\\s*=\\s*(.+)$").matchEntire(line)
            if (m != null) return m.groupValues[1].trim()
        }
    }
    return null
}
