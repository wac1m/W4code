package dev.myagent.app.agent

/**
 * Detects pure small talk (greetings, thanks, farewells, acknowledgements, questions about the
 * assistant itself) so [AgentLoop] can answer those directly and never offer tools for them.
 *
 * A message only counts when the whole thing can be split into known small-talk phrases, so
 * "hey, can you fix the login bug?" or "yes" (a confirmation after a plan) still allow tools.
 */
object SmallTalk {
    private val phrases: List<List<String>> = listOf(
        // greetings
        "hi", "hello", "hey", "hiya", "howdy", "yo", "sup", "greetings",
        "hi there", "hello there", "hey there", "hiya there",
        "good morning", "good afternoon", "good evening", "morning", "afternoon", "evening",
        // how are you
        "how are you", "how are you doing", "how are you doing today", "how are you today",
        "hows it going", "how is it going", "hows things", "how are things",
        "whats up", "whats new", "how do you do", "how r u", "how are u", "how are ya",
        // thanks
        "thanks", "thank you", "thanks a lot", "thanks so much", "thanks again",
        "thank you very much", "thank you so much", "many thanks", "thx", "ty", "tysm",
        "appreciate it", "i appreciate it", "cheers",
        // farewells
        "bye", "bye bye", "goodbye", "see you", "see ya", "see you later", "see you soon",
        "later", "take care", "good night", "goodnight", "gnight",
        "have a good day", "have a nice day", "have a great day",
        // acknowledgements / reactions
        "ok", "okay", "k", "kk", "cool", "nice", "great", "awesome", "perfect", "good",
        "got it", "gotcha", "sounds good", "sounds great", "alright", "all right",
        "fine", "no problem", "np", "youre welcome", "welcome", "no worries",
        "lol", "haha", "hehe", "hmm", "huh", "wow", "neat", "sweet", "noted", "understood",
        "makes sense", "fair enough",
        // identity / capability questions
        "who are you", "what are you", "what can you do", "what do you do",
        "what are you able to do", "what can you help with", "how can you help",
        "how can you help me", "what can i ask you", "what should i ask you",
        "introduce yourself", "tell me about yourself", "what is myagent", "what is w4code",
        "what model are you", "which model are you", "what model do you use",
        "who made you", "who created you", "who built you", "are you an ai",
        "are you a bot", "are you human", "are you there", "you there",
    ).map(::tokens)

    fun isSmallTalk(text: String): Boolean {
        val words = tokens(text)
        if (words.isEmpty()) return false
        // reachable[i] = words[0 until i] can be segmented entirely into known phrases.
        val reachable = BooleanArray(words.size + 1)
        reachable[0] = true
        for (i in words.indices) {
            if (!reachable[i]) continue
            for (p in phrases) {
                val end = i + p.size
                if (end <= words.size && words.subList(i, end) == p) reachable[end] = true
            }
        }
        return reachable[words.size]
    }

    private fun tokens(text: String): List<String> = buildString {
        for (ch in text.lowercase()) {
            when {
                ch.isLetterOrDigit() -> append(ch)
                // Drop apostrophes so "what's" / "you're" keep their tokens joined.
                ch == '\'' || ch == '\u2019' -> Unit
                else -> append(' ')
            }
        }
    }.split(' ').filter { it.isNotEmpty() }
}
