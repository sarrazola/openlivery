package com.example.inbox.rules

import com.example.inbox.api.TemplateButtonIn
import com.example.inbox.api.TemplateCreate
import com.example.inbox.api.TemplateHeaderIn

/**
 * What a new WhatsApp template has to satisfy before it is sent for review.
 *
 * The server and Meta check all of it again. It is mirrored here so the form
 * can say what is missing while it is being written, instead of after a
 * review that takes hours.
 */
object Templates {
    const val HEADER_LIMIT = 60
    const val BODY_LIMIT = 1024
    const val FOOTER_LIMIT = 60
    const val BUTTON_LIMIT = 25
    const val URL_LIMIT = 2000
    const val CODE_LIMIT = 15
    const val MAX_BUTTONS = 10

    val headerFormats = listOf("NONE", "TEXT", "IMAGE", "VIDEO", "DOCUMENT", "LOCATION")
    /** Variables that fill themselves from the contact when the template is sent. */
    val contactVariables = listOf("contact_name", "contact_phone", "contact_email", "agent_name")
    /** The samples those variables are reviewed with. */
    val contactExamples = mapOf("contact_name" to "María", "contact_phone" to "+57 300 123 4567", "contact_email" to "maria@correo.com", "agent_name" to "Ana")

    data class ButtonDraft(val type: String, val text: String = "", val url: String = "", val phone: String = "", val example: String = "")

    data class Draft(
        val name: String = "", val language: String = "es", val category: String = "UTILITY", val headerFormat: String = "NONE",
        val headerText: String = "", val sampleHandle: String? = null, val body: String = "", val footer: String = "",
        val buttons: List<ButtonDraft> = emptyList(), val examples: Map<String, String> = emptyMap(),
    ) {
        val mediaHeader: Boolean get() = headerFormat in listOf("IMAGE", "VIDEO", "DOCUMENT")
        val headerNames: List<String> get() = if (headerFormat == "TEXT") variableNames(headerText) else emptyList()
        val bodyNames: List<String> get() = variableNames(body)
        /** Contact variables bring their own review sample; only the others are asked for. */
        val customNames: List<String> get() = (headerNames + bodyNames).filter { it !in contactVariables }.distinct()
    }

    private val variable = Regex("\\{\\{([a-z0-9_]+)\\}\\}")

    /** The variables a text names, once each, in the order they appear. */
    fun variableNames(text: String): List<String> = variable.findAll(text).map { it.groupValues[1] }.distinct().toList()

    /** What a person types as a variable's name, brought to the only shape a template accepts. */
    fun cleanVariableName(raw: String): String = raw.trim().lowercase().replace(' ', '_').filter { it in 'a'..'z' || it in '0'..'9' || it == '_' }

    /** What still keeps the draft from being submitted; empty when it can go. */
    fun problems(d: Draft): List<String> {
        val out = ArrayList<String>()
        if (!Regex("^[a-z0-9_]{1,512}$").matches(d.name)) out.add("name")
        if (d.body.isBlank() || d.body.length > BODY_LIMIT) out.add("body")
        if (d.headerFormat == "TEXT" && (d.headerText.isBlank() || d.headerText.length > HEADER_LIMIT || d.headerNames.size > 1)) out.add("header")
        if (d.mediaHeader && d.sampleHandle.isNullOrEmpty()) out.add("sample")
        if (d.footer.length > FOOTER_LIMIT) out.add("footer")
        if (d.buttons.size > MAX_BUTTONS) out.add("buttons")
        for (button in d.buttons) {
            // A copy-code button has no text of its own: WhatsApp labels it.
            if (button.type != "COPY_CODE" && (button.text.isBlank() || button.text.length > BUTTON_LIMIT)) out.add("button")
            if (button.type == "URL" && (!button.url.trim().lowercase().startsWith("https://") || button.url.length > URL_LIMIT)) out.add("url")
            if (button.type == "URL" && button.url.contains("{{1}}") && button.example.isBlank()) out.add("urlExample")
            if (button.type == "PHONE_NUMBER" && button.phone.count { it.isDigit() } < 7) out.add("phone")
            if (button.type == "COPY_CODE" && (button.example.isBlank() || button.example.length > CODE_LIMIT)) out.add("code")
        }
        if (d.customNames.any { d.examples[it].isNullOrBlank() }) out.add("examples")
        return out
    }

    fun payload(d: Draft): TemplateCreate {
        // Every variable travels with an example: the person's for custom ones, the fixed sample for the contact's.
        val samples = (d.headerNames + d.bodyNames).distinct().associateWith { (d.examples[it] ?: contactExamples[it] ?: "").trim() }
        val header = if (d.headerFormat == "NONE") null
        else TemplateHeaderIn(d.headerFormat, if (d.headerFormat == "TEXT") d.headerText.trim() else "", if (d.mediaHeader) d.sampleHandle ?: "" else "")
        return TemplateCreate(
            name = d.name, language = d.language, category = d.category, header = header, body = d.body.trim(), footer = d.footer.trim(),
            buttons = d.buttons.map { TemplateButtonIn(it.type, if (it.type == "COPY_CODE") "" else it.text.trim(), it.url.trim(), it.phone.trim(), it.example.trim()) },
            examples = samples,
        )
    }

    /** A text with its variables replaced by their examples, the way the reviewer reads it. */
    fun preview(text: String, examples: Map<String, String>): String =
        (contactExamples + examples.filterValues { it.isNotBlank() }).entries.fold(text) { result, (key, value) -> result.replace("{{$key}}", value) }

    /** A text after an edit, and where the selection sits in it. */
    data class Edit(val text: String, val start: Int, val end: Int)

    /** Puts `mark` on both sides of the selection, or an empty pair at the cursor to type inside. */
    fun wrap(text: String, start: Int, end: Int, mark: String): Edit {
        val from = minOf(start, end).coerceIn(0, text.length)
        val to = maxOf(start, end).coerceIn(0, text.length)
        val result = text.substring(0, from) + mark + text.substring(from, to) + mark + text.substring(to)
        return Edit(result, from + mark.length, to + mark.length)
    }

    /** Replaces the selection with `piece` and leaves the cursor after it. */
    fun insert(text: String, start: Int, end: Int, piece: String): Edit {
        val from = minOf(start, end).coerceIn(0, text.length)
        val to = maxOf(start, end).coerceIn(0, text.length)
        return Edit(text.substring(0, from) + piece + text.substring(to), from + piece.length, from + piece.length)
    }
}
