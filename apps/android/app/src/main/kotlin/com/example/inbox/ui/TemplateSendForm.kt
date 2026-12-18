package com.example.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.api.Template
import com.example.inbox.api.TemplateButton
import com.example.inbox.api.TemplateLocation
import com.example.inbox.api.TemplateSend
import com.example.inbox.localization.ChatStrings

/** The contact and agent values a template variable fills itself with. */
data class TemplateContactValues(val contactName: String = "", val contactPhone: String = "", val contactEmail: String = "", val agentName: String = "") {
    fun value(name: String): String = when (name) {
        "contact_name" -> contactName
        "contact_phone" -> contactPhone
        "contact_email" -> contactEmail
        "agent_name" -> agentName
        else -> ""
    }
}

/**
 * Everything a chosen template needs before it can be sent, the way the web
 * asks for it: the header's variable or media link, a location, one value per
 * body variable (named ones start filled from the contact) and a value for
 * each dynamic button. Produces the payload once nothing is missing.
 */
class TemplateSendDraft(val template: Template, contact: TemplateContactValues) {
    val values = mutableStateMapOf<String, String>().apply { template.parameters.forEach { put(it, contact.value(it)) } }
    var headerValue by mutableStateOf(template.header?.takeIf { it.format == "TEXT" }?.parameters?.firstOrNull()?.let { contact.value(it) } ?: "")
    var latitude by mutableStateOf("")
    var longitude by mutableStateOf("")
    var placeName by mutableStateOf("")
    var address by mutableStateOf("")
    val buttonValues = mutableStateListOf<String>().apply { repeat(template.buttons.size) { add("") } }

    val headerParameter: String? get() = template.header?.takeIf { it.format == "TEXT" }?.parameters?.firstOrNull()
    val mediaHeader: String? get() = template.header?.format?.takeIf { it in listOf("IMAGE", "VIDEO", "DOCUMENT") }
    val locationHeader: Boolean get() = template.header?.format == "LOCATION"
    val dynamicButtons: List<IndexedValue<TemplateButton>> get() = template.buttons.withIndex().filter { it.value.dynamic }

    val isComplete: Boolean
        get() {
            if (template.parameters.any { values[it].isNullOrBlank() }) return false
            if (headerParameter != null && headerValue.isBlank()) return false
            if (mediaHeader != null && !headerValue.trim().lowercase().startsWith("https://")) return false
            if (locationHeader && (latitude.trim().toDoubleOrNull() == null || longitude.trim().toDoubleOrNull() == null)) return false
            return dynamicButtons.none { buttonValues[it.index].isBlank() }
        }

    val payload: TemplateSend
        get() = TemplateSend(
            name = template.name, language = template.language,
            variables = template.parameters.map { (values[it] ?: "").trim() },
            headerValue = headerValue.trim(),
            location = if (locationHeader) TemplateLocation(latitude.trim().toDoubleOrNull() ?: 0.0, longitude.trim().toDoubleOrNull() ?: 0.0, placeName.trim(), address.trim()) else null,
            buttonValues = buttonValues.map { it.trim() },
        )

    /** The body with every variable the person has filled so far. */
    val preview: String
        get() = template.parameters.fold(template.body) { text, name ->
            val value = (values[name] ?: "").trim()
            if (value.isEmpty()) text else text.replace("{{$name}}", value)
        }
}

@Composable
fun TemplateSendForm(draft: TemplateSendDraft, enabled: Boolean) {
    val c = ChatStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        draft.headerParameter?.let { name -> TemplateField("${c.templateValue} {{$name}}", draft.headerValue, enabled) { draft.headerValue = it } }
        draft.mediaHeader?.let { kind ->
            TemplateField(c.mediaLink.replace("{kind}", kind.lowercase()), draft.headerValue, enabled, KeyboardType.Uri, "https://") { draft.headerValue = it }
        }
        if (draft.locationHeader) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) { TemplateField(c.latitude, draft.latitude, enabled, KeyboardType.Decimal, "4.6533") { draft.latitude = it } }
                Box(Modifier.weight(1f)) { TemplateField(c.longitude, draft.longitude, enabled, KeyboardType.Decimal, "-74.0836") { draft.longitude = it } }
            }
            TemplateField(c.placeName, draft.placeName, enabled) { draft.placeName = it }
            TemplateField(c.address, draft.address, enabled) { draft.address = it }
        }
        draft.template.parameters.forEach { name ->
            TemplateField("${c.templateValue} {{$name}}", draft.values[name] ?: "", enabled) { draft.values[name] = it }
        }
        draft.dynamicButtons.forEach { item ->
            val label = if (item.value.type == "COPY_CODE") c.buttonCode else c.buttonLink.replace("{text}", item.value.text)
            TemplateField(label, draft.buttonValues[item.index], enabled, placeholder = item.value.example) { draft.buttonValues[item.index] = it }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent.tint(0.08f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(c.preview, color = accent.color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            draft.template.header?.takeIf { it.format == "TEXT" && it.text.isNotEmpty() }?.let { header ->
                Text(draft.headerParameter?.let { header.text.replace("{{$it}}", draft.headerValue) } ?: header.text, color = palette.ink, fontWeight = FontWeight.Bold)
            }
            val body = draft.preview
            Text(remember(body) { richText(body) { url -> runCatching { uriHandler.openUri(url) } } }, color = palette.ink)
            if (draft.template.footer.isNotEmpty()) Text(draft.template.footer, color = palette.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 2.dp))
            draft.template.buttons.forEach { button ->
                Box(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(8.dp)).background(palette.surface), contentAlignment = Alignment.Center) {
                    Text(button.text, color = accent.color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun TemplateField(label: String, value: String, enabled: Boolean, keyboard: KeyboardType = KeyboardType.Text, placeholder: String = "", onChange: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = LocalAccent.current.palette.muted, fontSize = 13.sp)
        FormTextField(value, onChange, placeholder = placeholder, enabled = enabled, keyboard = keyboard)
    }
}
