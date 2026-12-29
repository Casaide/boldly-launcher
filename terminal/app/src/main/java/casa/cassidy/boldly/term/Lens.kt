package casa.cassidy.boldly.term

/**
 * Reads Claude Code's screen for what it's asking. Its questions end in a
 * numbered list with ❯ on the current choice; pressing the number picks it.
 * Returns the question and each choice with the key that picks it, or null.
 */
object Lens {
    class Ask(val question: String, val choices: List<Pair<String, String>>) {
        val key get() = question + choices.joinToString { it.first }
    }

    private val choice = Regex("""^\s*[│|]?\s*(?:[❯>›]\s*)?(\d{1,2})\.\s+(.+?)\s*[│|]?\s*$""")

    fun ask(s: Session): Ask? {
        val lines = s.screenText().lines().takeLast(24)
        // The last run of numbered lines, counting 1, 2, 3...
        var end = lines.indexOfLast { choice.matches(it) }
        if (end < 0) return null
        var start = end
        while (start > 0 && choice.matches(lines[start - 1])) start--
        val found = (start..end).mapNotNull { choice.find(lines[it]) }.map { it.groupValues[1] to it.groupValues[2] }
        if (found.size < 2 || found.first().first != "1") return null
        // Only a live choice: Claude marks the current one with ❯ (a plain numbered list in its answer has none).
        if ((start..end).none { lines[it].contains('❯') }) return null
        if (found.withIndex().any { (i, f) -> f.first != (i + 1).toString() }) return null
        val question = lines.subList(0, start).map { it.trim().trim('│', '|').trim() }.lastOrNull { it.isNotEmpty() && !it.all { c -> c == '─' || c == '╭' || c == '╰' || c == '╮' || c == '╯' } } ?: ""
        val tidy = found.map { (n, label) -> label.replace(Regex("""\s*\((?:shift\+tab|esc|tab|ctrl\+\w)\)\s*$"""), "") to n }
        return Ask(question, tidy)
    }

    /**
     * The full-screen program in front, so the row can offer its keys:
     * vim (with its mode: normal, insert, visual), less, nano or htop.
     * vim says so itself through the title our vimrc sets ("vim i"); anywhere
     * else (over SSH, in tmux, someone's own vimrc) its screen gives it away.
     */
    fun program(s: Session): String? {
        val t = s.title
        prompt(s)?.let { return it }
        if (t.startsWith("vim ")) return "vim-" + vimMode(t.removePrefix("vim ").trim())
        if (!s.alt && !s.busy) return null
        val lines = s.screenText().lines().dropLastWhile { it.isBlank() }
        val bottom = lines.lastOrNull().orEmpty()
        val tail = lines.takeLast(3).joinToString("\n")
        return when {
            bottom.contains("-- INSERT --") || bottom.contains("-- REPLACE --") -> "vim-insert"
            bottom.contains("-- VISUAL") || bottom.contains("-- SELECT") -> "vim-visual"
            tail.contains("^G Help") || tail.contains("^X Exit") -> "nano"
            tail.contains("F10Quit") || tail.contains("F10 Quit") -> "htop"
            !s.alt -> null
            ruler.containsMatchIn(bottom) || lines.count { it == "~" || it.startsWith("~ ") } >= 2 -> "vim-normal"
            bottom.trim() == ":" || bottom.contains("(END)") || bottom.startsWith("lines ") -> "less"
            else -> null
        }
    }

    /**
     * A program waiting on a key before it carries on: vim's swap file
     * question, a "-- More --" page, or "Press ENTER". These come before
     * the program sets its title, so only the screen says.
     */
    private fun prompt(s: Session): String? {
        val lines = s.screenText().lines().dropLastWhile { it.isBlank() }
        // Long paths wrap, so read the last lines as one.
        val tail = lines.takeLast(4).joinToString("")
        return when {
            tail.contains("(E)dit anyway") && tail.contains("(Q)uit") -> "swap"
            lines.lastOrNull().orEmpty().trimStart().startsWith("-- More --") -> "more"
            tail.contains("Press ENTER or type command to continue") -> "enter"
            else -> null
        }
    }

    private val ruler = Regex("""\b\d+,\d+(-\d+)?\s+(Top|Bot|All|\d+%)\s*$""")

    private fun vimMode(m: String) = when {
        m.startsWith("i") || m.startsWith("R") -> "insert"
        m.startsWith("v") || m.startsWith("V") || m.startsWith("\u0016") || m.startsWith("s") || m.startsWith("S") -> "visual"
        else -> "normal"
    }
}
