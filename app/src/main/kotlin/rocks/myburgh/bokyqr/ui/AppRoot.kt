package rocks.myburgh.bokyqr.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.viewmodel.compose.viewModel
import rocks.myburgh.bokyqr.scan.ScanViewModel

private enum class Screen {
    CAMERA,
    SETTINGS,
    GENERATOR,
    HISTORY,
}

/**
 * Root router: Camera preview, Settings, QR Generator, or encrypted local History.
 * No navigation library, no fragments; ResultSheet and notices live here so inspecting a scan
 * from Camera, BatchSheet, or History opens the exact same policy-gated sheet.
 */
@Composable
fun AppRoot(viewModel: ScanViewModel = viewModel()) {
    var screen by remember { mutableStateOf(Screen.CAMERA) }

    BackHandler(enabled = screen != Screen.CAMERA) {
        screen = Screen.CAMERA
    }

    LaunchedEffect(viewModel.pendingSharedImageUri) {
        if (viewModel.pendingSharedImageUri != null) {
            screen = Screen.CAMERA
        }
    }

    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        when (screen) {
            Screen.CAMERA -> CameraScreen(
                viewModel = viewModel,
                onOpenSettings = { screen = Screen.SETTINGS },
                onOpenGenerator = { screen = Screen.GENERATOR },
                onOpenHistory = {
                    viewModel.loadHistory()
                    screen = Screen.HISTORY
                },
            )
            Screen.SETTINGS -> SettingsScreen(
                viewModel = viewModel,
                onBack = { screen = Screen.CAMERA },
            )
            Screen.GENERATOR -> GeneratorScreen(
                onBack = { screen = Screen.CAMERA },
            )
            Screen.HISTORY -> HistoryScreen(
                viewModel = viewModel,
                onBack = { screen = Screen.CAMERA },
            )
        }
    }

    if (viewModel.sheetVisible && viewModel.decision != null) {
        ResultSheet(
            viewModel = viewModel,
            onDismiss = { viewModel.dismissSheet() },
            onOpenSettings = {
                viewModel.dismissSheet()
                screen = Screen.SETTINGS
            },
        )
    }

    viewModel.notice?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.clearNotice() },
            confirmButton = {
                TextButton(onClick = { viewModel.clearNotice() }) { Text("OK") }
            },
            text = { Text(message) },
        )
    }
}
