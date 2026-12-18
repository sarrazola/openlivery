import Foundation

/// Team operations and reporting copy.
struct WorkspaceStrings {
    let title, subtitle, reportsSubtitle, back, teams, reports, people, online, away, me, changeAvailability, goOnline, goAway: String
    let newTeam, editTeam, noTeams, noTeamsHint, noTeamsReadOnlyHint, noMembers, defaultTeam, open, unassigned: String
    let teamName, description, strategy, roundRobin, leastBusy, roundRobinHint, leastBusyHint, channels, channelHint, members, defaultHint: String
    let save, cancel, duplicateName, saveFailed, loadFailed, retry: String
    let deleteTeam, deleteTitle, deleteDescription: String
    let days7, days30, days90, custom, from, to, localTime, seconds, minutes, hours, noData, noActivity, allTeams, allChannels, web: String
    let started, resolved, openNow, agentsOnline, inbound, humanReplies, aiReplies, activeContacts, firstReply, resolutionTime: String
    let daily, channelActivity, teamActivity, replies, assigned, currentHint, averageHint: String
    let tabSummary, tabConversations, allAgents, today, searchConversations, anyStatus, statusOpen, statusResolved: String
    let handledBy, handledByAny, handledByAI, handledByPerson, assignee, anyone, noMatches, noMatchesHint, unknownContact: String
    let rowFirstReply, rowResolution, rowReceived, rowAIReplies, rowHumanReplies, rowLastMessage, sourceAd, sourcePost: String
    let shownOf, loadMore, openFailed: String

    static var current: WorkspaceStrings { AppLocale.pick(en, es) }

    static let en = WorkspaceStrings(
        title: "Workspace", subtitle: "Your team and its activity", reportsSubtitle: "How the inbox is doing", back: "Back", teams: "Teams", reports: "Reports", people: "People", online: "Online", away: "Away", me: "You", changeAvailability: "Change availability", goOnline: "Go online", goAway: "Set away",
        newTeam: "New team", editTeam: "Edit team", noTeams: "No teams yet", noTeamsHint: "Create a team to route conversations to the right people.", noTeamsReadOnlyHint: "Your administrator can create teams to route conversations.", noMembers: "No members", defaultTeam: "Default", open: "open", unassigned: "unassigned",
        teamName: "Team name", description: "Description", strategy: "Assignment strategy", roundRobin: "Round robin", leastBusy: "Least busy", roundRobinHint: "Distribute conversations between available members in turn.", leastBusyHint: "Assign the available member with the fewest open conversations.", channels: "Channels", channelHint: "Choose the channels this team receives automatically.", members: "Members", defaultHint: "Default team for conversations without another routing match.",
        save: "Save team", cancel: "Cancel", duplicateName: "A team with this name already exists.", saveFailed: "Could not save the team", loadFailed: "Could not load workspace data", retry: "Try again",
        deleteTeam: "Delete team", deleteTitle: "Delete {name}", deleteDescription: "Its conversations keep their history and simply leave the tray. This does not delete any person.",
        days7: "7 days", days30: "30 days", days90: "90 days", custom: "Custom", from: "From", to: "To", localTime: "Local days", seconds: "s", minutes: "min", hours: "h", noData: "No data", noActivity: "No activity during this period", allTeams: "All teams", allChannels: "All channels", web: "Web chat",
        started: "Started", resolved: "Resolved", openNow: "Open now", agentsOnline: "People online", inbound: "Customer messages", humanReplies: "Team replies", aiReplies: "Assistant replies", activeContacts: "Active contacts", firstReply: "Average first reply", resolutionTime: "Average resolution time",
        daily: "Daily activity", channelActivity: "Started by channel", teamActivity: "Operator activity", replies: "Replies", assigned: "Assigned",
        currentHint: "Open now follows the selected filters. People online covers the whole workspace. Both are current totals; other figures cover the selected period.",
        averageHint: "Response and resolution times are averages. No data means no qualifying cases in the period.",
        tabSummary: "Summary", tabConversations: "Conversations", allAgents: "All agents", today: "Today", searchConversations: "Search by contact or phone",
        anyStatus: "Any status", statusOpen: "Open", statusResolved: "Resolved",
        handledBy: "Handled by", handledByAny: "AI or person", handledByAI: "AI", handledByPerson: "Person", assignee: "Assignee", anyone: "Anyone",
        noMatches: "No conversations match these filters", noMatchesHint: "Widen the range or clear a filter.", unknownContact: "Unknown",
        rowFirstReply: "First reply", rowResolution: "Resolution", rowReceived: "Received", rowAIReplies: "AI replies", rowHumanReplies: "Human replies", rowLastMessage: "Last message",
        sourceAd: "Ad", sourcePost: "Post",
        shownOf: "{from}–{to} of {total}", loadMore: "Load more", openFailed: "Could not open this conversation"
    )

    static let es = WorkspaceStrings(
        title: "Equipo", subtitle: "Tu equipo y su actividad", reportsSubtitle: "Cómo va la bandeja", back: "Atrás", teams: "Equipos", reports: "Reportes", people: "Personas", online: "En línea", away: "Ausente", me: "Tú", changeAvailability: "Cambiar disponibilidad", goOnline: "Estar en línea", goAway: "Marcar ausente",
        newTeam: "Nuevo equipo", editTeam: "Editar equipo", noTeams: "Todavía no hay equipos", noTeamsHint: "Crea un equipo para dirigir las conversaciones a las personas indicadas.", noTeamsReadOnlyHint: "Tu administrador puede crear equipos para asignar conversaciones.", noMembers: "Sin integrantes", defaultTeam: "Predeterminado", open: "abiertas", unassigned: "sin asignar",
        teamName: "Nombre del equipo", description: "Descripción", strategy: "Asignación", roundRobin: "Por turnos", leastBusy: "Menor carga", roundRobinHint: "Reparte las conversaciones por turnos entre los integrantes disponibles.", leastBusyHint: "Asigna al integrante disponible con menos conversaciones abiertas.", channels: "Canales", channelHint: "Elige los canales que este equipo recibe automáticamente.", members: "Integrantes", defaultHint: "Equipo predeterminado para conversaciones sin otra regla de asignación.",
        save: "Guardar equipo", cancel: "Cancelar", duplicateName: "Ya existe un equipo con este nombre.", saveFailed: "No pudimos guardar el equipo", loadFailed: "No pudimos cargar los datos del equipo", retry: "Reintentar",
        deleteTeam: "Eliminar equipo", deleteTitle: "Eliminar {name}", deleteDescription: "Sus conversaciones conservan el historial y solo salen de la bandeja. Esto no elimina a ninguna persona.",
        days7: "7 días", days30: "30 días", days90: "90 días", custom: "Otro", from: "Desde", to: "Hasta", localTime: "Días locales", seconds: "s", minutes: "min", hours: "h", noData: "Sin datos", noActivity: "No hay actividad durante este período", allTeams: "Todos los equipos", allChannels: "Todos los canales", web: "Chat web",
        started: "Iniciadas", resolved: "Resueltas", openNow: "Abiertas ahora", agentsOnline: "Personas en línea", inbound: "Mensajes de clientes", humanReplies: "Respuestas del equipo", aiReplies: "Respuestas del asistente", activeContacts: "Contactos activos", firstReply: "Primera respuesta promedio", resolutionTime: "Resolución promedio",
        daily: "Actividad diaria", channelActivity: "Iniciadas por canal", teamActivity: "Actividad por persona", replies: "Respuestas", assigned: "Asignadas",
        currentHint: "Abiertas ahora respeta los filtros. Personas en línea incluye todo el equipo. Ambas son cifras actuales; las demás corresponden al período seleccionado.",
        averageHint: "Los tiempos de respuesta y resolución son promedios. Sin datos significa que no hay casos aplicables en el período.",
        tabSummary: "Resumen", tabConversations: "Conversaciones", allAgents: "Todos los agentes", today: "Hoy", searchConversations: "Buscar por contacto o teléfono",
        anyStatus: "Cualquier estado", statusOpen: "Abierta", statusResolved: "Resuelta",
        handledBy: "Atendida por", handledByAny: "IA o persona", handledByAI: "IA", handledByPerson: "Persona", assignee: "Asignado", anyone: "Cualquiera",
        noMatches: "Ninguna conversación coincide con estos filtros", noMatchesHint: "Amplía el rango o quita un filtro.", unknownContact: "Desconocido",
        rowFirstReply: "Primera respuesta", rowResolution: "Resolución", rowReceived: "Recibidos", rowAIReplies: "Respuestas IA", rowHumanReplies: "Respuestas humanas", rowLastMessage: "Último mensaje",
        sourceAd: "Anuncio", sourcePost: "Publicación",
        shownOf: "{from}–{to} de {total}", loadMore: "Cargar más", openFailed: "No se pudo abrir esta conversación"
    )
}
