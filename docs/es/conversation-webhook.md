# Webhook de conversaciones

> Read in English: [conversation-webhook.md](../en/conversation-webhook.md)

Cuando una conversación se resuelve, OpenLivery puede enviar sus datos a una
dirección de otro sistema: un CRM, una hoja de cálculo, una herramienta de
automatización o tu propio backend. Es decir, quién es el contacto, de dónde
llegó, quién lo atendió, qué se hizo y cómo terminó, nunca los mensajes. Lo que
el otro sistema haga con los datos lo decides tú.

Es la contraparte de los [webhooks de plantilla](template-webhooks.md): allí
otro sistema llama a OpenLivery para enviar un mensaje; aquí OpenLivery llama a
otro sistema para reportar una conversación.

## Configurarlo

1. Abre el cliente y ve a **Webhooks**, bloque **Envío de datos a otros
   sistemas**.
2. **Conectar** y pega la URL que te da tu herramienta. Debe aceptar un `POST`
   con JSON y responder con un código 2xx.
3. Si tu herramienta requiere autenticación, usa **Agregar autenticación** para
   indicar la cabecera y su valor.
4. **Probar conexión** envía un ejemplo, marcado con `"test": true`, que ya trae
   los atributos de contacto del cliente.

Cada cliente tiene una URL. Si la desactivas, no se envía nada ni se guarda
para después.

## Cuándo se envía

Una vez por conversación, cerca de un minuto después de resolverse, sin
importar quién la resolvió: el agente, una persona, el contacto desde el chat
web, el mensaje de cierre de los seguimientos o el temporizador de
inactividad. Una conversación resuelta no se reabre; el siguiente mensaje del
contacto empieza otra, con su propio envío.

Una conversación que tomó una persona solo la resuelve una persona, así que se
envía cuando alguien presiona **Resolver**.

Incluye todos los canales, también las llamadas. No incluye las conversaciones
del playground ni el historial importado con una cuenta.

## Autenticación

La mayoría de las herramientas solo necesitan la URL, que es larga, aleatoria y
privada. Si la tuya requiere un token o una API key, agrega la cabecera que
indique su documentación, por ejemplo:

| Cabecera | Valor |
| --- | --- |
| `Authorization` | `Bearer <token>` |
| `X-Api-Key` | `<clave>` |

Admite hasta diez cabeceras, que se incluyen en todos los envíos. Se guardan
cifradas y no se vuelven a mostrar; solo se pueden reemplazar. En un backend
propio, define un valor y valídalo para confirmar el origen de los datos.

## Reintentos

Cualquier respuesta distinta de 2xx, incluida una redirección, o ninguna en 10
segundos cuenta como fallo. Se reintenta al minuto, a los 5 minutos, a los 30,
a las 2 horas, a las 6 y a las 12, y después se deja de intentar. La pantalla
muestra cómo terminó el último envío.

`id` es el mismo en todos los intentos de un envío. Guarda los que ya
procesaste e ignora los repetidos: una respuesta que se perdió en el camino de
vuelta parece un fallo desde aquí.

## Qué lleva

```json
{
  "id": "e2387d4b-982f-478c-b101-91108d156a8a",
  "event": "conversation.resolved",
  "created_at": "2026-12-16T02:12:25Z",
  "test": false,
  "client": { "id": "...", "name": "Clínica Aurora" },
  "agent": { "id": "...", "name": "Sofía" },
  "contact": {
    "id": "...",
    "name": "Ana Gómez",
    "whatsapp_name": "Ana",
    "phone": "+573001234567",
    "email": "ana@example.com",
    "notes": null,
    "fields": { "ciudad": "Medellín", "presupuesto": null },
    "tags": ["VIP"],
    "identities": [{ "channel": "instagram", "user_id": "178...", "username": "ana.g" }],
    "is_blocked": false,
    "created_at": "2026-12-16T01:50:21Z"
  },
  "conversation": {
    "id": "...",
    "status": "resolved",
    "channel": "whatsapp_cloud",
    "account": { "id": "...", "name": "Recepción", "phone": "+576015550100" },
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
  "resolution": { "by": "agent", "name": "Sofía", "reason": "Cita agendada", "at": "2026-12-16T02:12:25Z" },
  "acquisition": {
    "platform": "meta",
    "type": "ad",
    "id": "120256213026040242",
    "title": "Blanqueamiento dental",
    "text": "Agenda tu valoración",
    "url": "https://fb.me/...",
    "media_type": "image",
    "click_id": { "name": "ctwa_clid", "value": "..." }
  },
  "timeline": [
    { "event": "escalated", "at": "...", "by": "Sofía", "details": { "target": "Recepción", "reason": "Pregunta por financiamiento" } }
  ],
  "actions": [
    { "name": "agendar_cita", "arguments": { "fecha": "2026-12-18", "hora": "15:00" }, "ok": true, "at": "..." }
  ],
  "call": null
}
```

Un valor que no se conoce va en `null`; las claves siempre están. Se pueden
agregar campos nuevos; los que existen no se renombran ni se quitan. Las horas
van en UTC.

| Campo | Qué es |
| --- | --- |
| `contact.id` | La persona, la misma en todas sus conversaciones con el cliente, también en canales sin número de teléfono. |
| `contact.phone` | En formato internacional (E.164), el que espera la mayoría de los CRM: `+573001234567`. Los celulares de México y Brasil van como se marcan hoy, no en la forma antigua que reporta WhatsApp. Un número guardado sin código de país va tal como se guardó. |
| `contact.fields` | Todos los atributos de contacto que definió el cliente, por clave, respondidos o no. Uno que se agregue después aparece solo. |
| `conversation.id` | El caso. Un [webhook de plantilla](template-webhooks.md) responde con el mismo id, así que un recordatorio se puede cruzar con cómo terminó. |
| `conversation.channel` | `whatsapp_cloud`, `whatsapp` (QR), `instagram`, `messenger`, `telegram`, `widget` (chat web) o `phone`. |
| `conversation.account` | En cuál de los números o cuentas del cliente ocurrió. `null` en el chat web. |
| `conversation.started_by` | `contact`, o `business` cuando el primer mensaje fue tuyo. |
| `conversation.handled_by` | `human` cuando una persona la tomó o respondió en algún momento; si no, `ai`. |
| `conversation.summary` | Solo cuando alguien pidió uno en el portal. |
| `resolution.by` | `agent`, `person`, `contact` (terminó el chat web), `no_answer` (los seguimientos no tuvieron respuesta), `inactivity` (el temporizador de inactividad) o `call_ended`. |
| `resolution.reason` | En palabras del agente, cuando fue el agente. |
| `acquisition` | El anuncio o la publicación de donde vino la conversación. Hoy se conoce en los números de WhatsApp Cloud API, donde Meta lo informa. `null` significa desconocido, no orgánico. |
| `acquisition.type` | `ad` o `post`; `id` es el id de ese anuncio o publicación. |
| `timeline` | Lo que pasó con la conversación, en orden: escalamientos, transferencias, equipos, quién la tomó. |
| `actions` | Las herramientas que usó el agente, con lo que envió y si funcionaron. |
| `call` | Para `phone`: `started_at`, `ended_at`, `duration_seconds`, `end_reason` y `summary`. |

El texto de los mensajes, los archivos y lo que costó la IA nunca se envían.

## Direcciones privadas

Se rechazan las direcciones que resuelven a una red privada, de loopback o
reservada, igual que con las [herramientas personalizadas](custom-tools.md).
Una instalación propia que necesite una configura
`TOOLS_ALLOW_PRIVATE_URLS=true`.

## API

Requiere sesión de agencia, bajo `/api/clients/{client_id}/conversation-webhook`:

| Llamada | Qué hace |
| --- | --- |
| `GET` | La URL, si está activa, si tiene autenticación y cómo terminó el último envío; `null` si no hay. |
| `PUT` | Define `url`, `is_enabled` y `headers`. Si se omite `headers`, se conservan los actuales; `{}` los elimina. |
| `POST /test` | Envía el ejemplo y responde `{"ok", "error"}`. |
| `GET /sample` | El ejemplo, sin enviarlo. |
| `DELETE` | Elimina la dirección y lo que estaba en espera. |

`error` es `timeout`, `unreachable`, `private`, `unreadable` o `http_<código>`.
