package com.example.inbox.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import com.example.inbox.rules.RichText

/**
 * Chat text as a bubble draws it: the runs `RichText` found, each in its style.
 * Links keep the bubble's own colour and are underlined, since a bubble can sit
 * on the workspace colour, where a fixed link colour would not read.
 */
fun richText(text: String, onOpenLink: (String) -> Unit): AnnotatedString = buildAnnotatedString {
    val linkStyles = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))
    for (run in RichText.parse(text)) {
        when (run.style) {
            RichText.Style.PLAIN -> append(run.text)
            RichText.Style.BOLD -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(run.text) }
            RichText.Style.ITALIC -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(run.text) }
            RichText.Style.STRIKE -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(run.text) }
            RichText.Style.CODE -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(run.text) }
            RichText.Style.LINK -> {
                val url = run.url ?: run.text
                withLink(LinkAnnotation.Url(url, linkStyles) { onOpenLink(url) }) { append(run.text) }
            }
        }
    }
}
