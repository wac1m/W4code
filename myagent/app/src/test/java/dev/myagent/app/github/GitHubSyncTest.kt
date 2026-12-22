package dev.myagent.app.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitHubSyncTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `computes git blob object ids`() {
        assertEquals("ce013625030ba8dba906f756967f9e9ca394464a", gitBlobSha("hello\n".toByteArray()))
        assertEquals("30d74d258442c7c65512eafab474568dd706c430", gitBlobSha("test".toByteArray()))
        assertEquals("e69de29bb2d1d6434b8b29ae775ad8c2e48c5391", gitBlobSha(ByteArray(0)))
    }

    @Test
    fun `parses common github remote urls`() {
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), parseGitHubRemote("https://github.com/wac1m/W4code.git"))
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), parseGitHubRemote("https://github.com/wac1m/W4code/"))
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), parseGitHubRemote("https://user:token@github.com/wac1m/W4code"))
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), parseGitHubRemote("git@github.com:wac1m/W4code.git"))
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), parseGitHubRemote("ssh://git@github.com/wac1m/W4code.git"))
        assertNull(parseGitHubRemote("https://gitlab.com/wac1m/W4code.git"))
        assertNull(parseGitHubRemote("not a remote"))
    }

    @Test
    fun `parses owner and repo notation`() {
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), GitHubRepoSlug.parse("wac1m/W4code"))
        assertEquals(GitHubRepoSlug("wac1m", "W4code"), GitHubRepoSlug.parse("https://github.com/wac1m/W4code.git"))
        assertNull(GitHubRepoSlug.parse("nope"))
        assertNull(GitHubRepoSlug.parse("a/b/c"))
        assertNull(GitHubRepoSlug.parse("bad owner/repo"))
    }

    @Test
    fun `scans repo applying gitignore rules and skipping git and symlinks`() {
        val repo = tmp.newFolder("repo")
        File(repo, ".git").mkdirs()
        File(repo, ".git/config").writeText("[remote \"origin\"]\nurl = https://github.com/o/r.git\n")
        File(repo, ".gitignore").writeText(
            """
            # comments are skipped
            *.log
            build/
            !important.log
            secret/
            /root-only.txt
            """.trimIndent() + "\n"
        )
        File(repo, "keep.txt").writeText("keep")
        File(repo, "root-only.txt").writeText("ignored at root")
        File(repo, "sub/root-only.txt").parentFile.mkdirs()
        File(repo, "sub/root-only.txt").writeText("not ignored at depth")
        File(repo, "debug.log").writeText("ignored")
        File(repo, "important.log").writeText("unignored")
        File(repo, "build").mkdirs()
        File(repo, "build/out.txt").writeText("ignored dir")
        File(repo, "secret").mkdirs()
        File(repo, "secret/key.txt").writeText("ignored dir")
        File(repo, "src").mkdirs()
        File(repo, "src/App.kt").writeText("fun main() {}")
        File(repo, "src/temp.log").writeText("ignored")
        File(repo, "src/.gitignore").writeText("*.tmp\n")
        File(repo, "src/scratch.tmp").writeText("ignored nested")
        File(repo, "src/notes.txt").writeText("keep nested")

        val scan = scanRepo(repo)

        assertEquals(
            setOf(".gitignore", "important.log", "keep.txt", "src/.gitignore", "src/App.kt", "src/notes.txt", "sub/root-only.txt"),
            scan.files.keys,
        )
        assertTrue(scan.files[".gitignore"]!!.bytes.isNotEmpty())
        assertTrue(scan.isIgnoredRemote("ignored.log"))
        assertFalse(scan.isIgnoredRemote("important.log"))
        assertTrue(scan.isIgnoredRemote("build/whatever.txt"))
        assertTrue(scan.isIgnoredRemote("secret/key.txt"))
        assertTrue(scan.isIgnoredRemote("src/scratch.tmp"))
        assertFalse(scan.isIgnoredRemote("src/App.kt"))
    }

    @Test
    fun `supports double star globs`() {
        val repo = tmp.newFolder("repo2")
        File(repo, ".gitignore").writeText("docs/**/draft.md\nlogs/**\n**/generated.txt\n")
        File(repo, "docs/a/b").mkdirs()
        File(repo, "docs/a/b/draft.md").writeText("x")
        File(repo, "docs/draft.md").writeText("x")
        File(repo, "docs/keep.md").writeText("x")
        File(repo, "logs/deep/file.txt").parentFile.mkdirs()
        File(repo, "logs/deep/file.txt").writeText("x")
        File(repo, "nested").mkdirs()
        File(repo, "nested/generated.txt").writeText("x")

        val names = scanRepo(repo).files.keys

        assertFalse("docs/a/b/draft.md" in names)
        assertFalse("docs/draft.md" in names)
        assertFalse("logs/deep/file.txt" in names)
        assertFalse("nested/generated.txt" in names)
        assertTrue("docs/keep.md" in names)
    }

    @Test
    fun `plan uploads changed files and deletes missing non-ignored remote files`() {
        val same = "keep".toByteArray()
        val changed = "changed".toByteArray()
        val local = mapOf(
            "keep.txt" to LocalFile("keep.txt", same),
            "mod.txt" to LocalFile("mod.txt", changed),
            "new.txt" to LocalFile("new.txt", "new".toByteArray()),
        )
        val remote = listOf(
            RemoteTreeEntry("keep.txt", "blob", gitBlobSha(same), "100644"),
            RemoteTreeEntry("mod.txt", "blob", gitBlobSha("old".toByteArray()), "100644"),
            RemoteTreeEntry("old.txt", "blob", gitBlobSha("old".toByteArray()), "100644"),
            RemoteTreeEntry("link", "blob", gitBlobSha("target".toByteArray()), "120000"),
            RemoteTreeEntry("ignored.log", "blob", gitBlobSha("log".toByteArray()), "100644"),
            RemoteTreeEntry("src", "tree", "tree-sha", "040000"),
            RemoteTreeEntry("submodule", "commit", "sub-sha", "160000"),
        )

        val plan = planSync(local, remote) { it.endsWith(".log") }

        assertEquals(listOf("mod.txt", "new.txt"), plan.uploads.map { it.path })
        assertEquals(listOf("old.txt"), plan.deletes)
        assertEquals(1, plan.unchanged)
        assertEquals(3, plan.changedPaths.size)
    }

    @Test
    fun `reads current branch and origin remote from git metadata`() {
        val repo = tmp.newFolder("gitrepo")
        File(repo, ".git").mkdirs()
        File(repo, ".git/HEAD").writeText("ref: refs/heads/feature/topic\n")
        File(repo, ".git/config").writeText(
            """
            [core]
                bare = false
            [remote "upstream"]
                url = https://github.com/other/repo.git
            [remote "origin"]
                url = git@github.com:wac1m/W4code.git
                fetch = +refs/heads/*:refs/remotes/origin/*
            """.trimIndent()
        )

        assertEquals("feature/topic", currentBranch(repo))
        assertEquals("git@github.com:wac1m/W4code.git", remoteOrigin(repo))

        File(repo, ".git/HEAD").writeText("0123456789abcdef\n")
        assertNull(currentBranch(repo))
    }

    @Test
    fun `rejects overly large files`() {
        val repo = tmp.newFolder("bigrepo")
        // Sparse file avoids allocating 95 MB in the test while still reporting a huge length.
        val big = File(repo, "big.bin")
        java.io.RandomAccessFile(big, "rw").use { it.setLength(95L * 1024 * 1024 + 1) }
        try {
            scanRepo(repo)
            org.junit.Assert.fail("expected size error")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("too large"))
        }
    }
}
