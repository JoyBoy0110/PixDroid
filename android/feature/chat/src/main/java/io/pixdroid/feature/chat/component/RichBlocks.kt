package io.pixdroid.feature.chat.component

import io.pixdroid.core.ui.theme.TextPrimary
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A piece of a reply: ordinary markdown text, or a fenced block with a language tag. */
sealed interface RichSegment {
    data class Text(val text: String) : RichSegment
    data class Block(val lang: String, val body: String) : RichSegment
}

private val KINDS_WITH_PLAIN_SPEECH = setOf("email", "message", "steps", "tip", "warning", "note", "links")

/** Splits a reply on ``` fences. An unclosed fence (still streaming) runs to the end. */
fun parseRichSegments(content: String): List<RichSegment> {
    val out = mutableListOf<RichSegment>()
    val text = StringBuilder()
    var lang: String? = null
    val body = StringBuilder()
    fun flushText() {
        if (text.isNotBlank()) out += RichSegment.Text(text.toString().trim('\n'))
        text.clear()
    }
    for (line in content.split("\n")) {
        val t = line.trim()
        if (lang == null) {
            if (t.startsWith("```")) {
                flushText()
                lang = t.removePrefix("```").trim().lowercase()
                body.clear()
            } else text.append(line).append('\n')
        } else if (t == "```") {
            out += RichSegment.Block(lang, body.toString().trimEnd('\n'))
            lang = null
        } else body.append(line).append('\n')
    }
    if (lang != null) out += RichSegment.Block(lang, body.toString().trimEnd('\n')) else flushText()
    return out
}

/** Text to read aloud: rich blocks keep their words, code is dropped. */
fun speakable(content: String): String {
    val plain = stripCalendarCard(content)
    if (!plain.contains("```")) return plain
    return parseRichSegments(plain).joinToString("\n") {
        when (it) {
            is RichSegment.Text -> it.text
            is RichSegment.Block -> if (it.lang in KINDS_WITH_PLAIN_SPEECH) {
                it.body.lines().joinToString(". ") { l -> l.substringAfter("|").trim().ifEmpty { l.trim() } }
            } else ""
        }
    }.trim()
}

data class MailDraft(val headers: List<Pair<String, String>>, val body: String)

/** "To: x" style header lines first, a blank line, then the body. */
fun parseMailDraft(raw: String): MailDraft {
    val lines = raw.split("\n")
    val headers = mutableListOf<Pair<String, String>>()
    var i = 0
    while (i < lines.size) {
        val l = lines[i]
        val idx = l.indexOf(':')
        if (idx in 1..12 && l.take(idx).all { it.isLetter() || it == ' ' }) {
            headers += l.take(idx).trim() to l.drop(idx + 1).trim(); i++
        } else break
    }
    while (i < lines.size && lines[i].isBlank()) i++
    return MailDraft(headers, lines.drop(i).joinToString("\n").trim())
}

fun parseStepList(raw: String): List<Pair<String, String>> = raw.lines()
    .map { it.trim().replace(Regex("^(\\d+[.)]|[-*])\\s*"), "") }
    .filter { it.isNotEmpty() }
    .map { l -> if (" | " in l) l.substringBefore(" | ").trim() to l.substringAfter(" | ").trim() else l to "" }

@Composable
fun RichBlock(
    block: RichSegment.Block,
    isLatest: Boolean,
    onQuickReply: (String) -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    when (block.lang) {
        "email", "message" -> DraftCard(block, isLatest, onQuickReply, onEdit, modifier)
        "steps" -> StepsCard(block.body, modifier)
        "tip", "note" -> Callout("💡", block.body, Color(0xFF3B82F6), modifier)
        "warning" -> Callout("⚠️", block.body, Color(0xFFF59E0B), modifier)
        "links" -> LinksCard(block.body, modifier)
        else -> CodeCard(block.lang, block.body, modifier)
    }
}

@Composable
private fun CardShell(modifier: Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(TextPrimary.copy(alpha = 0.07f))
            .padding(0.dp)
    ) { content() }
}

@Composable
private fun CopyChip(label: String, textToCopy: String) {
    val clipboard = LocalClipboardManager.current
    var done by remember { mutableStateOf(false) }
    Text(
        if (done) "✓ Copied" else label,
        fontSize = 12.sp,
        color = TextPrimary.copy(alpha = 0.85f),
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable { clipboard.setText(AnnotatedString(textToCopy)); done = true }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

@Composable
fun CodeCard(lang: String, code: String, modifier: Modifier = Modifier) {
    CardShell(modifier.padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().background(TextPrimary.copy(alpha = 0.06f)).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(lang.ifEmpty { "code" }, fontSize = 12.sp, color = TextPrimary.copy(alpha = 0.6f))
            CopyChip("Copy", code)
        }
        Text(
            code,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = TextPrimary,
            softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(12.dp)
        )
    }
}

@Composable
private fun DraftCard(
    block: RichSegment.Block,
    isLatest: Boolean,
    onQuickReply: (String) -> Unit,
    onEdit: (String) -> Unit,
    modifier: Modifier
) {
    val isMail = block.lang == "email"
    val mail = remember(block.body) { if (isMail) parseMailDraft(block.body) else MailDraft(emptyList(), block.body) }
    CardShell(modifier.padding(vertical = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().background(TextPrimary.copy(alpha = 0.06f)).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(if (isMail) "✉️  Email draft" else "💬  Message draft", fontSize = 12.sp, color = TextPrimary.copy(alpha = 0.7f))
            CopyChip("Copy", mail.body)
        }
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            mail.headers.forEach { (k, v) ->
                Row {
                    Text("$k  ", fontSize = 13.sp, color = TextPrimary.copy(alpha = 0.5f))
                    Text(v, fontSize = 13.sp, fontWeight = if (k.equals("subject", true)) FontWeight.SemiBold else FontWeight.Normal, color = TextPrimary)
                }
            }
            if (mail.headers.isNotEmpty()) Box(Modifier.fillMaxWidth().size(1.dp).background(TextPrimary.copy(alpha = 0.1f)))
            Text(mail.body, fontSize = 14.sp, lineHeight = 20.sp, color = TextPrimary)
        }
        if (isLatest) {
            Row(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionPill("Send", true) { onQuickReply("Send it") }
                ActionPill("Edit", false) { onEdit("Change the draft: ") }
            }
        }
    }
}

@Composable
private fun ActionPill(label: String, primary: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = if (primary) Color.White else TextPrimary,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (primary) Color(0xFF3B82F6) else TextPrimary.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp)
    )
}

@Composable
private fun StepsCard(raw: String, modifier: Modifier) {
    val steps = remember(raw) { parseStepList(raw) }
    CardShell(modifier.padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            steps.forEachIndexed { i, (title, desc) ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(24.dp).clip(CircleShape).background(Color(0xFF3B82F6)),
                        contentAlignment = Alignment.Center
                    ) { Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                    Column {
                        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        if (desc.isNotEmpty()) Text(desc, fontSize = 13.sp, lineHeight = 18.sp, color = TextPrimary.copy(alpha = 0.7f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Callout(icon: String, text: String, accent: Color, modifier: Modifier) {
    Row(
        modifier
            .padding(vertical = 4.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.16f))
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(icon, fontSize = 15.sp)
        Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = Color.White)
    }
}

@Composable
private fun LinksCard(raw: String, modifier: Modifier) {
    val uri = LocalUriHandler.current
    val links = remember(raw) {
        raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.map {
            if ("|" in it) it.substringBefore("|").trim() to it.substringAfter("|").trim() else it to it
        }
    }
    CardShell(modifier.padding(vertical = 4.dp)) {
        links.forEach { (title, url) ->
            Row(
                Modifier.fillMaxWidth().clickable { runCatching { uri.openUri(url) } }.padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1)
                    Text(url, fontSize = 11.sp, color = TextPrimary.copy(alpha = 0.5f), maxLines = 1)
                }
                Text("↗", color = TextPrimary.copy(alpha = 0.7f))
            }
        }
    }
}
