"""A customer who writes while the agent is answering still gets an answer.

WhatsApp reports when a message was typed, and it arrives a second or two
later. These tests place a second message at every point of a reply (while it
is written, while it is sent, right after) and check that nothing is cut and
nothing is left unanswered.
"""

import asyncio
from datetime import timedelta
from unittest.mock import AsyncMock

import httpx
import pytest
from fastapi import HTTPException
from sqlalchemy import select

from app.database import SessionLocal
from app.models import Agent, Conversation, Message, WhatsAppCloudChannel, now_utc
from app.services import whatsapp_inbound as inbound_service
from app.services.ai import Completion
from test_whatsapp_cloud import _setup_channel


class Chat:
    """One customer's chat, with a model and a WhatsApp that take their time."""

    def __init__(self, monkeypatch, *, writing=0.0, sending=0.0, window=0.1):
        self.writing, self.sending = writing, sending
        self.prompts: list[list[str]] = []
        self.started: list[str] = []
        self.sent: list[str] = []
        self.model_calls = 0
        monkeypatch.setattr(inbound_service, "reply_delay_seconds", lambda agent: window)
        monkeypatch.setattr(inbound_service, "_signal_read_and_typing", AsyncMock())
        monkeypatch.setattr(inbound_service, "run_completion", self._complete)
        monkeypatch.setattr(inbound_service, "send_channel_message", self._send)

    async def _complete(self, db, agent, base_url, api_key, messages, **kwargs):
        self.model_calls += 1
        number = self.model_calls
        self.prompts.append([m["content"] for m in messages if m["role"] != "system"])
        await asyncio.sleep(self.writing)
        return Completion(text=f"reply {number}")

    async def _send(self, db, conversation, text, **kwargs):
        self.started.append(text)
        await asyncio.sleep(self.sending)
        self.sent.append(text)
        return f"wamid-{text}"

    async def write(self, message_id, text, *, typed_ago=0.0):
        with SessionLocal() as db:
            return await inbound_service.process_inbound(
                db,
                db.scalar(select(WhatsAppCloudChannel)),
                inbound_service.InboundMessage(
                    external_message_id=message_id, external_chat_id="573001112233", sender_name="Cliente",
                    text=text, occurred_at=now_utc() - timedelta(seconds=typed_ago),
                ),
                conversation_channel="whatsapp_cloud",
                channel_fk_field="whatsapp_cloud_channel_id",
            )


async def until(condition, timeout=5.0):
    async with asyncio.timeout(timeout):
        while not condition():
            await asyncio.sleep(0.01)


async def settled():
    """Every timer and every send of the scenario is over."""
    await until(lambda: not inbound_service._pending_replies and not inbound_service._sending_replies)


def thread():
    with SessionLocal() as db:
        return list(db.scalars(select(Message).where(Message.kind == "message").order_by(Message.created_at)))


@pytest.mark.parametrize("typed_ago", [2.0, 0.0], ids=["typed before the reply", "typed after the reply"])
@pytest.mark.parametrize("during_send", [True, False], ids=["during the send", "after the send"])
def test_a_message_crossing_the_reply_is_answered(authenticated_client, monkeypatch, during_send, typed_ago):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, sending=0.3)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await until(lambda: chat.started if during_send else chat.sent and not inbound_service._sending_replies)
        await chat.write("in-2", "una cita para Max", typed_ago=typed_ago)
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1", "reply 2"]
    assert chat.prompts[1] == ["hola", "reply 1", "una cita para Max"]
    assert [(m.content, m.external_message_id) for m in thread()] == [
        ("hola", "in-1"), ("reply 1", "wamid-reply 1"), ("una cita para Max", "in-2"), ("reply 2", "wamid-reply 2")]


@pytest.mark.parametrize("typed_ago", [12.0, 0.0], ids=["typed before the first", "typed after the first"])
def test_a_message_arriving_while_the_reply_is_written_joins_it(authenticated_client, monkeypatch, typed_ago):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, writing=0.3)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await until(lambda: chat.model_calls)
        await chat.write("in-2", "una cita para Max", typed_ago=typed_ago)
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 2"]
    assert sorted(chat.prompts[1]) == ["hola", "una cita para Max"]


def test_a_late_message_received_by_another_process_is_not_taken_as_read(authenticated_client, monkeypatch):
    # The timer that would cancel this reply lives in the other process, so
    # only the stored thread can say that a message was missed.
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, writing=0.4)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await until(lambda: chat.model_calls)
        mine = dict(inbound_service._pending_replies)
        inbound_service._pending_replies.clear()
        await chat.write("in-2", "una cita para Max", typed_ago=12)
        await asyncio.gather(*mine.values())
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 2"]
    assert sorted(chat.prompts[1]) == ["hola", "una cita para Max"]


def test_messages_beyond_the_agent_memory_are_not_missed_ones(authenticated_client, monkeypatch):
    # WhatsApp dates to the second, so the memory can cut between two messages
    # of the same instant. Neither that nor an old thread may silence the agent.
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch)
    with SessionLocal() as db:
        db.scalar(select(Agent)).memory_limit = 3
        db.commit()

    async def scenario():
        await chat.write("in-0", "older", typed_ago=60)
        await settled()
        typed = now_utc() - timedelta(seconds=9)
        monkeypatch.setattr(inbound_service, "_place_in_thread", lambda *args: typed)
        await chat.write("in-1", "one")
        await chat.write("in-2", "two")
        await chat.write("in-3", "three")
        await chat.write("in-4", "four")
        with SessionLocal() as db:
            db.scalar(select(Message).where(Message.role == "assistant")).created_at = typed - timedelta(seconds=5)
            db.commit()
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1", "reply 2"]


def test_an_agent_without_memory_still_answers(authenticated_client, monkeypatch):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch)
    with SessionLocal() as db:
        db.scalar(select(Agent)).memory_limit = 0
        db.commit()

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=2)
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1"]


def test_a_reaction_being_sent_does_not_open_a_gap(authenticated_client, monkeypatch):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch)
    reacting = asyncio.Event()

    async def react(*args):
        reacting.set()
        await asyncio.sleep(0.2)

    async def complete(db, agent, base_url, api_key, messages, **kwargs):
        chat.model_calls += 1
        return Completion(text="[react: 👍]\nreply 1" if chat.model_calls == 1 else "reply 2")

    monkeypatch.setattr(inbound_service, "deliver_reaction", react)
    monkeypatch.setattr(inbound_service, "run_completion", complete)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await reacting.wait()
        await chat.write("in-2", "una cita para Max", typed_ago=2)
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1", "reply 2"]
    assert thread()[0].reaction == "👍"


def test_the_next_reply_waits_for_the_one_being_sent(authenticated_client, monkeypatch):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, sending=0.5, window=0.05)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await until(lambda: chat.started)
        await chat.write("in-2", "una cita para Max")
        await asyncio.sleep(0.2)
        assert chat.started == ["reply 1"] and chat.model_calls == 1
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1", "reply 2"]


def test_an_operator_taking_over_after_the_crossing_is_respected(authenticated_client, monkeypatch):
    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, sending=0.2)

    async def scenario():
        await chat.write("in-1", "hola", typed_ago=9)
        await until(lambda: chat.started)
        await chat.write("in-2", "una cita para Max", typed_ago=2)
        with SessionLocal() as db:
            db.scalar(select(Conversation)).mode = "human"
            db.commit()
        await settled()

    asyncio.run(scenario())
    assert chat.sent == ["reply 1"]


def _ambiguous() -> HTTPException:
    error = HTTPException(status_code=502, detail="Could not reach the Meta API.")
    error.__cause__ = httpx.ReadTimeout("no answer")
    return error


def _unreachable() -> HTTPException:
    error = HTTPException(status_code=502, detail="Could not reach the Meta API.")
    error.__cause__ = httpx.ConnectError("refused")
    return error


@pytest.mark.parametrize("window", [0.05, 0], ids=["after the wait", "without a wait"])
@pytest.mark.parametrize("error, status", [
    (lambda: HTTPException(status_code=502, detail="WhatsApp could not send the message"), "failed"),
    (_unreachable, "failed"),
    # The request left and no answer came back: the customer may have it.
    (_ambiguous, "unknown"),
], ids=["refused", "unreachable", "no answer"])
def test_a_reply_that_could_not_be_sent_says_so(authenticated_client, monkeypatch, error, status, window):
    from app.routers import whatsapp_cloud_webhook as webhook

    _setup_channel(authenticated_client)
    chat = Chat(monkeypatch, window=window)
    send = AsyncMock(side_effect=error())
    monkeypatch.setattr(inbound_service, "send_channel_message", send)
    monkeypatch.setattr(webhook, "send_text", send)

    async def scenario():
        with SessionLocal() as db:
            await webhook.handle_message(
                db, db.scalar(select(WhatsAppCloudChannel)),
                inbound_service.InboundMessage(external_message_id="in-1", external_chat_id="573001112233", text="hola"),
                {}, "token")
        await settled()

    asyncio.run(scenario())
    send.assert_awaited_once()  # never sent again on its own
    assert chat.model_calls == 1
    reply = thread()[-1]
    assert reply.delivery_status == status
    assert reply.delivery_error == error().detail
    assert reply.external_message_id is None
