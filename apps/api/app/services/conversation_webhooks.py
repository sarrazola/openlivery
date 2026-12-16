"""Post a client's conversations to another system when they are resolved.

Every ending goes through ``conversation_state``, which queues one delivery in
the same transaction: a case that closed always has its delivery, whoever
closed it, and a rolled back close leaves none. ``deliver_due`` sends what is
queued and retries for about a day, so a system that was down for a while
misses nothing.

The body is built when it is sent. A closing task runs after the case has
closed, and what it did belongs on the record.
"""

from __future__ import annotations

import asyncio
import json
import logging
import uuid
from datetime import datetime, timedelta

import httpx
from sqlalchemy import delete, or_, select
from sqlalchemy.orm import Session

from ..models import (
    Client,
    Conversation,
    ConversationWebhook,
    ConversationWebhookDelivery,
    Message,
    now_utc,
)
from ..security import decrypt_secret, encrypt_secret
from .conversation_record import conversation_record, iso, sample_record
from .outbound_url import refusal

logger = logging.getLogger(__name__)

EVENT = "conversation.resolved"
TIMEOUT_SECONDS = 10.0
# Time for a closing task, which runs once the case has closed, to finish.
SETTLE = timedelta(minutes=1)
# The wait after each failed attempt; after the last one it is given up on.
RETRY_DELAYS = tuple(timedelta(minutes=m) for m in (1, 5, 30, 120, 360, 720))
# Longer than a batch can take, so a worker that died releases its rows.
LEASE = timedelta(minutes=5)
# Posts in flight at once: gentle on the receiver, and one that hangs does not
# hold up the batch one timeout at a time.
CONCURRENCY = 5
KEEP = timedelta(days=30)


def set_headers(webhook: ConversationWebhook, headers: dict[str, str]) -> None:
    """Store what the other system asks for to let the call in; empty clears it."""
    webhook.encrypted_headers = encrypt_secret(json.dumps(headers)) if headers else None


def _headers(webhook: ConversationWebhook) -> dict[str, str]:
    return json.loads(decrypt_secret(webhook.encrypted_headers)) if webhook.encrypted_headers else {}


def webhook_out(db: Session, webhook: ConversationWebhook) -> dict:
    last = db.scalar(
        select(ConversationWebhookDelivery)
        .where(ConversationWebhookDelivery.webhook_id == webhook.id, ConversationWebhookDelivery.last_attempt_at.is_not(None))
        .order_by(ConversationWebhookDelivery.last_attempt_at.desc())
        .limit(1)
    )
    return {
        "url": webhook.url,
        "is_enabled": webhook.is_enabled,
        "has_headers": webhook.encrypted_headers is not None,
        "last_delivery": {
            "status": last.status, "at": last.last_attempt_at, "error": last.error, "next_attempt_at": last.next_attempt_at,
        } if last else None,
    }


def queue_resolved(db: Session, conversation: Conversation) -> None:
    """Queue the conversation that is being resolved. The caller commits."""
    if conversation.channel == "playground":
        return
    webhook_id = db.scalar(
        select(ConversationWebhook.id).where(
            ConversationWebhook.client_id == conversation.client_id, ConversationWebhook.is_enabled.is_(True)
        )
    )
    if webhook_id is None:
        return
    # History imported with a social account was never attended here.
    if conversation.social_channel_id and not db.scalar(
        select(Message.id).where(
            Message.conversation_id == conversation.id, Message.kind == "message", Message.is_historical.is_(False)
        ).limit(1)
    ):
        return
    db.add(ConversationWebhookDelivery(
        webhook_id=webhook_id, conversation_id=conversation.id, next_attempt_at=now_utc() + SETTLE,
    ))


def drop_pending(db: Session, webhook: ConversationWebhook) -> None:
    """Forget what was waiting: switched off means nothing is sent, not that
    it is kept to be sent later."""
    db.execute(delete(ConversationWebhookDelivery).where(
        ConversationWebhookDelivery.webhook_id == webhook.id, ConversationWebhookDelivery.status == "pending"
    ))


def _envelope(record: dict, *, delivery_id: uuid.UUID, created_at: datetime, test: bool = False) -> dict:
    return {"id": str(delivery_id), "event": EVENT, "created_at": iso(created_at), "test": test, **record}


def _encoded(envelope: dict) -> bytes:
    return json.dumps(envelope, ensure_ascii=False).encode()


async def _post(url: str, headers: dict[str, str], body: bytes) -> str | None:
    """Post once. Returns None when it was accepted, or what went wrong as a
    code the interface words: ``timeout``, ``unreachable``, ``private`` (an
    address that is not allowed) or ``http_<status>``."""
    headers = {"User-Agent": "OpenLivery", **headers, "Content-Type": "application/json"}
    try:
        # Over the whole exchange: httpx times each read on its own, so a
        # server that answers a byte at a time would never run out.
        async with asyncio.timeout(TIMEOUT_SECONDS):
            blocked = await asyncio.to_thread(refusal, url)
            if blocked:
                return blocked if blocked == "private" else "unreachable"
            async with httpx.AsyncClient(timeout=TIMEOUT_SECONDS, follow_redirects=False) as http:
                # Streamed: only the status matters, whatever the answer weighs.
                async with http.stream("POST", url, content=body, headers=headers) as response:
                    status = response.status_code
    except (TimeoutError, httpx.TimeoutException):
        return "timeout"
    except (httpx.HTTPError, httpx.InvalidURL):
        return "unreachable"
    return None if 200 <= status < 300 else f"http_{status}"


def sample(db: Session, client: Client) -> dict:
    """What a test posts: the whole document with made-up values."""
    return _envelope(sample_record(db, client), delivery_id=uuid.uuid4(), created_at=now_utc(), test=True)


async def send_test(db: Session, webhook: ConversationWebhook) -> str | None:
    """Post a sample right away. Returns what ``_post`` does."""
    body = _encoded(sample(db, db.get(Client, webhook.client_id)))
    url, headers = webhook.url, _headers(webhook)
    # The connection goes back to the pool while the other system answers.
    db.commit()
    return await _post(url, headers, body)


async def deliver_due(db: Session, *, limit: int = 20) -> int:
    """Send the deliveries that are due. Returns how many were taken."""
    now = now_utc()
    due = db.scalars(
        select(ConversationWebhookDelivery)
        .join(ConversationWebhook, ConversationWebhook.id == ConversationWebhookDelivery.webhook_id)
        .where(
            ConversationWebhook.is_enabled.is_(True),
            ConversationWebhookDelivery.next_attempt_at <= now,
            or_(ConversationWebhookDelivery.claimed_until.is_(None), ConversationWebhookDelivery.claimed_until < now),
        )
        .order_by(ConversationWebhookDelivery.next_attempt_at)
        .limit(limit)
        .with_for_update(skip_locked=True, of=ConversationWebhookDelivery)
    ).all()
    if not due:
        db.rollback()
        return 0
    posts = []
    for delivery in due:
        conversation = db.get(Conversation, delivery.conversation_id)
        if conversation is None:
            db.delete(delivery)
            continue
        try:
            with db.begin_nested():
                record = conversation_record(db, conversation)
            body = _encoded(_envelope(record, delivery_id=delivery.id, created_at=delivery.created_at))
            headers = _headers(delivery.webhook)
        except Exception:  # noqa: BLE001 - one conversation must not stop the rest
            logger.exception("Could not build conversation webhook delivery %s", delivery.id)
            _note_attempt(delivery, "unreadable")
            continue
        delivery.claimed_until = now + LEASE
        posts.append((delivery.id, delivery.webhook.url, headers, body))
    # Everything the posts need is read: the connection goes back to the pool
    # while the other systems answer.
    db.commit()

    turn = asyncio.Semaphore(CONCURRENCY)

    async def send(url: str, headers: dict[str, str], body: bytes) -> str | None:
        async with turn:
            return await _post(url, headers, body)

    errors = await asyncio.gather(*(send(url, headers, body) for _, url, headers, body in posts))
    for (delivery_id, *_), error in zip(posts, errors):
        # Read again: the webhook may have been switched off or deleted, and
        # its queue with it, while the post was out.
        delivery = db.get(ConversationWebhookDelivery, delivery_id, populate_existing=True)
        if delivery is not None:
            _note_attempt(delivery, error)
    db.execute(delete(ConversationWebhookDelivery).where(
        ConversationWebhookDelivery.next_attempt_at.is_(None), ConversationWebhookDelivery.created_at < now - KEEP
    ))
    db.commit()
    return len(due)


def _note_attempt(delivery: ConversationWebhookDelivery, error: str | None) -> None:
    now = now_utc()
    delivery.claimed_until = None
    delivery.last_attempt_at = now
    delivery.error = error
    if error is None:
        delivery.status, delivery.next_attempt_at = "delivered", None
    elif delivery.attempts < len(RETRY_DELAYS):
        delivery.next_attempt_at = now + RETRY_DELAYS[delivery.attempts]
    else:
        delivery.status, delivery.next_attempt_at = "failed", None
        logger.warning("Gave up on conversation webhook delivery %s: %s", delivery.id, error)
    delivery.attempts += 1
