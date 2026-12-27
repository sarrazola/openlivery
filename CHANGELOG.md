# Changelog

All notable changes to this project are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).
The three services (`apps/api`, `apps/web`, `apps/whatsapp`) share a single version
and are released together.

## [Unreleased]

Upgrading: this release adds database migrations (applied automatically by the
Docker stack; run `alembic upgrade head` on local setups).

### Added

- **A long list of Q&A pairs stays readable, and a pair can be edited.** In an agent's Knowledge tab each pair now shows its question and one line of the answer and opens on click. From six pairs on there is a search over questions and answers that ignores accents, and the list is paged. The form to add a pair sits behind its button, and a pair is reworded in place with `PATCH /api/agents/{id}/qa/{qa_id}` instead of being deleted and written again.
- **More document formats for an agent's knowledge.** The Knowledge tab accepted only PDF files. It now also takes Word (`.docx`), plain text (`.txt`), Markdown (`.md`) and HTML files, up to 20 MB each. Their text is extracted on upload and from then on they behave like a PDF: sent in full while the agent's documents are small, searched by meaning once they are not. A Word file gives its paragraphs and tables, an HTML file its visible text without scripts or styles. A file of these formats with more than 400,000 characters of text is refused and has to be split. The older `.doc` format is not accepted.
- **The portal's everyday work, on the phone.** The native iOS and Android apps catch up with the web portal. A contact can be blocked (soft or hard) and unblocked, merged, deleted, and carries the client's custom fields; its phone and e-mail can be copied, the phone in international form. The inbox opens the archive, a resolved conversation can be archived and an archived one restored or deleted behind a typed word, and a thread can be summarized on request. Threads show the buttons a message was sent with, the ad or post a conversation came from, the account it is on, the notice of a paused number, and calls with their card and transcript; Telegram is a channel like the others. Reports gain the conversation list and a filter by agent, contacts a filter by tag and a date range on the history, and a team can be deleted. Android also gains what only iOS had: the thread's details sheet (assignee, team, contact, shared media), saved replies, quoting, reactions, formatted text, the inbox's channel and team filter, a custom report period, creating and sending WhatsApp templates, and the device cache: it opens on the last inbox, reads the most recent threads with no network and rings a local alert for a new message found by polling. Both apps keep the text of an unsent draft across a restart.
- **Hard block.** Blocking a contact in the portal now offers two kinds, each explained in the dialog. A **soft block** is the block that existed: messages are kept, nobody answers, the person notices nothing. A **hard block** also puts the person on WhatsApp's own block list for the WhatsApp API number they wrote to, so they can no longer write to it and the business cannot write to them. WhatsApp accepts that only for someone who wrote in the last 24 hours, so the option is offered when it can go through and says why when it cannot; a soft-blocked contact can be hard-blocked later with **Block on WhatsApp too**. Unblocking lifts both, and a hard-blocked contact must be unblocked before it is deleted or merged. `POST /api/portal/{slug}/contacts/{id}/block` takes `hard`, `GET` on the same path says whether a hard block is available, and `ContactOut` gains `hard_blocked`. QR lines and the other channels keep the soft block. Migration `0062` adds `contacts.whatsapp_blocks`. See [client portal](docs/en/client-portal.md#blocking-a-contact).
- **Conversation webhook.** A client's **Webhooks** tab gains **Send data to other systems**: one URL of any tool, and each time a conversation is resolved, by the agent, a person, the contact or a timer, its data is posted there as JSON. It carries the contact with every field the client defined, the conversation with its figures, how it ended and why, the escalations and transfers, the tools the agent used and with what, the ad it came from and, for calls, their duration and summary; never the text of the messages, the files or what the AI cost. Only the URL is needed; a tool that asks for a token or an API key takes its own headers, stored encrypted. Each delivery has an id that does not change on retries, which go on for about a day; the screen shows how the last one went and sends a test with the client's own fields. Adds migration 0063 (two new tables) and `/api/clients/{id}/conversation-webhook`. See [Conversation webhook](docs/en/conversation-webhook.md).

### Fixed

- **WhatsApp messages left without an answer.** A customer who wrote again in the seconds the agent took to send its reply could cut that reply halfway, or have the new message taken as already answered because WhatsApp dates it by when it was typed. A reply that is decided now always goes out, and a message that crosses it is placed after it in the thread, waits its own window and is answered. When the agent resumes a conversation after a reply from the phone and hands it to a person, its farewell is now sent and not only stored, and so are the files its tools returned.
- **Failed WhatsApp replies that looked sent.** An agent's reply that WhatsApp did not accept stayed in the thread like any other. It is now marked as not delivered, with the reason, or as unconfirmed when WhatsApp never answered and the customer may have received it. Nothing is sent again on its own. Replies of a QR line with the delay at `0` are sent by the bridge and are not marked yet.
- **Signed out in the middle of work.** A session ended exactly seven days after sign-in, however much it was used. In the browser it now renews itself while it is used, in the agency app and in the client portal, and ends after 30 days without use. `ACCESS_TOKEN_MINUTES` is now that idle time and its default is `43200`; an install that sets it keeps its own value, so raise it to get the 30 days. The native apps keep the token they got at sign-in, which now lasts 30 days.
- **One portal signing out another.** All the portals of a host shared one cookie, so signing in to a second one ended the first. Each portal now has its own, and sessions already open carry over.
- **Replies reported at twice their cost.** For a call paid with OpenRouter credit, OpenRouter reports its charge and also the vendor's cost that charge covers, and Reports added the two. They are now added only when the call ran on a vendor key connected to the OpenRouter account, where the vendor bills separately. Replies already recorded keep the figure they have.
- **Uninstalled phones were notified forever.** A push provider had no way to say that a device no longer exists, so its row stayed in the registry and was tried on every message. A provider can now append those tokens to `notification.gone` and the server drops them, as it already did for browsers; the app registers again the next time it opens. See [push notifications](docs/en/push-notifications.md#your-own-provider).
- **The agent's Playground showed the conversation back to front.** The customer's messages sat on the right and the agent's on the left. What the business sent, agent or person, is now on the right, as in the inbox and the portal.
- **Buttons squeezed by the text beside them.** An icon button in a row with a long text shrank to an uneven width, the action of a panel header wrapped its label onto two lines in a narrow window, and the add button of an agent's files to send sat above the fields it belongs to.
- **Mobile apps reloading the inbox between Open and Resolved.** Both native apps blanked the list and drew placeholders on every change of filter, folder or search text, and again when returning from a thread. Each filter now keeps its last rows and scroll position, repaints at once and refreshes behind.
- **Mobile apps losing their place after the background.** Sending the app to the background while a contact, a form or a thread was open brought it back on a blank inbox, because the whole screen was torn down while the session was re-checked. The screens now stay mounted behind a cover, and unsaved text survives.
- **Starting a conversation from the phone ignored the chosen line.** With two WhatsApp numbers of the same kind, the apps left the server to pick the oldest one. They now send the line the person tapped.
- **Threads opening at the first message on a phone.** The iOS app opened a conversation at its top, and the Android app pulled a reader back to the bottom whenever a message arrived. A thread now opens at the newest message and stays where the reader left it.
- **A content filter's refusal sent as a reply.** When a provider's content filter misread an ordinary message, its fixed text ("I'm sorry, but I cannot assist with that request.") reached the customer, because the retry went to the same provider and was blocked again. The retry now leaves that provider out and asks the model's own vendor first; if that one gives no answer either, nothing is sent and the conversation goes to a person, on WhatsApp and the web chat too. See [AI providers](docs/en/ai-providers.md#when-a-content-filter-blocks-a-reply).
- **One person, two numbers.** WhatsApp reports Mexican mobiles with a 1 the country dropped, and older Brazilian ones without their ninth digit. A contact is now found by either form, so a call, an import or a template webhook that carries the current number no longer creates a second contact.
- **QR pairing refused as outdated.** Linking a WhatsApp line by QR failed with `err-client-outdated`: whatsmeow compiles in a fixed WhatsApp Web version, and WhatsApp stops linking devices that announce one it considers old. The bridge now reads the live version from web.whatsapp.com when it starts and uses it if it is newer than the built-in one, keeping the built-in version when the lookup fails; whatsmeow is updated too. Restarting the bridge picks up the version that is live at that moment.

## [0.5.0] - 2026-11-26

### Extension points

- `services.providers.register_credential_fallback()` lends a key to an agency that stored none; `GET /api/providers` gains `source` (`agency`, `deployment`, `none`) and `configured` is true for a lent key too.
- `services.usage.register_usage_hook()` sees every usage record as it is written.
- `services.phone_calls.register_call_account_fallback()` lends a phone account (the ElevenLabs workspace, a carrier) to an agency that stored none; `GET /api/phone/accounts` reports it as `source`. `register_public_base()` says where ElevenLabs calls an agency back, and `refresh_lines_soon()` writes an agent's phone lines again a moment later, for code outside the core's endpoints that changes an agent's tools.
- `apps/web/lib/extensions/agent-tools.tsx`: the agent editor's tools tab takes a managed-tools section from a deployment.
- `apps/web/lib/extensions/app-shell.tsx`: a deployment can render its own component in place of the sidebar's workspace label.
- `services.telegram.register_public_base()` says where an agency's Telegram bots send their updates, the way `phone_calls.register_public_base()` does for calls; `services.social_connections.notify_connection()` runs the connection hooks for any account, a bot included.
- The WhatsApp Cloud Graph helpers (`graph_request`, `graph_url`, `graph_error`) and the webhook handlers (`parse_message`, `handle_message`, `record_status`, `apply_incoming_reaction`) are public names now; the underscored ones remain for one release.

Upgrading: this release adds database migrations (applied automatically by the
Docker stack; run `alembic upgrade head` on local setups).

### Added

- **Telegram.** A client's agent answers the private chats of a Telegram bot, connected with the token @BotFather issues for it: no application and no review. A client's **Channels** gain **Telegram**, where a bot is connected, renamed, given another agent, checked again or disconnected; a client can hold several bots and a bot belongs to one client. Bots ride the machinery of the other messaging accounts: a bot is a `social_channels` row with provider `telegram`, its updates land in the durable webhook inbox at `/api/public/social/channels/{id}/webhook` (proved by the secret the webhook was set with, `X-Telegram-Bot-Api-Secret-Token`) and replies leave through the outbox, so follow-ups, escalation, contact capture, teams and summaries work as on Instagram and Messenger. There is no reply window. Text, photos, voice notes, audio, videos, documents and static stickers arrive up to the 20 MB a bot may download; replies carry photos, voice notes (browser recordings converted to Ogg Opus), videos and documents; Markdown is sent as Telegram HTML, and as plain text when Telegram refuses it. `/start` reads to the model as an opened chat. Groups and channels are ignored. The webhook is built from `SOCIAL_PUBLIC_URL` (or `FRONTEND_URL`), which must be HTTPS. Routes under `/api/telegram`. No migration. See [Telegram](docs/en/telegram.md).
- **End chat in the web chat.** The chat header gains **End chat**: after a confirmation, the visitor resolves the open case themselves, it joins their previous chats and their next message starts a new one, with no site data to clear. The thread records it as `ended_by_contact`. Route: `POST /api/widget/{public_id}/end` with the `session_id`; ending with nothing open changes nothing.
- **Use tools when closing.** The closing message of an agent's follow-up rules can carry a task: an instruction for something the agent does with its tools once a conversation has closed unanswered, such as saving the contact in a CRM. The agent's settings pick the tools and hold the instruction; the agent reviews the conversation in a turn of its own with only those tools, nothing it writes reaches the customer, and the conversation is closed whatever the task does. The thread records the outcome (`closing_task_done`, `closing_task_skipped`, `closing_task_failed`) and the model call is a usage record with purpose `closing_task`. `GET`/`PUT /api/agents/{id}/follow-ups` gain `close_task`, `close_tool_ids` and `available_tools`. Migration `0061` adds `agents.follow_up_close_task` and `follow_up_close_tools`. See [agents](docs/en/agents.md#follow-up-and-closing).
- **Web chat inside a page.** Besides the floating bubble, the web chat can sit in the page's own flow: `widget.js` takes `data-mode="inline"`, `data-target` (a CSS selector, otherwise the script's own place) and `data-height` (560 by default). It starts as a compact card and grows into the full chat at the first message; a channel that is off or unavailable leaves no gap. The channel's screen gains a **Chat start** section (main question, up to six suggestions that send themselves as the visitor's message, header title and subtitle, message box text, footer note), and **Appearance** gains the header style, the title font, the corners and the background. All of it applies to the bubble too. `PUT /api/webchat/channels/{client_id}` and the public `GET /api/widget/{public_id}` carry it as `appearance`; leaving it out of a `PUT` keeps the stored one. Migration `0060` adds `widget_channels.appearance`. See [web widget](docs/en/web-widget.md).
- **Phone calls.** A voice agent answers a client's phone number: ElevenLabs Agents runs the call (speech recognition, turn taking, the model and the voice) and OpenLivery writes the agent into it (instructions, business details, Q&A, short documents, greeting, voice, model and tools), again whenever they change. Settings gains a **Phone calls** section with the agency's ElevenLabs key and its Twilio or Telnyx account; a client's **Channels** add a line from the carrier's numbers. New agents choose **Chat** or **Voice**; a voice agent picks a voice by its ElevenLabs ID (the default is a conversational voice in its language), a greeting, a model (Realtime Mini, Realtime Max or Gemini 3.8 Flash) and an optional number to put the caller through to. When a call comes in ElevenLabs asks who is calling and the agent gets the contact, the details still to ask and the last case; during the call it uses tools that call OpenLivery back (`search_knowledge` for long documents, `save_contact_field`, `escalate_to_human` when there is no transfer number, and the agent's HTTP and MCP tools). Each call is a conversation on the `phone` channel with its transcript, tools used, duration, end reason, summary and cost, recorded as a usage record with purpose `call`. `PHONE_PUBLIC_URL` is the address ElevenLabs reaches (default `FRONTEND_URL`). Routes under `/api/phone` and `/api/public/phone`. Migration `0059` adds `call_accounts`, `phone_channels`, `phone_calls`, `conversations.phone_channel_id` and the agent's `kind`, `voice_id`, `voice_name`, `greeting`, `transfer_number` and `transfer_when`. See [phone calls](docs/en/phone-calls.md).
- **Files to send** on the agent's Knowledge tab: a per-agent library of product photos, catalogs and price lists the agent can attach to a reply, each with a name and a note on when to send it. Nothing in it is read as knowledge; the model gets one built-in tool, `send_file`, whose choices are those names, and the file leaves as a message attachment through the conversation's channel (WhatsApp, Instagram, Messenger, the web widget and the playground), the way files from HTTP tools already do. Images are resized to 1600 px and re-encoded as JPEG (PNG when transparent) on upload, since the WhatsApp Cloud API and Instagram do not accept WebP as an image; PDFs are stored as uploaded. Up to 30 files per agent, images up to 10 MB before normalization, PDFs up to 20 MB. Routes: `GET`/`POST /api/agents/{id}/media`, `PATCH`/`DELETE /api/agents/{id}/media/{asset_id}`, `GET /api/agents/{id}/media/{asset_id}/content`. Migration `0058` adds `agent_media_assets`. `Pillow` joins the API's dependencies.

- **Summarize conversation** in the portal conversation's menu, for admins and agents. The summary is written on request only, with the conversation agent's model and key, and recorded as usage with `purpose` `summary`; the cost report labels those rows. It is stored on the conversation with who asked for it (`summary_by`) and shown folded above the thread for the team, never sent to the contact. Asking again before new messages arrive returns the stored one without a model call, and summarizing does not move the conversation in the inbox. Routes: `GET`/`POST /api/portal/{slug}/conversations/{id}/summary`. Migration `0057` adds `conversations.summary`, `summary_at`, `summary_message_count`, `summary_by` and `usage_records.purpose`.
- **Generate password** in the dialog that adds or edits a person of a client's portal: a 16-character password with upper and lower case letters, digits and symbols (look-alike characters left out), from the browser's cryptographic generator, fills both fields, shows them, and **Copy password** puts it on the clipboard to pass on.
- Hours of service, a new section in the agent's settings: **Answer only on certain days and hours** puts the agent on duty inside the weekdays and hours you pick, read in the client's timezone. Outside them an inbound message is kept and nobody answers, with no model call, exactly like an inactive agent, and the agent comes back on by itself; follow-ups and the phone handover wait the same way. The agent's page says **Off duty** while that is the case. `schedule_enabled` and `schedule_slots` (`[{day, start, end}]`, Monday is 0, `"HH:MM"`, `"24:00"` ends the day) on the agent routes. Migration `0056` adds both columns to `agents`.
- A provider key can be paused without deleting it: **Use this key** under Settings, AI providers keeps the key stored while replies stop using it, and what answers in its place, if anything, is whatever the deployment lends. `PATCH /api/providers/{provider}` with `{"enabled": bool}`; `GET /api/providers` gains `stored` and `enabled`. Migration `0056` adds `provider_credentials.enabled`.
- The portal shows where its people can get the deployment's mobile app: `PORTAL_IOS_APP_URL` and `PORTAL_ANDROID_APP_URL` put the stores' own badges under the preview on the sign-in page and as a **Mobile app** row under Settings, Preferences. `GET /api/portal/{slug}` carries them as `ios_app_url` and `android_app_url`; empty shows nothing.
- `PORTAL_DOMAIN_CNAME_TARGET` names the host a client's own portal domain must point at. The client page shows it as the CNAME value, in place of the placeholder and the note about the gateway.
- The portal's side panel folds to its icons with a toggle on its edge, remembered per browser.
- Web push for the portal, with no provider: a deployment that sets `PUSH_WEBPUSH_PRIVATE_KEY` (one key pair, printed by `python -m app.webpush_keys`) lets each person switch on **Browser notifications** under Settings, Preferences, and the server delivers to the browser's own push service with the portal closed. The same people ring as on the phones: assignments, and new messages in conversations in human hands. Routes: `GET /api/portal/{slug}/push`, `POST` and `DELETE /api/portal/{slug}/push/subscriptions`; the service worker is `/push-worker.js`. Migration `0055` widens `push_devices.token`. See `docs/en/push-notifications.md`.
- Template webhooks, a new **Webhooks** tab on the client. A webhook binds one WhatsApp Cloud API number to one approved template and gets its own address; another system posts the phone and the template's variables to it (`POST /api/public/hooks/{id}`, with the webhook's secret as a bearer; the secret is shown once and can be regenerated) and the template goes out, stored as the agent's message in the contact's open conversation or in a new one, so the agent answers the reply with it in its history. A template is always what is sent, open reply window or not. `context` carries notes only the model reads, `idempotency_key` keeps a retry from sending twice, and a conversation in a person's hands stays there. Routes: `/api/clients/{id}/webhooks` (list, create, update, delete), `POST /api/clients/{id}/webhooks/{webhook_id}/secret` and `/api/clients/{id}/webhooks/templates`. Migration `0053` adds `template_webhooks` and `template_webhook_deliveries`. See `docs/en/template-webhooks.md`.
- Follow-up and closing, a new section in the agent's settings. **Follow up on inactivity**: when a contact stops answering, the agent gets back in touch through rules added one at a time, up to two reminders and a closing message that resolves the conversation, each after a time in minutes or hours counted from the agent's last message (23 hours at most, so every message leaves inside the 24-hour reply window). Each message is written by the model from the thread or is a custom text sent as written, with no model call. The schedule is per agent, with the channels it applies to, and stops the moment the contact writes, a person takes the conversation or it is escalated. **Let the agent resolve the conversation** (off by default) gives the agent a `resolve_conversation` tool for cases whose request is settled: the farewell goes out first and the case closes two minutes later unless the contact writes back. The thread says how a case ended (`resolved_by_agent`, `closed_unanswered`, next to the existing `auto_resolved`, which stays as the fallback). Routes: `GET`/`PUT /api/agents/{id}/follow-ups`. Setting: `FOLLOW_UP_SWEEP_SECONDS` (60) paces the timer that sends what is due; a deployment that replaces the app lifespan calls `services.follow_ups.run_due(db)` itself. Migration `0052` adds the schedule to `agents` and the clock (`follow_up_*`, `pending_resolution`) to `conversations`. See `docs/en/agents.md`.
- GPT-6 Luna, GPT-6 Sol and GPT-6 Astra join the model presets; GPT-6 Luna is the recommended default the agent wizard preselects.
- A WhatsApp Cloud API conversation that starts from a click-to-chat ad keeps the referral Meta attaches to that first message (`source_type`, `source_id`, `source_url`, `headline`, `body`, `media_type`, `ctwa_clid`) as `acquisition` on the conversation; the portal marks the thread as coming from an ad or a post. Migration `0050` adds `conversations.acquisition`.

- Agents collect contact details in conversation and save them on the contact: the built-in name, e-mail and phone, or custom fields the client defines once (`snake_case` key, label, type, description) under **Contact fields**, whose description tells the agent what the value is and when to ask. Each agent picks which fields it asks for and the channels it applies to; only what is still unknown reaches the prompt, the agent saves through a `save_contact_field` tool, and the next conversation with that person already has the values. The portal shows and edits them on the contact card. Routes: `/api/clients/{id}/contact-fields`, `GET`/`PUT /api/agents/{id}/capture`, `GET /api/portal/{slug}/contact-fields`, and `attributes` on the contact. Migration `0049` adds `contact_fields`, `agent_capture_fields`, `contacts.attributes` and `agents.capture_enabled`.
- A client can connect several WhatsApp numbers (QR and API) and several Instagram accounts and Facebook Pages, each answered by the agent you pick; the same agent may answer more than one. Each account takes an optional name, and the Inbox and portal show it (or the number's last digits, or the handle) once a client has more than one on a channel. Lines can be removed, keeping their conversations as history. The channel routes gain per-client collections (`/whatsapp/clients/{id}/channels` and the like) and address an account by its own id; the client-id form keeps working for the first account. Migration `0047` drops the one-per-client constraints and adds `label` to the three channel tables.
- WhatsApp Cloud API webhook: traffic for another number of the same agency delivered to a channel's callback is handed to the channel that holds that number instead of being dropped, so one Meta app can serve several numbers.
- The sidebar links to the GitHub repository next to Discord, as logos, with the live star count from GitHub's public API. `NEXT_PUBLIC_COMMUNITY_LINKS` picks which logos a build shows (`discord,github` by default, `none` hides the row).
- WhatsApp templates are built whole: a header (text with one variable, an image, video or PDF sample, or a location), the message, a footer and up to ten buttons (quick replies, website with a per-person suffix, call, copy code), with named variables (`{{name}}`), every language Meta supports, live checks of Meta's rules with guidance per field, and a preview that shows the message as WhatsApp renders it. Sending fills header, body and button values. Header samples go through Meta's resumable upload, which needs `WHATSAPP_APP_ID`.
- Pick the knowledge base's embedding model per agent from OpenRouter's embedding catalog (`openai/text-embedding-3-small` stays the default); changing it reindexes the agent's documents, and a Reindex button repairs documents indexed without a working key. Semantic search keeps the ten best chunks instead of filling the budget. Migration `0046` adds `agents.embedding_model` and `knowledge_chunks.embedding_model`.
- Choose which tools of an MCP server the agent may call, with read-only and modifies-data badges from the server's annotations. Migration `0045` adds `agent_tools.enabled_tools`.
- Identify human-written turns in the agent's context while following the customer's current request.
- Mirror linked-phone replies and pause WhatsApp agents for a configurable silence window, including Business app coexistence.
- Preserve manual Inbox takeovers, contact routing and blocked contacts during phone handovers.
- Document the host tools required for the Docker quickstart.

### Fixed
- Files sent on Instagram and Messenger were never downloaded where the social worker shares its event loop with long blocking work, so voice notes were not transcribed and pictures were not described. The check that the media host resolves to public addresses ran its DNS lookup under a 5 second timer of the event loop; with the loop busy past it, the timer fired on an answer that had arrived in milliseconds. The lookup is no longer timed by the loop: the resolver bounds itself.

### Changed
- A file a contact sends on Instagram or Messenger is downloaded again when the first try fails: the event goes back to the queue up to three times, a few seconds apart, before the message is kept as "[Attachment unavailable]". One failed download used to cost the message its file for good, so a voice note that hit it was never transcribed. A file over the size limit or on a host that is not the provider's is not tried again. Each failure leaves a warning in the log with the file's kind, the host and the reason (the HTTP status the host answered with, or the error); the URL is never logged, since it is signed.
- The agent's settings save with one button. Contact details, escalation rules (or the call transfer of a voice agent) and follow-up and closing no longer carry a save button of their own: the bar at the foot of the page stores every section that changed and says when there are unsaved changes. The main button used to leave those three sections unsaved. A section that cannot be saved shows its own error and the rest is stored; leaving the page with unsaved changes asks first.
- The closing message an agent writes on inactivity picks up what the conversation was about and how to continue, instead of announcing that the conversation is being closed in the same words every time.
- Language and appearance moved from Settings to an account menu at the foot of the sidebar, with compact language codes and theme icons. A stored key's card replaces and removes it with icon buttons, each asking to confirm, and pausing or resuming a provider key asks too.
- New client goes straight on to its first agent, chat or voice, from one create button.
- Reports cut their date ranges in the viewer's timezone, so a day's figures match the day the viewer sees; they used to be cut in UTC.
- Template webhooks send any template Meta has approved, marketing included; they used to send utility templates only. The form says what picking a marketing template means: Meta charges more for it, and a number that sends it to people who did not ask to hear from the business gets reported. `GET /api/clients/{id}/webhooks/templates` lists every approved template with its `category`, and a bound template Meta later moves to marketing keeps sending.
- The home page's first-steps card has an X to hide it; the choice is kept in the browser.
- A chat completion that comes back with text but no usage and no tool calls was not generated by the model (a canned refusal from the router or the vendor); the transport logs what it said and asks once more before using it.
- The "Details to collect" section sits right after the agent's job in the system prompt and states that collecting the pending details is part of the job: each asked once, when its description says or before closing or confirming anything, without insisting.
- The name a business gives a contact wins over the profile name the channel reports: renaming a contact renames its conversations everywhere, and later messages and new cases keep the record's name.
- The portal composer keeps the cursor after a reply is sent.
- The system prompt's base rules tell the agent not to use em or en dashes as punctuation in its replies.
- The agent editor's Tools tab is now Integrations; custom HTTP tools and MCP servers live there unchanged.
- **OpenRouter is the only AI provider.** An agency configures one OpenRouter
  key in Settings and every agent picks any model OpenRouter offers by its
  `vendor/model` slug (`openai/gpt-5.6-luna`, `anthropic/claude-sonnet-5`,
  `google/gemini-3.8-flash`); the provider selector is gone. Chat, tool
  calling and image understanding use `/chat/completions`, transcription
  `/audio/transcriptions` and knowledge-base embeddings `/embeddings`, all
  through the same key. Each reply now records what it cost
  (`usage_records.cost_usd`) as OpenRouter reports it. Migration
  `0042_openrouter` moves existing agents to OpenRouter, rewrites their model
  ids to slugs (`whisper-1` becomes `openai/gpt-4o-mini-transcribe`) and
  drops the stored OpenAI and Anthropic keys, which OpenRouter cannot use:
  **after upgrading, add an OpenRouter key in Settings or agents stop
  replying.** Agent routes reject any `provider` other than `openrouter`.

### Added
- **Reports.** A new page and API (`GET /api/reports/costs`,
  `GET /api/reports/replies`, CSV export) with what every reply cost, by
  client, agent, model and day. Each usage record now links the
  conversation and message it belongs to and keeps the vendor that served
  the reply, the cached and reasoning token counts and how long the model
  took (migration `0043_usage_reply_link`). Replies recorded without a cost
  are valued at the catalog's list price and marked as estimated.
  Voice-note transcriptions and image descriptions are recorded the same
  way, linked to their conversation, agent and the message that carried the
  media. The audio endpoint does not report what the vendor charged, so a
  transcription is recorded at once with the call's id (the
  `X-Generation-Id` response header) and its cost and vendor are filled in
  from OpenRouter's generation record in the background, which takes some
  seconds; until then, or if the record never appears, the row is valued at
  the catalog's speech-to-text list price and marked estimated.
- **Portal reports redesigned.** The client portal's Reports tab now opens
  with metric cards (resolved by the AI, handed to a person, open now,
  messages received) and one activity chart that switches between
  conversations (started, resolved) and messages (received, AI replies,
  human replies) per day. `GET /api/portal/{slug}/reports` returns the new
  `handoffs`, `ai_resolved` and per-day message counts.

### Changed
- **One agency per installation.** First-run setup creates the agency and owner,
  then public registration closes. The former `ALLOW_MULTI_AGENCY` setting is
  removed and has no effect, even when left in an existing environment file.
  Existing agencies, users, and client data remain accessible after upgrading.
  Simultaneous setup requests are serialized so only one can create an agency.
  The login page requires a successful setup-status check and offers a retry
  when that check fails. An agency can still manage multiple client workspaces.
- **The timezone belongs to the client, not the agent.** `clients.timezone`
  replaces `agents.timezone`: it is set when the client is created (the
  browser's zone by default) or on its Details, and every agent of the client
  tells the date and time in it. The migration fills each client with the
  zone its agents used most, or UTC. `agents.timezone` stays in the database
  unmapped for one release so the previous API keeps running while the
  migration is applied, and `timezone` is no longer accepted or returned on
  agent routes. Migration `0041_client_tz_portal_roles`.

### Added
- **The agent knows who it is talking to.** A `Contact` section joins the
  system prompt at reply time with the name, phone, e-mail, tags and channel
  of the person writing, only what the contact record has, plus a rule to
  use them when a task needs them and never ask for what is already there.
  A lead form or an e-mail the agent fills no longer says "not specified"
  for the phone the conversation came from. Absent in the playground.
- **Portal settings.** The portal sidebar loses the placeholder Agents entry
  and its language and theme rows; a Settings view holds the person's
  preferences and, in tabs, teams, tags, saved replies and WhatsApp
  templates. Tag management leaves the contacts menu (creating a tag from a
  contact card stays) and the saved replies manager leaves the composer.
  Saved replies offer `{contact_email}` in place of `{business_name}`.
- **Tag colors.** Any `#rrggbb`, picked from a 16-color palette or a custom
  color input; chips tint themselves from the value on both themes. The
  eight palette names are migrated to the hex they were painted with.
- **Channel state on the client page.** Each channel card shows a dot:
  connected, connecting, disconnected or never set up, with the number or
  account when connected.
- **Contact tags from the agency.** `/clients/{id}/contact-tags` grows
  create, rename, recolor and delete beside routing, and the client page gets
  a Tags tab; the logic is shared with the portal in `app/services/tags.py`.
- **Portal roles.** Each portal user is an `admin` or an `agent`. Admins do
  everything; agents work the inbox (read, reply, take over from the AI and
  hand back, change status, assign, create contacts, tag them with existing
  tags, set their availability) and cannot delete or archive conversations,
  import, export, delete, merge or block contacts, manage tags, templates,
  saved replies or teams, or open reports. The API guards every route by
  permission key (`app/portal_permissions.py`), never by role name, so the
  mobile app follows the same rule and the sessions (`/portal/{slug}/me`,
  `/mobile/session`) list the permissions held. The agency sets the role from
  the client's Portal tab; the first person added to a business is its admin
  and later ones start as agents. Everyone who existed before the migration
  is an admin. Migration `0041_client_tz_portal_roles`.
- **Teams and WhatsApp templates from the agency.** The client page gets
  Teams and WhatsApp templates tabs that manage the same rows the portal does
  (`/api/clients/{id}/teams`, `/api/clients/{id}/members`,
  `/api/clients/{id}/templates`). The team logic moved to
  `app/services/teams.py`, shared by both routers.
- **Contact tags in the client portal.** Each client keeps its own catalog
  (name and color) and puts tags on contacts by hand from the contact card,
  creating new ones on the spot. Tags show as chips in the list, filter it,
  survive a merge, and travel in the CSV export. Nothing sets them
  automatically: neither the import nor an inbound message. A tag can also
  route its contacts: every new conversation from a tagged contact starts in
  human hands on the chosen team, before any AI reply and ahead of the
  agent's escalation rules, with an activity line saying why. Migrations
  `0039_contact_tags` and `0040_contact_tag_routing`.
- **Contacts import and export in the client portal.** Contacts can be loaded
  from a CSV (name, phone, email, notes; Spanish headers and `;` delimiters
  accepted) and downloaded as CSV. Each row is validated on its own: valid
  rows are saved, invalid ones are listed with their line number and reason,
  so one bad line never blocks the rest. An existing phone is never
  duplicated; the import only fills in fields the contact has empty. A sample
  file is available from the same dialog. The list now pages as you scroll
  instead of stopping at the first fifty, shows the real total, and search
  keeps running server-side over every contact.
- **Dark theme.** The interface follows the operating system by default and
  can be pinned to light or dark from the sidebar footer, in the agency app
  and in the client portal. The choice is applied before first paint, so a
  reload never flashes the other theme, and native controls (scrollbars,
  pickers, selects) follow through `color-scheme`. Every color in the
  stylesheet now resolves through a semantic token (`--surface-*`, `--line-*`,
  `--ink`/`--muted`/`--subtle`, and a fill/text/soft/line set per hue), so a
  new component styled with tokens gets both themes for free. The embedded
  web chat widget is deliberately excluded: it lives inside a customer's page
  and keeps its own look.
- Instagram and Messenger contacts get the sender's **name**. Webhooks only
  carry the sender id, so the first message from an unnamed contact looks the
  profile up on the provider (name and surname on Messenger, name and handle
  on Instagram) and titles the conversation with it. A failed lookup leaves
  the message untouched and the contact is named on a later message.
- Contacts can be **blocked** from the portal. Their messages are still
  stored but the agent does not answer them (no tokens spent), nothing rings,
  and their conversations leave the inboxes until they are unblocked; the
  backlog is never answered, the next message opens a fresh conversation.
  `POST /api/portal/{slug}/contacts/{id}/block`, `contacts.blocked_at`
  (migration 0036).
- Conversations can be **archived** from the portal, one at a time or every
  resolved one at once. Archived conversations leave the inboxes, keep their
  messages, still count in reports and can be restored. Deleting is only
  possible from the Archived inbox, after typing a confirmation word; it
  removes the conversation and its messages for good. Migration 0036 adds
  `conversations.archived_at`.
- Agents can be **deleted** from their editor. Their knowledge, tools,
  questions and answers, rules and configuration go; the conversations they
  handled stay in the portal under their name (`agents.deleted_at`, same
  migration). Agents answering a channel still cannot be deleted.
- Deleting a client opens a dialog with what goes with it (agents, channels,
  conversations, contacts, portal users, from
  `GET /api/clients/{id}/deletion-preview`), asks for the client's name, and
  logs out a linked WhatsApp device first.
- Each agent sets how long it waits before answering on WhatsApp, as a
  minimum and a maximum in seconds (`reply_delay_min_seconds`,
  `reply_delay_max_seconds`, sliders under the agent's advanced options): every
  reply draws a random wait between the two, and the wait restarts with each
  new visitor message so a burst still gets one answer. Every agent starts
  at 6 to 9 seconds. This replaces the process-wide `REPLY_DEBOUNCE_SECONDS`
  setting.
- The agent wizard asks for the three essentials (what the business does,
  key info and policies, what the agent does) instead of a free prompt, picks
  the model from a searchable dropdown with recommended and tier tags, and
  its step header is clickable. Starting from scratch is
  recommended and preselected; the starter templates pre-fill the whole
  business brief in both languages. The note about the OpenAI key under the
  capabilities is gone.
- A small help icon next to the fields the AI reads (client industry, type,
  name; agent name, business and job sections) says in one line what the
  model receives from them.
- Playground conversations can be deleted from the playground sidebar
  (`DELETE /api/conversations/{id}`, playground channel only), and the
  composer has an image button next to the microphone.
- `GET /api/agents/{id}/prompt` returns the composed system prompt; the agent
  editor uses it to show the real token cost of every message.
- The system prompt is a structured markdown document (identity, job, the
  business, rules, tone, knowledge). The never list always opens with five fixed
  rules (no inventing facts, no leaving the business, no sensitive data, no
  dropping the role, no offensive content) ahead of the agent's own. Its headings follow the agent's new
  `prompt_language` (`es` or `en`, set from the UI language on save); the
  operator's text is inserted verbatim.
- Clients pick an **industry** and a **business type** from a fixed catalog
  (`GET /api/industries`), with a free-text field when only "other" fits, and
  the prompt's first line names the kind of business.
- Web chat visitors get a stable handle ("Visitor 3F9A2C", from their browser
  session) shown in the portal, the inbox, the playground and push
  notifications, so anonymous chats can be told apart. When a case is
  closed, by a person or the agent, the widget starts a fresh chat and
  the closed thread moves to previous chats; a short chime plays when a
  reply arrives.
- The web chat widget keeps the visitor's earlier chats: the current case is
  shown on its own, a closed one gets a notice and the next message opens a
  new case, and a history button lists previous chats to read again. Chats
  are tied to the browser's anonymous session and stored on the server.
- The interface opens in the browser's language on first visit: Spanish when
  the browser prefers it, English otherwise. A language picked with the EN/ES
  switch still wins once chosen.
- Show/hide toggle on every password field: agency login and registration,
  client portal login, and the portal user form.

- Teams in the client portal: named trays of portal users with an assignment
  strategy (round robin or least busy), an optional default tray per channel
  and a client-wide default tray. Conversations can be moved between trays
  from the thread, the inbox filters by tray, and moving an open, unassigned
  human conversation into a tray routes it to a member automatically.
- Member availability: each portal user toggles between available and away
  from the sidebar. Away members are skipped by routing without losing their
  turn; assigning someone directly still works regardless.
- AI escalation: agents get an `escalate_to_human` tool with built-in
  triggers (frustration, explicit request for a person, cannot solve) plus an
  ordered list of business rules where the condition is natural language the
  model evaluates in context and the destination is always a hard-picked team
  or person. The AI writes its own varied farewell, the conversation switches
  to human mode, lands in the destination tray and is routed; the thread
  records the escalation as an activity line. Rules are edited on the agent's
  page under the behavior section; destinations never reach the prompt.
- Team fan-out for notifications: a conversation that needs a person rings
  the members of its tray instead of every portal device.

### Fixed
- Tool definitions sent to the model now state `strict: false` explicitly. Some routes read an omitted value as strict mode and made the model fill every optional property with empty values, so tools with large nested schemas (calendar events, bookings) were rejected by the upstream API.
- The login top bar kept a white background under the dark theme.
- Disconnecting an Instagram or Messenger channel now **removes it** and
  releases the account: the page starts over with "Connect account" and the
  account can be connected again, there or under another client. Its
  conversations stay in the Inbox as history. The confirmation is the app's
  own dialog instead of the browser prompt, and a revoked authorization no
  longer leaves a warning behind. An account that is still connected
  elsewhere is still refused (migration 0037 narrows the unique index to
  rows holding a token).
- Switching a client off now stops its agents on WhatsApp and closes its
  portal, as the setting always claimed. It used to hide the web chat only.
- Removing a person from a client's portal access now asks first, in a
  dialog that says what goes (sign-in, notifications) and what stays (their
  conversations, unassigned in the inbox). Their name, email and password can
  be edited from the same list, and "Suspend" carries a help note saying it
  only blocks sign-in and is reversible.
- Voice notes recorded in the browser (playground, portal and web chat) are
  transcribed again. They were sent to the transcription provider named
  `audio.ogg` whatever their container, so Safari's mp4 and Chrome's webm
  recordings were rejected as corrupted and the agent only saw a placeholder;
  the file name now follows the audio's mime type.
- The playground no longer shows activity lines (took over, resolved) as
  if they were messages.
- The web chat widget now shows what a person writes after taking over a
  conversation, live, labelled with their name; it used to display only the
  agent's replies. A message sent after the conversation was resolved opens a
  new case, as on WhatsApp, instead of landing in the closed one.

- Inbox lists (portal and agency) order by the contact's last message instead
  of the row's last write, so opening, replying to, assigning or resolving a
  conversation no longer jumps it to the top.
- Switching between Open and Resolved in the portal no longer flashes the
  previous inbox's rows while the new list loads.

### Changed
- Playground conversations are rehearsals: they no longer appear in the
  client portal (conversation list, contact history, counters, reports).
  The agency inbox and dashboard still show them under the Playground channel.
- Creating a client asks only who the business is: industry, business type
  and name, all required before it can be created, plus an optional logo,
  and continues into creating its first agent. Everything about
  what the business does moved to the agent. The client's free-text `description` and
  `general_context`, the agent's `description`, `brief_goal` and
  `manual_context` (with `PUT /api/agents/{id}/context`) are gone: on upgrade
  a client's general context and an agent's manual context are appended to
  the agent's key info and policies, and a brief goal to its instructions;
  the descriptions never reached the model. Free-text industries are cleared.
  Knowledge keeps PDFs and Q&A pairs.
- The web chat widget is a channel of the client, next to its WhatsApp
  lines, instead of a setting on each agent: one per client, answered by the
  agent you assign, configured from the client's Channels tab. Existing
  widgets are carried over with their public id, so embedded snippets keep
  working; `widget_*` fields leave the agent API in favour of
  `/api/webchat/channels/{client_id}`.
- Image and audio recognition are on by default for new agents, and both
  switches now live under the advanced options of the model section instead
  of a section of their own.

## [0.4.0] - 2026-08-31

Upgrading: this release adds database migrations (applied automatically by the
Docker stack; run `alembic upgrade head` on local setups). The api image now
bundles ffmpeg for voice-note transcoding. The WhatsApp QR bridge is a new
service (Go): existing Baileys sessions cannot be migrated, so each connected
QR channel must scan the QR once after upgrading, and the bridge now needs a
session store (`WHATSAPP_STORE_URL`; the bundled compose points it at the
stack's Postgres).

### Changed

- The 24-hour reply window of the WhatsApp Cloud API is enforced by the send service itself (`services.reply_window`), so every path that delivers a free-form message meets it, not only the inbox routes.
- The system prompt states the agent's name, business and industry as fields instead of a sentence, so the model has no phrasing to repeat as an opening line.
- The portal's contact list is ordered by creation, newest first, and shows when each contact was added; editing a contact no longer moves it.
- The WhatsApp QR bridge (`apps/whatsapp`) was rewritten in Go on top of
  [whatsmeow](https://github.com/tulir/whatsmeow), replacing the Node.js
  service built on Baileys. The HTTP contract with the API, the port and the
  token auth are unchanged; sessions now live in whatsmeow's own SQL store
  (`WHATSAPP_STORE_URL`, SQLite by default or Postgres) instead of an
  encrypted blob in the backend database, reconnection is handled by the
  library, and the image ships a single static binary. Existing Baileys
  sessions cannot be migrated: after upgrading, each channel must scan the QR
  once more.
- Agent guidance moved from `CLAUDE.md` to `AGENTS.md`, with `CLAUDE.md`
  kept as a one-line pointer. Same pairing already used in `apps/web`, so
  contributors get the repo's conventions whichever coding agent they use.

### Added

- WhatsApp gestures on both channels (QR bridge and Cloud API), for the AI and
  for operators. The assistant's read receipts, typing indicator, emoji
  reactions and quoted replies, previously Cloud API only, now work on the QR
  bridge too. Operators get the same from the portal: hover a message to react
  with an emoji or to reply quoting it, and opening a thread blue-ticks the
  visitor's latest message. The customer's own reactions and quoted replies now
  reach the portal instead of being dropped (`messages.incoming_reaction`,
  migration 0027).
- Contact merge in the portal: fold a duplicate profile into a primary one.
  Conversations move over, empty fields fill in from the merged profile with
  the primary winning conflicts, notes combine, and the duplicate is deleted.
- Country-aware phone entry for contacts: a searchable country picker (emoji
  flag, localized names) with the dial code as a fixed prefix, storing digits
  only. Stored numbers render with flag, dial code and grouped digits, and the
  duplicate-number rejection now surfaces as a localized message.
- Debounced WhatsApp replies: instead of answering every message the moment it
  arrives, the assistant now waits for a quiet window (8 seconds by default,
  `REPLY_DEBOUNCE_SECONDS`) that restarts with each new visitor message, then
  answers the whole burst with a single reply — the way a person reads a run of
  messages before responding. Applies to both WhatsApp channels (Baileys bridge
  and Cloud API); set the window to `0` to restore the immediate
  one-reply-per-message behaviour. No schema change.
- Connection guides under `docs/connections/`: a step-by-step WhatsApp
  Business Cloud API setup guide (Meta app, phone number, permanent access
  token, app secret, webhook, go-live and troubleshooting), in English and
  Spanish, linked from the README.
- Mobile app for the client of an agency (`apps/mobile`, Expo/React Native, iOS
  and Android). Sign in with a server address plus the portal credentials the
  agency issued, and the business gets its conversations on a phone: read, take
  over from the assistant, reply. The agency's colour and logo arrive with the
  session, so one build serves every agency, and `brands/` plus a required
  `BRAND` at build time let an agency publish its own from the same source.
  It is not part of a server install and nothing else imports it - see
  `apps/mobile/README.md`.
- `POST /api/mobile/sign-in` and `GET /api/mobile/session`, which resolve a
  portal from its credentials and issue a bearer token. Portal routes accept
  that token alongside the cookie they already accepted, because a native client
  cannot rely on cookies surviving a restart. No schema change.

- Chat attachments across every channel (playground, agency inbox, client
  portal, widget, WhatsApp QR and WhatsApp Cloud API): images, voice notes,
  videos and files are persisted and rendered as real chat media instead of
  being flattened into text. The LLM keeps receiving text — transcripts and
  image descriptions are stored separately (`messages.llm_content`) so agents
  keep full context after a human takeover, including media sent by the
  operator.
- Operator media replies from the Inbox and the client portal: attach files,
  drag & drop with a pending-attachment preview, and record voice notes with a
  microphone button. Outbound audio is transcoded to ogg/opus (ffmpeg) with
  its duration so WhatsApp delivers it as a playable voice note; images,
  videos and documents are delivered through both WhatsApp channels.
- WhatsApp-style chat media UI: image lightbox with prev/next navigation over
  the whole conversation, multi-image grid with a "+N" overlay, inline video
  player, and a custom voice-note player (real waveform, click-to-seek,
  1x/1.5x/2x speed).
- "Shared content" drawer (Media / Links / Docs) in the Inbox and the client
  portal conversation headers.
- Lightweight markdown rendering in chat bubbles (bold, italics, code, lists,
  links) and clickable bare URLs.
- Client portal inbox parity with the agency inbox: search, Human/AI filter
  tabs, channel badges and readable channel labels.
- Widget file uploads (rate limited) and attachment rendering.
- Inbound WhatsApp videos (QR and Cloud API) are now stored and shown; they
  previously only contributed their caption.
- Chat widget polish: a greeting teaser bubble (using the agent's configured
  greeting) and an unread-count badge on the launcher, message timestamps in
  the bubbles, and a button for the visitor to download their own conversation
  as a text transcript. The embed's iframe now also allows the microphone.
- Per-client logo: upload a logo on the client's details page (PNG, JPG, WebP
  or SVG, up to 2 MB); it is shown in that client's chat widget and portal
  inbox, falling back to the agency logo. Logos are served with
  `X-Content-Type-Options: nosniff` and a locked-down `Content-Security-Policy`
  so an SVG logo cannot execute script when its URL is opened directly.
- Discord community link in the agency sidebar ("Join the community" /
  "Unirse a la comunidad"), opening the project Discord server in a new tab.
- Public `GET /api/auth/status` endpoint reporting whether the instance still
  needs its first agency and whether registration is open. The login page uses
  it to open straight into first-run setup on an empty database and to hide
  the register tab afterwards.

### Changed

- Portal sign-in is now only through portal users, managed from a new "Portal
  access" section on the client's portal tab (add, suspend, reactivate,
  remove). The shared email/password pair on the client is gone, closing the
  gap where credentials saved through the old form never appeared in the
  portal user list. Upgrading: the migration carries any remaining shared
  login over as a portal user, so existing credentials keep working;
  `portal_email`/`portal_password` disappear from the client API.
- Self-hosted instances are single-agency by default: the first registration
  creates the owner agency and closes public sign-up (further attempts return
  403). Upgrading: instances that already have an agency stop accepting new
  public registrations; set `ALLOW_MULTI_AGENCY=true` to keep the previous
  multi-agency behavior.

### Fixed

- A client portal served on its own domain no longer sends its signed-in people to `/login` over and over: the shell judged the page by its address, which the proxy keeps on the client's domain, and asked for the agency session.
- An empty portal inbox keeps the normal layout (search, status control,
  folder tabs, thread pane) instead of replacing the whole interface with the
  empty-state card.
- The inbox row time now shows when the contact last wrote instead of the
  conversation's last activity, which moved whenever the AI or an operator
  acted; sorting stays by activity.
- The reaction badge on media-only bubbles hangs off the bubble like WhatsApp
  instead of overlapping the timestamp, and the thread header keeps a single
  64px row in human mode so its divider lines up with the search row.
- The inbox closes a conversation gracefully when it no longer exists (deleted
  by another operator or a cleanup) instead of erroring on click or polling the
  stale thread forever.
- The database engine now sends TCP keepalives and recycles pooled connections
  after 4 minutes, so a NAT or pooler between the API and a remote Postgres can
  no longer leave silently dropped connections hanging until the kernel timeout.
- The custom domain section on the client portal tab renders as a proper form
  row with styled status and DNS instructions; its CSS classes were never
  defined, so the icon, input and buttons stacked unstyled.

### Known issues

- Resolved: voice notes through the WhatsApp QR channel are downloadable again.
  The 0.3.0 issue was a media upload bug in the pinned Baileys release, and the
  bridge no longer uses Baileys.

## [0.3.0] - 2026-08-20

Upgrading: this release adds a database migration (applied automatically by the
Docker stack; run `alembic upgrade head` on local setups).

### Added

- WhatsApp Cloud API channel (official Meta API), independent from the QR
  channel: a client can have both connected on different numbers.
  - Bring your own Meta app: phone number ID, optional WABA id, permanent
    access token and app secret. Secrets are encrypted at rest and write-only
    (never returned by the API).
  - Per-channel webhook with the Meta verify handshake and HMAC-SHA256
    signature validation over the raw request body. The UI shows the callback
    URL and verify token with copy buttons and the Meta setup steps.
  - Inbound text, image and audio. Media is downloaded from the Graph API and
    goes through the same transcription/description pipeline as the QR
    channel; Meta webhook retries are deduplicated by message id.
  - AI replies and human operator replies (Inbox and client portal) are
    delivered through the Graph API.
  - "Connect and verify" validates the credentials against the Graph API and
    captures the number and verified name.
  - New "WhatsApp API" card on the Channels page and on the client channels
    tab, plus an inbox filter and badge for the new channel.
- `META_GRAPH_BASE_URL` setting (optional) to pin a Graph API version or point
  the channel at a mock server.

### Changed

- The Baileys channel is now labeled "WhatsApp QR" across the UI to
  distinguish it from the official API channel.
- The inbound WhatsApp pipeline (dedupe, conversation lookup, media handling,
  human takeover, AI reply) is shared between both channels.

## [0.2.0] - 2026-08-20

Upgrading: this release adds a database migration (applied automatically by the
Docker stack; run `alembic upgrade head` on local setups) and a new backend
dependency (`pip install -r requirements.txt`).

### Added

- Custom tools for agents, configured from a new Tools tab on the agent page:
  - HTTP tools: user-defined endpoint with `{param}` path placeholders, method,
    body and query parameters, prompt instructions, optional auth headers
    (encrypted at rest) and timeout.
  - MCP servers: external servers over SSE or Streamable HTTP with optional
    auth headers. The connection must be tested (tools listed) before saving,
    and the discovered tool list is cached so chat requests never block on
    discovery.
- Tool-calling loop for both providers (OpenAI Responses API and Anthropic
  Messages API), capped per reply, with token usage summed across iterations.
  Agents without tools are unaffected.
- Tool usage recorded on each assistant reply and shown in the playground,
  including the error detail when a call fails. When a tool fails, the agent
  reports the information as unavailable instead of answering from memory.
- SSRF guard for HTTP tools: URLs resolving to private, loopback or reserved
  addresses are rejected and redirects are never followed. Self-hosted
  deployments can opt out with `TOOLS_ALLOW_PRIVATE_URLS`.
- Unread count and last-message preview on inbox conversations.
- Channel badge on inbox conversations.

### Fixed

- Spacing of stacked provider cards in settings.

### Documentation

- Full documentation site at [openlivery.com/docs](https://openlivery.com/docs) with per-feature guides in English and Spanish.
- README restructured around the documentation site, with each feature linking to its guide.
- Corrected the WhatsApp inbound route in `CLAUDE.md`.

## [0.1.0] - 2026-08-16

First tagged release.

### Added

- Multi-tenant, agency-scoped data model: agencies, users, clients, agents,
  conversations and messages, with every query isolated by `agency_id`.
- FastAPI backend with JWT auth in httpOnly cookies, SQLAlchemy models and
  Alembic migrations.
- Next.js web app: auth, dashboard, clients, agents, inbox, chat playground,
  settings, client portal and an embeddable chat widget.
- Typed i18n system (English default, Spanish) for all user-facing copy.
- WhatsApp integration through a Baileys bridge, with stateful sessions and a
  human/AI conversation mode toggle.
- AI chat over any OpenAI-compatible endpoint, with per-connection base URL and
  model configuration and connection testing.
- Knowledge documents: PDF text extraction, chunking, embedding and semantic
  retrieval assembled into the agent system prompt.
- Structured business brief for agents.
- Encryption at rest for AI API keys and WhatsApp session state.
- OpenAI and Anthropic model presets, including the GPT-5.6 family
  (`gpt-5.6-sol`, `gpt-5.6-terra`, `gpt-5.6-luna`) and the `gpt-transcribe`
  transcription model.

### Infrastructure

- Docker Compose stack with a Makefile wrapper for build, run, migrate and test.
- Single-origin Caddy gateway (`/api/*` to the backend, everything else to the
  frontend).
- Prebuilt images published to GHCR.
- Per-IP rate limiting on public and unauthenticated endpoints.
- Custom per-client portal domains with on-demand TLS.
- README and self-hosting guide.

[Unreleased]: https://github.com/sarrazola/openlivery/compare/v0.5.0...HEAD
[0.5.0]: https://github.com/sarrazola/openlivery/compare/v0.4.0...v0.5.0
[0.4.0]: https://github.com/sarrazola/openlivery/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/sarrazola/openlivery/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/sarrazola/openlivery/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/sarrazola/openlivery/releases/tag/v0.1.0
