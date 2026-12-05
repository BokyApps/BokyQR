package rocks.myburgh.bokyqr

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import androidx.lifecycle.ViewModelProvider
import rocks.myburgh.bokyqr.scan.ScanViewModel
import rocks.myburgh.bokyqr.ui.AppRoot
import rocks.myburgh.bokyqr.ui.BokyTheme

/** The one and only activity. Camera preview first, no fragments, no WebView, no splash delay. */
class MainActivity : ComponentActivity() {

    private val scanViewModel: ScanViewModel by lazy {
        ViewModelProvider(this)[ScanViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        setContent {
            BokyTheme {
                AppRoot(viewModel = scanViewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type?.startsWith("image/") != true) return
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: return
        // Only read content:// URIs from the system chooser/picker; refuse raw file:// paths.
        if (!uri.scheme.equals("content", ignoreCase = true)) return
        scanViewModel.onSharedImage(uri)
    }
}
