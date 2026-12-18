import re
import uuid
from io import BytesIO
from pathlib import Path

from fastapi import APIRouter, Depends, File, Form, HTTPException, Response, UploadFile, status
from pypdf import PdfReader
from sqlalchemy import delete, func, select
from sqlalchemy.orm import Session, joinedload

from ..config import get_settings
from ..database import get_db
from ..deps import get_current_user
from ..models import Agent, AgentCaptureField, AgentMediaAsset, AgentQA, AgentTool, Client, EscalationRule, KnowledgeChunk, KnowledgeDocument, PortalUser, Team, User, WhatsAppChannel, WhatsAppCloudChannel, WidgetChannel, now_utc
from ..schemas import (
    AgentCreate, AgentOut, AgentPromptOut, AgentUpdate, CaptureConfigIn, CaptureConfigOut, CaptureFieldOut, ContactFieldOut,
    DocumentOut, EscalationConfigIn, EscalationConfigOut, FollowUpConfigIn, FollowUpConfigOut, FollowUpToolOut, MediaAssetOut,
    MediaAssetUpdate,
    QAPairCreate, QAPairOut, QAPairUpdate,
    check_reply_delay,
)
from ..services import phone_calls
from ..services.capture import CAPTURE_CHANNELS, field_definitions
from ..services.follow_ups import FOLLOW_UP_CHANNELS, MAX_MINUTES, MIN_MINUTES, check_schedule, exposed_tool_names, usable_tools
from ..services.knowledge import build_system_prompt, embed_document_chunks, reindex_agent, reindex_document
from ..services.attachments import content_disposition, is_inline_safe
from ..services.document_text import ALLOWED_FORMATS, MAX_TEXT_CHARS, DocumentError, document_kind, extract_text
from ..services.media_library import (
    MAX_DESCRIPTION_CHARS, MAX_FILE_UPLOAD_BYTES, MAX_MEDIA_ASSETS, MAX_NAME_CHARS, MediaValidationError, guess_mime, normalize_upload,
    upload_limit,
)


router = APIRouter(prefix="/agents", tags=["Agents"])
MAX_DOCUMENT_BYTES = 20 * 1024 * 1024


def _agent(db: Session, user: User, agent_id: uuid.UUID) -> Agent:
    agent = db.scalar(
        select(Agent)
        .options(joinedload(Agent.client).selectinload(Client.agents))
        .where(Agent.id == agent_id, Agent.agency_id == user.agency_id, Agent.deleted_at.is_(None))
    )
    if not agent:
        raise HTTPException(status_code=404, detail="Agent not found")
    return agent


def _validate_client(db: Session, user: User, client_id: uuid.UUID) -> None:
    client = db.scalar(select(Client).where(Client.id == client_id, Client.agency_id == user.agency_id))
    if not client:
        raise HTTPException(status_code=400, detail="The selected client does not exist")


def _channels_of(db: Session, agent: Agent) -> list[WhatsAppChannel | WhatsAppCloudChannel | WidgetChannel]:
    """Every channel this agent answers: both WhatsApp lines and the web chat."""
    from ..models import PhoneChannel, SocialChannel
    return [
        *db.scalars(select(PhoneChannel).where(PhoneChannel.agent_id == agent.id)).all(),
        *db.scalars(select(SocialChannel).where(SocialChannel.agent_id == agent.id)).all(),
        *db.scalars(select(WhatsAppChannel).where(WhatsAppChannel.agent_id == agent.id)).all(),
        *db.scalars(select(WhatsAppCloudChannel).where(WhatsAppCloudChannel.agent_id == agent.id)).all(),
        *db.scalars(select(WidgetChannel).where(WidgetChannel.agent_id == agent.id)).all(),
    ]


@router.get("", response_model=list[AgentOut])
def list_agents(db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    return db.scalars(
        select(Agent)
        .options(joinedload(Agent.client).selectinload(Client.agents))
        .where(Agent.agency_id == user.agency_id, Agent.deleted_at.is_(None))
        .order_by(Agent.created_at.desc())
    ).unique().all()


def _check_voice_model(model: str) -> None:
    try:
        phone_calls.check_voice_model(model)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc


def _transfer_number(value: str | None) -> str | None:
    try:
        return phone_calls.transfer_number(value)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc


@router.post("", response_model=AgentOut, status_code=status.HTTP_201_CREATED)
def create_agent(payload: AgentCreate, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    _validate_client(db, user, payload.client_id)
    if payload.kind == "voice":
        _check_voice_model(payload.model)
    agent = Agent(agency_id=user.agency_id, **payload.model_dump(exclude={"transfer_number"}), transfer_number=_transfer_number(payload.transfer_number))
    db.add(agent)
    db.commit()
    return _agent(db, user, agent.id)


@router.get("/{agent_id}", response_model=AgentOut)
def get_agent(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    return _agent(db, user, agent_id)


@router.patch("/{agent_id}", response_model=AgentOut)
async def update_agent(agent_id: uuid.UUID, payload: AgentUpdate, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    values = payload.model_dump(exclude_unset=True)
    client_id = values.get("client_id", agent.client_id)
    if client_id != agent.client_id and _channels_of(db, agent):
        raise HTTPException(
            status_code=409,
            detail="This agent answers a channel of its client. Assign another agent to it before changing the client.",
        )
    _validate_client(db, user, client_id)
    try:
        check_reply_delay(
            values.get("reply_delay_min_seconds", agent.reply_delay_min_seconds),
            values.get("reply_delay_max_seconds", agent.reply_delay_max_seconds),
        )
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    if agent.kind == "voice" and "model" in values:
        _check_voice_model(values["model"])
    if "transfer_number" in values:
        values["transfer_number"] = _transfer_number(values["transfer_number"])
    for key, value in values.items():
        setattr(agent, key, value)
    db.commit()
    if agent.kind == "voice" and phone_calls.AGENT_LINE_FIELDS & values.keys():
        # Written into ElevenLabs a moment later: the save does not wait on it.
        phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return _agent(db, user, agent_id)


@router.delete("/{agent_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_agent(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    """Delete the agent's configuration and knowledge; keep its conversations.

    The conversations it handled are the client's history and stay in the
    portal under the agent's name, so the row remains as a tombstone
    (``deleted_at``) and everything it owned is purged.
    """
    agent = _agent(db, user, agent_id)
    if _channels_of(db, agent):
        raise HTTPException(
            status_code=409,
            detail="This agent answers a channel of its client. Assign another agent to it before deleting this one.",
        )
    for model in (AgentTool, AgentQA, KnowledgeChunk, KnowledgeDocument, EscalationRule, AgentCaptureField):
        db.execute(delete(model).where(model.agent_id == agent.id))
    agent.capture_enabled = False
    agent.resolve_enabled = False
    agent.follow_up_enabled = False
    agent.follow_up_close_task = None
    agent.follow_up_close_tools = []
    for field in ("instructions", "personality", "brief_summary", "brief_products", "brief_audience", "brief_policies", "brief_dos", "brief_donts"):
        setattr(agent, field, "")
    agent.escalation_team_id = None
    agent.escalation_assignee_id = None
    agent.is_active = False
    agent.deleted_at = now_utc()
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/{agent_id}/prompt", response_model=AgentPromptOut)
def get_prompt(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    """What the model receives on every message, minus the knowledge retrieved per message."""
    agent = _agent(db, user, agent_id)
    return AgentPromptOut(prompt=build_system_prompt(agent, ""))


def _document_out(doc: KnowledgeDocument) -> dict:
    chunks = doc.chunks or []
    return {
        "id": doc.id,
        "filename": doc.filename,
        "status": doc.status,
        "error_message": doc.error_message,
        "created_at": doc.created_at,
        "character_count": len(doc.extracted_text or ""),
        "indexed_model": chunks[0].embedding_model if chunks else None,
        "chunk_count": len(chunks),
    }


@router.post("/{agent_id}/documents/reindex", response_model=list[DocumentOut])
async def reindex_documents(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    """Re-embed every processed document with the agent's current embedding
    model. Needed after changing the model, or when an upload was indexed
    without a working provider key."""
    agent = _agent(db, user, agent_id)
    try:
        await reindex_agent(db, agent)
    except RuntimeError as exc:
        db.rollback()
        raise HTTPException(status_code=502, detail=f"Could not index the documents: {exc}.") from exc
    db.expire_all()
    docs = db.scalars(select(KnowledgeDocument).where(KnowledgeDocument.agent_id == agent.id).order_by(KnowledgeDocument.created_at.desc())).all()
    return [_document_out(doc) for doc in docs]


@router.get("/{agent_id}/documents", response_model=list[DocumentOut])
def list_documents(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    docs = db.scalars(
        select(KnowledgeDocument)
        .where(KnowledgeDocument.agent_id == agent.id)
        .order_by(KnowledgeDocument.created_at.desc())
    ).all()
    return [_document_out(doc) for doc in docs]


@router.post("/{agent_id}/documents", response_model=DocumentOut, status_code=status.HTTP_201_CREATED)
async def upload_document(
    agent_id: uuid.UUID,
    file: UploadFile = File(...),
    db: Session = Depends(get_db),
    user: User = Depends(get_current_user),
):
    agent = _agent(db, user, agent_id)
    original_name = file.filename or "document.pdf"
    kind = document_kind(original_name, file.content_type)
    if not kind:
        raise HTTPException(status_code=400, detail=f"Only {ALLOWED_FORMATS} files are allowed")
    data = await file.read(MAX_DOCUMENT_BYTES + 1)
    if len(data) > MAX_DOCUMENT_BYTES:
        raise HTTPException(status_code=413, detail="The file exceeds the 20 MB limit")

    safe_name = re.sub(r"[^\w. -]", "_", Path(original_name).name)[:220] or "document.pdf"
    document = KnowledgeDocument(agent_id=agent.id, filename=safe_name, file_data=data, status="processed")
    if kind == "pdf":
        try:
            reader = PdfReader(BytesIO(data))
            document.extracted_text = "\n\n".join((page.extract_text() or "").strip() for page in reader.pages).strip()
            if not document.extracted_text:
                document.status = "error"
                document.error_message = "No extractable text was found in the PDF. It may be a scanned document."
        except Exception:
            document.status = "error"
            document.error_message = "The PDF could not be processed. Check that the file is not damaged or protected."
    else:
        try:
            text = extract_text(kind, data)
        except DocumentError as exc:
            document.status = "error"
            document.error_message = str(exc)
        else:
            if len(text) > MAX_TEXT_CHARS:
                raise HTTPException(
                    status_code=413,
                    detail=f"The document has more than {MAX_TEXT_CHARS:,} characters of text. Split it into several files.",
                )
            document.extracted_text = text
    db.add(document)
    db.commit()
    db.refresh(document)
    if document.status == "processed":
        # Best-effort: index embeddings for semantic search. Never fail the
        # upload if the provider has no embeddings support.
        try:
            await embed_document_chunks(db, agent, document)
        except Exception:
            db.rollback()
        phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return _document_out(document)


@router.post("/{agent_id}/documents/{document_id}/reindex", response_model=DocumentOut)
async def reindex_one_document(
    agent_id: uuid.UUID, document_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)
):
    """Re-embed a single document with the agent's current embedding model."""
    agent = _agent(db, user, agent_id)
    document = db.scalar(
        select(KnowledgeDocument).where(KnowledgeDocument.id == document_id, KnowledgeDocument.agent_id == agent.id)
    )
    if not document:
        raise HTTPException(status_code=404, detail="Document not found")
    try:
        await reindex_document(db, agent, document)
    except RuntimeError as exc:
        db.rollback()
        raise HTTPException(status_code=502, detail=f"Could not index the document: {exc}.") from exc
    db.refresh(document)
    return _document_out(document)


@router.delete("/{agent_id}/documents/{document_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_document(agent_id: uuid.UUID, document_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    document = db.scalar(
        select(KnowledgeDocument).where(
            KnowledgeDocument.id == document_id,
            KnowledgeDocument.agent_id == agent.id,
        )
    )
    if not document:
        raise HTTPException(status_code=404, detail="Document not found")
    db.delete(document)
    db.commit()
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return Response(status_code=status.HTTP_204_NO_CONTENT)


# --- Media library: files the agent can send -------------------------------


def _media_asset(db: Session, agent: Agent, asset_id: uuid.UUID) -> AgentMediaAsset:
    asset = db.scalar(select(AgentMediaAsset).where(AgentMediaAsset.id == asset_id, AgentMediaAsset.agent_id == agent.id))
    if not asset:
        raise HTTPException(status_code=404, detail="File not found")
    return asset


def _check_media_name(db: Session, agent: Agent, name: str, *, except_id: uuid.UUID | None = None) -> str:
    """The name is what the model picks from, so it is required and unique
    per agent, ignoring case."""
    name = " ".join(name.split())
    if not name:
        raise HTTPException(status_code=422, detail="Give the file a name")
    if len(name) > MAX_NAME_CHARS:
        raise HTTPException(status_code=422, detail=f"The name can have at most {MAX_NAME_CHARS} characters")
    clash = db.scalar(
        select(AgentMediaAsset.id).where(
            AgentMediaAsset.agent_id == agent.id, func.lower(AgentMediaAsset.name) == name.lower(),
            AgentMediaAsset.id != except_id if except_id else True,
        )
    )
    if clash:
        raise HTTPException(status_code=409, detail="Another file of this agent already has that name")
    return name


@router.get("/{agent_id}/media", response_model=list[MediaAssetOut])
def list_media(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    return db.scalars(
        select(AgentMediaAsset).where(AgentMediaAsset.agent_id == agent.id).order_by(AgentMediaAsset.created_at)
    ).all()


@router.post("/{agent_id}/media", response_model=MediaAssetOut, status_code=status.HTTP_201_CREATED)
async def upload_media(
    agent_id: uuid.UUID,
    file: UploadFile = File(...),
    name: str = Form(...),
    description: str = Form(""),
    db: Session = Depends(get_db),
    user: User = Depends(get_current_user),
):
    agent = _agent(db, user, agent_id)
    count = db.scalar(select(func.count()).select_from(AgentMediaAsset).where(AgentMediaAsset.agent_id == agent.id)) or 0
    if count >= MAX_MEDIA_ASSETS:
        raise HTTPException(status_code=409, detail=f"This agent already has {MAX_MEDIA_ASSETS} files, the maximum. Remove one first.")
    name = _check_media_name(db, agent, name)
    description = " ".join(description.split())
    if len(description) > MAX_DESCRIPTION_CHARS:
        raise HTTPException(status_code=422, detail=f"The description can have at most {MAX_DESCRIPTION_CHARS} characters")
    data = await file.read(MAX_FILE_UPLOAD_BYTES + 1)
    if not data:
        raise HTTPException(status_code=400, detail="The file is empty")
    mime = guess_mime(file.content_type, file.filename, data)
    limit = upload_limit(mime)
    if len(data) > limit:
        raise HTTPException(status_code=413, detail=f"The file exceeds the {limit // (1024 * 1024)} MB limit")
    try:
        normalized = normalize_upload(data, mime, file.filename)
    except MediaValidationError as exc:
        raise HTTPException(status_code=exc.status_code, detail=exc.detail) from exc
    asset = AgentMediaAsset(
        agent_id=agent.id, name=name, description=description, kind=normalized.kind, mime=normalized.mime,
        filename=normalized.filename, size_bytes=len(normalized.data), data=normalized.data,
    )
    db.add(asset)
    db.commit()
    db.refresh(asset)
    return asset


@router.patch("/{agent_id}/media/{asset_id}", response_model=MediaAssetOut)
def update_media(
    agent_id: uuid.UUID, asset_id: uuid.UUID, payload: MediaAssetUpdate,
    db: Session = Depends(get_db), user: User = Depends(get_current_user),
):
    agent = _agent(db, user, agent_id)
    asset = _media_asset(db, agent, asset_id)
    if payload.name is not None:
        asset.name = _check_media_name(db, agent, payload.name, except_id=asset.id)
    if payload.description is not None:
        asset.description = " ".join(payload.description.split())
    asset.updated_at = now_utc()
    db.commit()
    db.refresh(asset)
    return asset


@router.get("/{agent_id}/media/{asset_id}/content")
def media_content(agent_id: uuid.UUID, asset_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    """The stored bytes, for the preview in the library. Images render inline;
    anything else downloads."""
    agent = _agent(db, user, agent_id)
    asset = _media_asset(db, agent, asset_id)
    inline = is_inline_safe(asset.mime)
    return Response(
        content=asset.data,
        media_type=asset.mime if inline else "application/octet-stream",
        headers={
            "Cache-Control": "private, max-age=3600",
            "Vary": "Origin",
            "X-Content-Type-Options": "nosniff",
            "Content-Disposition": content_disposition(asset.filename, inline=inline),
        },
    )


@router.delete("/{agent_id}/media/{asset_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_media(agent_id: uuid.UUID, asset_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    db.delete(_media_asset(db, agent, asset_id))
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.get("/{agent_id}/qa", response_model=list[QAPairOut])
def list_qa(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    return db.scalars(select(AgentQA).where(AgentQA.agent_id == agent.id).order_by(AgentQA.position, AgentQA.created_at)).all()


@router.post("/{agent_id}/qa", response_model=QAPairOut, status_code=status.HTTP_201_CREATED)
def create_qa(agent_id: uuid.UUID, payload: QAPairCreate, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    position = db.scalar(select(func.count(AgentQA.id)).where(AgentQA.agent_id == agent.id)) or 0
    pair = AgentQA(agent_id=agent.id, question=payload.question.strip(), answer=payload.answer.strip(), position=position)
    db.add(pair)
    db.commit()
    db.refresh(pair)
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return pair


@router.patch("/{agent_id}/qa/{qa_id}", response_model=QAPairOut)
def update_qa(
    agent_id: uuid.UUID, qa_id: uuid.UUID, payload: QAPairUpdate, db: Session = Depends(get_db), user: User = Depends(get_current_user)
):
    """Reword a pair in place: it keeps its position among the agent's pairs."""
    agent = _agent(db, user, agent_id)
    pair = db.scalar(select(AgentQA).where(AgentQA.id == qa_id, AgentQA.agent_id == agent.id))
    if not pair:
        raise HTTPException(status_code=404, detail="Q&A pair not found")
    for field in ("question", "answer"):
        value = getattr(payload, field)
        if value is None:
            continue
        if not value.strip():
            raise HTTPException(status_code=422, detail=f"The {field} cannot be empty")
        setattr(pair, field, value.strip())
    db.commit()
    db.refresh(pair)
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return pair


@router.delete("/{agent_id}/qa/{qa_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_qa(agent_id: uuid.UUID, qa_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    agent = _agent(db, user, agent_id)
    pair = db.scalar(select(AgentQA).where(AgentQA.id == qa_id, AgentQA.agent_id == agent.id))
    if not pair:
        raise HTTPException(status_code=404, detail="Q&A pair not found")
    db.delete(pair)
    db.commit()
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return Response(status_code=status.HTTP_204_NO_CONTENT)

def _rule_out(rule: EscalationRule) -> dict:
    return {
        "id": rule.id,
        "position": rule.position,
        "condition": rule.condition,
        "team_id": rule.team_id,
        "team_name": rule.team.name if rule.team else None,
        "assignee_id": rule.assignee_id,
        "assignee_name": (rule.assignee.name.strip() or rule.assignee.email) if rule.assignee else None,
        "is_active": rule.is_active,
        "broken": rule.team_id is None and rule.assignee_id is None,
    }


def _escalation_out(db: Session, agent: Agent) -> dict:
    rules = db.scalars(
        select(EscalationRule).where(EscalationRule.agent_id == agent.id).order_by(EscalationRule.position)
    ).all()
    default_team = db.get(Team, agent.escalation_team_id) if agent.escalation_team_id else None
    default_person = db.get(PortalUser, agent.escalation_assignee_id) if agent.escalation_assignee_id else None
    return {
        "default_team_id": agent.escalation_team_id,
        "default_team_name": default_team.name if default_team else None,
        "default_assignee_id": agent.escalation_assignee_id,
        "default_assignee_name": (default_person.name.strip() or default_person.email) if default_person else None,
        "builtin_enabled": agent.escalation_builtin_enabled,
        "rules": [_rule_out(rule) for rule in rules],
    }


@router.get("/{agent_id}/escalation-rules", response_model=EscalationConfigOut)
def get_escalation_config(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    return _escalation_out(db, _agent(db, user, agent_id))


@router.put("/{agent_id}/escalation-rules", response_model=EscalationConfigOut)
def replace_escalation_config(
    agent_id: uuid.UUID,
    config: EscalationConfigIn,
    db: Session = Depends(get_db),
    user: User = Depends(get_current_user),
):
    """The whole ordered list at once: the editor works on the list, so the
    server converges to it. Every destination must be a team or person of the
    agent's client, and exactly one of the two."""
    agent = _agent(db, user, agent_id)
    payload = config.rules
    team_ids = {row for row in db.scalars(select(Team.id).where(Team.client_id == agent.client_id))}
    person_ids = {row for row in db.scalars(select(PortalUser.id).where(PortalUser.client_id == agent.client_id))}
    if config.default_team_id and config.default_assignee_id:
        raise HTTPException(status_code=422, detail="The general destination is a team or a person, not both")
    if config.default_team_id and config.default_team_id not in team_ids:
        raise HTTPException(status_code=422, detail="The destination team does not belong to this client")
    if config.default_assignee_id and config.default_assignee_id not in person_ids:
        raise HTTPException(status_code=422, detail="The destination person does not belong to this client")
    agent.escalation_team_id = config.default_team_id
    agent.escalation_assignee_id = config.default_assignee_id
    agent.escalation_builtin_enabled = config.builtin_enabled
    for rule in payload:
        if (rule.team_id is None) == (rule.assignee_id is None):
            raise HTTPException(status_code=422, detail="Each rule needs exactly one destination: a team or a person")
        if rule.team_id and rule.team_id not in team_ids:
            raise HTTPException(status_code=422, detail="The destination team does not belong to this client")
        if rule.assignee_id and rule.assignee_id not in person_ids:
            raise HTTPException(status_code=422, detail="The destination person does not belong to this client")
    for existing in db.scalars(select(EscalationRule).where(EscalationRule.agent_id == agent.id)):
        db.delete(existing)
    for position, rule in enumerate(payload):
        db.add(
            EscalationRule(
                agent_id=agent.id,
                position=position,
                condition=rule.condition.strip(),
                team_id=rule.team_id,
                assignee_id=rule.assignee_id,
                is_active=rule.is_active,
            )
        )
    db.commit()
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return _escalation_out(db, agent)


# --- Contact capture ---------------------------------------------------------


def _capture_out(db: Session, agent: Agent) -> CaptureConfigOut:
    definitions = field_definitions(db, agent.client_id, agent.prompt_language)
    fields = []
    for row in agent.capture_fields:
        definition = definitions.get(row.field_key)
        if definition is None:
            continue
        fields.append(CaptureFieldOut(
            field_key=row.field_key, label=definition.label, kind=definition.kind, description=definition.description,
            builtin=definition.builtin, channels=list(row.channels or []),
        ))
    available = [
        ContactFieldOut(key=d.key, label=d.label, kind=d.kind, description=d.description, builtin=d.builtin)
        for d in definitions.values()
    ]
    return CaptureConfigOut(enabled=agent.capture_enabled, fields=fields, available=available, channels=list(CAPTURE_CHANNELS))


@router.get("/{agent_id}/capture", response_model=CaptureConfigOut)
def get_capture_config(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    return _capture_out(db, _agent(db, user, agent_id))


@router.put("/{agent_id}/capture", response_model=CaptureConfigOut)
def replace_capture_config(
    agent_id: uuid.UUID, config: CaptureConfigIn, db: Session = Depends(get_db), user: User = Depends(get_current_user)
):
    """The whole list at once. Every key must be a built-in or one of the
    client's own fields, each at most once."""
    agent = _agent(db, user, agent_id)
    definitions = field_definitions(db, agent.client_id)
    seen: set[str] = set()
    for item in config.fields:
        if item.field_key not in definitions:
            raise HTTPException(status_code=422, detail=f"Unknown contact field: {item.field_key}")
        if item.field_key in seen:
            raise HTTPException(status_code=422, detail=f"Repeated contact field: {item.field_key}")
        seen.add(item.field_key)
    agent.capture_enabled = config.enabled
    for existing in list(agent.capture_fields):
        db.delete(existing)
    db.flush()
    for position, item in enumerate(config.fields):
        db.add(AgentCaptureField(agent_id=agent.id, field_key=item.field_key, channels=list(item.channels), position=position))
    db.commit()
    db.refresh(agent)
    phone_calls.refresh_lines_soon(db, agent_id=agent.id)
    return _capture_out(db, agent)


# --- Follow-ups and closing ---------------------------------------------------


def _follow_up_out(db: Session, agent: Agent) -> FollowUpConfigOut:
    tools = usable_tools(db, agent)
    known = {str(tool.id) for tool in tools}
    return FollowUpConfigOut(
        close_task=agent.follow_up_close_task,
        # A tool removed or switched off since the task was saved is no longer a choice.
        close_tool_ids=[tool_id for tool_id in (agent.follow_up_close_tools or []) if tool_id in known],
        available_tools=[
            FollowUpToolOut(id=tool.id, name=tool.name, type=tool.type, tool_names=exposed_tool_names(tool)) for tool in tools
        ],
        resolve_enabled=agent.resolve_enabled,
        enabled=agent.follow_up_enabled,
        first_minutes=agent.follow_up_first_minutes,
        second_minutes=agent.follow_up_second_minutes,
        close_minutes=agent.follow_up_close_minutes,
        first_text=agent.follow_up_first_text,
        second_text=agent.follow_up_second_text,
        close_text=agent.follow_up_close_text,
        channels=list(agent.follow_up_channels or []),
        available_channels=list(FOLLOW_UP_CHANNELS),
        min_minutes=MIN_MINUTES,
        max_minutes=MAX_MINUTES,
    )


@router.get("/{agent_id}/follow-ups", response_model=FollowUpConfigOut)
def get_follow_up_config(agent_id: uuid.UUID, db: Session = Depends(get_db), user: User = Depends(get_current_user)):
    return _follow_up_out(db, _agent(db, user, agent_id))


@router.put("/{agent_id}/follow-ups", response_model=FollowUpConfigOut)
def replace_follow_up_config(
    agent_id: uuid.UUID, config: FollowUpConfigIn, db: Session = Depends(get_db), user: User = Depends(get_current_user)
):
    """The whole schedule at once. Conversations already waiting pick the new
    delays up on their next step."""
    agent = _agent(db, user, agent_id)
    channels = list(dict.fromkeys(config.channels))
    try:
        check_schedule(config.enabled, config.first_minutes, config.second_minutes, config.close_minutes, channels)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    # The task belongs to the closing step: without one there is nothing to run it.
    task = ((config.close_task or "").strip() or None) if config.close_minutes else None
    tool_ids = list(dict.fromkeys(str(tool_id) for tool_id in config.close_tool_ids)) if task else []
    if task:
        usable = {str(tool.id) for tool in usable_tools(db, agent)}
        if not tool_ids:
            raise HTTPException(status_code=422, detail="Choose at least one tool for the closing task.")
        if any(tool_id not in usable for tool_id in tool_ids):
            raise HTTPException(status_code=422, detail="The closing task can only use this agent's enabled tools.")
    agent.follow_up_close_task = task
    agent.follow_up_close_tools = tool_ids
    agent.resolve_enabled = config.resolve_enabled
    agent.follow_up_enabled = config.enabled
    agent.follow_up_first_minutes = config.first_minutes
    agent.follow_up_second_minutes = config.second_minutes
    agent.follow_up_close_minutes = config.close_minutes
    # A text only means something next to its delay.
    agent.follow_up_first_text = ((config.first_text or "").strip() or None) if config.first_minutes else None
    agent.follow_up_second_text = ((config.second_text or "").strip() or None) if config.second_minutes else None
    agent.follow_up_close_text = ((config.close_text or "").strip() or None) if config.close_minutes else None
    agent.follow_up_channels = channels
    db.commit()
    db.refresh(agent)
    return _follow_up_out(db, agent)
