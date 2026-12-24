package io.pixdroid.feature.chat.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import com.composables.icons.lucide.R as LucideR
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.sp
import io.pixdroid.core.domain.model.ConnectionState
import io.pixdroid.core.ui.theme.DisconnectedRed
import io.pixdroid.core.ui.theme.ReconnectingYellow
import io.pixdroid.feature.chat.R

@Composable
fun ConnectionBanner(
    connectionState: ConnectionState,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = connectionState != ConnectionState.CONNECTED) {
        val (accentColor, text) = when (connectionState) {
            ConnectionState.CONNECTING -> ReconnectingYellow to stringResource(R.string.connection_connecting)
            ConnectionState.RECONNECTING -> ReconnectingYellow to stringResource(R.string.connection_reconnecting)
            ConnectionState.DISCONNECTED -> DisconnectedRed to stringResource(R.string.connection_disconnected)
            ConnectionState.CONNECTED -> Color.Transparent to ""
        }
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .background(color = accentColor.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(LucideR.drawable.lucide_ic_wifi_off), contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(10.dp))
            Text(text = text, color = accentColor, fontSize = 13.sp)
        }
    }
}
