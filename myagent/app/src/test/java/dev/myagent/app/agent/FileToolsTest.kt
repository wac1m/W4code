package dev.myagent.app.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FileToolsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun project(): File = tmp.newFolder("project")

    @Test
    fun `write read edit round trip`() = kotlinx.coroutines.runBlocking {
        val root = project()
        val write = WriteFileTool { root }
        val read = ReadFileTool { root }
        val edit = EditFileTool { root }

        val created = write.run(mapOf("path" to "repo/hello.txt", "content" to "one\ntwo\nthree"))
        assertTrue(created.ok)
        assertEquals("+3", created.diff)
        assertEquals("one\ntwo\nthree", File(root, "repo/hello.txt").readText())

        val readBack = read.run(mapOf("path" to "repo/hello.txt"))
        assertTrue(readBack.ok)
        assertTrue(readBack.content.contains("1\tone"))
        assertTrue(readBack.content.contains("3\tthree"))

        val edited = edit.run(mapOf("path" to "repo/hello.txt", "old_string" to "two", "new_string" to "TWO\n2.5"))
        assertTrue(edited.ok)
        assertEquals("+2 -1", edited.diff)
        assertEquals("one\nTWO\n2.5\nthree", File(root, "repo/hello.txt").readText())

        val overwritten = write.run(mapOf("path" to "repo/hello.txt", "content" to "replaced"))
        assertTrue(overwritten.ok)
        assertTrue(overwritten.content.startsWith("Overwrote"))
        assertEquals("+1 -4", overwritten.diff)
    }

    @Test
    fun `edit requires a unique match`() = kotlinx.coroutines.runBlocking {
        val root = project()
        val file = File(root, "a.txt").apply { writeText("x x") }
        val edit = EditFileTool { root }

        val ambiguous = edit.run(mapOf("path" to "a.txt", "old_string" to "x", "new_string" to "y"))
        assertFalse(ambiguous.ok)
        assertTrue(ambiguous.content.contains("matches 2 times"))
        assertEquals("x x", file.readText())

        val missing = edit.run(mapOf("path" to "a.txt", "old_string" to "zzz", "new_string" to "y"))
        assertFalse(missing.ok)
        assertTrue(missing.content.contains("not found"))

        val ok = edit.run(mapOf("path" to "a.txt", "old_string" to "x x", "new_string" to "y"))
        assertTrue(ok.ok)
        assertEquals("y", file.readText())
    }

    @Test
    fun `paths cannot escape the project root`() = kotlinx.coroutines.runBlocking {
        val root = project()
        val write = WriteFileTool { root }
        val read = ReadFileTool { root }

        val escape = write.run(mapOf("path" to "../outside.txt", "content" to "nope"))
        assertFalse(escape.ok)
        assertFalse(File(root.parentFile, "outside.txt").exists())

        val absolute = write.run(mapOf("path" to "/etc/passwd", "content" to "nope"))
        assertFalse(absolute.ok)

        val shellPath = write.run(mapOf("path" to "/work/repo/inner.txt", "content" to "ok"))
        assertTrue(shellPath.ok)
        assertEquals("ok", File(root, "repo/inner.txt").readText())

        val readEscape = read.run(mapOf("path" to "../../etc/passwd"))
        assertFalse(readEscape.ok)
    }

    @Test
    fun `read supports offset and limit`() = kotlinx.coroutines.runBlocking {
        val root = project()
        File(root, "lines.txt").writeText((1..10).joinToString("\n") { "line $it" })
        val read = ReadFileTool { root }

        val page = read.run(mapOf("path" to "lines.txt", "offset" to "3", "limit" to "2"))
        assertTrue(page.ok)
        assertTrue(page.content.contains("3\tline 3"))
        assertTrue(page.content.contains("4\tline 4"))
        assertFalse(page.content.contains("5\tline 5"))
        assertTrue(page.content.contains("truncated"))
    }

    @Test
    fun `list dir and grep skip noisy folders`() = kotlinx.coroutines.runBlocking {
        val root = project()
        File(root, "repo/src").mkdirs()
        File(root, "repo/src/Main.kt").writeText("fun main() = println(\"needle\")\n")
        File(root, "repo/node_modules").mkdirs()
        File(root, "repo/node_modules/lib.js").writeText("needle in dependency\n")
        File(root, "repo/.git").mkdirs()
        File(root, "repo/.git/config").writeText("needle in git\n")
        File(root, "repo/notes.md").writeText("no match here\n")

        val listed = ListDirTool { root }.run(mapOf("path" to "repo"))
        assertTrue(listed.ok)
        assertTrue(listed.content.contains("src/"))
        assertTrue(listed.content.contains("notes.md"))

        val grep = GrepTool { root }
        val all = grep.run(mapOf("pattern" to "needle"))
        assertTrue(all.ok)
        assertTrue(all.content.contains("repo/src/Main.kt:1:"))
        assertFalse(all.content.contains("node_modules"))
        assertFalse(all.content.contains(".git"))

        val filtered = grep.run(mapOf("pattern" to "needle", "glob" to "*.md"))
        assertEquals("No matches", filtered.content)

        val invalid = grep.run(mapOf("pattern" to "("))
        assertFalse(invalid.ok)
    }

    @Test
    fun `update todos parses states and reports progress`() = kotlinx.coroutines.runBlocking {
        var received: List<Todo> = emptyList()
        val tool = UpdateTodosTool { received = it }
        val result = tool.run(
            mapOf(
                "todos" to """[{"text":"Read code","state":"done"},{"text":"Write fix","state":"in_progress"},{"text":"Verify","state":"pending"},{"text":"Deploy","state":"blocked"}]"""
            )
        )
        assertTrue(result.ok)
        assertTrue(result.content.contains("1/4"))
        assertEquals(
            listOf(
                Todo("Read code", TodoState.DONE),
                Todo("Write fix", TodoState.ACTIVE),
                Todo("Verify", TodoState.PENDING),
                Todo("Deploy", TodoState.BLOCKED),
            ),
            received,
        )

        val bad = tool.run(mapOf("todos" to "nope"))
        assertFalse(bad.ok)
    }

    @Test
    fun `registry blocks writes in read-only modes`() = kotlinx.coroutines.runBlocking {
        val root = project()
        val registry = ToolRegistry(listOf(WriteFileTool { root }, ReadFileTool { root }))

        val blocked = registry.run(Mode.PLAN, "write_file", mapOf("path" to "x.txt", "content" to "no"))
        assertFalse(blocked.ok)
        assertTrue(blocked.content.contains("Blocked"))
        assertFalse(File(root, "x.txt").exists())

        val read = registry.run(Mode.REVIEW, "read_file", mapOf("path" to "missing.txt"))
        assertFalse(read.ok)
        assertFalse(read.content.contains("Blocked"))

        val unknown = registry.run(Mode.CODE, "nope", emptyMap())
        assertFalse(unknown.ok)
        assertEquals(2, registry.specs().size)
    }
}
