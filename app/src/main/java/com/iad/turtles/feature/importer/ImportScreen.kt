package com.iad.turtles.feature.importer

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iad.turtles.R

@Composable
fun ImportScreen(viewModel: ImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var notificationsRequested by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !notificationsRequested
        ) {
            notificationsRequested = true
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            viewModel.importFromGallery(uri, context.contentResolver.getType(uri))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.import_media_title), style = MaterialTheme.typography.headlineSmall)
        Button(onClick = {
            pickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }) {
            Text(stringResource(R.string.pick_from_gallery))
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.import_from_url), style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            value = uiState.urlInput,
            onValueChange = viewModel::onUrlChanged,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.url_label)) },
            placeholder = { Text(stringResource(R.string.url_hint)) },
            singleLine = true,
            isError = uiState.urlError != null,
            supportingText = {
                uiState.urlError?.let { Text(it) }
            },
            enabled = !uiState.isRunning,
        )
        Button(
            onClick = viewModel::importFromUrl,
            enabled = !uiState.isRunning && uiState.urlInput.isNotBlank(),
        ) {
            Text(stringResource(R.string.start_import))
        }
        if (uiState.isRunning) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (uiState.progress.coerceIn(0, 100)) / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                uiState.progressMessage?.let { Text(it, modifier = Modifier.weight(1f)) }
                OutlinedButton(onClick = viewModel::cancelImport) { Text(stringResource(R.string.cancel_import)) }
            }
        }
        uiState.statusMessage?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
        uiState.errorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
