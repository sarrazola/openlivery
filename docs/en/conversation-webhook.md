# Conversation webhook

> Leer en español: [conversation-webhook.md](../es/conversation-webhook.md)

When a conversation is resolved, OpenLivery can post its data to an address of
another system: a CRM, a spreadsheet, an automation tool or your own backend.
That is who the contact is, where they came from, who helped them, what was done
and how it ended, never the messages. What the other system does with it is up
to you.

It is the counterpart of the [template webhooks](template-webhooks.md): there,
another system calls OpenLivery to send a message; here, OpenLivery calls
another system to report a conversation.

## Set it up

1. Open the client and go to **Webhooks**, block **Send data to other systems**.
2. **Connect** and paste the URL the other system gives you. It has to accept a
   `POST` with JSON and answer with a 2xx code.
3. If that system asks for authentication, **Add authentication** takes the
   header and the value it gives you.
4. **Test connection** posts a sample, marked `"test": true`, with the client's own
   contact fields in it.

Each client has one URL. Switched off, nothing is sent and nothing is kept
to be sent later.

## When it is sent

Once per conversation, about a minute after it is resolved, whoever resolved
it: the agent, a person, the contact from the web chat, the closing message of
the follow-ups or the idle timer. A resolved conversation never reopens; the
contact's next message starts a new one, with its own delivery.

A conversation a person took over is resolved only by a person, so it is sent
when somebody presses **Resolve**.

Every channel is included, phone calls too. Playground conversations and
history imported with an account are not.

## Authentication

Most tools only need the URL, which is long, random and private. If the other
system requires a token or an API key, add the header its documentation
indicates, for example:

| Header | Value |
| --- | --- |
| `Authorization` | `Bearer <token>` |
| `X-Api-Key` | `<key>` |

Up to ten headers go with every delivery. They are stored encrypted and never
shown again, only replaced. With your own backend, choose any value and check
it there to know the call comes from here.

## Retries

Any answer other than 2xx, a redirect included, or none within 10 seconds
counts as a failure. It is tried again after 1 minute, 5 minutes, 30 minutes,
2 hours, 6 hours and 12 hours, and then given up on. The screen shows how the
last delivery went.

`id` is the same on every attempt of a delivery. Keep the ones you processed
and skip the repeats: an answer that got lost on the way back looks like a
failure from here.

## What it carries

```json
{
  "id": "e2387d4b-982f-478c-b101-91108d156a8a",
  "event": "conversation.resolved",
  "created_at": "2026-12-16T02:12:25Z",
  "test": false,
  "client": { "id": "...", "name": "Aurora Clinic" },
  "agent": { "id": "...", "name": "Sofia" },
  "contact": {
    "id": "...",
    "name": "Ana Gomez",
    "whatsapp_name": "Ana",
    "phone": "+573001234567",
    "email": "ana@example.com",
    "notes": null,
    "fields": { "city": "Medellin", "budget": null },
    "tags": ["VIP"],
    "identities": [{ "channel": "instagram", "user_id": "178...", "username": "ana.g" }],
    "is_blocked": false,
    "created_at": "2026-12-16T01:50:21Z"
  },
  "conversation": {
    "id": "...",
    "status": "resolved",
    "channel": "whatsapp_cloud",
    "account": { "id": "...", "name": "Front desk", "phone": "+576015550100" },
    "started_by": "contact",
    "handled_by": "ai",
    "assignee": null,
    "team": null,
    "started_at": "2026-12-16T01:50:21Z",
    "first_reply_at": "2026-12-16T01:50:30Z",
    "taken_over_at": null,
    "last_message_at": "2026-12-16T02:10:02Z",
    "resolved_at": "2026-12-16T02:12:25Z",
    "first_reply_seconds": 9,
    "duration_seconds": 1324,
    "messages": { "contact": 6, "ai": 5, "human": 0 },
    "summary": null
  },
  "resolution": { "by": "agent", "name": "Sofia", "reason": "Appointment booked", "at": "2026-12-16T02:12:25Z" },
  "acquisition": {
    "platform": "meta",
    "type": "ad",
    "id": "120256213026040242",
    "title": "Teeth whitening",
    "text": "Book your assessment",
    "url": "https://fb.me/...",
    "media_type": "image",
    "click_id": { "name": "ctwa_clid", "value": "..." }
  },
  "timeline": [
    { "event": "escalated", "at": "...", "by": "Sofia", "details": { "target": "Front desk", "reason": "Asks about financing" } }
  ],
  "actions": [
    { "name": "book_appointment", "arguments": { "date": "2026-12-18", "time": "15:00" }, "ok": true, "at": "..." }
  ],
  "call": null
}
```

A value that is not known is `null`; the keys are always there. New fields may
be added; existing ones are not renamed or removed. Times are UTC.

| Field | What it is |
| --- | --- |
| `contact.id` | The person, the same in every conversation they have with the client, also on channels without a phone number. |
| `contact.phone` | In international form (E.164), the one most CRMs expect: `+573001234567`. Mexican and Brazilian mobiles are sent as they are dialled today, not in the older form WhatsApp reports. A number saved without its country code goes as it was saved. |
| `contact.fields` | Every contact field the client defined, by key, answered or not. A field added later shows up on its own. |
| `conversation.id` | The case. A [template webhook](template-webhooks.md) answers with the same id, so a reminder can be matched with how it ended. |
| `conversation.channel` | `whatsapp_cloud`, `whatsapp` (QR), `instagram`, `messenger`, `telegram`, `widget` (web chat) or `phone`. |
| `conversation.account` | Which of the client's numbers or accounts it ran on. `null` in the web chat. |
| `conversation.started_by` | `contact`, or `business` when the first message was yours. |
| `conversation.handled_by` | `human` when a person took it over or replied at some point, else `ai`. |
| `conversation.summary` | Only when somebody asked for one in the portal. |
| `resolution.by` | `agent`, `person`, `contact` (ended the web chat), `no_answer` (the follow-ups got no reply), `inactivity` (the idle timer) or `call_ended`. |
| `resolution.reason` | The agent's own words, when it was the agent. |
| `acquisition` | The ad or post the conversation came from. Today it is known on WhatsApp Cloud API numbers, where Meta reports it. `null` means unknown, not organic. |
| `acquisition.type` | `ad` or `post`; `id` is the id of that ad or post. |
| `timeline` | What happened to the conversation, in order: escalations, transfers, teams, who took it over. |
| `actions` | The tools the agent used, with what it sent and whether they worked. |
| `call` | For `phone`: `started_at`, `ended_at`, `duration_seconds`, `end_reason` and `summary`. |

The text of the messages, the files and what the AI cost are never sent.

## Private addresses

Addresses that resolve to a private, loopback or reserved network are refused,
as with [custom tools](custom-tools.md). A self-hosted install that needs one
sets `TOOLS_ALLOW_PRIVATE_URLS=true`.

## API

Agency session required, under `/api/clients/{client_id}/conversation-webhook`:

| Call | What it does |
| --- | --- |
| `GET` | The address, whether it is on, whether it has authentication and how the last delivery went; `null` without one. |
| `PUT` | Sets `url`, `is_enabled` and `headers`. Headers left out stay as they are; `{}` removes them. |
| `POST /test` | Posts the sample and answers `{"ok", "error"}`. |
| `GET /sample` | The sample, without sending it. |
| `DELETE` | Removes the address and what was waiting. |

`error` is `timeout`, `unreachable`, `private`, `unreadable` or `http_<status>`.
