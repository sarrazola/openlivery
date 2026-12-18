import Foundation

/// Typed directory copy in the same languages as the inbox.
struct ContactsStrings {
    let title, subtitle, search, newContact, empty, emptyHint, noMatches: String
    let back, close, cancel, save, edit, name, phone, email, phoneHint, invalidPhone, invalidEmail: String
    let notes, notesHint, noNotes, unnamed, history, noHistory, open, resolved, human, ai: String
    let start, send, chooseLine, noLine, message, startHint, templateHint, templates, noTemplates: String
    let value, preview, chooseTemplate, retry, loadFailed, saveFailed, sendFailed, noPhone, existing: String
    let conversation, conversations, openCase, openCases, noMessages, duplicatePhone: String
    let tags, editTags, noTags, noTagsDefined, done: String
    let moreActions, block, unblock, blockedBadge, hardBlockedBadge, blockTitle, blockUpgradeTitle, blockSoft, blockSoftCopy: String
    let blockHard, blockHardCopy, blockHardNoWhatsapp, blockHardWindow, blockOnWhatsapp, blockUnblockCopy, blockFailed: String
    let delete, deleteTitle, deleteWarning, deleteTypeName, deleteWord, deleteConfirm, deleteFailed: String
    let merge, mergeTitle, mergeDescription, mergePrimaryLabel, mergeNoCandidates, mergeWarning, mergeConfirm, mergeFailed: String
    let fieldsHeading, fieldsEmpty: String
    let allTags, historyDates, historyLast7, historyLast30, historyThisMonth, historyLastMonth, historyCustom: String
    let historyFrom, historyTo, historyApply, historyClear, noHistoryInRange: String
    let copyPhone, copyEmail, copied: String

    static var current: ContactsStrings { AppLocale.pick(en, es) }

    static let en = ContactsStrings(
        title: "Contacts", subtitle: "People behind your conversations", search: "Search name, phone or email", newContact: "New contact",
        empty: "No contacts yet", emptyHint: "Add a contact or wait for someone to write to your inbox.", noMatches: "No matching contacts",
        back: "Back", close: "Close", cancel: "Cancel", save: "Save contact", edit: "Edit contact", name: "Name", phone: "Phone", email: "Email",
        phoneHint: "Include the country code, for example +57 300 123 4567.", invalidPhone: "Enter a valid phone number with its country code.", invalidEmail: "Enter a valid email address.",
        notes: "Contact notes", notesHint: "Visible to your team. These notes stay with the contact.", noNotes: "No notes yet", unnamed: "Contact",
        history: "Conversation history", noHistory: "No conversations yet", open: "Open", resolved: "Resolved", human: "Team", ai: "Assistant",
        start: "Start conversation", send: "Send message", chooseLine: "Choose a WhatsApp line", noLine: "No WhatsApp line is available to start a conversation.",
        message: "Message", startHint: "This sends a message to the contact and assigns the new conversation to you.",
        templateHint: "Choose an approved template to send the first message on this line.", templates: "Approved templates", noTemplates: "No approved templates are available for this line.",
        value: "Value", preview: "Preview", chooseTemplate: "Choose a template", retry: "Try again", loadFailed: "Could not load contacts", saveFailed: "Could not save this contact", sendFailed: "Could not start the conversation",
        noPhone: "Add a phone number to start a conversation.", existing: "There is already an open conversation on this line.",
        conversation: "conversation", conversations: "conversations", openCase: "open", openCases: "open", noMessages: "No messages yet", duplicatePhone: "A contact with this phone number already exists.",
        tags: "Tags", editTags: "Edit tags", noTags: "No tags", noTagsDefined: "No tags yet. Create them in Settings.", done: "Done",
        moreActions: "More actions", block: "Block", unblock: "Unblock", blockedBadge: "Blocked", hardBlockedBadge: "Blocked on WhatsApp",
        blockTitle: "Block {name}?", blockUpgradeTitle: "Block {name} on WhatsApp?", blockSoft: "Soft block",
        blockSoftCopy: "Their messages are kept but nobody answers them: the agent does not reply and spends no tokens, nothing rings, and their conversations leave the inbox. They can keep writing and notice nothing.",
        blockHard: "Hard block",
        blockHardCopy: "Everything a soft block does, and WhatsApp blocks them too: they can no longer write to this number, and you cannot write to them.",
        blockHardNoWhatsapp: "Not available: this contact has not written to a WhatsApp API number.",
        blockHardWindow: "Not available: WhatsApp only blocks people who wrote in the last 24 hours.",
        blockOnWhatsapp: "Block on WhatsApp too",
        blockUnblockCopy: "You can unblock them any time from Contacts, which lifts both. What they wrote while blocked is not answered; their next message opens a fresh conversation.",
        blockFailed: "Could not update the block",
        delete: "Delete", deleteTitle: "Delete {name}",
        deleteWarning: "This deletes the contact and every conversation with them ({count}), with all their messages. It cannot be undone.",
        deleteTypeName: "Type \"{word}\" to confirm", deleteWord: "DELETE", deleteConfirm: "Delete contact and conversations", deleteFailed: "Could not delete this contact",
        merge: "Merge", mergeTitle: "Merge {name}",
        mergeDescription: "Combine two profiles into one, with all their conversations. The primary contact's details win when both have a value.",
        mergePrimaryLabel: "Primary contact (the one that stays)", mergeNoCandidates: "There is no other contact to merge with.",
        mergeWarning: "{merged} will be deleted and their conversations will move to {primary}.", mergeConfirm: "Merge contact", mergeFailed: "Could not merge these contacts",
        fieldsHeading: "Details", fieldsEmpty: "Nothing saved yet. The agent fills these in conversation, or edit the contact.",
        allTags: "All", historyDates: "Dates", historyLast7: "Last 7 days", historyLast30: "Last 30 days", historyThisMonth: "This month", historyLastMonth: "Last month",
        historyCustom: "Custom range", historyFrom: "From", historyTo: "To", historyApply: "Apply", historyClear: "Clear dates", noHistoryInRange: "No conversations in that range.",
        copyPhone: "Copy phone number", copyEmail: "Copy e-mail", copied: "Copied"
    )

    static let es = ContactsStrings(
        title: "Contactos", subtitle: "Las personas de tu bandeja", search: "Buscar nombre, teléfono o correo", newContact: "Nuevo contacto",
        empty: "Todavía no hay contactos", emptyHint: "Agrega un contacto o espera a que alguien escriba a tu bandeja.", noMatches: "No hay contactos que coincidan",
        back: "Atrás", close: "Cerrar", cancel: "Cancelar", save: "Guardar contacto", edit: "Editar contacto", name: "Nombre", phone: "Teléfono", email: "Correo",
        phoneHint: "Incluye el código de país, por ejemplo +57 300 123 4567.", invalidPhone: "Escribe un teléfono válido con el código de país.", invalidEmail: "Escribe un correo válido.",
        notes: "Notas del contacto", notesHint: "Visibles para tu equipo. Estas notas se guardan con el contacto.", noNotes: "Todavía no hay notas", unnamed: "Contacto",
        history: "Historial de conversaciones", noHistory: "Todavía no hay conversaciones", open: "Abierta", resolved: "Resuelta", human: "Equipo", ai: "Asistente",
        start: "Iniciar conversación", send: "Enviar mensaje", chooseLine: "Elige una línea de WhatsApp", noLine: "No hay una línea de WhatsApp disponible para iniciar una conversación.",
        message: "Mensaje", startHint: "Esto envía un mensaje al contacto y te asigna la nueva conversación.",
        templateHint: "Elige una plantilla aprobada para enviar el primer mensaje por esta línea.", templates: "Plantillas aprobadas", noTemplates: "No hay plantillas aprobadas disponibles para esta línea.",
        value: "Valor", preview: "Vista previa", chooseTemplate: "Elige una plantilla", retry: "Reintentar", loadFailed: "No pudimos cargar los contactos", saveFailed: "No pudimos guardar el contacto", sendFailed: "No pudimos iniciar la conversación",
        noPhone: "Agrega un teléfono para iniciar una conversación.", existing: "Ya existe una conversación abierta en esta línea.",
        conversation: "conversación", conversations: "conversaciones", openCase: "abierta", openCases: "abiertas", noMessages: "Sin mensajes todavía", duplicatePhone: "Ya existe un contacto con este teléfono.",
        tags: "Etiquetas", editTags: "Editar etiquetas", noTags: "Sin etiquetas", noTagsDefined: "Todavía no hay etiquetas. Créalas en Configuración.", done: "Listo",
        moreActions: "Más acciones", block: "Bloquear", unblock: "Desbloquear", blockedBadge: "Bloqueado", hardBlockedBadge: "Bloqueado en WhatsApp",
        blockTitle: "¿Bloquear a {name}?", blockUpgradeTitle: "¿Bloquear a {name} en WhatsApp?", blockSoft: "Bloqueo suave",
        blockSoftCopy: "Sus mensajes se guardan pero nadie los responde: el agente no contesta ni gasta tokens, no suena ninguna notificación, y sus conversaciones salen de la bandeja. Puede seguir escribiendo y no nota nada.",
        blockHard: "Bloqueo total",
        blockHardCopy: "Todo lo del bloqueo suave, y además WhatsApp lo bloquea: ya no puede escribirle a este número, y tú tampoco puedes escribirle.",
        blockHardNoWhatsapp: "No disponible: este contacto no ha escrito a un número de la API de WhatsApp.",
        blockHardWindow: "No disponible: WhatsApp solo bloquea a quien escribió en las últimas 24 horas.",
        blockOnWhatsapp: "Bloquear también en WhatsApp",
        blockUnblockCopy: "Puedes desbloquearlo cuando quieras desde Contactos, y eso quita los dos. Lo que escribió mientras estuvo bloqueado no se responde; su siguiente mensaje abre una conversación nueva.",
        blockFailed: "No pudimos actualizar el bloqueo",
        delete: "Eliminar", deleteTitle: "Eliminar a {name}",
        deleteWarning: "Se eliminarán el contacto y todas sus conversaciones ({count}), con todos sus mensajes. No se puede deshacer.",
        deleteTypeName: "Escribe \"{word}\" para confirmar", deleteWord: "ELIMINAR", deleteConfirm: "Eliminar contacto y conversaciones", deleteFailed: "No pudimos eliminar el contacto",
        merge: "Fusionar", mergeTitle: "Fusionar a {name}",
        mergeDescription: "Combina dos perfiles en uno, con todas sus conversaciones. Si ambos tienen un dato, gana el del contacto principal.",
        mergePrimaryLabel: "Contacto principal (el que se conserva)", mergeNoCandidates: "No hay otro contacto con quien fusionar.",
        mergeWarning: "{merged} se eliminará y sus conversaciones pasarán a {primary}.", mergeConfirm: "Fusionar contacto", mergeFailed: "No pudimos fusionar los contactos",
        fieldsHeading: "Datos", fieldsEmpty: "Nada guardado aún. El agente los completa en la conversación, o edita el contacto.",
        allTags: "Todas", historyDates: "Fechas", historyLast7: "Últimos 7 días", historyLast30: "Últimos 30 días", historyThisMonth: "Este mes", historyLastMonth: "Mes pasado",
        historyCustom: "Rango personalizado", historyFrom: "Desde", historyTo: "Hasta", historyApply: "Aplicar", historyClear: "Quitar fechas", noHistoryInRange: "No hay conversaciones en ese rango.",
        copyPhone: "Copiar número de teléfono", copyEmail: "Copiar correo", copied: "Copiado"
    )
}
