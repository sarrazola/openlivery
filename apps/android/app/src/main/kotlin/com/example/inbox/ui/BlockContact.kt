package com.example.inbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.inbox.api.ApiException
import com.example.inbox.api.Contact
import com.example.inbox.api.ContactBlockOptions
import com.example.inbox.api.PortalApi
import com.example.inbox.api.Session
import com.example.inbox.localization.ContactsStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The sheet that blocks a contact, raised from Contacts and from a thread's
 * details. It offers the two kinds of block and says what each does: a soft
 * block is internal (messages are kept, nobody answers, the person notices
 * nothing); a hard block also puts the person on WhatsApp's own block list.
 * WhatsApp accepts that only for someone who wrote to a WhatsApp API number
 * in the last 24 hours, so the sheet asks the server first and offers the hard
 * block only when it can go through.
 *
 * With `upgrade` the contact is already soft-blocked and only the hard block
 * is on offer.
 */
@Composable
fun BlockContactSheet(
    server: String, session: Session, contactId: String, name: String, upgrade: Boolean = false,
    onExpired: () -> Unit, onClose: () -> Unit, onBlocked: (Contact) -> Unit,
) {
    val cs = ContactsStrings.current
    val palette = LocalAccent.current.palette
    var options by remember(contactId) { mutableStateOf<ContactBlockOptions?>(null) }
    var hard by remember(contactId) { mutableStateOf(upgrade) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(contactId) {
        options = try {
            PortalApi.contactBlockOptions(server, session, contactId)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            if (failure is ApiException && failure.isUnauthorized) onExpired()
            // Without an answer the soft block still works; the hard one stays off.
            ContactBlockOptions()
        }
    }

    val hardAvailable = options?.hardAvailable == true
    val reason = options?.takeIf { !it.hardAvailable }?.let { cs.hardUnavailable(it.hardUnavailableReason) }
    val wantsHard = hard && hardAvailable

    SheetScaffold((if (upgrade) cs.blockUpgradeTitle else cs.blockTitle).replace("{name}", name), cs.close, closeEnabled = !busy, onClose = onClose) {
        if (!upgrade) ChoiceRow(cs.blockSoft, cs.blockSoftCopy, selected = !wantsHard, enabled = !busy, subtitleLines = Int.MAX_VALUE) { hard = false }
        Box(Modifier.alpha(if (hardAvailable) 1f else 0.55f)) {
            ChoiceRow(cs.blockHard, cs.blockHardCopy, selected = wantsHard, enabled = hardAvailable && !busy, subtitleLines = Int.MAX_VALUE) { hard = true }
        }
        reason?.let { Text(it, color = palette.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic) }
        Text(cs.blockUnblockCopy, color = palette.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        error?.let { Text(it, color = palette.danger) }
        Spacer(Modifier.height(4.dp))
        val ready = options != null && !busy && (!upgrade || hardAvailable)
        Row(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(palette.danger.copy(alpha = if (ready || busy) 1f else 0.45f)).clickable(enabled = ready) {
                scope.launch {
                    busy = true; error = null
                    try {
                        onBlocked(PortalApi.setContactBlocked(server, session, contactId, blocked = true, hard = wantsHard))
                    } catch (failure: CancellationException) {
                        throw failure
                    } catch (failure: Exception) {
                        if (failure is ApiException && failure.isUnauthorized) onExpired()
                        error = (failure as? ApiException)?.message ?: cs.blockFailed
                        busy = false
                    }
                }
            },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
        ) {
            if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            else {
                Icon(Icons.Default.Block, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(cs.block, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        }
    }
}

/** Marks a blocked contact, and says when WhatsApp itself blocks them too. */
@Composable
fun BlockedBadge(contact: Contact) {
    if (!contact.isBlocked) return
    val cs = ContactsStrings.current
    val palette = LocalAccent.current.palette
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(palette.danger.copy(alpha = 0.12f)).padding(horizontal = 6.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(Icons.Default.Block, null, tint = palette.danger, modifier = Modifier.size(11.dp))
        Text(if (contact.hardBlocked) cs.hardBlockedBadge else cs.blockedBadge, color = palette.danger, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
