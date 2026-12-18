package com.example.inbox

import com.example.inbox.api.ApiClient
import com.example.inbox.api.Contact
import com.example.inbox.api.ContactBlockOptions
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationDetail
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.Message
import com.example.inbox.api.Template
import com.example.inbox.api.TemplateButton
import com.example.inbox.api.TemplateHeader
import com.example.inbox.localization.ChatStrings
import com.example.inbox.localization.ContactsStrings
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import com.example.inbox.rules.Conversations
import com.example.inbox.rules.InboxRules
import com.example.inbox.rules.IsoDate
import com.example.inbox.rules.RichText
import com.example.inbox.rules.RichText.Run
import com.example.inbox.rules.RichText.Style
import com.example.inbox.ui.TemplateContactValues
import com.example.inbox.ui.TemplateSendDraft
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RulesTest {
    @Test
    fun hostedServerAcceptsNameOrMatchingAddress() {
        val template = "https://{workspace}.example.com"
        assertEquals("https://acme.example.com", HostedServer.resolve("Acme", template))
        assertEquals("https://acme.example.com", HostedServer.resolve("https://acme.example.com", template))
        assertNull(HostedServer.resolve("https://acme.other.com", template))
        assertNull(HostedServer.resolve("https://acme.example.com/path", template))
        assertNull(HostedServer.resolve("bad name", template))
    }

    @Test
    fun serverNormalization() {
        assertEquals("https://example.com", ApiClient.normalizeServerUrl("example.com/"))
        assertEquals("http://10.0.0.4:8000", ApiClient.normalizeServerUrl("10.0.0.4:8000"))
        assertEquals("http://10.0.2.2:3000", ApiClient.normalizeServerUrl("10.0.2.2:3000"))
        assertEquals("https://chat.example.com", ApiClient.normalizeServerUrl("https://chat.example.com/api"))
        assertEquals("", ApiClient.normalizeServerUrl("   "))
    }

    @Test
    fun phoneFromWhatsAppAddress() {
        assertEquals("+573001234567", Conversations.phone("573001234567@s.whatsapp.net"))
        assertNull(Conversations.phone("120363@g.us"))
        assertNull(Conversations.phone("12345@s.whatsapp.net"))
        assertEquals("5", Conversations.initial("+573001234567"))
        assertEquals("A", Conversations.initial("  ana"))
        assertEquals("?", Conversations.initial(""))
    }

    @Test
    fun isoDatesWithAndWithoutZone() {
        assertNotNull(IsoDate.parse("2026-01-01T10:00:00Z"))
        assertNotNull(IsoDate.parse("2026-01-01T10:00:00.123456Z"))
        assertNotNull(IsoDate.parse("2026-01-01T10:00:00+02:00"))
        assertNotNull(IsoDate.parse("2026-01-01T10:00:00.123456"))
        assertNotNull(IsoDate.parse("2026-01-01T10:00:00"))
        assertNull(IsoDate.parse(""))
    }

    private fun detail(channel: String, open: Boolean, until: String?, mode: ConversationMode = ConversationMode.HUMAN) =
        ConversationDetail.opening(Conversation(id = "c", channel = channel, mode = mode, replyWindowOpen = open, replyWindowUntil = until, createdAt = "2026-01-01T00:00:00Z", updatedAt = "2026-01-01T00:00:00Z"))

    @Test
    fun replyWindowRules() {
        val now = Instant.parse("2026-01-01T12:00:00Z")
        assertTrue(InboxRules.canReply(detail("whatsapp", true, null), now))
        assertTrue(InboxRules.canReply(detail("whatsapp_cloud", true, "2026-01-01T13:00:00Z"), now))
        assertFalse(InboxRules.canReply(detail("whatsapp_cloud", true, "2026-01-01T11:00:00Z"), now))
        assertFalse(InboxRules.canReply(detail("whatsapp_cloud", false, null), now))
        assertFalse(InboxRules.canReply(detail("widget", true, null, ConversationMode.AI), now))
        val resolved = detail("widget", true, null).copy(status = ConversationStatus.RESOLVED)
        assertFalse(InboxRules.canReply(resolved, now))
    }

    @Test
    fun cannedInterpolationLeavesUnknownKeys() {
        val vars = InboxRules.CannedVariables("Ana", "+57300", "", "Juan")
        assertEquals("Hi Ana, {unknown}", InboxRules.interpolate("Hi {contact_name}, {unknown}", vars))
        assertEquals("Juan / Juan / +57300 / {contact_email}", InboxRules.interpolate("{agent_name} / {my_name} / {contact_phone} / {contact_email}", vars))
    }

    @Test
    fun mergePagesKeepsOrderAndReplacesRows() {
        val a = Conversation(id = "a", preview = "old")
        val b = Conversation(id = "b")
        val merged = InboxRules.mergePages(listOf(a, b), listOf(Conversation(id = "a", preview = "new"), Conversation(id = "c")))
        assertEquals(listOf("a", "b", "c"), merged.map { it.id })
        assertEquals("new", merged[0].preview)
    }

    @Test
    fun activityLabelFillsTheActorAndVariables() {
        val resolved = Message(id = "m1", kind = "activity", senderName = "Ana", activity = JsonObject(mapOf("event" to JsonPrimitive("resolved"))))
        assertEquals("Ana resolved the conversation", ChatStrings.en.activityLabel(resolved))
        val auto = Message(id = "m2", kind = "activity", content = "fallback", activity = JsonObject(mapOf("event" to JsonPrimitive("auto_resolved"), "hours" to JsonPrimitive(24))))
        assertEquals("Resolved automatically after 24 h without activity", ChatStrings.en.activityLabel(auto))
        val unknown = Message(id = "m3", kind = "activity", content = "fallback", activity = JsonObject(mapOf("event" to JsonPrimitive("something_else"))))
        assertEquals("fallback", ChatStrings.en.activityLabel(unknown))
    }

    @Test
    fun richTextStylesTheMarksChatsUse() {
        assertEquals(listOf(Run("plain")), RichText.parse("plain"))
        assertEquals(emptyList<Run>(), RichText.parse(""))
        assertEquals(
            listOf(Run("a "), Run("bold", Style.BOLD), Run(" b "), Run("it", Style.ITALIC), Run(" c "), Run("under", Style.ITALIC), Run(" d "), Run("gone", Style.STRIKE), Run(" e "), Run("code", Style.CODE)),
            RichText.parse("a **bold** b *it* c _under_ d ~gone~ e `code`"),
        )
        assertEquals(listOf(Run("x = 1", Style.CODE)), RichText.parse("```\nx = 1\n```"))
        // An unclosed mark is text, and so is one that would have to cross a line.
        assertEquals(listOf(Run("2 * 3 and _half")), RichText.parse("2 * 3 and _half"))
        assertEquals(listOf(Run("*one\ntwo*")), RichText.parse("*one\ntwo*"))
    }

    @Test
    fun richTextLeavesMarksInsideWordsAlone() {
        assertEquals(listOf(Run("order_id_123 and file_name_v2.pdf")), RichText.parse("order_id_123 and file_name_v2.pdf"))
        assertEquals(listOf(Run("between ~5 and ~10 days")), RichText.parse("between ~5 and ~10 days"))
        assertEquals(listOf(Run("("), Run("yes", Style.ITALIC), Run(")")), RichText.parse("(_yes_)"))
    }

    @Test
    fun richTextFindsLinks() {
        assertEquals(
            listOf(Run("See "), Run("https://example.com/a_b_c?x=1", Style.LINK, "https://example.com/a_b_c?x=1"), Run(". Or "), Run("the docs", Style.LINK, "https://example.com/docs"), Run("!")),
            RichText.parse("See https://example.com/a_b_c?x=1. Or [the docs](https://example.com/docs)!"),
        )
        assertEquals(listOf(Run("[not a link](ftp://example.com)")), RichText.parse("[not a link](ftp://example.com)"))
    }

    private val orderTemplate = Template(
        name = "order_update", language = "es", status = "APPROVED", body = "Hi {{contact_name}}, order {{order}} is ready.",
        header = TemplateHeader(format = "IMAGE"), parameters = listOf("contact_name", "order"),
        buttons = listOf(TemplateButton(type = "QUICK_REPLY", text = "Thanks"), TemplateButton(type = "URL", text = "Track", dynamic = true)),
    )

    @Test
    fun templateDraftStartsFromTheContactAndAsksForTheRest() {
        val draft = TemplateSendDraft(orderTemplate, TemplateContactValues(contactName = "Ana", agentName = "Juan"))
        assertEquals("Ana", draft.values["contact_name"])
        assertEquals("IMAGE", draft.mediaHeader)
        assertNull(draft.headerParameter)
        assertEquals(listOf(1), draft.dynamicButtons.map { it.index })
        assertEquals("Hi Ana, order {{order}} is ready.", draft.preview)
        assertFalse(draft.isComplete)
        draft.values["order"] = " 42 "
        draft.buttonValues[1] = "abc"
        // A media header is only complete with a secure link.
        draft.headerValue = "http://example.com/a.png"
        assertFalse(draft.isComplete)
        draft.headerValue = " https://example.com/a.png "
        assertTrue(draft.isComplete)
        assertEquals("Hi Ana, order 42 is ready.", draft.preview)
        val payload = draft.payload
        assertEquals(listOf("Ana", "42"), payload.variables)
        assertEquals("https://example.com/a.png", payload.headerValue)
        assertEquals(listOf("", "abc"), payload.buttonValues)
        assertNull(payload.location)
        assertEquals(
            """{"name":"order_update","language":"es","variables":["Ana","42"],"header_value":"https://example.com/a.png","button_values":["","abc"]}""",
            ApiClient.encode(payload),
        )
    }

    @Test
    fun templateDraftNeedsCoordinatesForALocationHeader() {
        val draft = TemplateSendDraft(Template(name = "visit", language = "en", body = "See you", header = TemplateHeader(format = "LOCATION")), TemplateContactValues())
        assertFalse(draft.isComplete)
        draft.latitude = "4.6533"; draft.longitude = "north"
        assertFalse(draft.isComplete)
        draft.longitude = "-74.0836"; draft.placeName = " Office "
        assertTrue(draft.isComplete)
        assertEquals(-74.0836, draft.payload.location!!.longitude, 0.0)
        assertEquals("Office", draft.payload.location!!.name)
    }

    @Test
    fun contactBlockStateIsReadFromTheServer() {
        val blocked = ApiClient.json.decodeFromString(Contact.serializer(), """{"id":"c1","name":"Ana","blocked_at":"2026-01-01T10:00:00Z","hard_blocked":true}""")
        assertTrue(blocked.isBlocked)
        assertTrue(blocked.hardBlocked)
        val free = ApiClient.json.decodeFromString(Contact.serializer(), """{"id":"c2","blocked_at":null}""")
        assertFalse(free.isBlocked)
        assertFalse(free.hardBlocked)
        val options = ApiClient.json.decodeFromString(ContactBlockOptions.serializer(), """{"hard_available":false,"hard_unavailable_reason":"window_closed"}""")
        assertFalse(options.hardAvailable)
        assertEquals(ContactsStrings.en.blockHardWindow, ContactsStrings.en.hardUnavailable(options.hardUnavailableReason))
        assertEquals(ContactsStrings.es.blockHardNoWhatsapp, ContactsStrings.es.hardUnavailable("no_whatsapp_api"))
        assertNull(ContactsStrings.en.hardUnavailable(null))
    }
}
