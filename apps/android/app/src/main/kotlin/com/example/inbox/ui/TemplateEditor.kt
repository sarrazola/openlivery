package com.example.inbox.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.AppModel
import com.example.inbox.api.ApiException
import com.example.inbox.api.OutgoingFile
import com.example.inbox.api.PortalApi
import com.example.inbox.localization.AppLocale
import com.example.inbox.localization.SettingsStrings
import com.example.inbox.media.AttachmentCache
import com.example.inbox.rules.Templates
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * Creating a WhatsApp template the way the web does: header, message with
 * markup and variables, footer and buttons, with a preview and the samples
 * Meta reviews it with.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TemplateEditor(model: AppModel, onDone: (saved: Boolean) -> Unit) {
    val s = SettingsStrings.current
    val accent = LocalAccent.current
    val palette = accent.palette
    val session = model.session ?: return
    val server = model.server
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var language by remember { mutableStateOf(AppLocale.languageCode) }
    var category by remember { mutableStateOf("UTILITY") }
    var headerFormat by remember { mutableStateOf("NONE") }
    var headerText by remember { mutableStateOf("") }
    var sampleName by remember { mutableStateOf<String?>(null) }
    var sampleHandle by remember { mutableStateOf<String?>(null) }
    var sampleImage by remember { mutableStateOf<File?>(null) }
    var uploading by remember { mutableStateOf(false) }
    // A field value rather than a string: the markup buttons act on the selection.
    var body by remember { mutableStateOf(TextFieldValue("")) }
    var footer by remember { mutableStateOf("") }
    var buttons by remember { mutableStateOf<List<Templates.ButtonDraft>>(emptyList()) }
    var examples by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var askVariable by remember { mutableStateOf(false) }
    var variableName by remember { mutableStateOf("") }
    var buttonMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val draft = Templates.Draft(name, language, category, headerFormat, headerText, sampleHandle, body.text, footer, buttons, examples)
    val problems = Templates.problems(draft)

    fun apply(edit: Templates.Edit) { body = TextFieldValue(edit.text, TextRange(edit.start, edit.end)) }
    fun wrap(mark: String) = apply(Templates.wrap(body.text, body.selection.start, body.selection.end, mark))
    fun insert(piece: String) = apply(Templates.insert(body.text, body.selection.start, body.selection.end, piece))

    fun upload(uri: Uri, fallbackName: String) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: if (headerFormat == "DOCUMENT") "application/pdf" else "application/octet-stream"
        var picked = fallbackName
        resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.let { picked = it }
        }
        val target = AttachmentCache.stagingFile(picked.replace("/", "_"))
        val kind = headerFormat
        scope.launch {
            uploading = true; error = null
            try {
                resolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } } ?: throw IllegalStateException()
                val handle = PortalApi.uploadTemplateSample(server, session, OutgoingFile(target, picked, mime))
                // A sample belongs to the kind of header it was picked for, and that may no longer be the one chosen.
                if (kind != headerFormat) { target.delete(); return@launch }
                sampleHandle = handle
                sampleName = picked
                sampleImage = target.takeIf { mime.startsWith("image/") }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                if (failure is ApiException && failure.isUnauthorized) model.expireSession()
                target.delete()
                error = (failure as? ApiException)?.message ?: s.saveFailed
            } finally {
                uploading = false
            }
        }
    }
    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { upload(it, if (headerFormat == "VIDEO") "sample.mp4" else "sample.jpg") } }
    val pickDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { upload(it, "sample.pdf") } }

    fun headerLabel(format: String) = when (format) {
        "TEXT" -> s.headerText; "IMAGE" -> s.headerImage; "VIDEO" -> s.headerVideo; "DOCUMENT" -> s.headerDocument; "LOCATION" -> s.headerLocation
        else -> s.headerNone
    }
    fun headerIcon(format: String): ImageVector = when (format) {
        "IMAGE" -> Icons.Default.Image; "VIDEO" -> Icons.Default.Videocam; "LOCATION" -> Icons.Default.Place
        else -> Icons.Default.Description
    }
    fun buttonTitle(type: String) = when (type) { "URL" -> s.urlButton; "PHONE_NUMBER" -> s.phoneButton; "COPY_CODE" -> s.copyCode; else -> s.quickReply }

    BackHandler { if (!busy) onDone(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(s.newTemplate, s.cancel, onBack = { if (!busy) onDone(false) })
        Line()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FieldLabel(s.templateName)
            FormTextField(name, { name = it }, placeholder = s.templateNamePlaceholder, enabled = !busy)
            Text(s.templateNameHint, color = palette.muted, fontSize = 13.sp)
            FieldLabel(s.language)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Español", selected = language == "es") { language = "es" }
                Pill("English", selected = language == "en") { language = "en" }
            }
            FieldLabel(s.category)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill(s.utility, selected = category == "UTILITY") { category = "UTILITY" }
                Pill(s.marketing, selected = category == "MARKETING") { category = "MARKETING" }
            }

            FieldLabel(s.header)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Templates.headerFormats.forEach { format ->
                    // The kind stays put while its sample is on its way up.
                    Pill(headerLabel(format), selected = headerFormat == format, enabled = !uploading) {
                        // A sample belongs to the kind of file it was picked for.
                        if (format != headerFormat) { sampleHandle = null; sampleName = null; sampleImage = null }
                        headerFormat = format
                    }
                }
            }
            if (headerFormat == "TEXT") {
                FormTextField(headerText, { headerText = it }, enabled = !busy)
                Text(s.headerTextHint, color = palette.muted, fontSize = 13.sp)
            }
            if (draft.mediaHeader) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.canvas).clickable(enabled = !busy && !uploading) {
                    when (headerFormat) {
                        "DOCUMENT" -> pickDocument.launch(arrayOf("application/pdf"))
                        "VIDEO" -> pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        else -> pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(headerIcon(headerFormat), null, tint = accent.color, modifier = Modifier.size(28.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (uploading) s.uploading else sampleName ?: s.chooseSample, color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(s.sampleHint, color = palette.muted, fontSize = 12.sp)
                }
                if (uploading) CircularProgressIndicator(color = accent.color, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            }

            FieldLabel(s.body)
            OutlinedTextField(
                value = body, onValueChange = { body = it }, modifier = Modifier.fillMaxWidth(), enabled = !busy, minLines = 4, maxLines = 10,
                placeholder = { Text(s.bodyPlaceholder, color = palette.subtle) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.canvas, unfocusedContainerColor = palette.canvas,
                    focusedBorderColor = accent.color, unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = palette.ink, unfocusedTextColor = palette.ink, cursorColor = accent.color,
                ),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkupButton(Icons.Default.FormatBold, s.bold, !busy) { wrap("*") }
                MarkupButton(Icons.Default.FormatItalic, s.italic, !busy) { wrap("_") }
                MarkupButton(Icons.Default.FormatStrikethrough, s.strike, !busy) { wrap("~") }
                MarkupButton(Icons.Default.Code, s.code, !busy) { wrap("```") }
                Spacer(Modifier.weight(1f))
                Text("+ ${s.addVariable}", color = accent.color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(enabled = !busy) { variableName = ""; askVariable = true }.padding(6.dp))
            }
            Text("${body.text.length}/${Templates.BODY_LIMIT}", color = if (body.text.length > Templates.BODY_LIMIT) palette.danger else palette.muted, fontSize = 11.sp)
            Text(s.contactVariablesHint, color = palette.muted, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Templates.contactVariables.forEach { variable ->
                    Text(
                        "{{$variable}}", color = accent.color, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(accent.tint(0.08f)).clickable(enabled = !busy) { insert("{{$variable}}") }.padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            }
            Text(s.customVariableHint, color = palette.muted, fontSize = 13.sp)
            draft.customNames.forEach { variable ->
                FieldLabel("${s.example} {{$variable}}")
                FormTextField(examples[variable] ?: "", { examples = examples + (variable to it) }, enabled = !busy)
            }
            if (draft.customNames.isNotEmpty()) Text(s.examplesHint, color = palette.muted, fontSize = 13.sp)

            FieldLabel(s.footer)
            FormTextField(footer, { footer = it }, placeholder = s.footerPlaceholder, enabled = !busy)

            FieldLabel(s.buttons)
            buttons.forEachIndexed { index, button ->
                fun change(next: Templates.ButtonDraft) { buttons = buttons.toMutableList().also { it[index] = next } }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.raised).border(0.5.dp, palette.line, RoundedCornerShape(12.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(buttonTitle(button.type), color = palette.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(Icons.Default.Delete, contentDescription = s.delete, tint = palette.danger, modifier = Modifier.size(36.dp).clickable(enabled = !busy) { buttons = buttons.filterIndexed { i, _ -> i != index } }.padding(8.dp))
                    }
                    if (button.type != "COPY_CODE") FormTextField(button.text, { change(button.copy(text = it)) }, placeholder = s.buttonText, enabled = !busy)
                    if (button.type == "URL") {
                        FormTextField(button.url, { change(button.copy(url = it)) }, placeholder = "https://", enabled = !busy, keyboard = KeyboardType.Uri)
                        Text(s.buttonUrlHint, color = palette.muted, fontSize = 12.sp)
                        if (button.url.contains("{{1}}")) FormTextField(button.example, { change(button.copy(example = it)) }, placeholder = s.buttonExample, enabled = !busy)
                    }
                    if (button.type == "PHONE_NUMBER") FormTextField(button.phone, { change(button.copy(phone = it)) }, placeholder = "+57 300 123 4567", enabled = !busy, keyboard = KeyboardType.Phone)
                    if (button.type == "COPY_CODE") FormTextField(button.example, { change(button.copy(example = it)) }, placeholder = s.codeExample, enabled = !busy)
                }
            }
            if (buttons.size < Templates.MAX_BUTTONS) Box {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent.tint(0.08f)).clickable(enabled = !busy) { buttonMenu = true }.padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Default.Add, null, tint = accent.color, modifier = Modifier.size(18.dp))
                    Text(s.addButton, color = accent.color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                AppMenu(buttonMenu, onDismiss = { buttonMenu = false }) {
                    listOf("QUICK_REPLY", "URL", "PHONE_NUMBER", "COPY_CODE").forEach { type ->
                        AppMenuItem(buttonTitle(type)) { buttons = buttons + Templates.ButtonDraft(type); buttonMenu = false }
                    }
                }
            }

            // Preview
            Column(Modifier.fillMaxWidth().padding(top = 16.dp).clip(RoundedCornerShape(12.dp)).background(accent.tint(0.08f)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.previewTitle, color = accent.color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                if (body.text.isEmpty() && headerFormat == "NONE") Text(s.previewEmpty, color = palette.muted, fontSize = 13.sp)
                else {
                    val header = Templates.preview(headerText, examples)
                    if (headerFormat == "TEXT" && header.isNotEmpty()) Text(header, color = palette.ink, fontWeight = FontWeight.Bold)
                    if (draft.mediaHeader || headerFormat == "LOCATION") {
                        val bitmap = remember(sampleImage) { sampleImage?.let { file -> runCatching { BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 }) }.getOrNull() } }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        else Box(Modifier.fillMaxWidth().height(80.dp).clip(RoundedCornerShape(8.dp)).background(palette.canvas), contentAlignment = Alignment.Center) {
                            Icon(headerIcon(headerFormat), null, tint = palette.muted)
                        }
                    }
                    val text = Templates.preview(body.text, examples)
                    Text(remember(text) { richText(text) { url -> runCatching { uriHandler.openUri(url) } } }, color = palette.ink)
                    if (footer.isNotEmpty()) Text(footer, color = palette.muted, fontSize = 12.sp)
                    buttons.forEach { button ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(RoundedCornerShape(8.dp)).background(palette.surface), contentAlignment = Alignment.Center) {
                            Text(if (button.type == "COPY_CODE") s.copyCode else button.text.ifEmpty { "…" }, color = accent.color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            error?.let { Text(it, color = palette.danger) }
            Spacer(Modifier.height(12.dp))
            PrimaryButton(s.submit, enabled = problems.isEmpty() && !uploading, busy = busy) {
                scope.launch {
                    busy = true; error = null
                    try {
                        PortalApi.createTemplate(server, session, Templates.payload(draft))
                        onDone(true)
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: ApiException) {
                        if (failure.isUnauthorized) model.expireSession()
                        error = if (failure.status == 409) s.duplicate else failure.message
                    } catch (failure: Exception) {
                        error = s.saveFailed
                    }
                    busy = false
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (askVariable) {
        AlertDialog(
            onDismissRequest = { askVariable = false },
            title = { Text(s.variableName) },
            text = { FormTextField(variableName, { variableName = it }, placeholder = s.variablePlaceholder) },
            confirmButton = {
                TextButton({
                    val cleaned = Templates.cleanVariableName(variableName)
                    if (cleaned.isNotEmpty()) insert("{{$cleaned}}")
                    askVariable = false
                }) { Text(s.addVariable) }
            },
            dismissButton = { TextButton({ askVariable = false }) { Text(s.cancel) } },
        )
    }
}

@Composable
private fun MarkupButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    val palette = LocalAccent.current.palette
    Box(Modifier.size(width = 36.dp, height = 32.dp).clip(RoundedCornerShape(8.dp)).background(palette.canvas).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = label, tint = palette.ink, modifier = Modifier.size(18.dp))
    }
}
