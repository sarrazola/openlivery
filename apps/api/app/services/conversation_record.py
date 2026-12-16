"""A conversation as another system receives it: everything known about the
case, the contact and how it went, as one JSON document.

It carries properties, not content: no message text, no files. It also leaves
out what a model call cost, which is the agency's own figure, and the web
chat's session id, which would open the conversation to whoever holds it.

Fields are only ever added. Receivers map them by name, so renaming or
removing one breaks integrations nobody here can see. docs/en/conversation-webhook.md
describes each field; keep the two in step.
"""

from __future__ import annotations

from datetime import datetime, timezone

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from ..models import (
    Agent,
    Client,
    ContactField,
    ContactIdentity,
    Conversation,
    Message,
    PhoneCall,
)
from .capture import TOOL_NAME as CAPTURE_TOOL
from .channel_accounts import account_name, channel_of
from .contacts import normalize_phone
from .phone_format import e164


# How a case ended, by the activity line that closed it.
_ENDINGS = {
    "resolved": "person",
    "resolved_by_agent": "agent",
    "auto_resolved": "inactivity",
    "closed_unanswered": "no_answer",
    "ended_by_contact": "contact",
}
# The agent's own controls. What they did is already on the record: the
# escalation in the timeline, the ending in ``resolution``, the detail saved
# on the contact.
_CONTROL_TOOLS = {"escalate_to_human", "resolve_conversation", CAPTURE_TOOL}
# Channels where the contact's number came from the network, so it is complete
# even when the numbering tables do not know its range yet.
_NUMBERED_CHANNELS = {"whatsapp", "whatsapp_cloud", "phone"}


def iso(value: datetime | None) -> str | None:
    return value.astimezone(timezone.utc).isoformat().replace("+00:00", "Z") if value else None


def _seconds(start: datetime | None, end: datetime | None) -> int | None:
    return max(0, round((end - start).total_seconds())) if start and end else None


def _named(row) -> dict | None:
    return {"id": str(row.id), "name": row.name} if row is not None else None


def _line_phone(value: str | None) -> str | None:
    """A business line's number, stored as whoever provides it displays it."""
    return e164(normalize_phone(value) or "") or value


def conversation_record(db: Session, conversation: Conversation) -> dict:
    client = db.get(Client, conversation.client_id)
    activity = db.scalars(
        select(Message)
        .where(Message.conversation_id == conversation.id, Message.kind == "activity")
        .order_by(Message.created_at)
    ).all()
    return {
        "client": _named(client),
        "agent": _named(db.get(Agent, conversation.agent_id)),
        "contact": _contact(db, conversation),
        "conversation": _conversation(db, conversation),
        "resolution": _resolution(conversation, activity),
        "acquisition": _acquisition(conversation.acquisition),
        "timeline": [_event(message) for message in activity],
        "actions": _actions(db, conversation),
        "call": _call(db, conversation),
    }


def _contact(db: Session, conversation: Conversation) -> dict | None:
    contact = conversation.contact
    if contact is None:
        return None
    keys = db.scalars(
        select(ContactField.key).where(ContactField.client_id == conversation.client_id).order_by(ContactField.position)
    ).all()
    values = contact.attributes or {}
    identities = db.scalars(
        select(ContactIdentity)
        .where(ContactIdentity.contact_id == contact.id, ContactIdentity.provider != "phone")
        .order_by(ContactIdentity.created_at)
    ).all()
    phone = contact.phone
    if phone:
        phone = e164(phone) or (f"+{phone}" if conversation.channel in _NUMBERED_CHANNELS else phone)
    return {
        "id": str(contact.id),
        "name": contact.name or None,
        "whatsapp_name": contact.whatsapp_contact_name,
        "phone": phone,
        "email": contact.email,
        "notes": contact.notes or None,
        # Every field the client defined, so a receiver sees the same keys
        # whether or not this contact answered.
        "fields": {key: values.get(key) for key in keys},
        "tags": [tag.name for tag in contact.tags],
        "identities": [
            {"channel": row.provider, "user_id": row.external_user_id, "username": row.username} for row in identities
        ],
        "is_blocked": contact.blocked_at is not None,
        "created_at": iso(contact.created_at),
    }


def _conversation(db: Session, conversation: Conversation) -> dict:
    by_sender = {}
    last_message_at = None
    for sender, count, latest in db.execute(
        select(Message.sender_type, func.count(Message.id), func.max(Message.created_at))
        .where(Message.conversation_id == conversation.id, Message.kind == "message")
        .group_by(Message.sender_type)
    ):
        by_sender[sender] = count
        last_message_at = max(filter(None, (last_message_at, latest)))
    account = channel_of(db, conversation)
    human_replies = by_sender.get("human", 0)
    return {
        "id": str(conversation.id),
        "status": conversation.status,
        "channel": conversation.channel,
        # Which of the client's numbers or accounts it ran on.
        "account": {
            "id": str(account.id), "name": account_name(account), "phone": _line_phone(getattr(account, "phone_number", None)),
        } if account is not None else None,
        "started_by": _started_by(db, conversation),
        "handled_by": "human" if conversation.taken_over_at or human_replies else "ai",
        "assignee": _named(conversation.assignee),
        "team": _named(conversation.team),
        "started_at": iso(conversation.created_at),
        "first_reply_at": iso(conversation.first_reply_at),
        "taken_over_at": iso(conversation.taken_over_at),
        "last_message_at": iso(last_message_at),
        "resolved_at": iso(conversation.resolved_at),
        "first_reply_seconds": _seconds(conversation.created_at, conversation.first_reply_at),
        "duration_seconds": _seconds(conversation.created_at, conversation.resolved_at),
        "messages": {"contact": by_sender.get("visitor", 0), "ai": by_sender.get("ai", 0), "human": human_replies},
        # Only when a person asked for one.
        "summary": conversation.summary,
    }


def _started_by(db: Session, conversation: Conversation) -> str:
    """Who wrote first. On a call and in the web chat the agent greets first,
    but it is the contact who got in touch."""
    if conversation.channel in ("phone", "widget"):
        return "contact"
    first = db.scalar(
        select(Message.sender_type)
        .where(Message.conversation_id == conversation.id, Message.kind == "message", Message.is_historical.is_(False))
        .order_by(Message.created_at)
        .limit(1)
    )
    return "contact" if first in (None, "visitor") else "business"


def _resolution(conversation: Conversation, activity: list[Message]) -> dict | None:
    closing = next((m for m in reversed(activity) if (m.activity or {}).get("event") in _ENDINGS), None)
    if closing is None:
        return None
    how = _ENDINGS[closing.activity["event"]]
    if how == "person" and conversation.channel == "phone" and conversation.mode != "human":
        how = "call_ended"
    return {"by": how, "name": closing.sender_name, "reason": closing.activity.get("reason"), "at": iso(closing.created_at)}


def _event(message: Message) -> dict:
    details = dict(message.activity or {})
    return {"event": details.pop("event", None), "at": iso(message.created_at), "by": message.sender_name, "details": details}


def _actions(db: Session, conversation: Conversation) -> list[dict]:
    """What the agent did with its tools, in order."""
    rows = db.execute(
        select(Message.tool_calls, Message.created_at)
        .where(Message.conversation_id == conversation.id, Message.tool_calls.is_not(None))
        .order_by(Message.created_at)
    )
    return [
        {"name": call.get("name"), "arguments": call.get("arguments") or {}, "ok": not call.get("is_error"), "at": iso(at)}
        for calls, at in rows
        for call in calls or []
        if call.get("name") not in _CONTROL_TOOLS
    ]


def _acquisition(referral: dict | None) -> dict | None:
    """Where the person came from, in one shape whatever platform reports it.
    None means unknown, not organic: only what the channel states is here."""
    if not referral:
        return None
    click = referral.get("ctwa_clid")
    return {
        "platform": "meta",
        "type": referral.get("source_type"),
        "id": referral.get("source_id"),
        "title": referral.get("headline"),
        "text": referral.get("body"),
        "url": referral.get("source_url"),
        "media_type": referral.get("media_type"),
        "click_id": {"name": "ctwa_clid", "value": click} if click else None,
    }


def _call(db: Session, conversation: Conversation) -> dict | None:
    call = db.scalar(select(PhoneCall).where(PhoneCall.conversation_id == conversation.id))
    if call is None:
        return None
    return {
        "started_at": iso(call.started_at),
        "ended_at": iso(call.ended_at),
        "duration_seconds": call.duration_seconds,
        "end_reason": call.end_reason,
        "summary": call.summary,
    }


def sample_record(db: Session, client: Client) -> dict:
    """The same document with made-up values, for trying an address before a
    real conversation reaches it. It carries the client's own field keys, so
    the other system can be mapped from it."""
    now = datetime.now(timezone.utc)
    agent = db.scalar(select(Agent).where(Agent.client_id == client.id).order_by(Agent.created_at).limit(1))
    keys = db.scalars(
        select(ContactField.key).where(ContactField.client_id == client.id).order_by(ContactField.position)
    ).all()
    person = {"id": "00000000-0000-0000-0000-000000000000"}
    return {
        "client": _named(client),
        "agent": _named(agent) or {**person, "name": "Agent"},
        "contact": {
            **person, "name": "Test contact", "whatsapp_name": "Test", "phone": "+15555550100",
            "email": "test@example.com", "notes": None, "fields": {key: "test" for key in keys}, "tags": ["test"],
            "identities": [], "is_blocked": False, "created_at": iso(now),
        },
        "conversation": {
            **person, "status": "resolved", "channel": "whatsapp_cloud",
            "account": {**person, "name": "Main line", "phone": "+15555550199"},
            "started_by": "contact", "handled_by": "ai", "assignee": None, "team": None,
            "started_at": iso(now), "first_reply_at": iso(now), "taken_over_at": None, "last_message_at": iso(now),
            "resolved_at": iso(now), "first_reply_seconds": 8, "duration_seconds": 540,
            "messages": {"contact": 4, "ai": 4, "human": 0}, "summary": None,
        },
        "resolution": {"by": "agent", "name": agent.name if agent else "Agent", "reason": "Appointment booked", "at": iso(now)},
        "acquisition": {
            "platform": "meta", "type": "ad", "id": "120210000000000000", "title": "Test ad", "text": "Write to us",
            "url": "https://fb.me/test", "media_type": "image", "click_id": {"name": "ctwa_clid", "value": "test"},
        },
        "timeline": [{"event": "resolved_by_agent", "at": iso(now), "by": agent.name if agent else "Agent",
                      "details": {"reason": "Appointment booked"}}],
        "actions": [{"name": "book_appointment", "arguments": {"date": "2030-01-15", "time": "15:00"}, "ok": True, "at": iso(now)}],
        "call": None,
    }
