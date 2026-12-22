package dev.myagent.app.runtime

import android.content.Context
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest

sealed interface RuntimeState {
    data object NotInstalled : RuntimeState
    data class Installing(val step: String, val pct: Int) : RuntimeState
    data object Ready : RuntimeState
    data class Failed(val msg: String) : RuntimeState
}

/** PRoot (libproot.so in the APK) + Alpine arm64 rootfs downloaded on first run. See docs/RUNTIME.md. */
class RuntimeManager(private val ctx: Context) {
    val rootfs = File(ctx.filesDir, "rootfs")
    val scratch = File(ctx.filesDir, "scratch").apply { mkdirs() }
    val state = MutableStateFlow<RuntimeState>(if (File(rootfs, ".ready").exists()) RuntimeState.Ready else RuntimeState.NotInstalled)
    private val libDir get() = ctx.applicationInfo.nativeLibraryDir
    private val http = OkHttpClient()
    private val base = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/aarch64"
    private val packages = "bash git nodejs npm python3 py3-pip ripgrep curl"

    suspend fun install() = withContext(Dispatchers.IO) {
        try {
            state.value = RuntimeState.Installing("Finding latest Alpine", 0)
            val yaml = get("$base/latest-releases.yaml")
            val file = Regex("alpine-minirootfs-[0-9.]+-aarch64\\.tar\\.gz").find(yaml)?.value ?: error("minirootfs not listed")
            val want = get("$base/$file.sha256").trim().substringBefore(' ')
            val tgz = File(ctx.cacheDir, file)
            download("$base/$file", tgz)
            state.value = RuntimeState.Installing("Verifying", 100)
            check(sha256(tgz) == want) { "Checksum mismatch, download corrupted" }
            state.value = RuntimeState.Installing("Unpacking", 100)
            rootfs.deleteRecursively(); rootfs.mkdirs()
            extract(tgz, rootfs); tgz.delete()
            File(rootfs, "etc/resolv.conf").writeText("nameserver 1.1.1.1\nnameserver 8.8.8.8\n") // Android has none
            state.value = RuntimeState.Installing("Installing Node, Python, git", 100)
            val (code, out) = exec(scratch, "apk add --no-cache $packages", 900_000)
            check(code == 0) { "apk failed: " + out.takeLast(300) }
            File(rootfs, ".ready").writeText("1")
            state.value = RuntimeState.Ready
        } catch (e: Exception) { state.value = RuntimeState.Failed(e.message ?: e.toString()) }
    }

    /** Runs [cmd] inside the rootfs; [dir] appears at /work. Returns exit code + (capped) output. */
    suspend fun exec(dir: File, cmd: String, timeoutMs: Long = 120_000, onLine: (String) -> Unit = {}): Pair<Int, String> =
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val (args, env) = command(dir, cmd)
            val p = ProcessBuilder(args).redirectErrorStream(true).apply { environment().putAll(env) }.start()
            val out = StringBuilder(); var timedOut = false
            coroutineScope {
                val killer = launch { delay(timeoutMs); timedOut = true; p.destroyForcibly() }
                p.inputStream.bufferedReader().forEachLine { onLine(it); if (out.length < 20_000) out.appendLine(it) }
                killer.cancel()
            }
            if (timedOut) out.appendLine("[timed out]")
            (if (timedOut) -1 else p.waitFor()) to out.toString()
        }

    fun command(projectDir: File, cmd: String): Pair<List<String>, Map<String, String>> {
        val args = listOf("$libDir/libproot.so", "-0", "--link2symlink", "-r", rootfs.path,
            "-b", "/dev", "-b", "/proc", "-b", "/sys", "-b", "${projectDir.path}:/work", "-w", "/work",
            "/usr/bin/env", "-i", "HOME=/root", "TERM=xterm-256color", "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin", "/bin/sh", "-c", cmd)
        return args to mapOf(
            "PROOT_LOADER" to "$libDir/libproot-loader.so",
            "PROOT_TMP_DIR" to ctx.cacheDir.path,
            "LD_LIBRARY_PATH" to libDir,
        )
    }

    private fun get(url: String) = http.newCall(Request.Builder().url(url).build()).execute().use { check(it.isSuccessful) { "HTTP ${it.code} for $url" }; it.body!!.string() }

    private fun download(url: String, to: File) {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "Download failed: HTTP ${r.code}" }
            val total = r.body!!.contentLength(); var done = 0L; val buf = ByteArray(65536)
            r.body!!.byteStream().use { i -> to.outputStream().use { o ->
                while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); done += n
                    if (total > 0) state.value = RuntimeState.Installing("Downloading", (done * 100 / total).toInt()) }
            } }
        }
    }

    private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").let { md ->
        f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun extract(tgz: File, dest: File) {
        TarArchiveInputStream(GzipCompressorInputStream(tgz.inputStream().buffered())).use { t ->
            while (true) {
                val e = t.nextEntry ?: break
                val f = File(dest, e.name)
                check(f.canonicalPath.startsWith(dest.canonicalPath)) { "bad path ${e.name}" }
                f.parentFile?.mkdirs()
                when {
                    e.isDirectory -> f.mkdirs()
                    e.isSymbolicLink -> { f.delete(); Files.createSymbolicLink(f.toPath(), Paths.get(e.linkName)); continue }
                    e.isLink -> File(dest, e.linkName).copyTo(f, true)
                    e.isFile -> f.outputStream().use { t.copyTo(it) }
                    else -> continue // devices, fifos
                }
                f.setReadable(true, false); f.setWritable(true, true)
                if (e.isDirectory || (e.mode and 73) != 0) f.setExecutable(true, false)
            }
        }
    }
}
