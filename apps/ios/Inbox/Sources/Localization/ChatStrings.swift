import Foundation

/// Typed conversation copy, selected using the device language.
struct ChatStrings {
    let ai, details, close, retry, cancel, save, done: String
    let open, resolved, resolve, resolveTitle, resolveHint, resolvedHint, resolveConfirm: String
    let assignee, unassigned, team, noTeam, me: String
    let contact, name, phone, email, notes, notesHint, noContact, history, noHistory, information, agent, visitor: String
    let windowClosed, windowHint: String
    let socialBlocked, socialWindowHint, socialDisconnected, socialAuthorization, socialControl: String
    let socialHumanOnly, socialHumanHint, unsupportedAttachment, socialLongText: String
    let sendTemplate, templates, noTemplates, templateValue, preview, send, chooseTemplate, actions: String
    let mediaLink, latitude, longitude, placeName, address, buttonCode, buttonLink: String
    let quote, quoting, cancelQuote, unavailableQuote, react, removeReaction: String
    let sent, delivered, read, pending, unknown, failed, activity, someone: String
    let loadFailed, updateFailed, newMessages, latest: String
    let shared, noMedia, canned, noCanned, searchReplies: String
    let file, removeFile, attachmentFailed, attachmentRetry, shareUnavailable, audioFailed, openFile, viewImage: String
    let caption, attached, pickFailed, recordFailed, notifications: String
    let recordAudio, reviewAudio, review, audioReady, micUnavailable, recordingTooShort: String
    let blockContact: String
    let callTitle, callCaller, callDuration, callCost, callInProgress, callSummary, callNoReply, callNoReplyHint: String
    let buttonCopyCode: String
    let fromAd, fromPost, account: String
    let phonePause, keepManual: String
    let summarize, summaryTitle, summaryWriting, summaryMeta, summaryStale, summaryUpdate, summaryPrivate, summaryFailed: String
    let events: [String: String]

    static var current: ChatStrings { AppLocale.pick(en, es) }

    func delivery(_ label: String) -> String {
        switch label {
        case "sent": return sent
        case "delivered": return delivered
        case "read": return read
        case "pending": return pending
        case "failed": return failed
        default: return unknown
        }
    }

    /// Activity rows carry an event name and its variables; the actor is the sender.
    func activityLabel(_ message: Message) -> String {
        let event = message.activity?["event"]?.stringValue ?? ""
        guard let template = events[event] else { return message.content }
        var result = template
        var vars: [String: String] = [:]
        for (key, value) in message.activity ?? [:] { vars[key] = value.displayString }
        vars["actor"] = message.senderName?.isEmpty == false ? message.senderName! : someone
        for (key, value) in vars { result = result.replacingOccurrences(of: "{\(key)}", with: value) }
        result = result.replacingOccurrences(of: "\\{\\w+\\}", with: "", options: .regularExpression)
        return result
    }

    static let en = ChatStrings(
        ai: "AI", details: "Conversation details", close: "Close", retry: "Try again", cancel: "Cancel", save: "Save", done: "Done",
        open: "Open", resolved: "Resolved", resolve: "Resolve conversation", resolveTitle: "Resolve this conversation?",
        resolveHint: "This case will become read-only. The contact’s next message starts a new case.",
        resolvedHint: "This case is resolved. The contact’s next message starts a new conversation.",
        resolveConfirm: "Resolve", assignee: "Assigned to", unassigned: "Unassigned", team: "Team", noTeam: "No team", me: "You",
        contact: "Contact", name: "Name", phone: "Phone", email: "Email", notes: "Contact notes",
        notesHint: "Visible to your team. These notes are not sent to the contact.",
        noContact: "No linked contact", history: "Previous conversations", noHistory: "No other conversations", information: "Information", agent: "Assistant", visitor: "Contact",
        windowClosed: "WhatsApp reply window closed",
        windowHint: "Send an approved template to reach this contact. Free-form replies are available for 24 hours after they write.",
        socialBlocked: "Replies unavailable",
        socialWindowHint: "Wait for a new message from this contact. Templates cannot reopen this channel’s reply window.",
        socialDisconnected: "Reconnect this account from the channel settings on the web.",
        socialAuthorization: "Authorize this account again from the channel settings on the web.",
        socialControl: "Another application controls this conversation. Take control there before replying.",
        socialHumanOnly: "Human replies only",
        socialHumanHint: "The approved human support window is active. Automated replies are unavailable after 24 hours.",
        unsupportedAttachment: "This channel does not support this attachment. Instagram documents must be PDF files.",
        socialLongText: "Long Instagram replies are sent in multiple parts.",
        sendTemplate: "Send template", templates: "Approved templates",
        noTemplates: "No approved templates are available. Create and submit one from the inbox on the web.",
        templateValue: "Value", preview: "Preview", send: "Send", chooseTemplate: "Choose a template", actions: "Message actions",
        mediaLink: "Link to the {kind}", latitude: "Latitude", longitude: "Longitude", placeName: "Place name", address: "Address",
        buttonCode: "Code to copy", buttonLink: "Link for \"{text}\"",
        quote: "Reply to message", quoting: "Replying to", cancelQuote: "Cancel quoted reply", unavailableQuote: "Earlier message", react: "React", removeReaction: "Remove reaction",
        sent: "Sent", delivered: "Delivered", read: "Read", pending: "Sending", unknown: "Delivery unconfirmed", failed: "Delivery failed", activity: "Conversation activity", someone: "Someone",
        loadFailed: "Could not load conversation details", updateFailed: "Could not update this conversation", newMessages: "New messages", latest: "Go to latest message",
        shared: "Shared content", noMedia: "No attachments yet", canned: "Saved replies", noCanned: "No saved replies yet. Create them in the inbox on the web.", searchReplies: "Search saved replies",
        file: "Choose a file", removeFile: "Remove attachment", attachmentFailed: "Could not open this attachment", attachmentRetry: "Download again",
        shareUnavailable: "Opening files is unavailable on this device", audioFailed: "Could not load audio", openFile: "Open attachment", viewImage: "View full image",
        caption: "Add a caption", attached: "Ready to send", pickFailed: "Could not select that file", recordFailed: "Could not finish recording. Try again.",
        notifications: "Updates are paused while the app is in the background.",
        recordAudio: "Record audio", reviewAudio: "Stop and review audio", review: "Review", audioReady: "Audio message",
        micUnavailable: "The microphone is unavailable. Open the app directly on your phone and check microphone access in Settings.",
        recordingTooShort: "Recording is too short. Try again.",
        blockContact: "Block contact",
        callTitle: "Phone call", callCaller: "Caller", callDuration: "Duration", callCost: "Cost", callInProgress: "Call in progress", callSummary: "Summary",
        callNoReply: "Phone calls cannot be answered in writing",
        callNoReplyHint: "This is the transcript of the call. A message written here would not reach the caller.",
        buttonCopyCode: "Copy offer code",
        fromAd: "From an ad", fromPost: "From a post", account: "Account",
        phonePause: "Paused after a phone reply until {time}", keepManual: "Keep under human control",
        summarize: "Summarize conversation", summaryTitle: "Conversation summary", summaryWriting: "Writing the summary…",
        summaryMeta: "{count} messages · {when}", summaryStale: "New messages since this summary", summaryUpdate: "Update",
        summaryPrivate: "Only your team sees this. It is not sent to the customer.", summaryFailed: "Could not load the summary",
        events: [
            "resolved": "{actor} resolved the conversation", "reopened": "{actor} reopened the conversation", "reopened_by_contact": "The contact wrote again",
            "taken_over": "{actor} took over the conversation", "returned_to_ai": "{actor} returned the conversation to the assistant",
            "auto_resolved": "Resolved automatically after {hours} h without activity", "self_assigned": "{actor} is now handling the conversation",
            "resolved_by_agent": "{actor} resolved the conversation: {reason}", "closed_unanswered": "Resolved after {hours} h without an answer to the follow-ups",
            "closing_task_done": "{actor} ran the closing task: {tools}", "closing_task_skipped": "{actor} checked the closing task and had nothing to do", "closing_task_failed": "{actor} could not complete the closing task",
            "assigned": "{actor} assigned the conversation to {assignee}", "transferred": "{actor} transferred the conversation to {assignee}", "unassigned": "{actor} released the conversation",
            "started": "{actor} started the conversation", "team_assigned": "{actor} moved the conversation to {team}", "team_removed": "{actor} removed the conversation from {team}",
            "escalated": "{actor} escalated to {target}: {reason}",
            "archived": "{actor} archived the conversation", "unarchived": "{actor} restored the conversation from the archive",
            "blocked": "{actor} blocked the contact", "unblocked": "{actor} unblocked the contact; messages sent while blocked were not answered",
            "answered_from_phone": "{actor} replied from the phone; the AI is temporarily paused", "resumed_after_phone": "The phone pause ended; the AI can reply again",
        ]
    )

    static let es = ChatStrings(
        ai: "IA", details: "Detalles de la conversación", close: "Cerrar", retry: "Reintentar", cancel: "Cancelar", save: "Guardar", done: "Listo",
        open: "Abierta", resolved: "Resuelta", resolve: "Resolver conversación", resolveTitle: "¿Resolver esta conversación?",
        resolveHint: "Este caso quedará cerrado. El siguiente mensaje del contacto iniciará un caso nuevo.",
        resolvedHint: "Este caso está resuelto. El siguiente mensaje del contacto iniciará una conversación nueva.",
        resolveConfirm: "Resolver", assignee: "Responsable", unassigned: "Sin asignar", team: "Equipo", noTeam: "Sin equipo", me: "Tú",
        contact: "Contacto", name: "Nombre", phone: "Teléfono", email: "Correo", notes: "Notas del contacto",
        notesHint: "Visibles para tu equipo. Estas notas no se envían al contacto.",
        noContact: "Sin contacto vinculado", history: "Conversaciones anteriores", noHistory: "No hay otras conversaciones", information: "Información", agent: "Asistente", visitor: "Contacto",
        windowClosed: "La ventana de WhatsApp está cerrada",
        windowHint: "Envía una plantilla aprobada para contactar a esta persona. Puedes responder libremente durante 24 horas después de que te escriba.",
        socialBlocked: "No se puede responder",
        socialWindowHint: "Espera un mensaje nuevo de este contacto. Las plantillas no pueden reabrir la ventana de respuesta de este canal.",
        socialDisconnected: "Reconecta esta cuenta desde la configuración del canal en la web.",
        socialAuthorization: "Autoriza esta cuenta otra vez desde la configuración del canal en la web.",
        socialControl: "Otra aplicación controla esta conversación. Recupera el control allí antes de responder.",
        socialHumanOnly: "Solo respuestas humanas",
        socialHumanHint: "La ventana aprobada de atención humana está activa. Las respuestas automáticas no están disponibles después de 24 horas.",
        unsupportedAttachment: "Este canal no admite este adjunto. Los documentos de Instagram deben ser PDF.",
        socialLongText: "Las respuestas largas de Instagram se envían en varias partes.",
        sendTemplate: "Enviar plantilla", templates: "Plantillas aprobadas",
        noTemplates: "No hay plantillas aprobadas. Crea y envía una a revisión desde la bandeja en la web.",
        templateValue: "Valor", preview: "Vista previa", send: "Enviar", chooseTemplate: "Elige una plantilla", actions: "Acciones del mensaje",
        mediaLink: "Enlace al {kind}", latitude: "Latitud", longitude: "Longitud", placeName: "Nombre del lugar", address: "Dirección",
        buttonCode: "Código para copiar", buttonLink: "Enlace para \"{text}\"",
        quote: "Responder al mensaje", quoting: "Respondiendo a", cancelQuote: "Cancelar respuesta citada", unavailableQuote: "Mensaje anterior", react: "Reaccionar", removeReaction: "Quitar reacción",
        sent: "Enviado", delivered: "Entregado", read: "Leído", pending: "Enviando", unknown: "Entrega sin confirmar", failed: "Error de entrega", activity: "Actividad de la conversación", someone: "Alguien",
        loadFailed: "No se pudieron cargar los detalles", updateFailed: "No se pudo actualizar esta conversación", newMessages: "Mensajes nuevos", latest: "Ir al último mensaje",
        shared: "Contenido compartido", noMedia: "Todavía no hay adjuntos", canned: "Respuestas guardadas", noCanned: "Todavía no hay respuestas guardadas. Créalas desde la bandeja en la web.", searchReplies: "Buscar respuestas guardadas",
        file: "Elegir un archivo", removeFile: "Quitar adjunto", attachmentFailed: "No se pudo abrir este adjunto", attachmentRetry: "Descargar de nuevo",
        shareUnavailable: "Este dispositivo no permite abrir archivos", audioFailed: "No se pudo cargar el audio", openFile: "Abrir adjunto", viewImage: "Ver imagen completa",
        caption: "Añade un mensaje", attached: "Listo para enviar", pickFailed: "No se pudo seleccionar ese archivo", recordFailed: "No se pudo terminar la grabación. Inténtalo de nuevo.",
        notifications: "Las actualizaciones se pausan cuando la aplicación está en segundo plano.",
        recordAudio: "Grabar audio", reviewAudio: "Detener y revisar audio", review: "Revisar", audioReady: "Mensaje de audio",
        micUnavailable: "El micrófono no está disponible. Abre la app directamente en tu teléfono y revisa el acceso al micrófono en Ajustes.",
        recordingTooShort: "La grabación es demasiado corta. Inténtalo de nuevo.",
        blockContact: "Bloquear contacto",
        callTitle: "Llamada", callCaller: "Llamó", callDuration: "Duración", callCost: "Costo", callInProgress: "Llamada en curso", callSummary: "Resumen",
        callNoReply: "Las llamadas no se responden por escrito",
        callNoReplyHint: "Esta es la transcripción de la llamada. Un mensaje escrito aquí no le llegaría a quien llamó.",
        buttonCopyCode: "Copiar código de oferta",
        fromAd: "Desde un anuncio", fromPost: "Desde una publicación", account: "Cuenta",
        phonePause: "Pausa por respuesta desde el teléfono hasta {time}", keepManual: "Mantener el control humano",
        summarize: "Resumir conversación", summaryTitle: "Resumen de la conversación", summaryWriting: "Escribiendo el resumen…",
        summaryMeta: "{count} mensajes · {when}", summaryStale: "Hay mensajes nuevos desde este resumen", summaryUpdate: "Actualizar",
        summaryPrivate: "Solo lo ve tu equipo. No se envía al cliente.", summaryFailed: "No se pudo cargar el resumen",
        events: [
            "resolved": "{actor} resolvió la conversación", "reopened": "{actor} reabrió la conversación", "reopened_by_contact": "El contacto volvió a escribir",
            "taken_over": "{actor} tomó la conversación", "returned_to_ai": "{actor} devolvió la conversación al asistente",
            "auto_resolved": "Resuelta automáticamente tras {hours} h sin actividad", "self_assigned": "{actor} está atendiendo la conversación",
            "resolved_by_agent": "{actor} resolvió la conversación: {reason}", "closed_unanswered": "Resuelta después de {hours} h sin respuesta a los mensajes de seguimiento",
            "closing_task_done": "{actor} ejecutó la tarea de cierre: {tools}", "closing_task_skipped": "{actor} revisó la tarea de cierre y no había nada que hacer", "closing_task_failed": "{actor} no pudo completar la tarea de cierre",
            "assigned": "{actor} asignó la conversación a {assignee}", "transferred": "{actor} transfirió la conversación a {assignee}", "unassigned": "{actor} liberó la conversación",
            "started": "{actor} inició la conversación", "team_assigned": "{actor} movió la conversación a {team}", "team_removed": "{actor} quitó la conversación de {team}",
            "escalated": "{actor} escaló a {target}: {reason}",
            "archived": "{actor} archivó la conversación", "unarchived": "{actor} restauró la conversación del archivo",
            "blocked": "{actor} bloqueó el contacto", "unblocked": "{actor} desbloqueó el contacto; los mensajes enviados durante el bloqueo no se respondieron",
            "answered_from_phone": "{actor} respondió desde el teléfono; la IA está pausada temporalmente", "resumed_after_phone": "Terminó la pausa del teléfono; la IA puede responder de nuevo",
        ]
    )
}
