"""Public webhook for the WhatsApp Cloud API channel.

Meta calls these endpoints directly: a GET handshake when the webhook is
registered, and signed POSTs for inbound traffic. POST bodies are verified
with HMAC-SHA256 over the raw bytes using the channel's app secret, so the
payload is parsed only after the signature check passes.
"""

import hashlib
import hmac
import json
import logging
import uuid

from fastapi import APIRouter, Depends, HTTPException, Query, Request
from fastapi.responses import PlainTextResponse
from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from ..database import get_db
from ..models import Conversation, Message, WhatsAppCloudChannel, now_utc
from ..ratelimit import whatsapp_cloud_webhook_rate_limit
from ..security import decrypt_secret
from ..services.whatsapp import mark_send_failed
from ..services.whatsapp_cloud import fetch_media, send_text
from ..services.whatsapp_format import markdown_to_whatsapp
from ..services.whatsapp_inbound import InboundMessage, process_inbound, send_reply_attachments
from ..services.whatsapp_identity import contact_names, peer_id, resolve_peer_contact, user_id


public_router = APIRouter(prefix="/public/whatsapp-cloud", tags=["WhatsApp Cloud public"])

logger = logging.getLogger("openlivery.whatsapp_cloud")


def _channel(db: Session, channel_id: uuid.UUID) -> WhatsAppCloudChannel:
    channel = db.get(WhatsAppCloudChannel, channel_id)
    if not channel:
        raise HTTPException(status_code=404, detail="Unknown channel")
    return channel


@public_router.get("/channels/{channel_id}/webhook")
def verify_webhook(
    channel_id: uuid.UUID,
    db: Session = Depends(get_db),
    hub_mode: str = Query(default="", alias="hub.mode"),
    hub_verify_token: str = Query(default="", alias="hub.verify_token"),
    hub_challenge: str = Query(default="", alias="hub.challenge"),
):
    channel = _channel(db, channel_id)
    if (
        hub_mode != "subscribe"
        or not channel.webhook_verify_token
        or not hmac.compare_digest(hub_verify_token, channel.webhook_verify_token)
    ):
        raise HTTPException(status_code=403, detail="Verification failed")
    return PlainTextResponse(hub_challenge)


# What identifies the ad a click-to-chat message came from. Meta attaches the
# whole object only to the message that opened the chat; the rest of it
# (image and video URLs, thumbnails) expires and is not worth keeping.
REFERRAL_FIELDS = ("source_type", "source_id", "source_url", "headline", "body", "media_type", "ctwa_clid")


def parse_referral(referral) -> dict | None:
    if not isinstance(referral, dict):
        return None
    kept = {key: str(referral[key])[:500] for key in REFERRAL_FIELDS if referral.get(key)}
    return kept or None


def parse_message(message: dict, contacts: dict[str, str]) -> InboundMessage | None:
    """Map one Cloud API message to the shared inbound shape; None to skip."""
    kind = message.get("type")
    sender = peer_id(message) or ""
    from ..services.social_inbound import event_time
    base = {
        "external_message_id": message.get("id") or "",
        "external_chat_id": sender,
        "sender_name": contacts.get(sender),
        "sender_user_id": user_id(message),
        "occurred_at": event_time(message.get("timestamp")),
        "referral": parse_referral(message.get("referral")),
    }
    if not base["external_message_id"] or not sender:
        return None
    quoted_external_id = (message.get("context") or {}).get("id")
    if kind == "text":
        return InboundMessage(
            **base, text=message.get("text", {}).get("body") or "", quoted_external_id=quoted_external_id
        )
    if kind in {"image", "audio", "video"}:
        media = message.get(kind) or {}
        return InboundMessage(
            **base,
            text=media.get("caption") or "",
            media_kind=kind,
            media_mime=(media.get("mime_type") or "").split(";")[0] or None,
            quoted_external_id=quoted_external_id,
        )
    # A tap on a button is the customer's answer, in the button's words. A
    # template's quick reply arrives as ``button``; a button or list of an
    # interactive message as ``interactive``. Both quote the message tapped.
    if kind == "button":
        label = (message.get("button") or {}).get("text") or ""
    elif kind == "interactive":
        interactive = message.get("interactive") or {}
        label = (interactive.get("button_reply") or interactive.get("list_reply") or {}).get("title") or ""
    else:
        return None
    if not label.strip():
        return None
    return InboundMessage(**base, text=label, quoted_external_id=quoted_external_id)


def apply_incoming_reaction(db: Session, channel: WhatsAppCloudChannel, message: dict) -> None:
    """The customer reacted to a message (or removed the reaction)."""
    reaction = message.get("reaction") or {}
    target_id = reaction.get("message_id")
    sender = peer_id(message) or ""
    if not target_id or not sender:
        return
    contact = resolve_peer_contact(db, channel, sender, sender_user_id=user_id(message))
    peer_filter = Conversation.external_chat_id == sender
    if contact:
        peer_filter = or_(peer_filter, Conversation.contact_id == contact.id)
    target = db.scalar(
        select(Message)
        .join(Conversation, Conversation.id == Message.conversation_id)
        .where(
            Conversation.whatsapp_cloud_channel_id == channel.id,
            peer_filter,
            Message.external_message_id == target_id,
        )
    )
    if not target:
        return
    target.incoming_reaction = (reaction.get("emoji") or "")[:16] or None
    db.commit()


@public_router.post(
    "/channels/{channel_id}/webhook",
    dependencies=[Depends(whatsapp_cloud_webhook_rate_limit)],
)
async def receive_webhook(channel_id: uuid.UUID, request: Request, db: Session = Depends(get_db)):
    channel = _channel(db, channel_id)
    if not channel.encrypted_app_secret:
        raise HTTPException(status_code=403, detail="Channel is not configured")
    raw = await request.body()
    app_secret = decrypt_secret(channel.encrypted_app_secret)
    expected = "sha256=" + hmac.new(app_secret.encode(), raw, hashlib.sha256).hexdigest()
    signature = request.headers.get("X-Hub-Signature-256") or ""
    if not hmac.compare_digest(signature, expected):
        raise HTTPException(status_code=403, detail="Invalid signature")

    # From here on always acknowledge with 200: Meta retries non-2xx responses,
    # and a payload that fails once will fail on every retry.
    try:
        payload = json.loads(raw)
    except ValueError:
        return {"status": "ok"}
    if not channel.is_enabled:
        return {"status": "ok"}

    registered = channel
    for entry in payload.get("entry") or []:
        for change in entry.get("changes") or []:
            from ..services.whatsapp_coexistence import FIELDS, accept_change
            if change.get("field") in FIELDS:
                accept_change(db, registered, change["field"], change.get("value") or {}, waba_id=str(entry.get("id") or ""))
                continue
            if change.get("field") != "messages":
                continue
            value = change.get("value") or {}
            # A Meta app has one callback URL, so an app serving several
            # numbers delivers all of their traffic to whichever channel was
            # registered. The traffic is handed to the channel that holds the
            # number (same client or a sibling under the same agency) so it is
            # answered by that line's agent, in that line's conversations.
            # A number no channel holds is dropped, never answered as another.
            delivered_to = (value.get("metadata") or {}).get("phone_number_id")
            channel = registered
            if registered.phone_number_id and delivered_to and delivered_to != registered.phone_number_id:
                channel = _sibling_for_number(db, registered, delivered_to)
                if channel is None:
                    logger.warning(
                        "channel %s received traffic for phone number %s, which no line of this agency holds",
                        registered.id,
                        delivered_to,
                    )
                    continue
            access_token = decrypt_secret(channel.encrypted_access_token) if channel.encrypted_access_token else None
            for status in value.get("statuses") or []:
                record_status(db, channel, status)
            contacts = contact_names(value.get("contacts") or [])
            for raw_message in value.get("messages") or []:
                if raw_message.get("type") == "reaction":
                    apply_incoming_reaction(db, channel, raw_message)
                    continue
                inbound = parse_message(raw_message, contacts)
                if not inbound:
                    continue
                await handle_message(db, channel, inbound, raw_message, access_token)
    return {"status": "ok"}


def _sibling_for_number(db: Session, registered: WhatsAppCloudChannel, phone_number_id: str) -> WhatsAppCloudChannel | None:
    """The enabled channel of the same agency that holds ``phone_number_id``."""
    return db.scalar(
        select(WhatsAppCloudChannel).where(
            WhatsAppCloudChannel.agency_id == registered.agency_id,
            WhatsAppCloudChannel.phone_number_id == phone_number_id,
            WhatsAppCloudChannel.is_enabled.is_(True),
        )
    )


_DELIVERY_ORDER = {"sent": 1, "delivered": 2, "read": 3, "failed": 4}


def _apply_delivery_status(db: Session, channel: WhatsAppCloudChannel, status: dict, error: str | None) -> None:
    """Stamp the receipt on the message it concerns. Receipts can arrive out
    of order, so a later stage is never downgraded by an earlier one."""
    state = status.get("status")
    wamid = status.get("id")
    if state not in _DELIVERY_ORDER or not wamid:
        return
    message = db.scalar(
        select(Message)
        .join(Conversation, Conversation.id == Message.conversation_id)
        .where(Message.external_message_id == wamid, Conversation.whatsapp_cloud_channel_id == channel.id)
    )
    if not message:
        return
    if _DELIVERY_ORDER[state] < _DELIVERY_ORDER.get(message.delivery_status or "", 0):
        return
    message.delivery_status = state
    message.delivery_error = error
    db.commit()


def record_status(db: Session, channel: WhatsAppCloudChannel, status: dict) -> None:
    """Keep each outbound message's delivery state. A delivery failure is that
    message's problem and stays on it: the channel's ``last_error`` is for the
    number itself (authorization, registration), and one bad template must not
    read as a broken number until the next send succeeds."""
    state = status.get("status")
    if state in ("sent", "delivered", "read"):
        _apply_delivery_status(db, channel, status, None)
        _clear_legacy_delivery_error(db, channel)
        return
    if state != "failed":
        return
    parts = []
    for error in status.get("errors") or []:
        detail = (error.get("error_data") or {}).get("details") or error.get("message") or error.get("title") or ""
        parts.append(f"{error.get('code')}: {detail}".strip(": "))
    summary = "; ".join(parts) or "no error detail provided"
    _apply_delivery_status(db, channel, status, summary[:400])
    logger.warning(
        "WhatsApp Cloud delivery failed for %s: %s",
        status.get("id") or "unknown message",
        summary,
    )
    _clear_legacy_delivery_error(db, channel)


def _clear_legacy_delivery_error(db: Session, channel: WhatsAppCloudChannel) -> None:
    """Earlier releases copied a message's delivery failure onto the channel;
    any such value still stored is dropped as soon as the number sees traffic."""
    if channel.last_error and channel.last_error.startswith("Meta could not deliver"):
        channel.last_error = None
        channel.updated_at = now_utc()
        db.commit()


async def handle_message(
    db: Session,
    channel: WhatsAppCloudChannel,
    inbound: InboundMessage,
    raw_message: dict,
    access_token: str | None,
) -> None:
    if inbound.media_kind and access_token:
        media_id = (raw_message.get(inbound.media_kind) or {}).get("id")
        if media_id:
            try:
                inbound.media_bytes, mime = await fetch_media(access_token, media_id)
                inbound.media_mime = inbound.media_mime or mime
            except HTTPException:
                inbound.media_bytes = None
    try:
        result = await process_inbound(
            db,
            channel,
            inbound,
            conversation_channel="whatsapp_cloud",
            channel_fk_field="whatsapp_cloud_channel_id",
        )
    except Exception as exc:
        channel.last_error = f"An inbound message could not be processed: {str(exc)[:400]}"
        channel.updated_at = now_utc()
        db.commit()
        return
    if not access_token or not channel.phone_number_id:
        return
    conversation = db.get(Conversation, result.conversation_id) if result.conversation_id else None
    if result.reply:
        try:
            wamid = await send_text(
                access_token,
                channel.phone_number_id,
                inbound.external_chat_id,
                markdown_to_whatsapp(result.reply),
                context_message_id=result.quote_external_id,
            )
        except HTTPException as exc:
            mark_send_failed(db, result.outbound_message_id, exc)
            channel.last_error = f"The reply could not be sent: {exc.detail}"
            channel.updated_at = now_utc()
            db.commit()
            return
        if wamid and result.outbound_message_id:
            message = db.get(Message, result.outbound_message_id)
            if message:
                message.external_message_id = wamid
                db.commit()
    # Files a tool produced go out as attachments after the text.
    if conversation and result.attachment_message_ids:
        await send_reply_attachments(db, conversation, result.attachment_message_ids)


# The names these had before they were public. Kept for one release.
_parse_message = parse_message
_apply_incoming_reaction = apply_incoming_reaction
_record_status = record_status
_handle_message = handle_message
