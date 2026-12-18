package com.example.inbox.localization

/** Typed directory copy in the same languages as the inbox. */
class ContactsStrings(
    val title: String, val subtitle: String, val search: String, val newContact: String, val empty: String, val emptyHint: String, val noMatches: String,
    val back: String, val close: String, val cancel: String, val save: String, val edit: String, val name: String, val phone: String, val email: String,
    val phoneHint: String, val invalidPhone: String, val invalidEmail: String, val notes: String, val notesHint: String, val noNotes: String, val unnamed: String,
    val history: String, val noHistory: String, val open: String, val resolved: String, val human: String, val ai: String,
    val start: String, val send: String, val chooseLine: String, val noLine: String, val message: String, val startHint: String, val templateHint: String,
    val retry: String, val loadFailed: String, val saveFailed: String, val sendFailed: String, val noPhone: String, val existing: String,
    val conversation: String, val conversations: String, val openCase: String, val openCases: String, val noMessages: String, val duplicatePhone: String,
    val tags: String, val editTags: String, val noTags: String, val noTagsDefined: String, val done: String,
    val block: String, val unblock: String, val blockedBadge: String, val hardBlockedBadge: String, val blockTitle: String, val blockUpgradeTitle: String,
    val blockSoft: String, val blockSoftCopy: String, val blockHard: String, val blockHardCopy: String, val blockHardNoWhatsapp: String,
    val blockHardWindow: String, val blockOnWhatsapp: String, val blockUnblockCopy: String, val blockFailed: String,
    val delete: String, val deleteTitle: String, val deleteWarning: String, val deleteTypeName: String, val deleteWord: String,
    val deleteConfirm: String, val deleteFailed: String, val merge: String, val mergeTitle: String, val mergeDescription: String,
    val mergePrimaryLabel: String, val mergeNoCandidates: String, val mergeWarning: String, val mergeConfirm: String, val mergeFailed: String,
    val allTags: String, val dates: String, val clearDates: String, val last7: String, val last30: String, val thisMonth: String, val lastMonth: String,
    val customDates: String, val from: String, val to: String, val applyDates: String, val noHistoryInRange: String,
    val moreActions: String, val copyPhone: String, val copyEmail: String, val copied: String, val fieldsHeading: String, val fieldsEmpty: String,
) {
    /** Why WhatsApp cannot block this contact right now, when the server said. */
    fun hardUnavailable(reason: String?): String? = when (reason) {
        "no_whatsapp_api" -> blockHardNoWhatsapp
        "window_closed" -> blockHardWindow
        else -> null
    }

    companion object {
        val current: ContactsStrings get() = AppLocale.pick(en, es)

        val en = ContactsStrings(
            title = "Contacts", subtitle = "People behind your conversations", search = "Search name, phone or email", newContact = "New contact",
            empty = "No contacts yet", emptyHint = "Add a contact or wait for someone to write to your inbox.", noMatches = "No matching contacts",
            back = "Back", close = "Close", cancel = "Cancel", save = "Save contact", edit = "Edit contact", name = "Name", phone = "Phone", email = "Email",
            phoneHint = "Include the country code, for example +57 300 123 4567.", invalidPhone = "Enter a valid phone number with its country code.", invalidEmail = "Enter a valid email address.",
            notes = "Contact notes", notesHint = "Visible to your team. These notes stay with the contact.", noNotes = "No notes yet", unnamed = "Contact",
            history = "Conversation history", noHistory = "No conversations yet", open = "Open", resolved = "Resolved", human = "Team", ai = "Assistant",
            start = "Start conversation", send = "Send message", chooseLine = "Choose a WhatsApp line", noLine = "No WhatsApp line is available to start a conversation.",
            message = "Message", startHint = "This sends a message to the contact and assigns the new conversation to you.",
            templateHint = "This line needs an approved template for the first message.",
            retry = "Try again", loadFailed = "Could not load contacts", saveFailed = "Could not save this contact", sendFailed = "Could not start the conversation",
            noPhone = "Add a phone number to start a conversation.", existing = "There is already an open conversation on this line.",
            conversation = "conversation", conversations = "conversations", openCase = "open", openCases = "open", noMessages = "No messages yet", duplicatePhone = "A contact with this phone number already exists.",
            tags = "Tags", editTags = "Edit tags", noTags = "No tags", noTagsDefined = "No tags yet. Create them in Settings.", done = "Done",
            block = "Block", unblock = "Unblock", blockedBadge = "Blocked", hardBlockedBadge = "Blocked on WhatsApp",
            blockTitle = "Block {name}?", blockUpgradeTitle = "Block {name} on WhatsApp?", blockSoft = "Soft block",
            blockSoftCopy = "Their messages are kept but nobody answers them: the agent does not reply and spends no tokens, nothing rings, and their conversations leave the inbox. They can keep writing and notice nothing.",
            blockHard = "Hard block",
            blockHardCopy = "Everything a soft block does, and WhatsApp blocks them too: they can no longer write to this number, and you cannot write to them.",
            blockHardNoWhatsapp = "Not available: this contact has not written to a WhatsApp API number.",
            blockHardWindow = "Not available: WhatsApp only blocks people who wrote in the last 24 hours.",
            blockOnWhatsapp = "Block on WhatsApp too",
            blockUnblockCopy = "You can unblock them any time from Contacts, which lifts both. What they wrote while blocked is not answered; their next message opens a fresh conversation.",
            blockFailed = "Could not update the block",
            delete = "Delete", deleteTitle = "Delete {name}",
            deleteWarning = "This deletes the contact and every conversation with them ({count}), with all their messages. It cannot be undone.",
            deleteTypeName = "Type \"{word}\" to confirm", deleteWord = "DELETE", deleteConfirm = "Delete contact and conversations",
            deleteFailed = "Could not delete this contact", merge = "Merge", mergeTitle = "Merge {name}",
            mergeDescription = "Combine two profiles into one, with all their conversations. The primary contact's details win when both have a value.",
            mergePrimaryLabel = "Primary contact (the one that stays)", mergeNoCandidates = "There is no other contact to merge with.",
            mergeWarning = "{merged} will be deleted and their conversations will move to {primary}.", mergeConfirm = "Merge contact",
            mergeFailed = "Could not merge these contacts", allTags = "All", dates = "Dates", clearDates = "Clear dates", last7 = "Last 7 days", last30 = "Last 30 days",
            thisMonth = "This month", lastMonth = "Last month", customDates = "Custom", from = "From", to = "To", applyDates = "Apply", noHistoryInRange = "No conversations in that range.",
            moreActions = "More actions", copyPhone = "Copy phone number", copyEmail = "Copy e-mail", copied = "Copied", fieldsHeading = "Details",
            fieldsEmpty = "Nothing saved yet. The agent fills these in conversation, or edit the contact.",
        )

        val es = ContactsStrings(
            title = "Contactos", subtitle = "Las personas de tu bandeja", search = "Buscar nombre, teléfono o correo", newContact = "Nuevo contacto",
            empty = "Todavía no hay contactos", emptyHint = "Agrega un contacto o espera a que alguien escriba a tu bandeja.", noMatches = "No hay contactos que coincidan",
            back = "Atrás", close = "Cerrar", cancel = "Cancelar", save = "Guardar contacto", edit = "Editar contacto", name = "Nombre", phone = "Teléfono", email = "Correo",
            phoneHint = "Incluye el código de país, por ejemplo +57 300 123 4567.", invalidPhone = "Escribe un teléfono válido con el código de país.", invalidEmail = "Escribe un correo válido.",
            notes = "Notas del contacto", notesHint = "Visibles para tu equipo. Estas notas se guardan con el contacto.", noNotes = "Todavía no hay notas", unnamed = "Contacto",
            history = "Historial de conversaciones", noHistory = "Todavía no hay conversaciones", open = "Abierta", resolved = "Resuelta", human = "Equipo", ai = "Asistente",
            start = "Iniciar conversación", send = "Enviar mensaje", chooseLine = "Elige una línea de WhatsApp", noLine = "No hay una línea de WhatsApp disponible para iniciar una conversación.",
            message = "Mensaje", startHint = "Esto envía un mensaje al contacto y te asigna la nueva conversación.",
            templateHint = "Esta línea necesita una plantilla aprobada para el primer mensaje.",
            retry = "Reintentar", loadFailed = "No pudimos cargar los contactos", saveFailed = "No pudimos guardar el contacto", sendFailed = "No pudimos iniciar la conversación",
            noPhone = "Agrega un teléfono para iniciar una conversación.", existing = "Ya existe una conversación abierta en esta línea.",
            conversation = "conversación", conversations = "conversaciones", openCase = "abierta", openCases = "abiertas", noMessages = "Sin mensajes todavía", duplicatePhone = "Ya existe un contacto con este teléfono.",
            tags = "Etiquetas", editTags = "Editar etiquetas", noTags = "Sin etiquetas", noTagsDefined = "Todavía no hay etiquetas. Créalas en Configuración.", done = "Listo",
            block = "Bloquear", unblock = "Desbloquear", blockedBadge = "Bloqueado", hardBlockedBadge = "Bloqueado en WhatsApp",
            blockTitle = "¿Bloquear a {name}?", blockUpgradeTitle = "¿Bloquear a {name} en WhatsApp?", blockSoft = "Bloqueo suave",
            blockSoftCopy = "Sus mensajes se guardan pero nadie los responde: el agente no contesta ni gasta tokens, no suena ninguna notificación, y sus conversaciones salen de la bandeja. Puede seguir escribiendo y no nota nada.",
            blockHard = "Bloqueo total",
            blockHardCopy = "Todo lo del bloqueo suave, y además WhatsApp lo bloquea: ya no puede escribirle a este número, y tú tampoco puedes escribirle.",
            blockHardNoWhatsapp = "No disponible: este contacto no ha escrito a un número de la API de WhatsApp.",
            blockHardWindow = "No disponible: WhatsApp solo bloquea a quien escribió en las últimas 24 horas.",
            blockOnWhatsapp = "Bloquear también en WhatsApp",
            blockUnblockCopy = "Puedes desbloquearlo cuando quieras desde Contactos, y eso quita los dos. Lo que escribió mientras estuvo bloqueado no se responde; su siguiente mensaje abre una conversación nueva.",
            blockFailed = "No se pudo actualizar el bloqueo",
            delete = "Eliminar", deleteTitle = "Eliminar a {name}",
            deleteWarning = "Se eliminarán el contacto y todas sus conversaciones ({count}), con todos sus mensajes. No se puede deshacer.",
            deleteTypeName = "Escribe \"{word}\" para confirmar", deleteWord = "ELIMINAR", deleteConfirm = "Eliminar contacto y conversaciones",
            deleteFailed = "No pudimos eliminar el contacto", merge = "Fusionar", mergeTitle = "Fusionar a {name}",
            mergeDescription = "Combina dos perfiles en uno, con todas sus conversaciones. Si ambos tienen un dato, gana el del contacto principal.",
            mergePrimaryLabel = "Contacto principal (el que se conserva)", mergeNoCandidates = "No hay otro contacto con quien fusionar.",
            mergeWarning = "{merged} se eliminará y sus conversaciones pasarán a {primary}.", mergeConfirm = "Fusionar contacto",
            mergeFailed = "No pudimos fusionar los contactos", allTags = "Todas", dates = "Fechas", clearDates = "Quitar fechas", last7 = "Últimos 7 días", last30 = "Últimos 30 días",
            thisMonth = "Este mes", lastMonth = "Mes pasado", customDates = "Otro", from = "Desde", to = "Hasta", applyDates = "Aplicar", noHistoryInRange = "No hay conversaciones en ese rango.",
            moreActions = "Más acciones", copyPhone = "Copiar número de teléfono", copyEmail = "Copiar correo", copied = "Copiado", fieldsHeading = "Datos",
            fieldsEmpty = "Nada guardado aún. El agente los completa en la conversación, o edita el contacto.",
        )
    }
}
