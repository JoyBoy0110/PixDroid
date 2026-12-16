package io.pixdroid.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.pixdroid.R
import io.pixdroid.core.ui.theme.OnAccent
import io.pixdroid.core.ui.theme.DeepBlack
import io.pixdroid.core.ui.theme.NeonCyan
import io.pixdroid.core.ui.theme.TextPrimary
import io.pixdroid.core.ui.theme.TextSecondary

@Composable
fun SetupCompleteScreen(
    viewModel: SetupViewModel,
    onSetupComplete: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.setup_step_4_of_4), style = MaterialTheme.typography.labelMedium, color = TextSecondary)

        Spacer(Modifier.height(16.dp))

        Text(
            stringResource(R.string.setup_complete_title),
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
        )

        Spacer(Modifier.height(12.dp))

        Text(
            stringResource(R.string.setup_complete_description),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
        )

        uiState.error?.let { error ->
            Spacer(Modifier.height(12.dp))
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(Modifier.height(32.dp))

        if (uiState.loading) {
            CircularProgressIndicator(color = NeonCyan)
        } else {
            Button(
                onClick = { viewModel.submitComplete(onSetupComplete) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonCyan,
                    contentColor = OnAccent,
                ),
                modifier = Modifier.fillMaxWidth(0.6f),
            ) {
                Text(stringResource(R.string.btn_done))
            }
        }
    }
}
