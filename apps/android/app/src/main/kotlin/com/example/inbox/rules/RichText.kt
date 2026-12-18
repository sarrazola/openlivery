package com.example.inbox.rules

/**
 * The light markup that reaches chat bubbles, split into styled runs.
 *
 * Models reply with **bold** and *italics* whether or not anyone asked, people
 * type WhatsApp's own marks and paste links, and the web portal already draws
 * all of it, so leaving the marks visible here would be the app showing raw
 * text the rest of the product formats. Only inline styles are handled: a chat
 * bubble has no use for headings or tables.
 */
object RichText {
    enum class Style { PLAIN, BOLD, ITALIC, STRIKE, CODE, LINK }

    /** A stretch of text in one style; `url` is set on links only. */
    data class Run(val text: String, val style: Style = Style.PLAIN, val url: String? = null)

    // An underscore or a tilde inside a word is part of it (an identifier, a
    // file name, "~5"), so those two marks only count at a word's edges.
    private const val WORD = "[\\p{L}\\p{N}_~]"
    // An asterisk with a space beside it is a product sign or a bullet, so the
    // single ones only count when they hug what they mark.
    private val pattern = Regex(
        "\\*\\*[^*]+\\*\\*" +
            "|\\*(?=\\S)[^*\\n]+(?<=\\S)\\*" +
            "|(?<!$WORD)_[^_\\n]+_(?!$WORD)" +
            "|(?<!$WORD)~(?=\\S)[^~\\n]+(?<=\\S)~(?!$WORD)" +
            "|```[^`]+```" +
            "|`[^`\\n]+`" +
            "|\\[[^\\]\\n]+\\]\\(https?://[^)\\s]+\\)" +
            "|https?://[^\\s<>\")\\]]+",
    )
    private val markdownLink = Regex("^\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)$")
    private val bullet = Regex("^(\\s*)[-*]\\s+(?=\\S)")
    private const val FENCE = "```"

    /** A list item's dash or asterisk becomes the bullet it stands for, except inside a block of code. */
    private fun withBullets(text: String): String {
        var fenced = false
        return text.split("\n").joinToString("\n") { line ->
            val shown = if (fenced) line else bullet.replace(line, "$1• ")
            if ((line.split(FENCE).size - 1) % 2 == 1) fenced = !fenced
            shown
        }
    }

    fun parse(source: String): List<Run> {
        val text = withBullets(source)
        val runs = ArrayList<Run>()
        fun add(run: Run) {
            if (run.text.isEmpty()) return
            val last = runs.lastOrNull()
            // Neighbouring plain text is one run, however it was cut.
            if (run.style == Style.PLAIN && last?.style == Style.PLAIN) runs[runs.size - 1] = Run(last.text + run.text) else runs.add(run)
        }
        var cursor = 0
        for (match in pattern.findAll(text)) {
            if (match.range.first > cursor) add(Run(text.substring(cursor, match.range.first)))
            styled(match.value).forEach(::add)
            cursor = match.range.last + 1
        }
        if (cursor < text.length) add(Run(text.substring(cursor)))
        return runs
    }

    private fun styled(token: String): List<Run> {
        fun inner(marks: Int) = token.substring(marks, token.length - marks)
        return when {
            token.startsWith("**") && token.endsWith("**") && token.length > 4 -> listOf(Run(inner(2), Style.BOLD))
            token.startsWith("```") && token.endsWith("```") && token.length > 6 -> listOf(Run(inner(3).trim('\n'), Style.CODE))
            token.startsWith("`") && token.endsWith("`") && token.length > 2 -> listOf(Run(inner(1), Style.CODE))
            (token.startsWith("*") && token.endsWith("*") || token.startsWith("_") && token.endsWith("_")) && token.length > 2 -> listOf(Run(inner(1), Style.ITALIC))
            token.startsWith("~") && token.endsWith("~") && token.length > 2 -> listOf(Run(inner(1), Style.STRIKE))
            token.startsWith("[") -> markdownLink.find(token)?.let { listOf(Run(it.groupValues[1], Style.LINK, it.groupValues[2])) } ?: listOf(Run(token))
            token.startsWith("http") -> {
                // The full stop or comma that ends the sentence is not part of a pasted address.
                val url = token.trimEnd('.', ',', ';', ':', '!', '?', '\'')
                listOf(Run(url, Style.LINK, url), Run(token.substring(url.length)))
            }
            else -> listOf(Run(token))
        }
    }
}
