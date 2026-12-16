export type User = {
  id: string;
  name: string;
  email: string;
  role: string;
  agency: Agency;
};

export type Agency = { id: string; name: string; slug: string; brand_color: string; logo_url: string | null; ios_app_url?: string | null; android_app_url?: string | null };

// "chat" answers messages; "voice" answers phone calls. Fixed when the agent is created.
export type AgentKind = "chat" | "voice";
export type AgentSummary = { id: string; name: string; is_active: boolean; kind?: AgentKind };

export type IndustryLabel = { en: string; es: string };
export type BusinessType = { code: string; label: IndustryLabel };
export type Industry = { code: string; label: IndustryLabel; types: BusinessType[] };

export type Client = {
  id: string;
  name: string;
  industry: string;
  business_type: string;
  business_custom: string;
  timezone: string;
  is_active: boolean;
  portal_slug: string;
  portal_enabled: boolean;
  portal_title: string;
  portal_domain: string | null;
  portal_domain_verified: boolean;
  logo_url: string | null;
  agents: AgentSummary[];
  created_at: string;
  updated_at: string;
};

export type PortalRole = "admin" | "agent";
export type PortalUser = {
  id: string;
  name: string;
  email: string;
  role: PortalRole;
  is_active: boolean;
  devices: number;
  created_at: string;
};

export type ClientDomain = {
  domain: string | null;
  verified: boolean;
  txt_host: string | null;
  txt_value: string | null;
  cname_target: string | null;
};

export type Agent = {
  id: string;
  client_id: string;
  provider: string;
  name: string;
  instructions: string;
  personality: string;
  brief_summary: string;
  brief_products: string;
  brief_audience: string;
  brief_policies: string;
  brief_dos: string;
  brief_donts: string;
  model: string;
  prompt_language: "en" | "es";
  temperature: number;
  max_tokens: number;
  memory_limit: number;
  phone_handover_minutes: number;
  reply_delay_min_seconds: number;
  reply_delay_max_seconds: number;
  image_enabled: boolean;
  image_model: string;
  audio_enabled: boolean;
  audio_model: string;
  embedding_model: string;
  is_active: boolean;
  // On duty only inside these slots when enabled; times are "HH:MM" in the
  // client's timezone and the day is 0 (Monday) to 6 (Sunday).
  schedule_enabled: boolean;
  schedule_slots: ScheduleSlot[];
  kind: AgentKind;
  voice_id: string;
  voice_name: string;
  greeting: string; transfer_number: string | null; transfer_when: string;
  client: Client;
  created_at: string;
  updated_at: string;
};

export type ScheduleSlot = { day: number; start: string; end: string };

export type Provider = {
  provider: string;
  label: string;
  configured: boolean;
  // "agency": a key of the agency's own; "deployment": one the deployment lends; "none": no key.
  source?: "agency" | "deployment" | "none";
  // Whether the agency holds a key of its own, and whether it is in use; a
  // paused key is stored and not enabled, and `source` says what answers.
  stored?: boolean;
  enabled?: boolean;
  api_key_masked: string;
};

export type ProviderTest = { ok: boolean; message: string; models: string[] };

// Phone calls: the agency's accounts (ElevenLabs and its carriers) and the
// lines its clients' agents answer.
export type CallProvider = "elevenlabs" | "twilio" | "telnyx";
export type CallAccount = { provider: CallProvider; configured: boolean; stored: boolean; source: "agency" | "deployment" | "none"; secret_hint: string; last_error: string | null };
export type PhoneModel = { id: string; label: string; realtime: boolean };
export type PhoneVoice = { voice_id: string; name: string; accent: string; gender: string; description: string; preview_url: string | null };
export type CarrierNumber = { id: string; phone_number: string; name: string };
export type PhoneLine = {
  id: string; client_id: string; agent_id: string; label: string | null; phone_number: string;
  provider: "twilio" | "telnyx"; provider_number_id: string | null;
  status: "connected" | "disconnected" | "error"; is_enabled: boolean; last_error: string | null;
  last_connected_at: string | null; created_at: string; updated_at: string;
};
// What a phone conversation adds: the call it was, once ElevenLabs reports it.
export type PhoneCallInfo = { caller: string | null; started_at: string; ended_at: string | null; duration_seconds: number | null; cost_usd: number | null; summary: string | null };

// A file the agent can send to a customer (product photo, catalog). Not
// knowledge: only the name and the note on when to send it reach the model.
export type MediaAsset = {
  id: string;
  name: string;
  description: string;
  kind: "image" | "file";
  mime: string;
  filename: string;
  size_bytes: number;
  created_at: string;
};

export type KnowledgeDocument = {
  id: string;
  filename: string;
  status: "processed" | "error" | "pending";
  error_message: string | null;
  character_count: number;
  created_at: string;
  // Embedding model of the stored chunks; null when nothing is indexed.
  indexed_model: string | null;
  chunk_count: number;
};
export type EmbeddingModelInfo = { id: string; provider: string; label: string; context_window: number; input_price_per_1k: number; note: string };

export type QAPair = { id: string; question: string; answer: string };

export type ToolParam = { name: string; type: "string" | "number" | "integer" | "boolean"; description: string; required: boolean };
export type McpCachedTool = { name: string; description: string; input_schema?: Record<string, unknown>; read_only?: boolean; destructive?: boolean };
export type AgentTool = {
  id: string;
  agent_id: string;
  type: "http" | "mcp";
  name: string;
  description: string;
  enabled: boolean;
  url: string;
  http_method: string;
  prompt_instructions: string;
  body_params: ToolParam[];
  query_params: ToolParam[];
  timeout_seconds: number;
  transport: "sse" | "streamable_http";
  cached_tools: McpCachedTool[];
  tools_cached_at: string | null;
  // null: every cached tool is exposed; a list restricts the server to it.
  enabled_tools: string[] | null;
  has_headers: boolean;
  created_at: string;
  updated_at: string;
};
export type ToolCallMeta = { name: string; arguments: Record<string, unknown>; result_preview: string; is_error: boolean };

export type Source = { id: string; filename: string; excerpt: string };
export type Attachment = { id: string; kind: "image" | "audio" | "video" | "file"; mime: string; filename: string | null; size_bytes: number };
export type MessageButton = { type: string; text: string };
export type Message = { id: string; role: "user" | "assistant" | "system"; kind?: "message" | "activity"; delivery_status?: "pending" | "sent" | "delivered" | "read" | "failed" | "unknown" | null; delivery_error?: string | null; activity?: { event: string; hours?: number | string; assignee?: string; from?: string; team?: string; target?: string; reason?: string; tag?: string; tools?: string } | null; content: string; sources: Source[]; tool_calls?: ToolCallMeta[] | null; sender_type: "visitor" | "ai" | "human"; sender_name: string | null; reaction?: string | null; incoming_reaction?: string | null; quoted_message_id?: string | null; buttons?: MessageButton[] | null; created_at: string; attachments?: Attachment[] };

export type ConversationInbox = {
  id: string;
  agent_id: string;
  agent_name: string;
  client_id: string;
  title: string;
  contact_name: string | null;
  channel: string;
  account_label?: string | null;
  mode: "ai" | "human";
  preview: string;
  unread: boolean;
  unread_count: number;
  updated_at: string;
  last_inbound_at?: string | null;
};
export type PortalMember = { id: string; name: string; email: string; availability: "online" | "away" };
export type TeamMember = { id: string; name: string; email: string; availability: "online" | "away" };
export type Team = {
  id: string;
  name: string;
  description: string;
  strategy: "round_robin" | "least_busy";
  channels: string[];
  is_default: boolean;
  members: TeamMember[];
  open_count: number;
  unassigned_count: number;
};
export type ConversationAcquisition = {
  source_type?: string;
  source_id?: string;
  source_url?: string;
  headline?: string;
  body?: string;
  media_type?: string;
  ctwa_clid?: string;
};
export type Conversation = {
  id: string;
  phone_call?: PhoneCallInfo | null;
  client_id: string;
  agent_id: string;
  title: string;
  mode: "ai" | "human";
  status?: "open" | "resolved";
  resolved_at?: string | null;
  archived_at?: string | null;
  first_reply_at?: string | null;
  taken_over_at?: string | null;
  phone_pause_until?: string | null;
  waiting_since?: string | null;
  assignee_id?: string | null;
  assignee_name?: string | null;
  team_id?: string | null;
  team_name?: string | null;
  reply_window_until?: string | null;
  reply_window_open?: boolean;
  human_reply_window_open?: boolean;
  human_reply_window_until?: string | null;
  reply_block_reason?: string | null;
  acquisition?: ConversationAcquisition | null;
  social_channel_id?: string | null;
  account_label?: string | null;
  channel_capabilities?: ChannelCapabilities;
  channel: string;
  external_chat_id: string | null;
  contact_name: string | null;
  contact_email?: string | null;
  contact_id?: string | null;
  created_at: string;
  updated_at: string;
  last_inbound_at?: string | null;
  preview?: string;
  unread?: boolean;
  unread_count?: number;
  messages?: Message[];
};

export type WhatsAppChannel = {
  id: string;
  client_id: string;
  agent_id: string;
  status: "disconnected" | "connecting" | "qr" | "connected" | "reconnecting" | "error";
  phone_number: string | null;
  display_name: string | null;
  label: string | null;
  qr_code: string | null;
  last_error: string | null;
  is_enabled: boolean;
  has_session: boolean;
  last_connected_at: string | null;
  created_at: string;
  updated_at: string;
};

export type WidgetAppearance = {
  display: "bubble" | "inline";
  header_title: string;
  header_subtitle: string;
  headline: string;
  suggestions: string[];
  placeholder: string;
  footer_note: string;
  header_style: "solid" | "plain";
  headline_font: "sans" | "serif";
  corners: "square" | "soft" | "round";
  background: string;
};

export type WidgetChannel = {
  id: string;
  client_id: string;
  agent_id: string;
  public_id: string;
  is_enabled: boolean;
  greeting: string;
  color: string;
  position: "right" | "left";
  appearance: WidgetAppearance;
  created_at: string;
  updated_at: string;
};

export type WhatsAppCloudChannel = {
  id: string;
  client_id: string;
  agent_id: string;
  status: "disconnected" | "connected" | "error";
  phone_number: string | null;
  display_name: string | null;
  label: string | null;
  phone_number_id: string;
  waba_id: string | null;
  coexistence: boolean;
  coexistence_sync: {
    started_at?: string;
    offboarded_at?: string;
    contacts?: { status: string; request_id?: string; error?: string; last_received_at?: string };
    media?: { status: string; error?: string };
    history?: { status: string; progress?: number; errors?: number; request_id?: string; error?: string };
  };
  quality_rating: string | null;
  messaging_limit: string | null;
  has_access_token: boolean;
  has_app_secret: boolean;
  webhook_url: string;
  webhook_verify_token: string;
  last_error: string | null;
  is_enabled: boolean;
  last_connected_at: string | null;
  created_at: string;
  updated_at: string;
};

export type TemplateHeader = {
  format: "TEXT" | "IMAGE" | "VIDEO" | "DOCUMENT" | "LOCATION" | string;
  text: string;
  parameters: string[];
};

export type TemplateButton = {
  type: "QUICK_REPLY" | "URL" | "PHONE_NUMBER" | "COPY_CODE" | string;
  text: string;
  url: string;
  phone_number: string;
  example: string;
  /** Takes a value at send time: a URL suffix or the code to copy. */
  dynamic: boolean;
};

export type Template = {
  id: string | null;
  name: string;
  language: string;
  category: string;
  previous_category?: string | null;
  status: "APPROVED" | "PENDING" | "REJECTED" | string;
  parameter_format: "NAMED" | "POSITIONAL" | string;
  header: TemplateHeader | null;
  body: string;
  footer: string;
  buttons: TemplateButton[];
  /** Body variables in order; `variables` is their count. */
  parameters: string[];
  variables: number;
  rejected_reason: string | null;
};

/** An address another system posts to so an approved template goes out. */
export type TemplateWebhook = {
  id: string;
  name: string;
  /** The end of the secret, to tell which one is in use. */
  secret_hint: string;
  /** The secret itself, only in the answer that created or regenerated it. */
  secret: string | null;
  channel_id: string;
  channel_label: string;
  agent_name: string;
  template_name: string;
  template_language: string;
  is_enabled: boolean;
  last_used_at: string | null;
  created_at: string;
};

/** Where a client's resolved conversations are posted. */
export type ConversationWebhook = {
  url: string;
  is_enabled: boolean;
  /** Whether authentication headers are stored. They are never returned. */
  has_headers: boolean;
  /** The latest attempt. `error` is a code: timeout, unreachable, private, unreadable or http_<status>. */
  last_delivery: { status: "pending" | "delivered" | "failed"; at: string; error: string | null; next_attempt_at: string | null } | null;
};

export type TemplateSend = {
  name: string;
  language: string;
  /** Body values in the order of the template's parameters. */
  variables: string[];
  /** The header's variable, or the https link of its media. */
  header_value?: string;
  location?: { latitude: number; longitude: number; name?: string; address?: string } | null;
  /** One slot per button; only the dynamic ones are read. */
  button_values?: string[];
};

export type PortalReport = {
  started: number;
  resolved: number;
  open_now: number;
  inbound_messages: number;
  human_replies: number;
  ai_replies: number;
  active_contacts: number;
  agents_online: number;
  handoffs: number;
  ai_resolved: number;
  avg_first_reply_seconds: number | null;
  avg_resolution_seconds: number | null;
  by_day: { date: string; started: number; resolved: number; inbound: number; ai_replies: number; human_replies: number }[];
  by_channel: { channel: string; started: number }[];
  by_agent: { name: string; availability: string; replies: number; assigned: number; open_now: number }[];
};

export type CannedResponse = {
  id: string;
  shortcut: string;
  content: string;
  updated_at: string;
};

export type PortalChannel = {
  channel: "whatsapp" | "whatsapp_cloud" | SocialProvider;
  id?: string;
  label?: string | null;
  provider?: SocialProvider;
  external_account_id?: string | null;
  username?: string | null;
  capabilities?: ChannelCapabilities;
  status: string;
  phone_number: string | null;
  display_name: string | null;
  supports_templates: boolean;
};

export type ContactTag = {
  id: string;
  name: string;
  color: string;
  contact_count: number;
  route_team_id?: string | null;
  route_team_name?: string | null;
  route_assignee_id?: string | null;
  route_assignee_name?: string | null;
};

export type Contact = {
  id: string;
  name: string;
  phone: string | null;
  email: string | null;
  notes: string;
  // Values of the client's custom contact fields, by key.
  attributes?: Record<string, string>;
  tags?: ContactTag[];
  created_at: string;
  updated_at: string;
  conversation_count: number;
  open_count: number;
  last_activity_at: string | null;
  blocked_at?: string | null;
  // Blocked on WhatsApp itself too, not only inside the inbox.
  hard_blocked?: boolean;
};

export type ContactImportError = {
  row: number;
  name: string;
  phone: string;
  reason: string;
};

export type ContactImportResult = {
  created: number;
  updated: number;
  unchanged: number;
  errors: ContactImportError[];
  truncated: number;
};

export type PortalPublic = {
  client_name: string;
  portal_title: string;
  portal_slug: string;
  agency_name: string;
  agency_brand_color: string;
  agency_logo_url: string | null;
  client_logo_url: string | null;
};

export type SocialProvider = "instagram" | "messenger";
export type ChannelCapabilities = {
  text?: boolean;
  image?: boolean;
  video?: boolean;
  file?: boolean;
  audio?: boolean;
  reactions?: boolean;
  quotes?: boolean;
  templates?: boolean;
};
export type SocialConfig = Record<SocialProvider, {
  oauth_ready: boolean;
  manual_available: boolean;
  source: "operator" | "managed";
  webhook_url: string;
}>;
export type SocialChannel = {
  id: string;
  client_id: string;
  agent_id: string;
  provider: SocialProvider;
  external_account_id: string | null;
  display_name: string | null;
  username: string | null;
  label: string | null;
  status: string;
  is_enabled: boolean;
  has_access_token: boolean;
  has_app_secret: boolean;
  webhook_url: string;
  webhook_verify_token: string | null;
  token_expires_at: string | null;
  last_error: string | null;
  human_agent_enabled: boolean;
  connection_source: "manual" | "oauth" | "managed";
  app_id?: string | null;
  granted_scopes: string[];
  created_at: string;
  updated_at: string;
};
/** A Telegram bot connected to a client. The token never comes back. */
export type TelegramChannel = {
  id: string;
  client_id: string;
  agent_id: string;
  provider: "telegram";
  external_account_id: string | null;
  display_name: string | null;
  username: string | null;
  label: string | null;
  status: string;
  is_enabled: boolean;
  last_error: string | null;
  has_token: boolean;
  last_connected_at: string | null;
  created_at: string;
  updated_at: string;
};
export type SocialPending = { setup_id: string; accounts: { id: string; name: string; username?: string | null }[] };

export type SocialHistoryJob = {
  id: string;
  status: "pending" | "processing" | "completed" | "failed";
  conversations_count: number;
  messages_count: number;
  max_conversations: number;
  last_error: string | null;
  limited: boolean;
  created_at: string;
  updated_at: string;
};

export type ReportGroup = { id: string | null; name: string; replies: number; input_tokens: number; output_tokens: number; cost_usd: number };

export type OpsMetrics = {
  conversations: number; contacts: number; new_contacts: number;
  ai_resolved: number; ai_resolved_pct: number; handoffs: number; open: number; unanswered: number;
  first_reply_s: number | null; resolution_s: number | null; human_wait_s: number | null;
  inbound: number; ai_replies: number; human_replies: number; delivery_failures: number; tool_errors: number;
};
export type OpsGroup = OpsMetrics & { id: string | null; name: string };
export type OpsPeriod = { day: string; conversations: number; handoffs: number; inbound: number; outbound: number };
export type Operations = { tz: string; bucket: string; totals: OpsMetrics; by_client: OpsGroup[]; by_channel: OpsGroup[]; by_period: OpsPeriod[] };
export type ReportFilters = { clients: { id: string; name: string }[]; agents: { id: string; name: string; client_id: string }[]; channels: string[]; models: string[] };

export type CostReport = {
  totals: { cost_usd: number; replies: number; conversations: number; input_tokens: number; output_tokens: number; avg_cost_per_reply_usd: number; estimated_replies: number };
  by_client: ReportGroup[];
  by_agent: ReportGroup[];
  by_model: ReportGroup[];
  by_day: { date: string; replies: number; cost_usd: number }[];
  tz: string;
};

export type ReportReply = {
  id: string;
  created_at: string;
  conversation_id: string | null;
  contact_name: string | null;
  client_id: string | null;
  client_name: string | null;
  agent_id: string | null;
  agent_name: string | null;
  channel: string | null;
  model: string;
  served_by: string;
  input_tokens: number;
  output_tokens: number;
  cached_tokens: number;
  reasoning_tokens: number;
  cost_usd: number;
  estimated: boolean;
  duration_ms: number | null;
  tools: number;
  tool_errors: number;
  // "reply", or "summary" for a conversation summary a person asked for.
  purpose?: "reply" | "summary" | "call" | "closing_task";
};

/** A detail a contact can hold: the built-in name, email and phone, or a
 * field the client defined (`snake_case` key, label, kind, description). */
export type ContactFieldKind = "text" | "number" | "email" | "phone";
export type ContactField = {
  id?: string | null;
  key: string;
  label: string;
  kind: ContactFieldKind;
  description: string;
  builtin: boolean;
  // Contacts of the client holding a value (custom fields only).
  contact_count?: number;
};

/** What an agent asks the customer for, and on which channel groups. */
export type CaptureField = {
  field_key: string;
  label: string;
  kind: ContactFieldKind;
  description: string;
  builtin: boolean;
  channels: string[];
};
export type CaptureConfig = {
  enabled: boolean;
  fields: CaptureField[];
  available: ContactField[];
  channels: string[];
};

/** Delays are minutes from the agent's last reply; empty channels means all. */
export type FollowUpConfig = {
  resolve_enabled: boolean;
  enabled: boolean;
  first_minutes: number | null;
  second_minutes: number | null;
  close_minutes: number | null;
  /** A fixed message for that step; null lets the agent write it. */
  first_text: string | null;
  second_text: string | null;
  close_text: string | null;
  channels: string[];
  /** What the agent does with its tools once the closing step ends the case; null leaves it a message only. */
  close_task: string | null;
  close_tool_ids: string[];
  available_tools: FollowUpTool[];
  available_channels: string[];
  min_minutes: number;
  max_minutes: number;
};

/** One of the agent's tools as the closing task can pick it; an MCP server lists what it exposes. */
export type FollowUpTool = { id: string; name: string; type: string; tool_names: string[] };

export type ConversationReportRow = {
  id: string;
  created_at: string;
  status: "open" | "resolved";
  resolved_at: string | null;
  archived_at: string | null;
  mode: string;
  channel: string;
  client_id: string | null;
  client_name: string | null;
  agent_id: string | null;
  agent_name: string | null;
  contact_id: string | null;
  contact_name: string | null;
  contact_phone: string | null;
  assignee_id: string | null;
  assignee_name: string | null;
  team_id: string | null;
  team_name: string | null;
  first_reply_at: string | null;
  taken_over_at: string | null;
  first_reply_s: number | null;
  resolution_s: number | null;
  inbound: number;
  ai_replies: number;
  human_replies: number;
  last_message_at: string | null;
  acquisition: ConversationAcquisition | null;
};
export type ConversationReportPage = { items: ConversationReportRow[]; total: number; summary: OpsMetrics };
export type ConversationFacets = { with_ad: number; without_ad: number; facets: { key: string; values: { value: string; count: number }[] }[] };
