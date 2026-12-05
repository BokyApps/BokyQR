package rocks.myburgh.bokyqr.ui

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rocks.myburgh.bokyqr.R
import rocks.myburgh.bokyqr.core.WifiQrFormatter
import rocks.myburgh.bokyqr.core.WifiSecurity
import rocks.myburgh.bokyqr.generator.QrEncoder

private enum class GeneratorMode {
    TEXT,
    WIFI,
}

private const val MAX_QR_INPUT_LENGTH = 2048

/**
 * Pure offline QR code generator (Text/URL or Wi-Fi).
 *
 * Protected by [SecureWindow] because generated codes may carry Wi-Fi passwords or private text.
 */
@Composable
fun GeneratorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val copy = rememberSecureCopier()

    var mode by remember { mutableStateOf(GeneratorMode.TEXT) }
    var textInput by remember { mutableStateOf("") }
    var ssid by remember { mutableStateOf("") }
    var wifiSecurity by remember { mutableStateOf(WifiSecurity.WPA) }
    var wifiPassword by remember { mutableStateOf("") }
    var wifiHidden by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf<String?>(null) }

    val payload = when (mode) {
        GeneratorMode.TEXT -> textInput.trim()
        GeneratorMode.WIFI -> if (ssid.isNotBlank()) {
            WifiQrFormatter.format(ssid.trim(), wifiSecurity, wifiPassword, wifiHidden)
        } else {
            ""
        }
    }

    var bitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(payload) {
        shareError = null
        bitmap = if (payload.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) { QrEncoder.encodeQrBitmap(payload, 768) }
        }
    }

    SecureWindow()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Text("Create QR code", style = MaterialTheme.typography.titleLarge)
        }

        Text(
            "Generated completely offline on your device.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == GeneratorMode.TEXT,
                onClick = { mode = GeneratorMode.TEXT },
                label = { Text("Text / URL") },
            )
            FilterChip(
                selected = mode == GeneratorMode.WIFI,
                onClick = { mode = GeneratorMode.WIFI },
                label = { Text("Wi-Fi") },
            )
        }

        when (mode) {
            GeneratorMode.TEXT -> {
                OutlinedTextField(
                    value = textInput,
                    onValueChange = { if (it.length <= MAX_QR_INPUT_LENGTH) textInput = it },
                    label = { Text("Text or URL") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            GeneratorMode.WIFI -> {
                OutlinedTextField(
                    value = ssid,
                    onValueChange = { if (it.length <= 128) ssid = it },
                    label = { Text("Network name (SSID)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WifiSecurity.entries.forEach { option ->
                        FilterChip(
                            selected = wifiSecurity == option,
                            onClick = { wifiSecurity = option },
                            label = {
                                Text(
                                    when (option) {
                                        WifiSecurity.WPA -> "WPA/WPA2"
                                        WifiSecurity.WEP -> "WEP"
                                        WifiSecurity.NOPASS -> "Open"
                                    },
                                )
                            },
                        )
                    }
                }
                if (wifiSecurity != WifiSecurity.NOPASS) {
                    OutlinedTextField(
                        value = wifiPassword,
                        onValueChange = { if (it.length <= 256) wifiPassword = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password",
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { wifiHidden = !wifiHidden },
                ) {
                    Checkbox(
                        checked = wifiHidden,
                        onCheckedChange = { wifiHidden = it },
                    )
                    Text("Hidden network", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(4.dp))

        val rendered = bitmap
        if (rendered != null) {
            val imageBitmap = remember(rendered) { rendered.asImageBitmap() }
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = Color.White,
                    shape = RoundedCornerShape(16.dp),
                    shadowElevation = 4.dp,
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "Generated QR code",
                        modifier = Modifier
                            .padding(16.dp)
                            .size(220.dp),
                    )
                }
            }

            val shareChooserTitle = stringResource(R.string.share_qr_chooser)
            Button(
                onClick = {
                    scope.launch {
                        val uri = withContext(Dispatchers.IO) {
                            QrEncoder.writeSharePng(context, rendered)
                        }
                        if (uri == null) {
                            shareError = "Could not prepare QR image for sharing."
                            return@launch
                        }
                        val shareIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        runCatching {
                            context.startActivity(Intent.createChooser(shareIntent, shareChooserTitle))
                        }.onFailure {
                            shareError = "No app available to share this image."
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text("Share PNG")
            }

            CopyActionButton(
                label = "Copy payload",
                clipLabel = "Generated QR payload",
                text = payload,
                copy = copy,
                outlined = true,
            )
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (mode == GeneratorMode.WIFI) {
                        "Enter a network name to generate a Wi-Fi QR code."
                    } else {
                        "Enter text or a URL above to generate a QR code."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
        }

        shareError?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
