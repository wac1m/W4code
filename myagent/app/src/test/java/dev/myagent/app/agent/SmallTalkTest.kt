package dev.myagent.app.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmallTalkTest {
    @Test
    fun `recognizes pure greetings and social messages`() {
        val smallTalk = listOf(
            "hey",
            "Hey!",
            "hi",
            "hello there",
            "hi there!",
            "good morning",
            "how are you?",
            "hey, how's it going?",
            "what's up",
            "thanks!",
            "thank you so much",
            "ok cool thanks",
            "bye, see you later",
            "what can you do?",
            "who are you?",
            "introduce yourself",
            "hey thanks bye",
        )
        smallTalk.forEach { assertTrue("expected small talk: $it", SmallTalk.isSmallTalk(it)) }
    }

    @Test
    fun `messages with real requests still allow tools`() {
        val tasks = listOf(
            "hey, can you fix the login bug?",
            "hi, read README.md",
            "can you read README",
            "what's up with the build?",
            "thanks, now rename the file",
            "ok do it",
            "please create a file",
            "",
            "   ",
        )
        tasks.forEach { assertFalse("expected task: $it", SmallTalk.isSmallTalk(it)) }
    }

    @Test
    fun `directive confirmations are not small talk`() {
        listOf("yes", "no", "sure", "go ahead", "do it", "ok go ahead", "yes please").forEach {
            assertFalse("expected confirmation: $it", SmallTalk.isSmallTalk(it))
        }
    }
}
