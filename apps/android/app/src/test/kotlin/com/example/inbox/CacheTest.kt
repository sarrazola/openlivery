package com.example.inbox

import com.example.inbox.api.Branding
import com.example.inbox.api.Conversation
import com.example.inbox.api.ConversationDetail
import com.example.inbox.api.ConversationMode
import com.example.inbox.api.ConversationStatus
import com.example.inbox.api.InboxSummary
import com.example.inbox.api.Message
import com.example.inbox.api.OutgoingFile
import com.example.inbox.api.Session
import com.example.inbox.rules.LocalAlertRules
import com.example.inbox.storage.ComposerDrafts
import com.example.inbox.storage.SnapshotStore
import com.example.inbox.storage.ThreadCache
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the phone keeps: the launch snapshot, the cached threads, the drafts, and what makes the inbox ring. */
class CacheTest {
    private lateinit var directory: File

    @Before
    fun setUp() {
        directory = Files.createTempDirectory("inbox-cache-tests").toFile()
        SnapshotStore.directory = directory
        ThreadCache.directory = File(directory, "threads")
        ThreadCache.clear()
        ComposerDrafts.onChange = null
        ComposerDrafts.directory = directory
    }

    @After
    fun tearDown() {
        SnapshotStore.directory = null
        ThreadCache.directory = null
        ComposerDrafts.directory = null
        directory.deleteRecursively()
    }

    private fun session(token: String, userId: String? = "u1") = Session(
        token = token, portalSlug = "acme", clientId = "c1", userId = userId, userName = "Ana",
        branding = Branding(agencyName = "Agency", clientName = "Acme", portalTitle = "Inbox", brandColor = "#123456"),
    )

    private fun conversation(id: String, updatedAt: String = "2026-01-01T00:00:00Z") = Conversation(
        id = id, clientId = "c1", agentId = "a1", title = "Case $id", channel = "widget", contactName = "Ana", preview = "hello",
        createdAt = "2026-01-01T00:00:00Z", updatedAt = updatedAt,
    )

    private fun detail(id: String, messages: Int, updatedAt: String = "2026-01-01T00:00:00Z") =
        ConversationDetail.opening(conversation(id, updatedAt)).copy(messages = (0 until messages).map { index ->
            Message(id = "$id-m$index", role = if (index % 2 == 0) "user" else "assistant", content = "text $index", senderType = "human", createdAt = "2026-01-01T00:00:00Z")
        })

    // MARK: Launch snapshot

    @Test
    fun snapshotRoundTripJoinsTheTokenBackAndKeepsItOffDisk() {
        val rows = (0 until 3).map { conversation("k$it") }
        SnapshotStore.save("https://acme.example.com", session("secret"), rows, InboxSummary(open = 3, resolved = 1, human = 2, ai = 1, unread = 1, mine = 1))
        val raw = File(directory, "snapshot.v1.json").readText()
        assertFalse(raw.contains("secret"))

        val loaded = SnapshotStore.load("https://acme.example.com", "secret")
        assertNotNull(loaded)
        assertEquals("secret", loaded!!.session.token)
        assertEquals("Acme", loaded.session.branding.clientName)
        assertEquals(listOf("k0", "k1", "k2"), loaded.conversations.map { it.id })
        assertEquals(3, loaded.summary?.open)
    }

    @Test
    fun snapshotIsScopedToItsServerAndCappedAndClearable() {
        val rows = (0 until SnapshotStore.ROW_LIMIT + 5).map { conversation("k$it") }
        SnapshotStore.save("https://acme.example.com", session("t"), rows, null)
        assertNull(SnapshotStore.load("https://other.example.com", "t"))
        assertNull(SnapshotStore.load("https://acme.example.com", ""))
        assertEquals(SnapshotStore.ROW_LIMIT, SnapshotStore.load("https://acme.example.com", "t")?.conversations?.size)
        SnapshotStore.clear()
        assertNull(SnapshotStore.load("https://acme.example.com", "t"))
    }

    @Test
    fun anUnreadableSnapshotIsDroppedInsteadOfBreakingTheLaunch() {
        val file = File(directory, "snapshot.v1.json")
        file.writeText("{\"server\":\"https://acme.example.com\",\"session\":")
        assertNull(SnapshotStore.load("https://acme.example.com", "t"))
        assertFalse(file.exists())
        // An older shape of the file, without what this build needs, goes the same way.
        file.writeText("{\"server\":\"https://acme.example.com\",\"rows\":[]}")
        assertNull(SnapshotStore.load("https://acme.example.com", "t"))
        assertFalse(file.exists())
    }

    // MARK: Cached threads

    @Test
    fun saveKeepsTheLatestMessagesAndTheUpdateStamp() {
        ThreadCache.save(detail("t1", ThreadCache.MESSAGE_LIMIT + 15, updatedAt = "2026-02-02T00:00:00Z"))
        val loaded = ThreadCache.load("t1")
        assertNotNull(loaded)
        assertEquals(ThreadCache.MESSAGE_LIMIT, loaded!!.messages.size)
        assertEquals("t1-m${ThreadCache.MESSAGE_LIMIT + 14}", loaded.messages.last().id)
        assertEquals("2026-02-02T00:00:00Z", ThreadCache.updatedAt("t1"))
        assertNull(ThreadCache.load("missing"))
        assertNull(ThreadCache.updatedAt("missing"))
    }

    @Test
    fun removeForgetsOnlyTheNamedThreads() {
        ThreadCache.save(detail("kept", 2))
        ThreadCache.save(detail("gone", 2, updatedAt = "2026-02-02T00:00:00Z"))
        ThreadCache.remove(listOf("gone", "never-saved"))
        assertNull(ThreadCache.load("gone"))
        assertNull(ThreadCache.updatedAt("gone"))
        assertNotNull(ThreadCache.load("kept"))
    }

    @Test
    fun oldestThreadsLeaveWhenTheLimitIsReachedAndClearRemovesAll() {
        for (index in 0 until ThreadCache.THREAD_LIMIT + 3) {
            ThreadCache.save(detail("t$index", 2))
            // Distinct modification times so the order is the one saved.
            File(directory, "threads/t$index.json").setLastModified((1_000L + index) * 1_000L)
        }
        ThreadCache.save(detail("newest", 1))
        assertNull(ThreadCache.load("t0"))
        assertNotNull(ThreadCache.load("newest"))
        assertNotNull(ThreadCache.load("t${ThreadCache.THREAD_LIMIT + 2}"))
        assertEquals(ThreadCache.THREAD_LIMIT, File(directory, "threads").list()!!.size)
        ThreadCache.clear()
        assertNull(ThreadCache.load("newest"))
    }

    @Test
    fun aThreadIsReadFromItsFileAndADamagedCopyIsDropped() {
        ThreadCache.save(detail("t1", 3, updatedAt = "2026-03-03T00:00:00Z"))
        val raw = File(directory, "threads/t1.json").readText()
        assertTrue(raw.contains("text 2"))
        assertEquals(3, ThreadCache.load("t1")?.messages?.size)

        File(directory, "threads/t1.json").writeText(raw.dropLast(20))
        assertNull(ThreadCache.load("t1"))
        assertFalse(File(directory, "threads/t1.json").exists())
    }

    // MARK: Drafts

    @Test
    fun aDraftComesBackAfterARestartWithoutItsFile() {
        val key = ComposerDrafts.key("https://acme.example.com", session("t"), "k1")
        assertEquals("https://acme.example.com:c1:u1:k1", key)
        assertEquals("https://acme.example.com:c1:legacy:k1", ComposerDrafts.key("https://acme.example.com", session("t", userId = null), "k1"))
        val staged = OutgoingFile(File(directory, "photo.jpg"), "photo.jpg", "image/jpeg")
        ComposerDrafts.set(key, "half a sentence", staged)
        assertEquals(staged, ComposerDrafts.get(key)?.file)
        ComposerDrafts.persist()
        val raw = File(directory, "drafts.v1.json").readText()
        assertTrue(raw.contains("half a sentence"))
        assertFalse(raw.contains("photo.jpg"))

        ComposerDrafts.directory = directory
        assertEquals("half a sentence", ComposerDrafts.get(key)?.text)
        assertNull(ComposerDrafts.get(key)?.file)
    }

    @Test
    fun aDraftGoesWhenItIsSentOrItsConversationIsGone() {
        val mine = ComposerDrafts.key("https://acme.example.com", session("t"), "k1")
        val other = ComposerDrafts.key("https://acme.example.com", session("t"), "k2")
        ComposerDrafts.set(mine, "first")
        ComposerDrafts.set(other, "second")
        // Sending leaves the field empty, and an empty draft is no draft.
        ComposerDrafts.set(mine, "")
        assertNull(ComposerDrafts.get(mine))
        ComposerDrafts.removeConversations(listOf("k2", "never-typed"))
        assertNull(ComposerDrafts.get(other))
        ComposerDrafts.persist()
        assertFalse(File(directory, "drafts.v1.json").exists())
    }

    @Test
    fun draftsAreCappedOldestFirstAndSignOutRemovesThem() {
        for (index in 0 until ComposerDrafts.LIMIT + 2) ComposerDrafts.set("s:c:u:k$index", "text $index")
        // Typing again in an old thread does not make its draft a new one.
        ComposerDrafts.set("s:c:u:k2", "edited")
        ComposerDrafts.set("s:c:u:extra", "one more")
        assertNull(ComposerDrafts.get("s:c:u:k0"))
        assertNull(ComposerDrafts.get("s:c:u:k2"))
        assertEquals("text 3", ComposerDrafts.get("s:c:u:k3")?.text)
        ComposerDrafts.persist()
        assertTrue(File(directory, "drafts.v1.json").exists())

        ComposerDrafts.clear()
        assertFalse(File(directory, "drafts.v1.json").exists())
        ComposerDrafts.directory = directory
        assertNull(ComposerDrafts.get("s:c:u:k3"))
    }

    @Test
    fun anUnreadableDraftsFileIsDropped() {
        File(directory, "drafts.v1.json").writeText("not json")
        ComposerDrafts.directory = directory
        assertNull(ComposerDrafts.get("s:c:u:k1"))
        assertFalse(File(directory, "drafts.v1.json").exists())
    }

    // MARK: Local alerts

    private fun row(id: String, unread: Int = 0, lastInboundAt: String? = null, assigneeId: String? = null, mode: ConversationMode = ConversationMode.HUMAN) =
        conversation(id).copy(unreadCount = unread, lastInboundAt = lastInboundAt, assigneeId = assigneeId, mode = mode)

    @Test
    fun theInboxRingsOnlyForWhatChangedSinceTheLastPoll() {
        val rules = LocalAlertRules()
        // The first page is what was already there.
        assertTrue(rules.observe(listOf(row("a", unread = 2, lastInboundAt = "10:00")), "u1", null).isEmpty())
        assertTrue(rules.observe(listOf(row("a", unread = 2, lastInboundAt = "10:00")), "u1", null).isEmpty())
        // A new customer message, and a case nobody had seen.
        val next = rules.observe(listOf(row("a", unread = 3, lastInboundAt = "10:05"), row("b", unread = 1, lastInboundAt = "10:06")), "u1", null)
        assertEquals(listOf("a", "b"), next.map { it.id })
        // A row that left the page and came back does not ring again for the same message.
        assertTrue(rules.observe(emptyList(), "u1", null).isEmpty())
        assertTrue(rules.observe(listOf(row("b", unread = 1, lastInboundAt = "10:06")), "u1", null).isEmpty())
    }

    @Test
    fun theInboxStaysQuietForTheAssistantTheOpenThreadAndClosedCases() {
        val rules = LocalAlertRules()
        rules.observe(emptyList(), "u1", null)
        val quiet = listOf(
            row("ai", unread = 1, lastInboundAt = "10:00", mode = ConversationMode.AI),
            row("open", unread = 1, lastInboundAt = "10:00"),
            row("closed", unread = 1, lastInboundAt = "10:00").copy(status = ConversationStatus.RESOLVED),
            row("read", unread = 0, lastInboundAt = "10:00"),
        )
        assertTrue(rules.observe(quiet, "u1", openConversationId = "open").isEmpty())
        // A case just assigned to this person rings even with nothing unread; one assigned to someone else does not.
        val assigned = rules.observe(listOf(row("read", assigneeId = "u1", lastInboundAt = "10:00"), row("other", assigneeId = "u2")), "u1", null)
        assertEquals(listOf("read"), assigned.map { it.id })
        assertTrue(rules.observe(listOf(row("read", assigneeId = "u1", lastInboundAt = "10:00")), "u1", null).isEmpty())
        // Without a person to assign to, nothing counts as "mine".
        rules.reset()
        rules.observe(emptyList(), null, null)
        assertTrue(rules.observe(listOf(row("x", assigneeId = null)), null, null).isEmpty())
    }
}
