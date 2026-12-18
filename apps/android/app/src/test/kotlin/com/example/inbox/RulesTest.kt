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
import com.example.inbox.api.ContactCreate
import com.example.inbox.api.ContactField
import com.example.inbox.api.ContactUpdate
import com.example.inbox.api.ConversationStart
import com.example.inbox.api.PortalApi
import com.example.inbox.api.PortalChannel
import com.example.inbox.rules.DialCodes
import com.example.inbox.rules.Reports
import com.example.inbox.rules.Templates
import java.time.LocalDate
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
    fun richTextTellsABulletAndAProductSignFromItalics() {
        assertEquals(listOf(Run("• "), Run("Price", Style.BOLD), Run(": 10 USD")), RichText.parse("* **Price**: 10 USD"))
        assertEquals(listOf(Run("2 * 3 = 6 and 4 * 5 = 20")), RichText.parse("2 * 3 = 6 and 4 * 5 = 20"))
        assertEquals(listOf(Run("Options:\n• one\n  • "), Run("two", Style.ITALIC)), RichText.parse("Options:\n- one\n  * *two*"))
        // A dash inside a sentence or in front of a number stays what it is, and so does a list inside code.
        assertEquals(listOf(Run("well - no, it is -5")), RichText.parse("well - no, it is -5"))
        assertEquals(listOf(Run("- a\n- b", Style.CODE)), RichText.parse("```\n- a\n- b\n```"))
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

    @Test
    fun destructiveActionsNeedTheirWordTyped() {
        assertTrue(InboxRules.confirms("delete", "DELETE"))
        assertTrue(InboxRules.confirms("  Eliminar\n", "ELIMINAR"))
        assertFalse(InboxRules.confirms("", "DELETE"))
        assertFalse(InboxRules.confirms("delet", "DELETE"))
        assertFalse(InboxRules.confirms("delete all", "DELETE"))
    }

    @Test
    fun summaryIsSplitIntoItsPoints() {
        assertEquals(
            listOf("Wants a refund", "Order 1042", "Waiting on the courier", "Plain line"),
            InboxRules.summaryLines("- Wants a refund\n\n  * Order 1042\n• Waiting on the courier\nPlain line"),
        )
        assertTrue(InboxRules.summaryLines(null).isEmpty())
        assertTrue(InboxRules.summaryLines("  \n").isEmpty())
    }

    @Test
    fun theArchiveReplacesTheStatusInTheQuery() {
        assertEquals("?status=resolved&limit=40&offset=0", PortalApi.conversationQuery(PortalApi.ConversationFilters(status = ConversationStatus.RESOLVED, limit = 40, offset = 0)))
        assertEquals("?archived=1&limit=40&offset=0", PortalApi.conversationQuery(PortalApi.ConversationFilters(status = ConversationStatus.RESOLVED, archived = true, limit = 40, offset = 0)))
    }

    @Test
    fun customFieldsTravelWholeUnderTheirOwnKeys() {
        assertNull(ContactField.payload(emptyList(), mapOf("city" to "Cali")))
        val fields = listOf(ContactField(key = "favoriteColor", label = "Colour"), ContactField(key = "city", label = "City"))
        assertEquals(mapOf("favoriteColor" to "Blue", "city" to ""), ContactField.payload(fields, mapOf("favoriteColor" to "  Blue ")))
        // Property names turn to snake case on the way out; a field's key is data and must not.
        val json = ContactUpdate(name = "Ana \"A\"", attributes = mapOf("favoriteColor" to "Blue")).toJson()
        assertEquals("""{"name":"Ana \"A\"","attributes":{"favoriteColor":"Blue"}}""", json)
        assertTrue(ApiClient.encode(ContactCreate(name = "Ana", phone = "573001234567", attributes = mapOf("favoriteColor" to "Blue"))).contains("\"favoriteColor\":\"Blue\""))
    }

    @Test
    fun customFieldsAreSentOnlyWhenOneOfThemChanged() {
        val fields = listOf(ContactField(key = "favoriteColor", label = "Colour"), ContactField(key = "city", label = "City"))
        val stored = mapOf("favoriteColor" to "Blue", "size" to "kept elsewhere")
        // Untouched values stay out of the request, so a name-only edit cannot write over what was stored since.
        assertNull(ContactField.payload(fields, mapOf("favoriteColor" to " Blue ", "city" to "  "), stored))
        assertEquals("""{"name":"Ana"}""", ContactUpdate(name = "Ana", attributes = ContactField.payload(fields, stored, stored)).toJson())
        // A changed one sends the whole known set, the empty ones included so they clear.
        assertEquals(mapOf("favoriteColor" to "Blue", "city" to "Cali"), ContactField.payload(fields, mapOf("favoriteColor" to "Blue", "city" to " Cali "), stored))
        assertEquals(mapOf("favoriteColor" to "", "city" to ""), ContactField.payload(fields, emptyMap(), stored))
        assertNull(ContactField.payload(emptyList(), mapOf("city" to "Cali"), stored))
    }

    @Test
    fun templateDraftSaysWhatIsMissing() {
        assertEquals(listOf("name", "body"), Templates.problems(Templates.Draft()))
        val ready = Templates.Draft(name = "order_ready", body = "Hi {{contact_name}}, order {{order}} is ready", examples = mapOf("order" to "1042"))
        assertTrue(Templates.problems(ready).isEmpty())
        assertEquals(listOf("name"), Templates.problems(ready.copy(name = "Order Ready")))
        // A variable of the person's own needs an example; the contact's bring theirs.
        assertEquals(listOf("examples"), Templates.problems(ready.copy(examples = emptyMap())))
        assertEquals(listOf("header"), Templates.problems(ready.copy(headerFormat = "TEXT", headerText = "{{contact_name}} and {{agent_name}}")))
        assertEquals(listOf("sample"), Templates.problems(ready.copy(headerFormat = "IMAGE")))
        assertTrue(Templates.problems(ready.copy(headerFormat = "IMAGE", sampleHandle = "h:1")).isEmpty())
        assertEquals(listOf("footer"), Templates.problems(ready.copy(footer = "x".repeat(61))))
        val buttons = listOf(
            Templates.ButtonDraft("QUICK_REPLY", text = ""), Templates.ButtonDraft("URL", text = "Track", url = "http://example.com/{{1}}"),
            Templates.ButtonDraft("PHONE_NUMBER", text = "Call", phone = "12-34"), Templates.ButtonDraft("COPY_CODE"),
        )
        assertEquals(listOf("button", "url", "urlExample", "phone", "code"), Templates.problems(ready.copy(buttons = buttons)))
        val fixed = listOf(
            Templates.ButtonDraft("URL", text = "Track", url = "https://example.com/{{1}}", example = "1042"),
            Templates.ButtonDraft("PHONE_NUMBER", text = "Call", phone = "+57 300 123 4567"), Templates.ButtonDraft("COPY_CODE", example = "SAVE10"),
        )
        assertTrue(Templates.problems(ready.copy(buttons = fixed)).isEmpty())
        assertEquals(listOf("buttons"), Templates.problems(ready.copy(buttons = List(11) { Templates.ButtonDraft("QUICK_REPLY", text = "Yes") })))
    }

    @Test
    fun templatePayloadCarriesAnExampleForEveryVariable() {
        val draft = Templates.Draft(
            name = "order_ready", language = "en", headerFormat = "TEXT", headerText = " Hello {{contact_name}} ",
            body = " Order {{order}} for {{contact_name}} \n", footer = " Thanks ", examples = mapOf("order" to " 1042 ", "unused" to "x"),
            buttons = listOf(Templates.ButtonDraft("COPY_CODE", text = "ignored", example = " SAVE10 ")), sampleHandle = "stale",
        )
        assertEquals(listOf("contact_name"), draft.headerNames)
        assertEquals(listOf("order"), draft.customNames)
        val payload = Templates.payload(draft)
        assertEquals("Order {{order}} for {{contact_name}}", payload.body)
        assertEquals("Thanks", payload.footer)
        assertEquals(mapOf("contact_name" to "María", "order" to "1042"), payload.examples)
        assertEquals("Hello {{contact_name}}", payload.header!!.text)
        // A handle belongs to a media header; a text one sends none.
        assertEquals("", payload.header!!.handle)
        assertEquals("", payload.buttons.single().text)
        assertEquals("SAVE10", payload.buttons.single().example)
        assertNull(Templates.payload(draft.copy(headerFormat = "NONE")).header)
        val encoded = ApiClient.encode(payload)
        assertTrue(encoded.contains("\"phone_number\":\"\""))
        assertTrue(encoded.contains("\"contact_name\":\"María\""))
    }

    @Test
    fun templateTextHelpers() {
        assertEquals(listOf("order", "contact_name"), Templates.variableNames("{{order}} {{contact_name}} {{order}} {{Not This}} {single}"))
        assertEquals("order_number2", Templates.cleanVariableName(" Order Number-2! "))
        assertEquals("", Templates.cleanVariableName("¡!"))
        assertEquals("Hi María, order 1042", Templates.preview("Hi {{contact_name}}, order {{order}}", mapOf("order" to "1042")))
        assertEquals("Order {{order}}", Templates.preview("Order {{order}}", mapOf("order" to " ")))
        assertEquals(Templates.Edit("say *hello* now", 5, 10), Templates.wrap("say hello now", 4, 9, "*"))
        assertEquals(Templates.Edit("hi ``````", 6, 6), Templates.wrap("hi ", 3, 3, "```"))
        // A selection made backwards is still the same stretch of text.
        assertEquals(Templates.Edit("say _hello_ now", 5, 10), Templates.wrap("say hello now", 9, 4, "_"))
        assertEquals(Templates.Edit("Hi {{name}}!", 11, 11), Templates.insert("Hi there!", 3, 8, "{{name}}"))
        assertEquals(Templates.Edit("abc{{x}}", 8, 8), Templates.insert("abc", 99, 99, "{{x}}"))
    }

    @Test
    fun startingAConversationSendsOnlyWhatItsLineTakes() {
        assertEquals("""{"channel":"whatsapp","text":"Hello"}""", ApiClient.encode(ConversationStart("whatsapp", text = "Hello")))
        val template = TemplateSendDraft(Template(name = "hello", language = "es", body = "Hola"), TemplateContactValues()).payload
        val encoded = ApiClient.encode(ConversationStart("whatsapp_cloud", template = template))
        assertTrue(encoded.startsWith("""{"channel":"whatsapp_cloud","template":{"name":"hello","language":"es""""))
        assertFalse(encoded.contains("\"text\""))
    }

    @Test
    fun reportQueries() {
        val range = Reports.range(LocalDate.of(2026, 3, 10), LocalDate.of(2026, 3, 1)).copy(tzOffset = 300)
        assertEquals("?from=2026-03-01&to=2026-03-10&tz_offset=300", PortalApi.reportQuery(range))
        assertEquals(
            "?from=2026-03-01&to=2026-03-10&tz_offset=300&channel=phone&assignee_id=u1&team_id=t1",
            PortalApi.reportQuery(range.copy(channel = "phone", teamId = "t1", assigneeId = "u1")),
        )
        assertEquals(
            "?from=2026-03-01&to=2026-03-10&tz=America%2FBogota&limit=50&offset=0",
            PortalApi.reportConversationsQuery(range, PortalApi.ReportListFilters(), "America/Bogota"),
        )
        assertEquals(
            "?from=2026-03-01&to=2026-03-10&channel=telegram&status=open&mode=human&assignee_id=u1&q=ana+maria&limit=200&offset=50",
            PortalApi.reportConversationsQuery(range.copy(channel = "telegram", assigneeId = "u1"), PortalApi.ReportListFilters("open", "human", " ana maria ", limit = 500, offset = 50), ""),
        )
    }

    @Test
    fun customReportRangeStaysWithinWhatTheServerAnswers() {
        val today = LocalDate.of(2026, 6, 15)
        fun day(value: String) = LocalDate.parse(value)
        assertEquals(day("2026-06-01") to day("2026-06-10"), Reports.customRange(day("2026-06-01"), day("2026-06-10"), movedFrom = true, today = today))
        // Nothing after today, and the end that was not touched follows the one that was.
        assertEquals(day("2026-06-15") to day("2026-06-15"), Reports.customRange(day("2026-06-20"), day("2026-06-10"), movedFrom = true, today = today))
        assertEquals(day("2026-05-01") to day("2026-05-01"), Reports.customRange(day("2026-06-01"), day("2026-05-01"), movedFrom = false, today = today))
        assertEquals(day("2024-01-01") to day("2025-01-01"), Reports.customRange(day("2024-01-01"), day("2026-06-10"), movedFrom = true, today = today))
        assertEquals(day("2025-06-09") to day("2026-06-10"), Reports.customRange(day("2024-01-01"), day("2026-06-10"), movedFrom = false, today = today))
    }

    @Test
    fun historyPresets() {
        val today = LocalDate.of(2026, 3, 15)
        fun day(value: String) = LocalDate.parse(value)
        assertEquals(day("2026-03-09") to today, Reports.preset("last7", today))
        assertEquals(day("2026-02-14") to today, Reports.preset("last30", today))
        assertEquals(day("2026-03-01") to today, Reports.preset("thisMonth", today))
        assertEquals(day("2026-02-01") to day("2026-02-28"), Reports.preset("lastMonth", today))
        assertEquals(day("2025-12-01") to day("2025-12-31"), Reports.preset("lastMonth", LocalDate.of(2026, 1, 31)))
        assertNull(Reports.preset("custom", today))
        assertEquals("2026-03-09", Reports.isoDay(day("2026-03-09")))
    }

    @Test
    fun contactsQueryCarriesTheTag() {
        assertEquals("?limit=40&offset=0", PortalApi.contactsQuery(null, "", 40, 0))
        assertEquals("?search=ana&tag=t-1&limit=40&offset=80", PortalApi.contactsQuery(" ana ", "t-1", 40, 80))
    }

    @Test
    fun phoneIsCopiedInInternationalForm() {
        assertEquals("+573158832190", DialCodes.international("573158832190"))
        assertEquals("+573158832190", DialCodes.international("+57 315 883 2190"))
        assertEquals("+573158832190", DialCodes.international(" +57-315-883-2190 "))
        assertEquals("+573158832190", DialCodes.international("(57) 315.883.2190"))
        assertEquals("+573158832190", DialCodes.international("0057 315 883 2190"))
        assertEquals("+15551234567", DialCodes.international("1 (555) 123-4567"))
        assertEquals("", DialCodes.international(null))
        assertEquals("", DialCodes.international(" - "))
    }

    @Test
    fun telegramRepliesHaveNoWindowOnlyAReason() {
        val now = Instant.parse("2026-01-01T12:00:00Z")
        assertTrue(InboxRules.isSocialChannel("telegram"))
        // The server sends no deadline for a bot: open with no `until` is open.
        val open = detail("telegram", true, null).copy(humanReplyWindowOpen = true)
        assertTrue(InboxRules.canReply(open, now))
        assertFalse(InboxRules.humanWindowOnly(open, now))
        val down = detail("telegram", false, null).copy(humanReplyWindowOpen = false, replyBlockReason = "channel_disconnected")
        assertFalse(InboxRules.canReply(down, now))
        // Instagram still needs its deadline.
        assertFalse(InboxRules.canReply(detail("instagram", true, null).copy(humanReplyWindowOpen = true), now))
    }

    @Test
    fun aBlockedSocialChannelSaysWhatToDoAboutIt() {
        assertEquals(InboxRules.SocialBlock.DISCONNECTED, InboxRules.socialBlock("channel_disconnected"))
        assertEquals(InboxRules.SocialBlock.AUTHORIZATION, InboxRules.socialBlock("authorization_expired"))
        assertEquals(InboxRules.SocialBlock.CONTROL, InboxRules.socialBlock("another_app_controls_conversation"))
        assertEquals(InboxRules.SocialBlock.WINDOW, InboxRules.socialBlock("reply_window_closed"))
        assertEquals(InboxRules.SocialBlock.WINDOW, InboxRules.socialBlock(null))
        for (strings in listOf(ChatStrings.en, ChatStrings.es)) {
            val hints = InboxRules.SocialBlock.entries.map { strings.socialHint(it) }
            assertEquals(hints.size, hints.toSet().size)
            assertEquals(strings.socialWindowHint, strings.socialHint(InboxRules.SocialBlock.WINDOW))
        }
    }

    @Test
    fun aConversationIsMatchedToTheLineItRunsOn() {
        val sales = PortalChannel(channel = "whatsapp_cloud", id = "l1", label = " Sales ", phoneNumber = "+57 300 123 4567")
        val support = PortalChannel(channel = "whatsapp_cloud", id = "l2", phoneNumber = "+57 300 765 4321")
        val bridge = PortalChannel(channel = "whatsapp", id = "l3", displayName = "Front desk")
        assertEquals("Sales", Conversations.lineName(sales))
        assertEquals("···4321", Conversations.lineName(support))
        assertEquals("Front desk", Conversations.lineName(bridge))
        val lines = listOf(sales, support, bridge)
        val onSupport = Conversation(id = "c1", channel = "whatsapp_cloud", accountLabel = "···4321")
        assertTrue(Conversations.runsOn(onSupport, support, lines))
        assertFalse(Conversations.runsOn(onSupport, sales, lines))
        assertFalse(Conversations.runsOn(onSupport, bridge, lines))
        // A row carries no account name when its channel has a single unnamed line.
        assertTrue(Conversations.runsOn(Conversation(id = "c2", channel = "whatsapp"), bridge, lines))
        assertFalse(Conversations.runsOn(Conversation(id = "c3", channel = "whatsapp_cloud"), sales, lines))
        assertEquals(
            """{"channel":"whatsapp","channel_id":"l3","text":"Hello"}""",
            ApiClient.encode(ConversationStart("whatsapp", channelId = bridge.id, text = "Hello")),
        )
    }

    @Test
    fun aPhoneCallCannotBeRepliedTo() {
        val now = Instant.parse("2026-01-01T12:00:00Z")
        assertTrue(InboxRules.isCall("phone"))
        assertFalse(InboxRules.canReply(detail("phone", true, null), now))
        assertEquals("0:00", Conversations.callDuration(null))
        assertEquals("0:07", Conversations.callDuration(7))
        assertEquals("2:05", Conversations.callDuration(125))
        assertEquals("61:01", Conversations.callDuration(3661))
        val call = ApiClient.json.decodeFromString(ConversationDetail.serializer(), """{"id":"c","channel":"phone","phone_call":{"caller":"+573001234567","started_at":"2026-01-01T10:00:00Z","ended_at":null,"duration_seconds":null,"summary":null,"recording":"unread by this client"}}""").phoneCall
        assertEquals("+573001234567", call!!.caller)
        assertNull(call.endedAt)
        assertNull(call.costUsd)
        val ended = ApiClient.json.decodeFromString(ConversationDetail.serializer(), """{"id":"c","channel":"phone","phone_call":{"ended_at":"2026-01-01T10:02:05Z","duration_seconds":125,"cost_usd":0.0425}}""").phoneCall
        assertEquals(0.0425, ended!!.costUsd!!, 0.0)
        assertEquals("$0.042", Conversations.callCost(0.042))
        assertEquals("$1.500", Conversations.callCost(1.5))
        assertEquals("Cost", ChatStrings.en.callCost)
        assertEquals("Costo", ChatStrings.es.callCost)
    }

    @Test
    fun phonePauseShowsOnlyOnAnOpenThreadInHumanHands() {
        val paused = detail("whatsapp_cloud", true, null).copy(phonePauseUntil = "2026-01-01T13:00:00Z")
        assertEquals("2026-01-01T13:00:00Z", InboxRules.phonePause(paused))
        assertNull(InboxRules.phonePause(paused.copy(mode = ConversationMode.AI)))
        assertNull(InboxRules.phonePause(paused.copy(status = ConversationStatus.RESOLVED)))
        assertNull(InboxRules.phonePause(paused.copy(phonePauseUntil = null)))
        assertTrue(ChatStrings.en.events.containsKey("answered_from_phone") && ChatStrings.es.events.containsKey("resumed_after_phone"))
    }

    @Test
    fun acquisitionAndButtonsAreReadFromTheServer() {
        val detail = ApiClient.json.decodeFromString(
            ConversationDetail.serializer(),
            """{"id":"c","account_label":"Sales","acquisition":{"source_type":"post","headline":"","source_url":"https://example.com/p/1"},
               "messages":[{"id":"m","role":"assistant","content":"Pick one","created_at":"2026-01-01T10:00:00Z","buttons":[{"type":"QUICK_REPLY","text":"Yes"},{"type":"COPY_CODE","text":""}]}]}""",
        )
        assertEquals("Sales", detail.accountLabel)
        assertEquals("post", Conversations.acquisitionKind(detail.acquisition))
        assertEquals("https://example.com/p/1", Conversations.acquisitionDetail(detail.acquisition))
        assertEquals(listOf("QUICK_REPLY", "COPY_CODE"), detail.messages.single().buttons!!.map { it.type })
        val ad = JsonObject(mapOf("source_type" to JsonPrimitive("ad"), "headline" to JsonPrimitive("Spring sale")))
        assertEquals("ad", Conversations.acquisitionKind(ad))
        assertEquals("Spring sale", Conversations.acquisitionDetail(ad))
        assertNull(Conversations.acquisitionKind(JsonObject(mapOf("source_type" to JsonPrimitive("")))))
        assertNull(Conversations.acquisitionKind(null))
    }
}
