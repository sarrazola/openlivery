package com.example.inbox.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.inbox.api.ApiException
import com.example.inbox.api.PortalApi
import com.example.inbox.api.Session
import com.example.inbox.api.Template
import com.example.inbox.api.TemplateSend
import com.example.inbox.localization.ChatStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Choosing an approved WhatsApp template and filling what it needs. */
@Composable
fun TemplatePicker(
    server: String, session: Session, contact: TemplateContactValues, externalError: String?,
    onExpired: () -> Unit, onClose: () -> Unit, onSend: suspend (TemplateSend) -> Boolean,
) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    var items by remember { mutableStateOf<List<Template>>(emptyList()) }
    var draft by remember { mutableStateOf<TemplateSendDraft?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(attempt) {
        loading = true; error = null; draft = null
        try {
            items = PortalApi.templates(server, session).filter { it.status == "APPROVED" }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiException && failure.isUnauthorized) onExpired()
            error = (failure as? ApiException)?.message ?: c.loadFailed
        }
        loading = false
    }

    SheetScaffold(c.templates, c.close, closeEnabled = !busy, onClose = onClose) {
        val chosen = draft
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(24.dp)) }
            items.isEmpty() && error == null -> Text(c.noTemplates, color = palette.muted, modifier = Modifier.padding(8.dp))
            // Once one is chosen the others fold away, so its form is not below a long list; tapping it brings them back.
            chosen != null -> ChoiceRow(chosen.template.name, chosen.template.language, selected = true, enabled = !busy) { draft = null }
            else -> items.forEach { item -> ChoiceRow(item.name, item.language, selected = false, enabled = !busy) { draft = TemplateSendDraft(item, contact) } }
        }
        if (chosen != null) {
            Spacer(Modifier.height(6.dp))
            TemplateSendForm(chosen, enabled = !busy)
            Spacer(Modifier.height(4.dp))
            PrimaryButton(c.sendTemplate, enabled = chosen.isComplete, busy = busy) {
                scope.launch {
                    busy = true; error = null
                    if (onSend(chosen.payload)) onClose() else error = c.updateFailed
                    busy = false
                }
            }
        }
        (externalError ?: error)?.let { message ->
            if (chosen == null) ErrorNotice(message, c.retry) { attempt += 1 } else Text(message, color = palette.danger, modifier = Modifier.padding(vertical = 4.dp))
        }
    }
}
