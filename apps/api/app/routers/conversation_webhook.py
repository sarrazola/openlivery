import uuid

from fastapi import APIRouter, Depends, HTTPException, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from ..database import get_db
from ..deps import get_current_user
from ..models import Client, ConversationWebhook, User
from ..schemas import ConversationWebhookOut, ConversationWebhookSave, ConversationWebhookTest
from ..services.conversation_webhooks import drop_pending, sample, send_test, set_headers, webhook_out
from .clients import _client


router = APIRouter(prefix="/clients/{client_id}/conversation-webhook", tags=["Conversation webhook"])


def _find(db: Session, client: Client) -> ConversationWebhook | None:
    return db.scalar(select(ConversationWebhook).where(ConversationWebhook.client_id == client.id))


def _webhook(db: Session, client: Client) -> ConversationWebhook:
    webhook = _find(db, client)
    if not webhook:
        raise HTTPException(status_code=404, detail="This client has no conversation webhook")
    return webhook


@router.get("", response_model=ConversationWebhookOut | None)
def read_webhook(client_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    webhook = _find(db, _client(db, user, client_id))
    return webhook_out(db, webhook) if webhook else None


@router.get("/sample")
def read_sample(client_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)) -> dict:
    """The document as a test sends it, with this client's own contact fields."""
    return sample(db, _client(db, user, client_id))


@router.put("", response_model=ConversationWebhookOut)
def save_webhook(
    client_id: uuid.UUID, payload: ConversationWebhookSave, db: Session = Depends(get_db), user: User = Depends(get_current_user)
):
    """Set the address and what it asks for to let us in, or switch it on or
    off. Headers left out of the call stay as they are."""
    client = _client(db, user, client_id)
    webhook = _find(db, client)
    if webhook is None:
        webhook = ConversationWebhook(client_id=client.id)
        db.add(webhook)
    webhook.url = payload.url
    webhook.is_enabled = payload.is_enabled
    if payload.headers is not None:
        set_headers(webhook, payload.headers)
    if not webhook.is_enabled and webhook.id:
        drop_pending(db, webhook)
    db.commit()
    db.refresh(webhook)
    return webhook_out(db, webhook)


@router.post("/test", response_model=ConversationWebhookTest)
async def test_webhook(client_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    """Post a sample to the saved address and say how it went."""
    error = await send_test(db, _webhook(db, _client(db, user, client_id)))
    return {"ok": error is None, "error": error}


@router.delete("", status_code=status.HTTP_204_NO_CONTENT)
def delete_webhook(client_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    db.delete(_webhook(db, _client(db, user, client_id)))
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)
