package dev.myagent.app.data

import android.os.Environment
import java.io.File

/** Projects live in Documents/W4 so you can open them from any file manager. Needs All-files access. */
class Workspace(val root: File = defaultRoot()) {
    fun project(name: String): File {
        val safe = safeName(name)
        return File(root, safe).also { it.mkdirs() }
    }

    fun listProjects(): List<String> =
        root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()

    companion object {
        /**
         * Documents/W4 for new installs. If an older build created Documents/MyAgent, move it
         * across once so existing projects are not stranded by the rename.
         */
        fun defaultRoot(): File {
            val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
            val current = File(docs, "W4")
            val legacy = File(docs, "MyAgent")
            if (!current.exists() && legacy.isDirectory) {
                if (legacy.renameTo(current)) return current
                return legacy
            }
            return current
        }

        /** Keeps project names to a single safe path segment. */
        fun safeName(name: String): String {
            val n = name.trim().replace(Regex("[^A-Za-z0-9._ -]"), "_").trim('.', ' ')
            require(n.isNotEmpty()) { "Project name is empty" }
            return n
        }

        /**
         * Resolves [path] inside [root], rejecting anything that escapes it.
         * Accepts the /work prefix the model sees inside the shell runtime.
         */
        fun resolveWithin(root: File, path: String): File {
            val base = root.canonicalFile
            var raw = path.trim()
            if (raw == "/work" || raw.startsWith("/work/")) raw = raw.removePrefix("/work").trimStart('/')
            if (raw.isEmpty()) raw = "."
            require(!raw.startsWith("/")) { "Path must be relative to the project root: $path" }
            val f = File(base, raw).canonicalFile
            val basePath = base.path
            require(f.path == basePath || f.path.startsWith(basePath + File.separator)) {
                "Path escapes project root: $path"
            }
            return f
        }
    }
}
