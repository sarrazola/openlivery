import uuid

from datetime import datetime

from fastapi import APIRouter, Depends, File, Form, HTTPException, Query, UploadFile
from sqlalchemy import func, select
from sqlalchemy.orm import Session, joinedload, selectinload

from ..database import get_db
from ..services.conversation_state import cancel_follow_up, exchanged_only, resolve_without_a_person
from ..models import Agency, Agent, Client, Conversation, Message, MessageAttachment, WidgetChannel, now_utc
from ..ratelimit import public_asset_rate_limit, widget_poll_rate_limit, widget_rate_limit
from ..schemas import WidgetConfigOut, WidgetMessageIn, WidgetReply, WidgetSessionIn
from ..services.attachments import (
    MAX_ATTACHMENT_BYTES,
    MAX_WIDGET_ATTACHMENTS,
    attachment_kind,
    attachment_response,
    conversation_attachment,
    ensure_uploadable,
    llm_text,
    logo_response,
    store_attachment,
)
from ..services.tools import run_completion
from ..services.capture import apply_captures, build_capture_spec, capture_context, field_definitions
from ..services.follow_ups import after_agent_reply
from ..services.resolution import build_resolution_spec, resolution_prompt
from ..services.ai import ReplyBlocked
from ..services.media_library import build_media_spec, media_prompt
from ..services.knowledge import contact_context, build_system_prompt, llm_turns, retrieve_knowledge
from ..services.providers import resolve_agent_credentials
from ..services.usage import record_usage
from ..services.notifications import notify_needs_human
from ..services.whatsapp_inbound import InboundMessage, resolve_inbound_content


router = APIRouter(prefix="/widget", tags=["Widget"])

HISTORY_LIMIT = 50


def _message_out(item: Message) -> dict:
    return {
        "id": item.id,
        "role": item.role,
        "content": item.content,
        "created_at": item.created_at,
        "sender_type": item.sender_type,
        "sender_name": item.sender_name,
        "attachments": [
            {"id": a.id, "kind": a.kind, "mime": a.mime, "filename": a.filename, "size_bytes": a.size_bytes}
            for a in item.attachments
        ],
    }


def _channel(db: Session, public_id: str) -> WidgetChannel:
    """The client's web chat behind a public id: only while it is enabled and
    the client is active."""
    channel = db.scalar(
        select(WidgetChannel)
        .join(Client, Client.id == WidgetChannel.client_id)
        .options(joinedload(WidgetChannel.agent).joinedload(Agent.client))
        .where(WidgetChannel.public_id == public_id, WidgetChannel.is_enabled.is_(True), Client.is_active.is_(True))
    )
    if not channel:
        raise HTTPException(status_code=404, detail="Widget not found")
    return channel


def _session_filters(channel: WidgetChannel, session_id: str):
    return (Conversation.widget_channel_id == channel.id, Conversation.external_chat_id == f"widget:{session_id}")


def _find_conversation(db: Session, channel: WidgetChannel, session_id: str) -> Conversation | None:
    """The visitor's latest case. Earlier, resolved ones stay as history."""
    return db.scalar(
        select(Conversation).where(*_session_filters(channel, session_id)).order_by(Conversation.created_at.desc()).limit(1)
    )


def _session_messages(
    db: Session,
    channel: WidgetChannel,
    session_id: str,
    *,
    after: datetime | None = None,
    conversation_id: uuid.UUID | None = None,
) -> list[Message]:
    """What was exchanged with this visitor, oldest first: one case when
    ``conversation_id`` is given, otherwise everything since ``after``.
    Activity lines never leave the inbox."""
    query = (
        select(Message)
        .join(Conversation, Conversation.id == Message.conversation_id)
        .options(selectinload(Message.attachments))
        .where(*_session_filters(channel, session_id), Message.kind == "message")
    )
    if after is not None:
        query = query.where(Message.created_at > after)
    if conversation_id is not None:
        query = query.where(Conversation.id == conversation_id)
    rows = db.scalars(query.order_by(Message.created_at.desc()).limit(HISTORY_LIMIT)).all()
    return list(reversed(rows))


def _open_case(db: Session, channel: WidgetChannel, session_id: str) -> Conversation | None:
    """The case the widget is talking in: the latest one, unless it was
    resolved, in which case the visitor starts fresh and it joins history."""
    conversation = _find_conversation(db, channel, session_id)
    return conversation if conversation is not None and conversation.status != "resolved" else None


def _previous_cases(db: Session, channel: WidgetChannel, session_id: str, current: Conversation | None) -> list[dict]:
    """The visitor's earlier cases, newest first, with how much each holds."""
    counts = (
        select(Message.conversation_id.label("cid"), func.count(Message.id).label("n"))
        .where(Message.kind == "message")
        .group_by(Message.conversation_id)
        .subquery()
    )
    rows = db.execute(
        select(Conversation, func.coalesce(counts.c.n, 0))
        .outerjoin(counts, counts.c.cid == Conversation.id)
        .where(*_session_filters(channel, session_id), *([Conversation.id != current.id] if current else []))
        .order_by(Conversation.created_at.desc())
        .limit(20)
    ).all()
    return [
        {"id": conv.id, "title": conv.title, "created_at": conv.created_at, "resolved_at": conv.resolved_at, "message_count": int(n)}
        for conv, n in rows
    ]


def _conversation(db: Session, channel: WidgetChannel, session_id: str) -> Conversation:
    """The open case for this visitor, or a fresh one: like WhatsApp, a
    message after a resolution starts a new conversation."""
    conversation = _find_conversation(db, channel, session_id)
    if conversation is not None and conversation.status == "resolved":
        conversation = None
    if not conversation:
        conversation = Conversation(
            agency_id=channel.agency_id,
            client_id=channel.client_id,
            agent_id=channel.agent_id,
            widget_channel_id=channel.id,
            channel="widget",
            external_chat_id=f"widget:{session_id}",
            # Anonymous visitors need telling apart in the inbox: a short,
            # stable handle from their browser session does that.
            contact_name=f"Visitor {session_id.replace('-', '')[:6].upper()}",
            title="Web chat",
        )
        db.add(conversation)
        db.flush()
    return conversation


@router.get("/{public_id}", response_model=WidgetConfigOut)
def widget_config(public_id: str, db: Session = Depends(get_db)):
    channel = _channel(db, public_id)
    agent = channel.agent
    agency = db.get(Agency, channel.agency_id)
    client = db.get(Client, channel.client_id)
    has_logo = (client and client.logo_mime) or (agency and agency.logo_data)
    return {
        "title": agent.name,
        "greeting": channel.greeting,
        "color": channel.color or (agency.brand_color if agency else ""),
        "position": channel.position,
        "appearance": channel.appearance or {},
        "agency_name": agency.name if agency else "",
        "logo_url": f"/api/widget/{public_id}/logo" if has_logo else None,
    }


@router.get("/{public_id}/logo", dependencies=[Depends(public_asset_rate_limit)])
def widget_logo(public_id: str, db: Session = Depends(get_db)):
    """Public logo for the widget header: the client's own logo when set,
    otherwise the agency logo."""
    channel = _channel(db, public_id)
    client = db.get(Client, channel.client_id)
    if client and client.logo_data and client.logo_mime:
        return logo_response(client.logo_data, client.logo_mime)
    agency = db.get(Agency, channel.agency_id)
    if agency and agency.logo_data and agency.logo_mime:
        return logo_response(agency.logo_data, agency.logo_mime)
    raise HTTPException(status_code=404, detail="No logo")


@router.get("/{public_id}/history", response_model=WidgetReply, dependencies=[Depends(widget_rate_limit)])
def widget_history(public_id: str, session_id: str, db: Session = Depends(get_db)):
    channel = _channel(db, public_id)
    conversation = _open_case(db, channel, session_id)
    previous = _previous_cases(db, channel, session_id, conversation)
    if not conversation:
        # Nothing open: a blank chat, with whatever came before behind the history button.
        return {"mode": "ai", "status": "open", "reply": None, "messages": [], "previous": previous}
    return {
        "mode": conversation.mode,
        "status": conversation.status,
        "conversation_id": conversation.id,
        "reply": None,
        "messages": [_message_out(item) for item in _session_messages(db, channel, session_id, conversation_id=conversation.id)],
        "previous": previous,
    }


@router.post("/{public_id}/end", response_model=WidgetReply, dependencies=[Depends(widget_rate_limit)])
def widget_end(public_id: str, payload: WidgetSessionIn, db: Session = Depends(get_db)):
    """The visitor ends the open case, so their next message starts a new one.
    The ended case joins their previous chats, and the inbox reads that the
    contact closed it. Ending with nothing open changes nothing."""
    channel = _channel(db, public_id)
    conversation = _open_case(db, channel, payload.session_id)
    if conversation is not None:
        conversation.pending_resolution = None
        resolve_without_a_person(db, conversation, "ended_by_contact", actor=conversation.contact_name or "The contact")
        db.commit()
    return widget_history(public_id, payload.session_id, db)


@router.get("/{public_id}/conversations/{conversation_id}", response_model=WidgetReply, dependencies=[Depends(widget_rate_limit)])
def widget_case(public_id: str, conversation_id: uuid.UUID, session_id: str, db: Session = Depends(get_db)):
    """One earlier case of this visitor, read-only."""
    channel = _channel(db, public_id)
    conversation = db.scalar(select(Conversation).where(*_session_filters(channel, session_id), Conversation.id == conversation_id))
    if not conversation:
        raise HTTPException(status_code=404, detail="Conversation not found")
    return {
        "mode": conversation.mode,
        "status": conversation.status,
        "conversation_id": conversation.id,
        "reply": None,
        "messages": [_message_out(item) for item in _session_messages(db, channel, session_id, conversation_id=conversation.id)],
    }


@router.get("/{public_id}/updates", response_model=WidgetReply, dependencies=[Depends(widget_poll_rate_limit)])
def widget_updates(
    public_id: str,
    session_id: str,
    after: datetime | None = Query(default=None),
    db: Session = Depends(get_db),
):
    """What arrived since ``after``: a person's replies while they hold the
    conversation, an agent's replies, and where the case stands. The widget
    polls this while it is open, so a human taking over is visible live."""
    channel = _channel(db, public_id)
    conversation = _find_conversation(db, channel, session_id)
    if not conversation:
        return {"mode": "ai", "status": "open", "reply": None, "messages": []}
    # A resolved latest case is reported as such, with nothing new: the widget
    # then starts a fresh chat and moves it to history. Its messages never
    # come back through here, or a fresh chat would fill up with them again.
    if conversation.status == "resolved":
        return {"mode": conversation.mode, "status": "resolved", "conversation_id": conversation.id, "reply": None, "messages": []}
    return {
        "mode": conversation.mode,
        "status": conversation.status,
        "conversation_id": conversation.id,
        "reply": None,
        "messages": [_message_out(item) for item in _session_messages(db, channel, session_id, after=after, conversation_id=conversation.id)],
    }


@router.get("/{public_id}/attachments/{attachment_id}", dependencies=[Depends(widget_rate_limit)])
def widget_attachment(public_id: str, attachment_id: uuid.UUID, session_id: str, db: Session = Depends(get_db)):
    channel = _channel(db, public_id)
    # The attachment may belong to an earlier, resolved case of the same visitor.
    conversation = db.scalar(
        select(Conversation)
        .join(Message, Message.conversation_id == Conversation.id)
        .join(MessageAttachment, MessageAttachment.message_id == Message.id)
        .where(*_session_filters(channel, session_id), MessageAttachment.id == attachment_id)
    )
    if not conversation:
        raise HTTPException(status_code=404, detail="Attachment not found")
    return attachment_response(conversation_attachment(db, conversation, attachment_id))


async def _widget_ai_reply(db: Session, agent: Agent, conversation: Conversation, query: str) -> str | None:
    """Generate and store the AI reply for a widget conversation; None when the
    agent is not ready or the completion fails."""
    if conversation.mode == "human":
        return None
    credentials = resolve_agent_credentials(db, agent)
    if not agent.is_active or not credentials or not agent.model.strip():
        return None

    knowledge = await retrieve_knowledge(db, agent, query)
    db.refresh(conversation)
    history = db.scalars(
        exchanged_only(select(Message).where(Message.conversation_id == conversation.id))
        .order_by(Message.created_at.desc())
        .limit(agent.memory_limit or HISTORY_LIMIT)
    ).all()
    history = list(reversed(history))
    definitions = field_definitions(db, agent.client_id, agent.prompt_language)
    capture_block = capture_context(agent, conversation, definitions, agent.prompt_language)
    system_content = build_system_prompt(agent, knowledge.text, capture_block)
    contact_block = contact_context(conversation, agent.prompt_language, definitions)
    if contact_block:
        system_content += "\n\n" + contact_block
    capture_holder: list = []
    capture_spec = build_capture_spec(agent, conversation, definitions, capture_holder)
    resolution_holder: list = []
    resolution_spec = build_resolution_spec(resolution_holder) if agent.resolve_enabled else None
    if resolution_spec:
        system_content += "\n\n" + resolution_prompt(agent)
    media_spec = build_media_spec(db, agent)
    if media_spec:
        system_content += "\n\n" + media_prompt(agent)
    messages = [
        {"role": "system", "content": system_content},
        *llm_turns(history, agent.prompt_language),
    ]
    base_url, api_key = credentials
    try:
        completion = await run_completion(
            db, agent, base_url, api_key, messages,
            temperature=agent.temperature, max_tokens=agent.max_tokens,
            extra_specs=[spec for spec in (capture_spec, resolution_spec, media_spec) if spec] or None,
        )
    except ReplyBlocked:
        # The same message would be blocked again: a person takes over.
        from ..services.social_worker import hand_over_failed_reply
        await hand_over_failed_reply(db, conversation, "The agent could not reply. A person must continue this conversation.")
        return None
    except HTTPException:
        return None

    apply_captures(db, conversation, capture_holder, definitions)
    after_agent_reply(
        conversation, agent, resolution_holder[-1] if resolution_holder else None, replied=bool(completion.text)
    )
    conversation.updated_at = now_utc()
    reply = Message(conversation_id=conversation.id, role="assistant", content=completion.text, sources=knowledge.sources, tool_calls=completion.tool_calls, sender_type="ai", sender_name=agent.name)
    db.add(reply)
    record_usage(db, agent.agency_id, agent.id, agent.provider, agent.model.strip(), completion, conversation=conversation, message=reply)
    if completion.attachments:
        # Files a tool returned are stored as their own assistant messages; the
        # widget renders them as document cards on the next poll.
        from ..services.tool_files import persist_reply_files
        persist_reply_files(db, conversation, agent, completion.attachments)
    db.commit()
    return completion.text


@router.post("/{public_id}/messages", response_model=WidgetReply, dependencies=[Depends(widget_rate_limit)])
async def widget_message(public_id: str, payload: WidgetMessageIn, db: Session = Depends(get_db)):
    channel = _channel(db, public_id)
    agent = channel.agent
    conversation = _conversation(db, channel, payload.session_id)

    content = payload.content.strip()
    if conversation.title == "Web chat":
        conversation.title = content[:80]
    conversation.updated_at = now_utc()
    cancel_follow_up(conversation)
    db.add(Message(conversation_id=conversation.id, role="user", content=content, sender_type="visitor", sender_name="Visitor"))
    db.commit()

    if conversation.mode == "human":
        await notify_needs_human(db, conversation, content)
        return {"mode": "human", "status": conversation.status, "conversation_id": conversation.id, "reply": None, "messages": []}
    reply = await _widget_ai_reply(db, agent, conversation, content)
    return {"mode": "human" if conversation.mode == "human" else "ai", "status": conversation.status, "conversation_id": conversation.id, "reply": reply, "reply_at": now_utc() if reply else None, "messages": []}


@router.post("/{public_id}/media", response_model=WidgetReply, dependencies=[Depends(widget_rate_limit)])
async def widget_media(
    public_id: str,
    session_id: str = Form(...),
    file: UploadFile = File(...),
    caption: str = Form(default=""),
    db: Session = Depends(get_db),
):
    channel = _channel(db, public_id)
    agent = channel.agent
    conversation = _conversation(db, channel, session_id)

    content_type = (file.content_type or "").lower() or "application/octet-stream"
    ensure_uploadable(content_type)
    stored = db.scalar(
        select(func.count(MessageAttachment.id))
        .join(Message, Message.id == MessageAttachment.message_id)
        .where(Message.conversation_id == conversation.id)
    )
    if (stored or 0) >= MAX_WIDGET_ATTACHMENTS:
        raise HTTPException(status_code=429, detail="This conversation reached its attachment limit")
    kind = attachment_kind(content_type)
    data = await file.read(MAX_ATTACHMENT_BYTES + 1)
    if len(data) > MAX_ATTACHMENT_BYTES:
        raise HTTPException(status_code=413, detail="The file is too large (20 MB max)")
    if not data:
        raise HTTPException(status_code=400, detail="The file is empty")
    caption = caption.strip()[:8000]

    message = Message(conversation_id=conversation.id, role="user", content="", sender_type="visitor", sender_name="Visitor")
    display_content, llm_content = await resolve_inbound_content(
        db,
        agent,
        InboundMessage(
            external_message_id="",
            external_chat_id="",
            text=caption,
            media_kind=kind,
            media_bytes=data,
            media_mime=content_type,
        ),
        conversation=conversation,
        message=message,
    )
    if conversation.title == "Web chat" and caption:
        conversation.title = caption[:80]
    conversation.updated_at = now_utc()
    cancel_follow_up(conversation)
    message.content = display_content
    message.llm_content = llm_content if llm_content != display_content else None
    db.add(message)
    db.flush()
    store_attachment(db, message, data=data, mime=content_type, filename=file.filename, kind=kind)
    db.commit()

    mode = "human" if conversation.mode == "human" else "ai"
    if mode == "human":
        await notify_needs_human(db, conversation, display_content or llm_content)
    reply = None if mode == "human" else await _widget_ai_reply(db, agent, conversation, llm_content)
    mode = "human" if conversation.mode == "human" else "ai"
    # Return the refreshed history so the client can render the new attachment.
    history = _session_messages(db, channel, session_id, conversation_id=conversation.id)
    return {"mode": mode, "status": conversation.status, "conversation_id": conversation.id, "reply": reply, "messages": [_message_out(item) for item in history]}
