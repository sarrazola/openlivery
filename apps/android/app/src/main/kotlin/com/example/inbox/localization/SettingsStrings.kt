package com.example.inbox.localization

/** Settings copy: the workspace catalogues and the account. */
class SettingsStrings(
    val title: String, val subtitle: String, val workspace: String, val account: String, val teams: String, val tags: String, val canned: String,
    val templates: String, val readOnly: String, val tagsHint: String, val newTag: String, val editTag: String, val tagName: String, val tagColor: String,
    val deleteTag: String, val deleteTagBody: String, val noTags: String, val contacts: String, val routesTo: String, val cannedHint: String,
    val newReply: String, val editReply: String, val shortcut: String, val shortcutHint: String, val content: String, val variablesHint: String,
    val deleteReply: String, val deleteReplyBody: String, val noCanned: String, val templatesHint: String, val noTemplates: String, val noLine: String,
    val pendingReview: String, val deleteTemplate: String, val deleteTemplateBody: String,
    val save: String, val cancel: String, val delete: String, val retry: String, val loadFailed: String, val saveFailed: String, val duplicate: String,
    val availability: String, val signOut: String,
    val newTemplate: String, val templateName: String, val templateNamePlaceholder: String, val templateNameHint: String, val language: String,
    val category: String, val utility: String, val marketing: String, val body: String, val bodyPlaceholder: String, val footer: String,
    val footerPlaceholder: String, val example: String, val examplesHint: String, val submit: String,
    val header: String, val headerNone: String, val headerText: String, val headerImage: String, val headerVideo: String, val headerDocument: String,
    val headerLocation: String, val headerTextHint: String, val sampleHint: String, val chooseSample: String, val uploading: String,
    val addVariable: String, val variableName: String, val variablePlaceholder: String, val contactVariablesHint: String, val customVariableHint: String,
    val buttons: String, val addButton: String, val quickReply: String, val urlButton: String, val phoneButton: String, val copyCode: String,
    val buttonText: String, val buttonUrl: String, val buttonUrlHint: String, val buttonPhone: String, val buttonExample: String, val codeExample: String,
    val previewTitle: String, val previewEmpty: String, val bold: String, val italic: String, val strike: String, val code: String,
) {
    fun status(value: String): String = when (value.uppercase()) {
        "APPROVED" -> AppLocale.pick("Approved", "Aprobada")
        "REJECTED" -> AppLocale.pick("Rejected", "Rechazada")
        "PENDING", "IN_REVIEW" -> pendingReview
        "PAUSED" -> AppLocale.pick("Paused", "Pausada")
        else -> value.lowercase().replaceFirstChar { it.uppercase() }
    }

    companion object {
        val current: SettingsStrings get() = AppLocale.pick(en, es)

        val en = SettingsStrings(
            title = "Settings", subtitle = "Your workspace and your account", workspace = "Workspace", account = "Account",
            teams = "Teams", tags = "Tags", canned = "Saved replies", templates = "WhatsApp templates", readOnly = "Your administrator manages this list.",
            tagsHint = "Label contacts to find them and route their conversations.", newTag = "New tag", editTag = "Edit tag", tagName = "Name", tagColor = "Color",
            deleteTag = "Delete tag?", deleteTagBody = "The tag is removed from every contact that has it.", noTags = "No tags yet", contacts = "contacts", routesTo = "Routes to",
            cannedHint = "Type / in a conversation to insert one.", newReply = "New reply", editReply = "Edit reply", shortcut = "Shortcut",
            shortcutHint = "Lowercase letters, numbers, - and _ only.", content = "Reply",
            variablesHint = "Variables: {contact_name}, {contact_phone}, {contact_email}, {agent_name}.",
            deleteReply = "Delete saved reply?", deleteReplyBody = "It stops being offered in conversations.", noCanned = "No saved replies yet",
            templatesHint = "Approved templates reach contacts outside the 24 hour window. Meta reviews each one.", noTemplates = "No templates yet",
            noLine = "Connect a WhatsApp Business line on the web to use templates.", pendingReview = "In review",
            deleteTemplate = "Delete template?", deleteTemplateBody = "It is removed from Meta and can no longer be sent.",
            save = "Save", cancel = "Cancel", delete = "Delete", retry = "Try again", loadFailed = "Could not load", saveFailed = "Could not save",
            duplicate = "That name is already in use.", availability = "Availability", signOut = "Sign out",
            newTemplate = "New template", templateName = "Name", templateNamePlaceholder = "order_ready", templateNameHint = "Lowercase letters, numbers and underscores.",
            language = "Language", category = "Category", utility = "Utility", marketing = "Marketing", body = "Message",
            bodyPlaceholder = "Hi {{name}}, your order {{order}} is ready.", footer = "Footer", footerPlaceholder = "Reply STOP to stop receiving messages.",
            example = "Example for", examplesHint = "Meta reviews the template with these examples.", submit = "Submit for review",
            header = "Header (optional)", headerNone = "None", headerText = "Text", headerImage = "Image", headerVideo = "Video", headerDocument = "Document",
            headerLocation = "Location", headerTextHint = "Up to 60 characters, one variable at most.", sampleHint = "Meta reviews the template with this sample file.",
            chooseSample = "Choose a sample", uploading = "Uploading…", addVariable = "Add variable", variableName = "Variable name", variablePlaceholder = "name",
            contactVariablesHint = "Contact variables fill themselves when sending:",
            customVariableHint = "Write {{name}} where the value changes per person: lowercase and underscores.", buttons = "Buttons (optional)", addButton = "Add button",
            quickReply = "Quick reply", urlButton = "Link", phoneButton = "Call", copyCode = "Copy code",
            buttonText = "Button text", buttonUrl = "Link", buttonUrlHint = "End it with {{1}} to fill a suffix when sending.", buttonPhone = "Phone number",
            buttonExample = "Example suffix", codeExample = "Example code", previewTitle = "Preview",
            previewEmpty = "Start typing to see the message as WhatsApp shows it.", bold = "Bold", italic = "Italic", strike = "Strikethrough", code = "Code",
        )

        val es = SettingsStrings(
            title = "Configuración", subtitle = "Tu espacio y tu cuenta", workspace = "Espacio de trabajo", account = "Cuenta",
            teams = "Equipos", tags = "Etiquetas", canned = "Respuestas guardadas", templates = "Plantillas de WhatsApp", readOnly = "Tu administrador gestiona esta lista.",
            tagsHint = "Etiqueta contactos para encontrarlos y dirigir sus conversaciones.", newTag = "Nueva etiqueta", editTag = "Editar etiqueta", tagName = "Nombre", tagColor = "Color",
            deleteTag = "¿Eliminar la etiqueta?", deleteTagBody = "Se quita de todos los contactos que la tienen.", noTags = "Todavía no hay etiquetas", contacts = "contactos", routesTo = "Dirige a",
            cannedHint = "Escribe / en una conversación para insertar una.", newReply = "Nueva respuesta", editReply = "Editar respuesta", shortcut = "Atajo",
            shortcutHint = "Solo minúsculas, números, - y _.", content = "Respuesta",
            variablesHint = "Variables: {contact_name}, {contact_phone}, {contact_email}, {agent_name}.",
            deleteReply = "¿Eliminar la respuesta guardada?", deleteReplyBody = "Deja de ofrecerse en las conversaciones.", noCanned = "Todavía no hay respuestas guardadas",
            templatesHint = "Las plantillas aprobadas llegan a contactos fuera de la ventana de 24 horas. Meta revisa cada una.", noTemplates = "Todavía no hay plantillas",
            noLine = "Conecta una línea de WhatsApp Business desde la web para usar plantillas.", pendingReview = "En revisión",
            deleteTemplate = "¿Eliminar la plantilla?", deleteTemplateBody = "Se elimina de Meta y ya no se puede enviar.",
            save = "Guardar", cancel = "Cancelar", delete = "Eliminar", retry = "Reintentar", loadFailed = "No se pudo cargar", saveFailed = "No se pudo guardar",
            duplicate = "Ese nombre ya está en uso.", availability = "Disponibilidad", signOut = "Salir",
            newTemplate = "Nueva plantilla", templateName = "Nombre", templateNamePlaceholder = "pedido_listo", templateNameHint = "Minúsculas, números y guiones bajos.",
            language = "Idioma", category = "Categoría", utility = "Utilidad", marketing = "Marketing", body = "Mensaje",
            bodyPlaceholder = "Hola {{nombre}}, tu pedido {{pedido}} está listo.", footer = "Pie", footerPlaceholder = "Responde BAJA para no recibir más mensajes.",
            example = "Ejemplo para", examplesHint = "Meta revisa la plantilla con estos ejemplos.", submit = "Enviar a revisión",
            header = "Encabezado (opcional)", headerNone = "Ninguno", headerText = "Texto", headerImage = "Imagen", headerVideo = "Video", headerDocument = "Documento",
            headerLocation = "Ubicación", headerTextHint = "Hasta 60 caracteres, una variable como máximo.", sampleHint = "Meta revisa la plantilla con este archivo de muestra.",
            chooseSample = "Elegir una muestra", uploading = "Subiendo…", addVariable = "Agregar variable", variableName = "Nombre de la variable", variablePlaceholder = "nombre",
            contactVariablesHint = "Variables de contacto, se completan al enviar:",
            customVariableHint = "Escribe {{nombre}} donde el valor cambia por persona: minúsculas y guiones bajos.", buttons = "Botones (opcional)", addButton = "Agregar botón",
            quickReply = "Respuesta rápida", urlButton = "Enlace", phoneButton = "Llamar", copyCode = "Copiar código",
            buttonText = "Texto del botón", buttonUrl = "Enlace", buttonUrlHint = "Termínalo en {{1}} para completar un sufijo al enviar.", buttonPhone = "Número de teléfono",
            buttonExample = "Sufijo de ejemplo", codeExample = "Código de ejemplo", previewTitle = "Vista previa",
            previewEmpty = "Empieza a escribir para ver el mensaje como lo muestra WhatsApp.", bold = "Negrita", italic = "Cursiva", strike = "Tachado", code = "Código",
        )
    }
}
