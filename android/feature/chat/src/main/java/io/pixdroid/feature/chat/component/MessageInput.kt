package io.pixdroid.feature.chat.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.style.TextDirection
import io.pixdroid.core.ui.theme.DesignStyle
import io.pixdroid.core.ui.theme.LocalDesignStyle
import io.pixdroid.core.ui.theme.LocalPixPalette
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.pixdroid.core.ui.theme.OnAccent
import io.pixdroid.core.ui.theme.DeepBlack
import io.pixdroid.core.ui.theme.GlassBorder
import io.pixdroid.core.ui.theme.GlassWhite
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary
import io.pixdroid.core.ui.theme.TextTertiary
import io.pixdroid.feature.chat.R
import com.composables.icons.lucide.R as LucideR

@Composable
fun MessageInput(
    text: String,
    onTextChanged: (String) -> Unit,
    onSendClick: () -> Unit,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onMicClick: () -> Unit,
    isBusy: Boolean = false,
    onStopClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = LocalPixPalette.current
    val shape = RoundedCornerShape(28.dp)
    // Two rows: typing gets the full width, the tools sit under it.
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .background(color = if (LocalDesignStyle.current == DesignStyle.CLASSIC) palette.card else GlassWhite, shape = shape)
            .border(width = 0.5.dp, color = GlassBorder, shape = shape)
            .padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = onTextChanged,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.input_placeholder), color = TextTertiary) },
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                cursorColor = NeonCyan,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary
            )
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCameraClick) {
                Icon(painterResource(LucideR.drawable.lucide_ic_camera), contentDescription = stringResource(R.string.input_camera), tint = TextSecondary)
            }
            IconButton(onClick = onGalleryClick) {
                Icon(painterResource(LucideR.drawable.lucide_ic_image), contentDescription = stringResource(R.string.input_gallery), tint = TextSecondary)
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onMicClick) {
                Icon(painterResource(LucideR.drawable.lucide_ic_mic), contentDescription = stringResource(R.string.input_voice), tint = TextPrimary)
            }
            Spacer(modifier = Modifier.width(4.dp))
            // While a reply is being produced the button becomes Stop (unless there is text to send).
            val showStop = isBusy && text.isBlank()
            FilledIconButton(
                onClick = if (showStop) onStopClick else onSendClick,
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(13.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = NeonCyan, contentColor = OnAccent)
            ) {
                Icon(
                    painter = painterResource(if (showStop) LucideR.drawable.lucide_ic_square else LucideR.drawable.lucide_ic_send_horizontal),
                    contentDescription = stringResource(if (showStop) R.string.input_stop else R.string.input_send)
                )
            }
        }
    }
}
