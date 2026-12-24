package io.pixdroid.feature.chat.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.res.painterResource
import io.pixdroid.core.ui.theme.NeonCyan
import com.composables.icons.lucide.R as LucideR
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import io.pixdroid.feature.chat.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import io.pixdroid.core.domain.model.ChatMessage
import io.pixdroid.core.domain.model.MessageSender
import io.pixdroid.core.ui.theme.TextPrimary
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: ChatMessage,
    onEdit: (String) -> Unit = {},
    onReuse: (String) -> Unit = {},
    showMenu: Boolean = true,
    rating: Int = 0,
    onRate: (Int) -> Unit = {},
    isLatest: Boolean = false,
    modifier: Modifier = Modifier
) {
    val isUser = message.sender == MessageSender.USER
    val alignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart
    val look = io.pixdroid.core.ui.theme.bubbleLook(
        io.pixdroid.core.ui.theme.LocalDesignStyle.current, isUser, io.pixdroid.core.ui.theme.LocalPixPalette.current
    )
    val borderColor = look.border
    val corner = look.corner.dp
    val shape = RoundedCornerShape(
        topStart = corner,
        topEnd = corner,
        bottomStart = if (isUser) corner else 6.dp,
        bottomEnd = if (isUser) 6.dp else corner
    )

    // A reply with no fill (Classic, Minimal) uses the full width, like text on the page.
    val bare = !isUser && look.top == androidx.compose.ui.graphics.Color.Transparent

    var menuOpen by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp),
        contentAlignment = alignment
    ) {
        Surface(
            shape = shape,
            color = androidx.compose.ui.graphics.Color.Transparent,
            border = BorderStroke(0.5.dp, borderColor),
            modifier = Modifier
                .then(if (bare) Modifier.fillMaxWidth() else Modifier.widthIn(max = 300.dp))
                // Soft top-lit gradient instead of a flat fill: the glassy, layered look of iMessage.
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(listOf(look.top, look.bottom)),
                    shape
                )
                .combinedClickable(
                    onClick = {},
                    onLongClick = { if (showMenu && message.content.isNotEmpty()) menuOpen = true }
                )
        ) {
            Column(modifier = Modifier.padding(horizontal = if (bare) 4.dp else 14.dp, vertical = if (bare) 4.dp else 11.dp)) {
                if (!isUser && message.thoughts.isNotEmpty()) {
                    ThoughtProcess(message.thoughts, message.thinkingMs, Modifier.padding(bottom = 4.dp))
                }
                message.images.forEach { imageData ->
                    val ratio = if (imageData.width > 0 && imageData.height > 0) {
                        imageData.width.toFloat() / imageData.height.toFloat()
                    } else 1f

                    AsyncImage(
                        model = File(imageData.path),
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .heightIn(max = 360.dp)
                            .aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 0.75f),
                        contentScale = ContentScale.Fit
                    )
                }
                // A reply that answers a calendar lookup carries its events; show them as a day view.
                val (shownText, cardEvents) = remember(message.content) { splitCalendarCard(message.content) }
                if (shownText.isNotEmpty()) {
                    val baseStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary, textDirection = androidx.compose.ui.text.style.TextDirection.Content)
                    val mdColors = markdownColor(text = TextPrimary)
                    val mdTypography = markdownTypography(
                        h1 = baseStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
                        h2 = baseStyle.copy(fontSize = 18.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
                        h3 = baseStyle.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
                        h4 = baseStyle.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
                        h5 = baseStyle.copy(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp),
                        h6 = baseStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
                        paragraph = baseStyle,
                    )
                    val segments = remember(shownText) { parseRichSegments(shownText) }
                    segments.forEach { seg ->
                        when (seg) {
                            is RichSegment.Text -> Markdown(content = seg.text, colors = mdColors, typography = mdTypography)
                            is RichSegment.Block -> RichBlock(
                                seg,
                                isLatest = isLatest && !isUser,
                                onQuickReply = onReuse,
                                onEdit = onEdit
                            )
                        }
                    }
                }
                if (cardEvents.isNotEmpty()) {
                    CalendarCard(cardEvents, Modifier.padding(top = if (shownText.isNotEmpty()) 8.dp else 0.dp))
                }
                val stamp = messageTimeLabel(message.timestamp)
                val stampColor = TextPrimary.copy(alpha = 0.45f)
                if (!isUser && showMenu && message.content.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ReplyAction(LucideR.drawable.lucide_ic_copy, stringResource(R.string.message_copy), false) {
                            clipboard.setText(AnnotatedString(stripCalendarCard(message.content)))
                        }
                        ReplyAction(LucideR.drawable.lucide_ic_thumbs_up, "\uD83D\uDC4D", rating == 1) { onRate(if (rating == 1) 0 else 1) }
                        ReplyAction(LucideR.drawable.lucide_ic_thumbs_down, "\uD83D\uDC4E", rating == -1) { onRate(if (rating == -1) 0 else -1) }
                        Spacer(Modifier.weight(1f))
                        Text(stamp, fontSize = 10.sp, color = stampColor)
                    }
                } else if (stamp.isNotEmpty()) Text(
                    stamp,
                    fontSize = 10.sp,
                    color = stampColor,
                    modifier = Modifier.align(if (isUser) Alignment.End else Alignment.Start).padding(top = 4.dp),
                )
            }
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.message_copy)) },
                onClick = {
                    clipboard.setText(AnnotatedString(stripCalendarCard(message.content)))
                    menuOpen = false
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.message_edit)) },
                onClick = {
                    onEdit(stripCalendarCard(message.content))
                    menuOpen = false
                }
            )
            // Re-sending an assistant reply as if the user said it only makes the model echo itself.
            if (isUser) DropdownMenuItem(
                text = { Text(stringResource(R.string.message_reuse)) },
                onClick = {
                    onReuse(stripCalendarCard(message.content))
                    menuOpen = false
                }
            )
        }
    }
}

@Composable
private fun ReplyAction(icon: Int, label: String, on: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(40.dp)) {
        Icon(
            painterResource(icon), contentDescription = label, modifier = Modifier.size(18.dp),
            tint = if (on) NeonCyan else TextPrimary.copy(alpha = 0.55f),
        )
    }
}
