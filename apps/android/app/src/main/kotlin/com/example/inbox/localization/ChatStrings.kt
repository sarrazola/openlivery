package com.example.inbox.localization

import com.example.inbox.api.Message
import com.example.inbox.rules.InboxRules

/** Typed conversation copy, selected using the device language. */
class ChatStrings(
    val ai: String, val details: String, val close: String, val retry: String, val cancel: String, val save: String, val done: String,
    val open: String, val resolved: String, val resolve: String, val resolveTitle: String, val resolveHint: String, val resolvedHint: String,
    val resolveConfirm: String, val assignee: String, val unassigned: String, val team: String, val noTeam: String, val me: String,
    val agent: String, val visitor: String, val windowClosed: String, val windowHint: String, val socialBlocked: String, val socialWindowHint: String,
    val socialDisconnected: String, val socialAuthorization: String, val socialControl: String,
    val socialHumanOnly: String, val socialHumanHint: String, val unsupportedAttachment: String, val actions: String,
    val quote: String, val quoting: String, val cancelQuote: String, val unavailableQuote: String, val react: String, val removeReaction: String,
    val sent: String, val delivered: String, val read: String, val pending: String, val unknown: String, val failed: String, val someone: String,
    val newMessages: String, val latest: String, val updateFailed: String, val canned: String, val noCanned: String, val searchReplies: String,
    val file: String, val removeFile: String, val attachmentFailed: String, val attachmentRetry: String, val audioFailed: String, val openFile: String,
    val viewImage: String, val caption: String, val attached: String, val pickFailed: String, val recordFailed: String,
    val recordAudio: String, val audioReady: String, val micUnavailable: String, val recordingTooShort: String,
    val contact: String, val name: String, val phone: String, val email: String, val notes: String, val notesHint: String,
    val history: String, val noHistory: String, val loadFailed: String, val shared: String, val noMedia: String, val blockContact: String,
    val sendTemplate: String, val templates: String, val noTemplates: String, val templateValue: String, val preview: String,
    val mediaLink: String, val latitude: String, val longitude: String, val placeName: String, val address: String,
    val buttonCode: String, val buttonLink: String,
    val summarize: String, val summaryTitle: String, val summaryWriting: String, val summaryMeta: String, val summaryStale: String,
    val summaryUpdate: String, val summaryPrivate: String, val summaryFailed: String,
    val callNoReply: String, val callTitle: String, val callCaller: String, val callDuration: String, val callCost: String,
    val callInProgress: String, val callSummary: String, val phonePaused: String, val keepHuman: String, val fromAd: String, val fromPost: String,
    val copyOfferCode: String,
    val events: Map<String, String>,
) {
    /** What the person can do about a social channel that cannot be replied to. */
    fun socialHint(block: InboxRules.SocialBlock): String = when (block) {
        InboxRules.SocialBlock.DISCONNECTED -> socialDisconnected
        InboxRules.SocialBlock.AUTHORIZATION -> socialAuthorization
        InboxRules.SocialBlock.CONTROL -> socialControl
        InboxRules.SocialBlock.WINDOW -> socialWindowHint
    }

    fun delivery(label: String): String = when (label) {
        "sent" -> sent; "delivered" -> delivered; "read" -> read; "pending" -> pending; "failed" -> failed; else -> unknown
    }

    /** Activity rows carry an event name and its variables; the actor is the sender. */
    fun activityLabel(message: Message): String {
        val event = message.activityValue("event") ?: ""
        val template = events[event] ?: return message.content
        var result = template.replace("{actor}", message.senderName?.takeIf { it.isNotBlank() } ?: someone)
        Regex("\\{([a-z_]+)\\}").findAll(template).forEach { match ->
            val key = match.groupValues[1]
            if (key != "actor") result = result.replace("{$key}", message.activityValue(key) ?: "")
        }
        return result
    }

    companion object {
        val current: ChatStrings get() = AppLocale.pick(en, es)

        val en = ChatStrings(
            ai = "AI", details = "Conversation details", close = "Close", retry = "Try again", cancel = "Cancel", save = "Save", done = "Done",
            open = "Open", resolved = "Resolved", resolve = "Resolve", resolveTitle = "Resolve this conversation?",
            resolveHint = "This case will become read-only. The contact's next message starts a new case.",
            resolvedHint = "This case is resolved. The contact's next message starts a new conversation.",
            resolveConfirm = "Resolve", assignee = "Assigned to", unassigned = "Unassigned", team = "Team", noTeam = "No team", me = "You",
            agent = "Assistant", visitor = "Contact", windowClosed = "WhatsApp reply window closed",
            windowHint = "Send an approved template to reach this contact. Free-form replies are available for 24 hours after they write.",
            socialBlocked = "Replies unavailable", socialWindowHint = "Wait for a new message from this contact. Templates cannot reopen this channel's reply window.",
            socialDisconnected = "Reconnect this account from the channel settings on the web.",
            socialAuthorization = "Authorize this account again from the channel settings on the web.",
            socialControl = "Another application controls this conversation. Take control there before replying.",
            socialHumanOnly = "Human replies only", socialHumanHint = "The approved human support window is active. Automated replies are unavailable after 24 hours.",
            unsupportedAttachment = "This channel does not support this attachment. Instagram documents must be PDF files.", actions = "Message actions",
            quote = "Reply to message", quoting = "Replying to", cancelQuote = "Cancel quoted reply", unavailableQuote = "Earlier message", react = "React", removeReaction = "Remove reaction",
            sent = "Sent", delivered = "Delivered", read = "Read", pending = "Sending", unknown = "Delivery unconfirmed", failed = "Delivery failed", someone = "Someone",
            newMessages = "New messages", latest = "Go to latest message", updateFailed = "Could not update this conversation",
            canned = "Saved replies", noCanned = "No saved replies yet. Create them in Settings.", searchReplies = "Search saved replies",
            file = "Choose a file", removeFile = "Remove attachment", attachmentFailed = "Could not open this attachment", attachmentRetry = "Download again",
            audioFailed = "Could not load audio", openFile = "Open attachment", viewImage = "View full image",
            caption = "Add a caption", attached = "Ready to send", pickFailed = "Could not select that file", recordFailed = "Could not finish recording. Try again.",
            recordAudio = "Record audio", audioReady = "Audio message",
            micUnavailable = "The microphone is unavailable. Check microphone access in Settings.", recordingTooShort = "Recording is too short. Try again.",
            contact = "Contact", name = "Name", phone = "Phone", email = "Email", notes = "Contact notes",
            notesHint = "Visible to your team. These notes are not sent to the contact.",
            history = "Previous conversations", noHistory = "No other conversations", loadFailed = "Could not load conversation details",
            shared = "Shared content", noMedia = "No attachments yet", blockContact = "Block contact",
            sendTemplate = "Send template", templates = "Approved templates",
            noTemplates = "No approved templates are available. Create one in Settings and submit it for review.",
            templateValue = "Value", preview = "Preview", mediaLink = "Link to the {kind}", latitude = "Latitude", longitude = "Longitude",
            placeName = "Place name", address = "Address", buttonCode = "Code to copy", buttonLink = "Link for \"{text}\"",
            summarize = "Summarize conversation", summaryTitle = "Conversation summary", summaryWriting = "Writing the summary…",
            summaryMeta = "{count} messages · {when}", summaryStale = "New messages since this summary", summaryUpdate = "Update",
            summaryPrivate = "Only your team sees this. It is not sent to the customer.", summaryFailed = "Could not load the summary",
            events = mapOf(
                "resolved" to "{actor} resolved the conversation", "reopened" to "{actor} reopened the conversation", "reopened_by_contact" to "The contact wrote again",
                "taken_over" to "{actor} took over the conversation", "returned_to_ai" to "{actor} returned the conversation to the assistant",
                "auto_resolved" to "Resolved automatically after {hours} h without activity", "self_assigned" to "{actor} is now handling the conversation",
                "resolved_by_agent" to "{actor} resolved the conversation: {reason}", "closed_unanswered" to "Resolved after {hours} h without an answer to the follow-ups",
                "assigned" to "{actor} assigned the conversation to {assignee}", "unassigned" to "{actor} removed the assignment", "team_changed" to "{actor} moved the conversation to {team}",
                "blocked" to "{actor} blocked the contact", "unblocked" to "{actor} unblocked the contact; messages sent while blocked were not answered",
                "archived" to "{actor} archived the conversation", "unarchived" to "{actor} restored the conversation from the archive",
                "answered_from_phone" to "{actor} replied from the phone; the AI is temporarily paused",
                "resumed_after_phone" to "The phone pause ended; the AI can reply again",
            ),
            callNoReply = "This is a phone call. Messages cannot be sent to it from here.", callTitle = "Phone call", callCaller = "Caller",
            callDuration = "Duration", callCost = "Cost", callInProgress = "Call in progress", callSummary = "Summary",
            phonePaused = "Paused after a phone reply until {time}", keepHuman = "Keep under human control",
            fromAd = "From an ad", fromPost = "From a post", copyOfferCode = "Copy offer code",
        )

        val es = ChatStrings(
            ai = "IA", details = "Detalles de la conversación", close = "Cerrar", retry = "Reintentar", cancel = "Cancelar", save = "Guardar", done = "Listo",
            open = "Abierta", resolved = "Resuelta", resolve = "Resolver", resolveTitle = "¿Resolver esta conversación?",
            resolveHint = "Este caso quedará cerrado. El siguiente mensaje del contacto iniciará un caso nuevo.",
            resolvedHint = "Este caso está resuelto. El siguiente mensaje del contacto iniciará una conversación nueva.",
            resolveConfirm = "Resolver", assignee = "Responsable", unassigned = "Sin asignar", team = "Equipo", noTeam = "Sin equipo", me = "Tú",
            agent = "Asistente", visitor = "Contacto", windowClosed = "La ventana de WhatsApp está cerrada",
            windowHint = "Envía una plantilla aprobada para contactar a esta persona. Puedes responder libremente durante 24 horas después de que te escriba.",
            socialBlocked = "No se puede responder", socialWindowHint = "Espera un mensaje nuevo de este contacto. Las plantillas no pueden reabrir la ventana de respuesta de este canal.",
            socialDisconnected = "Reconecta esta cuenta desde la configuración del canal en la web.",
            socialAuthorization = "Autoriza esta cuenta otra vez desde la configuración del canal en la web.",
            socialControl = "Otra aplicación controla esta conversación. Recupera el control allí antes de responder.",
            socialHumanOnly = "Solo respuestas humanas", socialHumanHint = "La ventana aprobada de atención humana está activa. Las respuestas automáticas no están disponibles después de 24 horas.",
            unsupportedAttachment = "Este canal no admite este adjunto. Los documentos de Instagram deben ser PDF.", actions = "Acciones del mensaje",
            quote = "Responder al mensaje", quoting = "Respondiendo a", cancelQuote = "Cancelar respuesta citada", unavailableQuote = "Mensaje anterior", react = "Reaccionar", removeReaction = "Quitar reacción",
            sent = "Enviado", delivered = "Entregado", read = "Leído", pending = "Enviando", unknown = "Entrega sin confirmar", failed = "Error de entrega", someone = "Alguien",
            newMessages = "Mensajes nuevos", latest = "Ir al último mensaje", updateFailed = "No se pudo actualizar esta conversación",
            canned = "Respuestas guardadas", noCanned = "Todavía no hay respuestas guardadas. Créalas en Configuración.", searchReplies = "Buscar respuestas guardadas",
            file = "Elegir un archivo", removeFile = "Quitar adjunto", attachmentFailed = "No se pudo abrir este adjunto", attachmentRetry = "Descargar de nuevo",
            audioFailed = "No se pudo cargar el audio", openFile = "Abrir adjunto", viewImage = "Ver imagen completa",
            caption = "Añade un mensaje", attached = "Listo para enviar", pickFailed = "No se pudo seleccionar ese archivo", recordFailed = "No se pudo terminar la grabación. Inténtalo de nuevo.",
            recordAudio = "Grabar audio", audioReady = "Mensaje de audio",
            micUnavailable = "El micrófono no está disponible. Revisa el acceso al micrófono en Ajustes.", recordingTooShort = "La grabación es demasiado corta. Inténtalo de nuevo.",
            contact = "Contacto", name = "Nombre", phone = "Teléfono", email = "Correo", notes = "Notas del contacto",
            notesHint = "Visibles para tu equipo. Estas notas no se envían al contacto.",
            history = "Conversaciones anteriores", noHistory = "No hay otras conversaciones", loadFailed = "No se pudieron cargar los detalles",
            shared = "Contenido compartido", noMedia = "Todavía no hay adjuntos", blockContact = "Bloquear contacto",
            sendTemplate = "Enviar plantilla", templates = "Plantillas aprobadas",
            noTemplates = "No hay plantillas aprobadas. Crea una en Configuración y envíala a revisión.",
            templateValue = "Valor", preview = "Vista previa", mediaLink = "Enlace al {kind}", latitude = "Latitud", longitude = "Longitud",
            placeName = "Nombre del lugar", address = "Dirección", buttonCode = "Código para copiar", buttonLink = "Enlace para \"{text}\"",
            summarize = "Resumir conversación", summaryTitle = "Resumen de la conversación", summaryWriting = "Escribiendo el resumen…",
            summaryMeta = "{count} mensajes · {when}", summaryStale = "Hay mensajes nuevos desde este resumen", summaryUpdate = "Actualizar",
            summaryPrivate = "Solo lo ve tu equipo. No se envía al cliente.", summaryFailed = "No se pudo cargar el resumen",
            events = mapOf(
                "resolved" to "{actor} resolvió la conversación", "reopened" to "{actor} reabrió la conversación", "reopened_by_contact" to "El contacto volvió a escribir",
                "taken_over" to "{actor} tomó la conversación", "returned_to_ai" to "{actor} devolvió la conversación al asistente",
                "auto_resolved" to "Resuelta automáticamente tras {hours} h sin actividad", "self_assigned" to "{actor} está atendiendo la conversación",
                "resolved_by_agent" to "{actor} resolvió la conversación: {reason}", "closed_unanswered" to "Resuelta después de {hours} h sin respuesta a los mensajes de seguimiento",
                "assigned" to "{actor} asignó la conversación a {assignee}", "unassigned" to "{actor} quitó la asignación", "team_changed" to "{actor} pasó la conversación a {team}",
                "blocked" to "{actor} bloqueó el contacto", "unblocked" to "{actor} desbloqueó el contacto; los mensajes enviados durante el bloqueo no se respondieron",
                "archived" to "{actor} archivó la conversación", "unarchived" to "{actor} restauró la conversación del archivo",
                "answered_from_phone" to "{actor} respondió desde el teléfono; la IA está pausada temporalmente",
                "resumed_after_phone" to "Terminó la pausa del teléfono; la IA puede responder de nuevo",
            ),
            callNoReply = "Esta es una llamada. No se le pueden enviar mensajes desde aquí.", callTitle = "Llamada", callCaller = "Llamó",
            callDuration = "Duración", callCost = "Costo", callInProgress = "Llamada en curso", callSummary = "Resumen",
            phonePaused = "Pausa por respuesta desde el teléfono hasta {time}", keepHuman = "Mantener el control humano",
            fromAd = "Desde un anuncio", fromPost = "Desde una publicación", copyOfferCode = "Copiar código de oferta",
        )
    }
}
