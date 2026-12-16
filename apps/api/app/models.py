import uuid
from datetime import datetime, timezone

from sqlalchemy import Boolean, DateTime, Float, ForeignKey, Index, Integer, JSON, LargeBinary, Numeric, String, Text, UniqueConstraint
from sqlalchemy import text
from sqlalchemy.orm import object_session, Mapped, mapped_column, relationship

from .database import Base


def new_uuid() -> uuid.UUID:
    return uuid.uuid4()


def new_public_id() -> str:
    return uuid.uuid4().hex


def new_domain_token() -> str:
    return uuid.uuid4().hex


def now_utc() -> datetime:
    return datetime.now(timezone.utc)


class Agency(Base):
    __tablename__ = "agencies"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    name: Mapped[str] = mapped_column(String(180))
    slug: Mapped[str] = mapped_column(String(180), unique=True, index=True)
    brand_color: Mapped[str] = mapped_column(String(20), default="#075985")
    logo_data: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True)
    logo_mime: Mapped[str | None] = mapped_column(String(100), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    users: Mapped[list["User"]] = relationship(back_populates="agency", cascade="all, delete-orphan")

    @property
    def logo_url(self) -> str | None:
        return f"/api/agency/logo?v={int(self.created_at.timestamp())}" if self.logo_data else None


class User(Base):
    __tablename__ = "users"
    __table_args__ = (UniqueConstraint("email", name="uq_users_email"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(160))
    email: Mapped[str] = mapped_column(String(320), index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    role: Mapped[str] = mapped_column(String(30), default="admin")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    agency: Mapped[Agency] = relationship(back_populates="users")


class Client(Base):
    __tablename__ = "clients"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(180), index=True)
    # Codes from app.industries: the sector and the kind of business within
    # it. Both optional; they describe the business to the agent's prompt.
    industry: Mapped[str] = mapped_column(String(160), default="")
    business_type: Mapped[str] = mapped_column(String(80), default="", server_default="")
    # Free words for the kind of business when the catalog only offers "other".
    business_custom: Mapped[str] = mapped_column(String(120), default="", server_default="")
    # IANA timezone of the business (e.g. "America/Bogota"). Every agent of
    # the client tells the time in it; the prompt reads it from here.
    timezone: Mapped[str] = mapped_column(String(64), default="UTC", server_default="UTC")
    is_active: Mapped[bool] = mapped_column(Boolean, default=True)
    # Optional per-client logo, shown in the widget and portal (falls back to
    # the agency logo). Bytes stored in Postgres like the agency logo.
    logo_data: Mapped[bytes | None] = mapped_column(LargeBinary, nullable=True, deferred=True)
    logo_mime: Mapped[str | None] = mapped_column(String(100), nullable=True)
    portal_slug: Mapped[str] = mapped_column(String(180), unique=True, index=True)
    portal_enabled: Mapped[bool] = mapped_column(Boolean, default=False)
    portal_title: Mapped[str] = mapped_column(String(180), default="")
    # Optional custom domain for this client's portal. Verified via a DNS TXT
    # challenge; only verified domains are routed and get an on-demand cert.
    portal_domain: Mapped[str | None] = mapped_column(String(255), unique=True, nullable=True)
    portal_domain_verified: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    portal_domain_token: Mapped[str] = mapped_column(String(64), default="", server_default="")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    agents: Mapped[list["Agent"]] = relationship(back_populates="client", cascade="all, delete-orphan")
    whatsapp_channels: Mapped[list["WhatsAppChannel"]] = relationship(
        back_populates="client", cascade="all, delete-orphan", order_by="WhatsAppChannel.created_at"
    )
    whatsapp_cloud_channels: Mapped[list["WhatsAppCloudChannel"]] = relationship(
        back_populates="client", cascade="all, delete-orphan", order_by="WhatsAppCloudChannel.created_at"
    )
    widget_channel: Mapped["WidgetChannel | None"] = relationship(
        back_populates="client", cascade="all, delete-orphan", uselist=False
    )
    portal_users: Mapped[list["PortalUser"]] = relationship(
        back_populates="client", cascade="all, delete-orphan"
    )
    teams: Mapped[list["Team"]] = relationship(back_populates="client", cascade="all, delete-orphan")
    social_channels: Mapped[list["SocialChannel"]] = relationship(back_populates="client", cascade="all, delete-orphan")
    contact_fields: Mapped[list["ContactField"]] = relationship(
        back_populates="client", cascade="all, delete-orphan", order_by="ContactField.position"
    )

    @property
    def logo_url(self) -> str | None:
        return f"/api/clients/{self.id}/logo?v={int(self.updated_at.timestamp())}" if self.logo_mime else None


class ProviderCredential(Base):
    """One AI provider API key per agency (bring your own key). provider names
    a registry entry ("openrouter"); the base URL is resolved from it."""

    __tablename__ = "provider_credentials"
    __table_args__ = (UniqueConstraint("agency_id", "provider", name="uq_provider_credentials_agency_provider"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    provider: Mapped[str] = mapped_column(String(30))
    encrypted_api_key: Mapped[str] = mapped_column(Text)
    # A paused key stays stored but answers nothing: replies fall through to
    # what the deployment lends, if anything, exactly as if no key were held.
    enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)


class Agent(Base):
    __tablename__ = "agents"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(180))
    # What this agent does: its job, tasks and rules, in prose.
    instructions: Mapped[str] = mapped_column(Text, default="")
    personality: Mapped[str] = mapped_column(Text, default="")
    # Where the built-in escalation triggers (frustration, explicit request
    # for a human, unsolvable) send the conversation. One of the two at most;
    # both empty falls back to the channel's tray or the default tray.
    escalation_team_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("teams.id", ondelete="SET NULL"), nullable=True
    )
    escalation_assignee_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("portal_users.id", ondelete="SET NULL"), nullable=True
    )
    # The built-in triggers can be switched off; business rules keep working.
    escalation_builtin_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    # Whether the agent collects contact details in conversation. The fields it
    # asks for, and on which channels, are ``AgentCaptureField`` rows.
    capture_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    # Structured business brief. Optional guided fields that compose into the
    # system prompt alongside the instructions.
    brief_summary: Mapped[str] = mapped_column(Text, default="", server_default="")
    brief_products: Mapped[str] = mapped_column(Text, default="", server_default="")
    brief_audience: Mapped[str] = mapped_column(Text, default="", server_default="")
    brief_policies: Mapped[str] = mapped_column(Text, default="", server_default="")
    brief_dos: Mapped[str] = mapped_column(Text, default="", server_default="")
    brief_donts: Mapped[str] = mapped_column(Text, default="", server_default="")
    # AI provider registry entry ("openrouter"); the agency's key for that provider is used.
    provider: Mapped[str] = mapped_column(String(30), default="openrouter", server_default="openrouter")
    model: Mapped[str] = mapped_column(String(180), default="")
    # The timezone lives on the client since 0041 (``Client.timezone``). The
    # ``agents.timezone`` column is still in the database, unmapped, so the
    # previous release keeps running while the migration is applied; a later
    # migration drops it.
    # Language of the prompt's headings and fixed sentences ("es" or "en").
    # Set from the UI language when the agent is saved; the operator's own
    # text is inserted as written.
    prompt_language: Mapped[str] = mapped_column(String(5), default="es", server_default="es")
    # Generation settings. Sampling params are applied best-effort by the AI
    # service (models that reject them fall back to their defaults).
    temperature: Mapped[float] = mapped_column(Float, default=0.7, server_default="0.7")
    max_tokens: Mapped[int] = mapped_column(Integer, default=2048, server_default="2048")
    # How many past messages are kept as conversation memory.
    memory_limit: Mapped[int] = mapped_column(Integer, default=30, server_default="30")
    # Quiet window before the agent answers a WhatsApp message, drawn at random
    # between these two bounds (seconds) so the pace varies like a person's.
    # The window restarts on every new visitor message, batching a burst into
    # one reply. Both at 0 answers each message immediately.
    phone_handover_minutes: Mapped[int] = mapped_column(Integer, default=10, server_default="10")
    reply_delay_min_seconds: Mapped[int] = mapped_column(Integer, default=6, server_default="6")
    reply_delay_max_seconds: Mapped[int] = mapped_column(Integer, default=9, server_default="9")
    # Whether the agent may resolve a conversation itself once the contact's
    # request is settled, instead of leaving it open until it goes idle.
    resolve_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    # Inactivity follow-ups: when the contact stops answering, the agent may
    # write again after ``first`` minutes and once more after ``second``, and
    # closes the case with a last message after ``close``. Every delay counts
    # from the agent's last reply. Each message is written by the model from
    # the thread unless its ``*_text`` holds a fixed one to send as is.
    # ``follow_up_channels`` empty means every channel.
    follow_up_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    follow_up_first_minutes: Mapped[int | None] = mapped_column(Integer, nullable=True)
    follow_up_second_minutes: Mapped[int | None] = mapped_column(Integer, nullable=True)
    follow_up_close_minutes: Mapped[int | None] = mapped_column(Integer, nullable=True)
    follow_up_first_text: Mapped[str | None] = mapped_column(Text, nullable=True)
    follow_up_second_text: Mapped[str | None] = mapped_column(Text, nullable=True)
    follow_up_close_text: Mapped[str | None] = mapped_column(Text, nullable=True)
    follow_up_channels: Mapped[list] = mapped_column(JSON, default=list, server_default="[]")
    # A task for the closing step: what the agent should do with its tools
    # when a conversation closes unanswered, in the operator's words. It runs
    # once, after the closing message, with only the tools whose ``AgentTool``
    # ids are listed, and nothing it writes reaches the contact.
    follow_up_close_task: Mapped[str | None] = mapped_column(Text, nullable=True)
    follow_up_close_tools: Mapped[list] = mapped_column(JSON, default=list, server_default="[]")
    # When the agent is on duty. Off, it answers whenever it is active; on, it
    # answers only inside ``schedule_slots``, each ``{"day", "start", "end"}``
    # with the weekday as 0 (Monday) to 6 (Sunday) and the bounds as "HH:MM"
    # in the client's timezone. Outside them messages are kept and nobody
    # answers, like an inactive agent, but it switches back on by itself.
    schedule_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    schedule_slots: Mapped[list] = mapped_column(JSON, default=list, server_default="[]")
    # Set when the agent is deleted. The row stays so the conversations it
    # handled keep its name; everything it owned (knowledge, tools, rules)
    # is purged and it disappears from every list.
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # Multimodal capabilities. When enabled, inbound images are described by a
    # vision model and inbound audio is transcribed before reaching the agent.
    # On by default: a new agent should understand what customers send it.
    image_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    image_model: Mapped[str] = mapped_column(String(180), default="", server_default="")
    audio_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    audio_model: Mapped[str] = mapped_column(String(180), default="openai/gpt-4o-mini-transcribe", server_default="openai/gpt-4o-mini-transcribe")
    # Embedding model for this agent's knowledge base. Vectors from different
    # models are not comparable, so chunks record theirs and a change reindexes.
    embedding_model: Mapped[str] = mapped_column(String(180), default="openai/text-embedding-3-small", server_default="openai/text-embedding-3-small")
    # What the agent answers, chosen when it is created: "chat" (messages on
    # WhatsApp, Instagram, Messenger, the web) or "voice" (phone calls). A voice
    # agent speaks with ``voice_id`` and opens every call with ``greeting``;
    # it puts the caller through to ``transfer_number`` (E.164) when
    # ``transfer_when`` says so, or tells them someone will call back.
    kind: Mapped[str] = mapped_column(String(20), default="chat", server_default="chat")
    voice_id: Mapped[str] = mapped_column(String(80), default="", server_default="")
    voice_name: Mapped[str] = mapped_column(String(180), default="", server_default="")
    greeting: Mapped[str] = mapped_column(Text, default="", server_default="")
    transfer_number: Mapped[str | None] = mapped_column(String(32), nullable=True)
    transfer_when: Mapped[str] = mapped_column(Text, default="", server_default="")
    is_active: Mapped[bool] = mapped_column(Boolean, default=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship(back_populates="agents")
    documents: Mapped[list["KnowledgeDocument"]] = relationship(back_populates="agent", cascade="all, delete-orphan")
    media_assets: Mapped[list["AgentMediaAsset"]] = relationship(back_populates="agent", cascade="all, delete-orphan", order_by="AgentMediaAsset.created_at")
    qa_pairs: Mapped[list["AgentQA"]] = relationship(back_populates="agent", cascade="all, delete-orphan", order_by="AgentQA.position")
    conversations: Mapped[list["Conversation"]] = relationship(back_populates="agent", cascade="all, delete-orphan")
    whatsapp_channels: Mapped[list["WhatsAppChannel"]] = relationship(back_populates="agent")
    whatsapp_cloud_channels: Mapped[list["WhatsAppCloudChannel"]] = relationship(back_populates="agent")
    widget_channels: Mapped[list["WidgetChannel"]] = relationship(back_populates="agent")
    tools: Mapped[list["AgentTool"]] = relationship(back_populates="agent", cascade="all, delete-orphan", order_by="AgentTool.created_at")
    capture_fields: Mapped[list["AgentCaptureField"]] = relationship(
        back_populates="agent", cascade="all, delete-orphan", order_by="AgentCaptureField.position"
    )


class AgentCaptureField(Base):
    """One detail an agent asks the customer for and saves on the contact.

    ``field_key`` is a built-in key (``name``, ``email``, ``phone``) or the key
    of one of the client's ``ContactField`` definitions, whose description tells
    the model what it is and when to ask; ``channels`` limits where it asks
    (empty means every channel). The value itself is saved on the contact, so the
    next conversation already knows it and the agent does not ask again."""

    __tablename__ = "agent_capture_fields"
    __table_args__ = (UniqueConstraint("agent_id", "field_key", name="uq_agent_capture_fields_key"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    field_key: Mapped[str] = mapped_column(String(60))
    channels: Mapped[list] = mapped_column(JSON, default=list)
    position: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    agent: Mapped["Agent"] = relationship(back_populates="capture_fields")


class AgentTool(Base):
    """A custom tool the agent can call: a user-defined HTTP endpoint
    ("http") or an external MCP server ("mcp")."""

    __tablename__ = "agent_tools"
    __table_args__ = (UniqueConstraint("agent_id", "name", name="uq_agent_tools_agent_name"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    type: Mapped[str] = mapped_column(String(10))
    name: Mapped[str] = mapped_column(String(64))
    description: Mapped[str] = mapped_column(Text, default="")
    enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    # HTTP endpoint (may contain {param} path placeholders) or MCP server URL.
    url: Mapped[str] = mapped_column(Text, default="")
    # HTTP tools only.
    http_method: Mapped[str] = mapped_column(String(10), default="GET")
    prompt_instructions: Mapped[str] = mapped_column(Text, default="")
    body_params: Mapped[list] = mapped_column(JSON, default=list)
    query_params: Mapped[list] = mapped_column(JSON, default=list)
    timeout_seconds: Mapped[int] = mapped_column(Integer, default=30)
    # MCP servers only. cached_tools holds the last list_tools result so chat
    # requests never block on discovery; refreshed on save/test-connection.
    transport: Mapped[str] = mapped_column(String(20), default="streamable_http")
    cached_tools: Mapped[list] = mapped_column(JSON, default=list)
    tools_cached_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # Names of the cached tools the agent may call. None exposes every cached
    # tool; a list restricts the server to that subset.
    enabled_tools: Mapped[list | None] = mapped_column(JSON, nullable=True)
    # The full auth headers dict, encrypted at rest; never returned by the API.
    encrypted_headers: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    agent: Mapped[Agent] = relationship(back_populates="tools")


class WhatsAppChannel(Base):
    """A WhatsApp number linked by QR. A client can have several, each bound to
    an agent (the same agent may answer more than one)."""

    __tablename__ = "whatsapp_channels"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="RESTRICT"), index=True)
    status: Mapped[str] = mapped_column(String(30), default="disconnected")
    phone_number: Mapped[str | None] = mapped_column(String(80), nullable=True)
    display_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    # The operator's own name for this line; display_name is what the phone reports.
    label: Mapped[str | None] = mapped_column(String(80), nullable=True)
    encrypted_auth_state: Mapped[str | None] = mapped_column(Text, nullable=True)
    encrypted_qr: Mapped[str | None] = mapped_column(Text, nullable=True)
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    last_connected_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship(back_populates="whatsapp_channels")
    agent: Mapped[Agent] = relationship(back_populates="whatsapp_channels")
    conversations: Mapped[list["Conversation"]] = relationship(back_populates="whatsapp_channel")


class WhatsAppCloudChannel(Base):
    """Official WhatsApp Business Cloud API channel (Meta Graph API). A client
    can have several numbers, next to its QR lines, each bound to an agent.
    Credentials are provided manually (bring your own Meta app)."""

    __tablename__ = "whatsapp_cloud_channels"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="RESTRICT"), index=True)
    status: Mapped[str] = mapped_column(String(30), default="disconnected")
    phone_number: Mapped[str | None] = mapped_column(String(80), nullable=True)
    display_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    label: Mapped[str | None] = mapped_column(String(80), nullable=True)
    phone_number_id: Mapped[str] = mapped_column(String(80), default="", server_default="")
    waba_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    coexistence: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    coexistence_sync: Mapped[dict] = mapped_column(JSON, default=dict, server_default="{}")
    # Meta's view of the number: quality rating (GREEN, YELLOW, RED) and the
    # messaging limit tier (TIER_1K...). Read on refresh, kept current by the
    # phone_number_quality_update webhook.
    quality_rating: Mapped[str | None] = mapped_column(String(20), nullable=True)
    messaging_limit: Mapped[str | None] = mapped_column(String(30), nullable=True)
    encrypted_access_token: Mapped[str | None] = mapped_column(Text, nullable=True)
    encrypted_app_secret: Mapped[str | None] = mapped_column(Text, nullable=True)
    # Token the owner pastes into their Meta app's webhook config; it must be
    # re-displayable, so it is stored in plain text like portal_domain_token.
    webhook_verify_token: Mapped[str] = mapped_column(String(64), default=new_public_id, server_default="")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    last_connected_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship(back_populates="whatsapp_cloud_channels")
    agent: Mapped[Agent] = relationship(back_populates="whatsapp_cloud_channels")
    conversations: Mapped[list["Conversation"]] = relationship(back_populates="whatsapp_cloud_channel")


class CallAccount(Base):
    """An agency's account at a service phone calls go through: ElevenLabs
    (voice, speech recognition, turn taking) or a phone carrier (Twilio,
    Telnyx) whose numbers ring the agent. One per provider per agency, bring
    your own key; the secret is a JSON object encrypted like provider keys."""

    __tablename__ = "call_accounts"
    __table_args__ = (UniqueConstraint("agency_id", "provider", name="uq_call_accounts_agency_provider"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    provider: Mapped[str] = mapped_column(String(20))
    # Names the account in URLs a provider calls back, without revealing the row id.
    public_id: Mapped[str] = mapped_column(String(64), default=new_public_id, unique=True)
    encrypted_secret: Mapped[str] = mapped_column(Text)
    secret_hint: Mapped[str] = mapped_column(String(40), default="", server_default="")
    # ElevenLabs only: the workspace webhook that reports finished calls, and
    # the secret its requests are signed with.
    webhook_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    encrypted_webhook_secret: Mapped[str | None] = mapped_column(Text, nullable=True)
    # Where that webhook points. ElevenLabs cannot move a webhook, so a new
    # address (another domain, a new tunnel) gets a new one.
    webhook_url: Mapped[str | None] = mapped_column(String(500), nullable=True)
    # ElevenLabs only: the workspace secret its agents send when they call
    # back during a call (who is calling, a tool), and the hash it is checked
    # against. The value itself is only ever stored at ElevenLabs.
    tool_secret_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    tool_token_hash: Mapped[str | None] = mapped_column(String(64), nullable=True)
    enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)


class PhoneChannel(Base):
    """A phone number of the client that a voice agent answers. The number
    lives at the agency's carrier; ElevenLabs takes its calls with the agent's
    voice and calls OpenLivery back for who is calling and for its tools."""

    __tablename__ = "phone_channels"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="RESTRICT"), index=True)
    # Names the line in the URLs ElevenLabs calls during a call.
    public_id: Mapped[str] = mapped_column(String(64), default=new_public_id, unique=True)
    label: Mapped[str | None] = mapped_column(String(80), nullable=True)
    phone_number: Mapped[str] = mapped_column(String(32))
    provider: Mapped[str] = mapped_column(String(20))
    provider_number_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    elevenlabs_agent_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    elevenlabs_phone_number_id: Mapped[str | None] = mapped_column(String(80), nullable=True)
    # The line's tools at ElevenLabs, by name: {"id": ..., "hash": ...}, the
    # hash of what was last written so an unchanged tool is not written again.
    elevenlabs_tools: Mapped[dict] = mapped_column(JSON, default=dict, server_default="{}")
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True)
    status: Mapped[str] = mapped_column(String(30), default="disconnected")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    last_connected_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship()
    agent: Mapped[Agent] = relationship()


class PhoneCall(Base):
    """One call on a phone line and the conversation it became. Filled while
    the call runs and completed by the report ElevenLabs sends at hang-up."""

    __tablename__ = "phone_calls"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    conversation_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("conversations.id", ondelete="CASCADE"), unique=True)
    phone_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("phone_channels.id", ondelete="SET NULL"), nullable=True, index=True
    )
    # ElevenLabs' conversation id: the same on every turn of the call.
    external_call_id: Mapped[str] = mapped_column(String(80), unique=True)
    caller: Mapped[str | None] = mapped_column(String(32), nullable=True)
    started_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    ended_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    duration_seconds: Mapped[int | None] = mapped_column(Integer, nullable=True)
    # What ElevenLabs charged for the call, in its credits.
    # What the call cost in USD as ElevenLabs reports it: the voice's minutes plus the model.
    cost_usd: Mapped[float | None] = mapped_column(Numeric(12, 6), nullable=True)
    end_reason: Mapped[str | None] = mapped_column(String(180), nullable=True)
    summary: Mapped[str | None] = mapped_column(Text, nullable=True)


class TemplateWebhook(Base):
    """An address another system posts to so an approved template goes out on
    one WhatsApp API number. The number and the template are fixed here; the
    caller sends the phone and the values of the template's variables, and
    proves itself with a secret in the Authorization header: the address alone
    sends nothing."""

    __tablename__ = "template_webhooks"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    whatsapp_cloud_channel_id: Mapped[uuid.UUID] = mapped_column(
        ForeignKey("whatsapp_cloud_channels.id", ondelete="CASCADE"), index=True
    )
    name: Mapped[str] = mapped_column(String(120))
    # The caller presents the secret as a bearer; only its SHA-256 is kept,
    # with the last characters to tell one secret from the next in the UI.
    secret_hash: Mapped[str] = mapped_column(String(64))
    secret_hint: Mapped[str] = mapped_column(String(12))
    template_name: Mapped[str] = mapped_column(String(512))
    template_language: Mapped[str] = mapped_column(String(10))
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    last_used_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship()
    channel: Mapped[WhatsAppCloudChannel] = relationship()


class TemplateWebhookDelivery(Base):
    """A send the caller named with an idempotency key, kept so a retry of the
    same request answers with the first result instead of sending again."""

    __tablename__ = "template_webhook_deliveries"
    __table_args__ = (
        UniqueConstraint("webhook_id", "idempotency_key", name="uq_template_webhook_deliveries_key"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    webhook_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("template_webhooks.id", ondelete="CASCADE"), index=True)
    idempotency_key: Mapped[str] = mapped_column(String(120))
    # Plain ids: the row outlives nothing, and a deleted conversation should
    # not take the record of the send with it.
    conversation_id: Mapped[uuid.UUID] = mapped_column()
    message_id: Mapped[uuid.UUID] = mapped_column()
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class ConversationWebhook(Base):
    """Where a client's conversations are posted when they are resolved: one
    address of another system per client. ``services.conversation_record`` says
    what is sent."""

    __tablename__ = "conversation_webhooks"
    __table_args__ = (UniqueConstraint("client_id", name="uq_conversation_webhooks_client_id"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"))
    url: Mapped[str] = mapped_column(Text)
    # The headers the other system asks for to let the call in, as a dict,
    # encrypted at rest; never returned by the API. Null when it asks for none.
    encrypted_headers: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship()


class ConversationWebhookDelivery(Base):
    """One resolved conversation to post, queued in the transaction that
    resolved it. The body is built when it is sent, not stored here."""

    __tablename__ = "conversation_webhook_deliveries"

    # The receiver sees this id and it is the same on every retry.
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    webhook_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("conversation_webhooks.id", ondelete="CASCADE"), index=True)
    # A plain id: a conversation deleted before its turn is simply not sent.
    conversation_id: Mapped[uuid.UUID] = mapped_column()
    # pending | delivered | failed
    status: Mapped[str] = mapped_column(String(20), default="pending", server_default="pending")
    attempts: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    # When it is due; null once it was delivered or given up on.
    next_attempt_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)
    # The lease of the worker sending it now.
    claimed_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_attempt_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # What went wrong on the last attempt (timeout, unreachable, private,
    # unreadable or http_<status>); null when it was delivered.
    error: Mapped[str | None] = mapped_column(String(40), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    webhook: Mapped[ConversationWebhook] = relationship()


class WhatsAppCoexistenceEvent(Base):
    """Durable imports and media enrichment, deduplicated before acknowledgement."""

    __tablename__ = "whatsapp_coexistence_events"
    __table_args__ = (UniqueConstraint("channel_id", "event_key", name="uq_whatsapp_coexistence_event"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    channel_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("whatsapp_cloud_channels.id", ondelete="CASCADE"), index=True)
    event_key: Mapped[str] = mapped_column(String(64))
    field: Mapped[str] = mapped_column(String(40))
    payload: Mapped[dict] = mapped_column(JSON)
    cursor: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    attempts: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, index=True)
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    processed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)


class AgentQA(Base):
    __tablename__ = "agent_qa"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    question: Mapped[str] = mapped_column(Text)
    answer: Mapped[str] = mapped_column(Text)
    position: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    agent: Mapped[Agent] = relationship(back_populates="qa_pairs")


class KnowledgeDocument(Base):
    __tablename__ = "knowledge_documents"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    filename: Mapped[str] = mapped_column(String(255))
    file_data: Mapped[bytes] = mapped_column(LargeBinary)
    extracted_text: Mapped[str] = mapped_column(Text, default="")
    status: Mapped[str] = mapped_column(String(30), default="processed")
    error_message: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    agent: Mapped[Agent] = relationship(back_populates="documents")
    chunks: Mapped[list["KnowledgeChunk"]] = relationship(back_populates="document", cascade="all, delete-orphan")


class KnowledgeChunk(Base):
    __tablename__ = "knowledge_chunks"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    document_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("knowledge_documents.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    position: Mapped[int] = mapped_column(Integer, default=0)
    content: Mapped[str] = mapped_column(Text)
    # Embedding vector stored as a JSON array of floats (portable across any
    # Postgres; similarity is computed in Python). Swap to pgvector at scale.
    embedding: Mapped[list] = mapped_column(JSON, default=list)
    embedding_model: Mapped[str] = mapped_column(String(180), default="openai/text-embedding-3-small", server_default="openai/text-embedding-3-small")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    document: Mapped[KnowledgeDocument] = relationship(back_populates="chunks")


class AgentMediaAsset(Base):
    """A file the agent can send to a customer: a product photo, a catalog, a
    price list. Not knowledge: nothing here is read or indexed. The model sees
    only the name and the description of when to send it, and the bytes leave
    as a message attachment through the conversation's channel.

    Images are normalized on upload (resized, re-encoded) so one stored file is
    accepted by every channel. Bytes live in Postgres like KnowledgeDocument;
    the column is deferred so listing the library never loads them.
    """

    __tablename__ = "agent_media_assets"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(80))
    description: Mapped[str] = mapped_column(Text, default="", server_default="")
    kind: Mapped[str] = mapped_column(String(20))  # image | file
    mime: Mapped[str] = mapped_column(String(100))
    filename: Mapped[str] = mapped_column(String(255))
    size_bytes: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    data: Mapped[bytes] = mapped_column(LargeBinary, deferred=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    agent: Mapped[Agent] = relationship(back_populates="media_assets")


class UsageRecord(Base):
    __tablename__ = "usage_records"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("agents.id", ondelete="SET NULL"), nullable=True, index=True)
    provider: Mapped[str] = mapped_column(String(30))
    model: Mapped[str] = mapped_column(String(180))
    input_tokens: Mapped[int] = mapped_column(Integer, default=0)
    output_tokens: Mapped[int] = mapped_column(Integer, default=0)
    # What the reply cost in USD as the provider reported it; None before 0042
    # or when the provider gave no figure.
    cost_usd: Mapped[float | None] = mapped_column(Numeric(14, 8), nullable=True)
    # The reply behind the record (0043): which conversation and message, how
    # long the model took, who served it and what the tokens were made of.
    # Records from before carry none of it.
    conversation_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("conversations.id", ondelete="SET NULL"), nullable=True, index=True)
    message_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("messages.id", ondelete="SET NULL"), nullable=True)
    # Declared so the unit of work inserts the reply before the record that
    # points at it; nothing loads them eagerly.
    conversation: Mapped["Conversation | None"] = relationship(foreign_keys=[conversation_id], lazy="noload")
    message: Mapped["Message | None"] = relationship(foreign_keys=[message_id], lazy="noload")
    duration_ms: Mapped[int | None] = mapped_column(Integer, nullable=True)
    served_by: Mapped[str] = mapped_column(String(60), default="", server_default="")
    cached_tokens: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    reasoning_tokens: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    # What the call was for: "reply" (an answer to the contact, follow-ups
    # included) or "summary" (a conversation summary a person asked for).
    purpose: Mapped[str] = mapped_column(String(20), default="reply", server_default="reply")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, index=True)



class WidgetChannel(Base):
    """The embeddable web chat, as a channel of the client like the WhatsApp
    lines: one per client, answered by whichever agent of that client is
    assigned. ``public_id`` is what the embed snippet carries."""

    __tablename__ = "widget_channels"
    __table_args__ = (UniqueConstraint("client_id", name="uq_widget_channels_client_id"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="RESTRICT"), index=True)
    public_id: Mapped[str] = mapped_column(String(64), default=new_public_id, unique=True, index=True)
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    greeting: Mapped[str] = mapped_column(Text, default="", server_default="")
    color: Mapped[str] = mapped_column(String(20), default="", server_default="")
    position: Mapped[str] = mapped_column(String(10), default="right", server_default="right")
    # What the chat shows before the visitor writes and how it looks; the
    # shape is ``schemas.WidgetAppearance``.
    appearance: Mapped[dict] = mapped_column(JSON, default=dict, server_default="{}")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship(back_populates="widget_channel")
    agent: Mapped[Agent] = relationship(back_populates="widget_channels")
    conversations: Mapped[list["Conversation"]] = relationship(back_populates="widget_channel")

class Contact(Base):
    """A person the business talks to, one per client and phone number.

    Created the first time a number writes in, or by hand from the portal.
    A contact can have many conversations over time, one per case.
    """

    __tablename__ = "contacts"
    __table_args__ = (
        Index("uq_contacts_client_phone", "client_id", "phone", unique=True, postgresql_where=text("phone IS NOT NULL")),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(180), default="")
    whatsapp_contact_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    whatsapp_contact_updated_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # Digits only, as WhatsApp reports it. None for people without a number.
    phone: Mapped[str | None] = mapped_column(String(40), nullable=True)
    email: Mapped[str | None] = mapped_column(String(255), nullable=True)
    notes: Mapped[str] = mapped_column(Text, default="")
    # Values of the client's custom contact fields, keyed by field key. The
    # built-in details (name, phone, email) stay in their own columns.
    attributes: Mapped[dict] = mapped_column(JSON, default=dict, server_default="{}")
    # A blocked contact talks to a wall: their messages are stored but nobody
    # answers, nothing rings, and their conversations leave the inboxes.
    blocked_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # A hard block: the WhatsApp API numbers on which the person is also on
    # WhatsApp's own block list, as [{"channel_id", "user"}], so it can be
    # lifted from the same numbers. Null while the block is only internal.
    whatsapp_blocks: Mapped[list | None] = mapped_column(JSON(none_as_null=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    conversations: Mapped[list["Conversation"]] = relationship(back_populates="contact", passive_deletes=True)
    # Labels people put on the contact by hand from the portal. Nothing sets
    # them automatically: not the import, not an inbound message.
    tags: Mapped[list["ContactTag"]] = relationship(
        secondary="contact_tag_links", order_by="ContactTag.name", passive_deletes=True
    )


# Colors a tag can be given without picking one: rotated so neighbours differ.
# Any #rrggbb is accepted; these are the presets the palette offers.
TAG_COLORS = (
    "#6b7280", "#3b82f6", "#22c55e", "#f59e0b", "#ef4444", "#8b5cf6", "#ec4899", "#14b8a6",
    "#f97316", "#84cc16", "#06b6d4", "#6366f1", "#a855f7", "#f43f5e", "#0ea5e9", "#10b981",
)
TAG_COLOR_PATTERN = r"^#[0-9a-f]{6}$"


class ContactField(Base):
    """A custom detail a client keeps on its contacts, defined once per client
    and shared by every agent and the portal. ``key`` is the identifier the
    model and the API use (``snake_case``); ``label`` is what people see;
    ``description`` tells the agent what the value is and when it applies."""

    __tablename__ = "contact_fields"
    __table_args__ = (UniqueConstraint("client_id", "key", name="uq_contact_fields_key"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    key: Mapped[str] = mapped_column(String(60))
    label: Mapped[str] = mapped_column(String(80))
    # text, number, email or phone: what the agent validates before saving.
    kind: Mapped[str] = mapped_column(String(20), default="text", server_default="text")
    description: Mapped[str] = mapped_column(Text, default="")
    position: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped[Client] = relationship(back_populates="contact_fields")


class ContactTag(Base):
    """A label a client defines for its contacts (VIP, priority, ...)."""

    __tablename__ = "contact_tags"
    __table_args__ = (
        Index("uq_contact_tags_client_name", "client_id", text("lower(name)"), unique=True),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(40))
    # A #rrggbb color, lowercase. Before 0041 it was a palette name.
    color: Mapped[str] = mapped_column(String(20), default="#6b7280", server_default="#6b7280")
    # When set, a new conversation from a contact carrying this tag starts in
    # human hands on that team, before any AI reply and ahead of the agent's
    # escalation rules. Cleared when the team is deleted.
    route_team_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("teams.id", ondelete="SET NULL"), nullable=True, index=True)
    # Or straight to one person; a tag carries at most one of the two.
    route_assignee_id: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("portal_users.id", ondelete="SET NULL"), nullable=True, index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    route_team: Mapped["Team | None"] = relationship()
    route_assignee: Mapped["PortalUser | None"] = relationship()


class ContactTagLink(Base):
    __tablename__ = "contact_tag_links"

    contact_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("contacts.id", ondelete="CASCADE"), primary_key=True)
    tag_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("contact_tags.id", ondelete="CASCADE"), primary_key=True, index=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class Conversation(Base):
    """One case with a contact: it opens with their first message and ends
    when resolved. The next message after that opens a new conversation, so
    a chat id may appear here many times."""

    __tablename__ = "conversations"
    __table_args__ = (
        Index("ix_conversations_whatsapp_chat", "whatsapp_channel_id", "external_chat_id"),
        Index("ix_conversations_whatsapp_cloud_chat", "whatsapp_cloud_channel_id", "external_chat_id"),
        Index("ix_conversations_social_chat", "social_channel_id", "external_chat_id"),
        Index("ix_conversations_created_at", "created_at"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    title: Mapped[str] = mapped_column(String(240), default="New conversation")
    mode: Mapped[str] = mapped_column(String(30), default="ai")
    channel: Mapped[str] = mapped_column(String(40), default="playground")
    social_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("social_channels.id", ondelete="SET NULL"), nullable=True, index=True
    )
    social_last_inbound_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    social_reply_due_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)
    social_reply_claimed_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    social_thread_owned: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    social_pending_escalation: Mapped[dict | None] = mapped_column(JSON(none_as_null=True), nullable=True)
    # How the person reached the business, when the channel says so: the
    # referral WhatsApp attaches to a message that started from an ad
    # (source_type, source_id, source_url, headline, body, media_type,
    # ctwa_clid). Set once per case, on the first message that carries it.
    acquisition: Mapped[dict | None] = mapped_column(JSON(none_as_null=True), nullable=True)
    # Removing a line keeps its conversations as history.
    whatsapp_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("whatsapp_channels.id", ondelete="SET NULL"), nullable=True, index=True
    )
    whatsapp_cloud_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("whatsapp_cloud_channels.id", ondelete="SET NULL"), nullable=True, index=True
    )
    widget_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("widget_channels.id", ondelete="CASCADE"), nullable=True, index=True
    )
    phone_channel_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("phone_channels.id", ondelete="SET NULL"), nullable=True, index=True
    )
    external_chat_id: Mapped[str | None] = mapped_column(String(255), nullable=True)
    contact_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    contact_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("contacts.id", ondelete="SET NULL"), nullable=True, index=True
    )
    operator_read_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # Where the case stands, independent of who answers (``mode``): open |
    # resolved. A contact writing to a resolved conversation reopens it.
    status: Mapped[str] = mapped_column(String(20), default="open", server_default="open")
    status_changed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    resolved_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # Archived conversations leave the inboxes but keep their history and
    # still count in reports. Only archived conversations can be deleted.
    archived_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)
    # First reply of any kind (AI or person) after the conversation opened.
    first_reply_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # When a person last took the conversation over from the AI.
    phone_pause_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)
    phone_resume_claimed_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # The inactivity follow-up clock. ``anchor`` is the agent reply the delays
    # count from, ``due`` when the next step fires, ``step`` how many already
    # ran, and ``claimed_until`` the lease of the worker running one now.
    follow_up_anchor_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    follow_up_due_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True, index=True)
    follow_up_step: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    follow_up_claimed_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # A resolution waiting for ``follow_up_due_at``: the agent settled the case
    # or sent its closing message, and the case ends once that message had
    # time to go out, unless the contact writes first.
    pending_resolution: Mapped[dict | None] = mapped_column(JSON(none_as_null=True), nullable=True)
    # A summary a person asked for (services.summary), for the team only and
    # never sent to the contact. ``summary_message_count`` is how many
    # exchanged messages it covered, so it is regenerated only once more arrive.
    summary: Mapped[str | None] = mapped_column(Text, nullable=True)
    summary_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    summary_message_count: Mapped[int | None] = mapped_column(Integer, nullable=True)
    # Who asked for the stored summary: the portal person's name or e-mail.
    summary_by: Mapped[str | None] = mapped_column(String(160), nullable=True)
    taken_over_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # The portal user handling this conversation, when a person is. Cleared
    # when it goes back to the AI or is released for someone else to take.
    assignee_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("portal_users.id", ondelete="SET NULL"), nullable=True, index=True
    )
    assigned_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    # The tray this conversation sits in, set by a person or by the AI when it
    # escalates. Independent of assignee: a conversation can wait in a team
    # with nobody assigned yet.
    team_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("teams.id", ondelete="SET NULL"), nullable=True, index=True
    )
    # Set by an inbound message, cleared by the next reply: how long the
    # contact has been waiting for an answer.
    waiting_since: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    agent: Mapped[Agent] = relationship(back_populates="conversations")
    contact: Mapped[Contact | None] = relationship(back_populates="conversations")
    assignee: Mapped["PortalUser | None"] = relationship(foreign_keys=[assignee_id])
    team: Mapped["Team | None"] = relationship(foreign_keys=[team_id])

    @property
    def team_name(self) -> str | None:
        return self.team.name if self.team else None
    whatsapp_channel: Mapped[WhatsAppChannel | None] = relationship(back_populates="conversations")
    whatsapp_cloud_channel: Mapped[WhatsAppCloudChannel | None] = relationship(back_populates="conversations")
    widget_channel: Mapped["WidgetChannel | None"] = relationship(back_populates="conversations")
    social_channel: Mapped["SocialChannel | None"] = relationship()
    phone_channel: Mapped["PhoneChannel | None"] = relationship()
    phone_call: Mapped["PhoneCall | None"] = relationship(uselist=False, viewonly=True)
    messages: Mapped[list["Message"]] = relationship(back_populates="conversation", cascade="all, delete-orphan", order_by="Message.created_at")

    @property
    def account_label(self) -> str | None:
        """Which of the client's accounts this conversation runs on, for the
        inbox: the line's own name, or a short fallback when the client has
        more than one on this channel. List endpoints precompute it in batch
        with ``channel_accounts.annotate``."""
        if "_account_label" in self.__dict__:
            return self.__dict__["_account_label"]
        from .services.channel_accounts import account_label
        return account_label(object_session(self), self)

    def _reply_policy(self) -> dict:
        if self.channel == "whatsapp_cloud" and self.whatsapp_cloud_channel and self.whatsapp_cloud_channel.coexistence:
            from .services.whatsapp_coexistence import window_fields
            return window_fields(self)
        from .services.social_policy import SOCIAL_PROVIDERS, window_fields
        if self.channel in SOCIAL_PROVIDERS:
            return window_fields(self)
        return {}

    @property
    def reply_window_open(self) -> bool:
        return self._reply_policy().get("reply_window_open", True)

    @property
    def reply_window_until(self):
        return self._reply_policy().get("reply_window_until")

    @property
    def human_reply_window_open(self) -> bool:
        return self._reply_policy().get("human_reply_window_open", True)

    @property
    def human_reply_window_until(self):
        return self._reply_policy().get("human_reply_window_until")

    @property
    def reply_block_reason(self):
        return self._reply_policy().get("reply_block_reason")

    @property
    def channel_capabilities(self):
        return self._reply_policy().get("channel_capabilities")


class Message(Base):
    __tablename__ = "messages"
    __table_args__ = (
        UniqueConstraint("conversation_id", "external_message_id", name="uq_messages_conversation_external"),
    )

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    conversation_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("conversations.id", ondelete="CASCADE"), index=True)
    role: Mapped[str] = mapped_column(String(30))
    # message: exchanged with the contact. activity: something that happened
    # to the conversation (resolved, reopened, taken over), shown in the
    # thread but never sent out nor fed to the model. See ``activity``.
    kind: Mapped[str] = mapped_column(String(20), default="message", server_default="message")
    is_historical: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    # For kind=activity: {"event": "resolved" | "reopened" | "reopened_by_contact"
    # | "taken_over" | "returned_to_ai"}. ``sender_name`` carries who did it
    # and ``content`` an English sentence for clients that do not know the event.
    activity: Mapped[dict | None] = mapped_column(JSON, nullable=True)
    content: Mapped[str] = mapped_column(Text)
    # What the LLM sees for this message when it differs from the displayed
    # content (e.g. an image description or audio transcript for a media
    # message whose visible content is just the caption).
    llm_content: Mapped[str | None] = mapped_column(Text, nullable=True)
    sources: Mapped[list] = mapped_column(JSON, default=list)
    # Tool usage behind an assistant reply: [{name, arguments, result_preview, is_error}].
    tool_calls: Mapped[list | None] = mapped_column(JSON, nullable=True)
    sender_type: Mapped[str] = mapped_column(String(30), default="visitor")
    sender_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    # The portal user who wrote a human reply, when known. sender_name stays
    # as the display text; this is the link reports count on.
    portal_user_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("portal_users.id", ondelete="SET NULL"), nullable=True
    )
    external_message_id: Mapped[str | None] = mapped_column(String(1024), nullable=True, index=True)
    # For outbound messages on the WhatsApp Cloud API: sent | delivered |
    # read | failed, as Meta's receipts report it. None until the first one.
    delivery_status: Mapped[str | None] = mapped_column(String(20), nullable=True)
    delivery_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    # The business's emoji reaction to this (visitor) message, mirrored in the
    # portal so operators see the same gesture the customer saw on WhatsApp.
    reaction: Mapped[str | None] = mapped_column(String(16), nullable=True)
    # The customer's emoji reaction to this message, as reported by WhatsApp.
    incoming_reaction: Mapped[str | None] = mapped_column(String(16), nullable=True)
    # The buttons a template message carried, as ``[{"type", "text"}]``, so the
    # portal shows the message the way the customer saw it.
    buttons: Mapped[list | None] = mapped_column(JSON, nullable=True)
    # Set when this reply quotes a specific earlier message (swipe-to-reply).
    quoted_message_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("messages.id", ondelete="SET NULL"), nullable=True
    )
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    conversation: Mapped[Conversation] = relationship(back_populates="messages")
    attachments: Mapped[list["MessageAttachment"]] = relationship(
        back_populates="message", cascade="all, delete-orphan", order_by="MessageAttachment.created_at"
    )


class MessageAttachment(Base):
    """Original media file behind a chat message (image, voice note, document).

    Bytes live in Postgres like KnowledgeDocument/Agency.logo_data; the LLM
    never reads this table — it gets the text resolved into Message.llm_content.
    """

    __tablename__ = "message_attachments"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    message_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("messages.id", ondelete="CASCADE"), index=True)
    kind: Mapped[str] = mapped_column(String(20))  # image | audio | file
    mime: Mapped[str] = mapped_column(String(100))
    filename: Mapped[str | None] = mapped_column(String(255), nullable=True)
    size_bytes: Mapped[int] = mapped_column(Integer, default=0)
    data: Mapped[bytes] = mapped_column(LargeBinary, deferred=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    message: Mapped[Message] = relationship(back_populates="attachments")

class PortalUser(Base):
    """A person at the client's business who can answer from the portal.

    Before this table a portal had a single e-mail and password shared by
    everyone at the business. That is workable in a browser and breaks down with
    push: you cannot tell which phone to notify, who replied, or revoke one
    employee. Since 0021 this is the only portal login; the migration carried
    every legacy credential over, so nobody's password stopped working.
    """

    __tablename__ = "portal_users"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(160), default="")
    email: Mapped[str] = mapped_column(String(320), index=True)
    password_hash: Mapped[str] = mapped_column(String(255))
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    # admin | agent. What each role may do is the permission set in
    # app.portal_permissions; the API checks permission keys, never the role
    # name, so a role can grow or a new one can be added without touching the
    # routes. New people start as agents; everyone from before 0041 is an admin.
    role: Mapped[str] = mapped_column(String(20), default="agent", server_default="agent")
    # online | away: whether routing may hand this person new conversations.
    # Deliberately manual; last_seen_at records real activity beside it.
    availability: Mapped[str] = mapped_column(String(10), default="online", server_default="online")
    last_seen_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped["Client"] = relationship(back_populates="portal_users")
    devices: Mapped[list["PushDevice"]] = relationship(back_populates="portal_user", cascade="all, delete-orphan")
    team_memberships: Mapped[list["TeamMember"]] = relationship(back_populates="portal_user", cascade="all, delete-orphan")

    __table_args__ = (UniqueConstraint("client_id", "email", name="uq_portal_users_client_email"),)


class CannedResponse(Base):
    """A saved reply the portal composer inserts through /shortcut.

    Placeholders such as ``{contact_name}`` are filled by the portal when
    the reply is inserted, so the operator can still edit before sending.
    """

    __tablename__ = "canned_responses"
    __table_args__ = (UniqueConstraint("client_id", "shortcut", name="uq_canned_responses_client_shortcut"),)

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    shortcut: Mapped[str] = mapped_column(String(60))
    content: Mapped[str] = mapped_column(String(4000))
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)


class Team(Base):
    """A named tray of people (sales, support, urgent) a conversation can be
    routed to, by a person or by the AI when it escalates.

    ``strategy`` decides who gets the next unassigned conversation:
    ``round_robin`` picks the member who has waited longest since their last
    assignment, ``least_busy`` the one holding the fewest open human
    conversations. ``channels`` optionally marks which channels default into
    this tray when an escalation names no team.
    """

    __tablename__ = "teams"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    name: Mapped[str] = mapped_column(String(120))
    description: Mapped[str] = mapped_column(String(500), default="")
    strategy: Mapped[str] = mapped_column(String(20), default="round_robin")
    channels: Mapped[list] = mapped_column(JSON, default=list)
    is_default: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    client: Mapped["Client"] = relationship(back_populates="teams")
    members: Mapped[list["TeamMember"]] = relationship(
        back_populates="team", cascade="all, delete-orphan", order_by="TeamMember.created_at"
    )

    __table_args__ = (UniqueConstraint("client_id", "name", name="uq_teams_client_name"),)


class EscalationRule(Base):
    """A business decision about where the AI sends a conversation: WHEN is a
    condition in natural language the model evaluates contextually, WHERE is a
    hard reference to a team or a person - never guessed from prose. Rules are
    ordered; the built-in triggers (frustration, explicit request for a human)
    exist without any rule and land in the default tray."""

    __tablename__ = "escalation_rules"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"), index=True)
    position: Mapped[int] = mapped_column(Integer, default=0)
    condition: Mapped[str] = mapped_column(Text, default="")
    team_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("teams.id", ondelete="SET NULL"), nullable=True
    )
    assignee_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("portal_users.id", ondelete="SET NULL"), nullable=True
    )
    is_active: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    agent: Mapped["Agent"] = relationship()
    team: Mapped["Team | None"] = relationship()
    assignee: Mapped["PortalUser | None"] = relationship()


class TeamMember(Base):
    """Membership of a portal user in a team. ``last_assigned_at`` is the
    round-robin state: the eligible member with the oldest value receives the
    next conversation, so absences never distort the rotation. ``weight`` is
    reserved for proportional distribution."""

    __tablename__ = "team_members"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    team_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("teams.id", ondelete="CASCADE"), index=True)
    portal_user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("portal_users.id", ondelete="CASCADE"), index=True)
    weight: Mapped[int] = mapped_column(Integer, default=1)
    last_assigned_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)

    team: Mapped["Team"] = relationship(back_populates="members")
    portal_user: Mapped["PortalUser"] = relationship(back_populates="team_memberships")

    __table_args__ = (UniqueConstraint("team_id", "portal_user_id", name="uq_team_members_team_user"),)


class PushDevice(Base):
    """A phone that asked to be told when a conversation needs a person.

    The registry is deliberately provider-agnostic: ``token`` is whatever the
    configured notification provider needs to reach this install (a device
    token, a subscription id, a topic), and ``provider`` records which one
    issued it so a server that changes providers ignores stale rows instead of
    sending them somewhere meaningless.

    The token is unique, so re-registering the same install updates the row
    rather than accumulating duplicates. Rows die with their user or client.
    """

    __tablename__ = "push_devices"

    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    portal_user_id: Mapped[uuid.UUID | None] = mapped_column(
        ForeignKey("portal_users.id", ondelete="CASCADE"), nullable=True, index=True
    )
    # Text, not a bounded string: a browser subscription (endpoint plus two
    # keys) is longer than any native token.
    token: Mapped[str] = mapped_column(Text, unique=True, index=True)
    provider: Mapped[str] = mapped_column(String(40), default="")
    platform: Mapped[str] = mapped_column(String(20), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    last_seen_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)

    portal_user: Mapped["PortalUser | None"] = relationship(back_populates="devices")


class SocialChannel(Base):
    """A professional Instagram account or Messenger Page assigned to a client.
    A client can have several of each provider; an account belongs to one
    client at a time."""

    __tablename__ = "social_channels"
    __table_args__ = (
        Index("uq_social_channels_account", "provider", "external_account_id", unique=True,
              postgresql_where=text("external_account_id <> '' AND encrypted_access_token IS NOT NULL")),
    )
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="RESTRICT"), index=True)
    provider: Mapped[str] = mapped_column(String(30))
    app_id: Mapped[str | None] = mapped_column(String(128), nullable=True)
    external_account_id: Mapped[str] = mapped_column(String(128), default="", server_default="")
    display_name: Mapped[str | None] = mapped_column(String(180), nullable=True)
    username: Mapped[str | None] = mapped_column(String(180), nullable=True)
    label: Mapped[str | None] = mapped_column(String(80), nullable=True)
    encrypted_access_token: Mapped[str | None] = mapped_column(Text, nullable=True)
    encrypted_app_secret: Mapped[str | None] = mapped_column(Text, nullable=True)
    token_expires_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    token_refreshed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    token_refresh_attempted_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    connection_source: Mapped[str] = mapped_column(String(30), default="manual", server_default="manual")
    status: Mapped[str] = mapped_column(String(30), default="disconnected", server_default="disconnected")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    is_enabled: Mapped[bool] = mapped_column(Boolean, default=True, server_default="true")
    human_agent_enabled: Mapped[bool] = mapped_column(Boolean, default=False, server_default="false")
    webhook_verify_token: Mapped[str] = mapped_column(String(64), default=new_public_id)
    granted_scopes: Mapped[list] = mapped_column(JSON, default=list, server_default="[]")
    last_connected_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)
    agent: Mapped[Agent] = relationship()
    client: Mapped[Client] = relationship(back_populates="social_channels")


class SocialOAuthState(Base):
    """Short-lived, user-bound authorization state; credentials stay encrypted."""

    __tablename__ = "social_oauth_states"
    id: Mapped[str] = mapped_column(String(64), primary_key=True)
    agency_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agencies.id", ondelete="CASCADE"), index=True)
    user_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("users.id", ondelete="CASCADE"), index=True)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    agent_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("agents.id", ondelete="CASCADE"))
    provider: Mapped[str] = mapped_column(String(30))
    redirect_uri: Mapped[str] = mapped_column(Text)
    next_url: Mapped[str] = mapped_column(Text)
    encrypted_payload: Mapped[str | None] = mapped_column(Text, nullable=True)
    expires_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), index=True)
    used_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)


class ContactIdentity(Base):
    """An external person's identity scoped to the receiving account."""

    __tablename__ = "contact_identities"
    __table_args__ = (
        UniqueConstraint("client_id", "provider", "external_account_id", "external_user_id", name="uq_contact_identity"),
    )
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    client_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("clients.id", ondelete="CASCADE"), index=True)
    contact_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("contacts.id", ondelete="CASCADE"), index=True)
    provider: Mapped[str] = mapped_column(String(30))
    external_account_id: Mapped[str] = mapped_column(String(128), default="", server_default="")
    external_user_id: Mapped[str] = mapped_column(String(255))
    username: Mapped[str | None] = mapped_column(String(180), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    contact: Mapped[Contact] = relationship()


class SocialWebhookEvent(Base):
    """Durable, account-scoped webhook inbox. One row survives provider retries."""

    __tablename__ = "social_webhook_events"
    __table_args__ = (
        UniqueConstraint("channel_id", "external_event_id", name="uq_social_webhook_event"),
        Index("uq_social_event_processing", "channel_id", unique=True, postgresql_where=text("status = 'processing'")),
    )
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    channel_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("social_channels.id", ondelete="CASCADE"), index=True)
    external_event_id: Mapped[str] = mapped_column(String(512))
    payload: Mapped[dict] = mapped_column(JSON)
    status: Mapped[str] = mapped_column(String(30), default="pending", server_default="pending", index=True)
    attempts: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, index=True)
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    processed_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class SocialOutbox(Base):
    """One deliverable part of a stored message, with an explicit send outcome."""

    __tablename__ = "social_outbox"
    __table_args__ = (UniqueConstraint("message_id", "part", name="uq_social_outbox_part"),)
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    channel_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("social_channels.id", ondelete="CASCADE"), index=True)
    conversation_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("conversations.id", ondelete="CASCADE"), index=True)
    message_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("messages.id", ondelete="CASCADE"), index=True)
    part: Mapped[int] = mapped_column(Integer, default=0)
    payload: Mapped[dict] = mapped_column(JSON)
    status: Mapped[str] = mapped_column(String(30), default="pending", server_default="pending", index=True)
    external_message_id: Mapped[str | None] = mapped_column(String(1024), nullable=True, index=True)
    receipt_status: Mapped[str | None] = mapped_column(String(30), nullable=True)
    attempts: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    available_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, index=True)
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    sent_at: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)


class SocialHistoryImport(Base):
    """A resumable, bounded import of messages predating the connection."""

    __tablename__ = "social_history_imports"
    __table_args__ = (Index("uq_social_history_active", "channel_id", unique=True,
        postgresql_where=text("status IN ('pending', 'processing')")),)
    id: Mapped[uuid.UUID] = mapped_column(primary_key=True, default=new_uuid)
    channel_id: Mapped[uuid.UUID] = mapped_column(ForeignKey("social_channels.id", ondelete="CASCADE"), index=True)
    requested_by: Mapped[uuid.UUID | None] = mapped_column(ForeignKey("users.id", ondelete="SET NULL"), nullable=True)
    status: Mapped[str] = mapped_column(String(30), default="pending", server_default="pending")
    cursor: Mapped[str | None] = mapped_column(Text, nullable=True)
    cutoff_at: Mapped[datetime] = mapped_column(DateTime(timezone=True))
    conversations_count: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    messages_count: Mapped[int] = mapped_column(Integer, default=0, server_default="0")
    max_conversations: Mapped[int] = mapped_column(Integer, default=20, server_default="20")
    last_error: Mapped[str | None] = mapped_column(Text, nullable=True)
    locked_until: Mapped[datetime | None] = mapped_column(DateTime(timezone=True), nullable=True)
    created_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc)
    updated_at: Mapped[datetime] = mapped_column(DateTime(timezone=True), default=now_utc, onupdate=now_utc)
