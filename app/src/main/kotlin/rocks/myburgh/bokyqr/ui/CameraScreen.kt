package rocks.myburgh.bokyqr.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.util.Size
import android.view.HapticFeedbackConstants
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rocks.myburgh.bokyqr.R
import rocks.myburgh.bokyqr.core.galleryImportAllowed
import rocks.myburgh.bokyqr.gallery.GalleryLoader
import rocks.myburgh.bokyqr.scan.QrAnalyzer
import rocks.myburgh.bokyqr.scan.ScanViewModel
import rocks.myburgh.bokyqr.scanner.BarcodeDecoder
import rocks.myburgh.bokyqr.scanner.DecodedBarcode
import rocks.myburgh.bokyqr.scanner.createBarcodeDecoder
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.min

/**
 * The first screen. If the camera permission is already granted the camera binds immediately;
 * otherwise a single runtime request is made. There is no splash and no artificial delay.
 *
 * Nothing on this screen touches the network. Decoding a frame produces a string, and that string
 * is handed to `:core.PayloadPolicy`; the resulting decision is what the result sheet acts on.
 */
@Composable
fun CameraScreen(
    viewModel: ScanViewModel,
    onOpenSettings: () -> Unit,
    onOpenGenerator: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permissionRequested by remember { mutableStateOf(false) }
    var permissionPermanentlyDenied by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (!granted) permissionPermanentlyDenied = isPermanentlyDenied(context, asked = true)
    }

    // Re-check on every resume. The permission launcher is not the only way the answer can change:
    // the user can grant Camera from the system Settings app while BokyQR is in the background, and
    // without this the screen would keep showing "permission denied" with a Grant button that
    // now fails silently, because the system will not prompt a second time.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            hasPermission = granted
            if (!granted) {
                permissionPermanentlyDenied = isPermanentlyDenied(context, permissionRequested)
            } else {
                permissionPermanentlyDenied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        if (!hasPermission && !permissionRequested) {
            permissionRequested = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Geometry of the most recent decoded frame, held only so the overlay can draw a border
    // around the code. The analyzer runs on a camera-owned thread, so every update lands here
    // through the main-thread Handler.
    var tracked by remember { mutableStateOf<DecodedBarcode?>(null) }
    var showBatchSheet by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val analyzer = remember {
        QrAnalyzer(
            onPayload = { payload, format -> viewModel.onPayload(payload, format) },
            onFrameDecoded = { decoded ->
                mainHandler.post {
                    // A stale frame that raced the sheet opening is dropped: while the sheet is
                    // up, the border belongs to the paused analyzer, not the camera.
                    if (!viewModel.sheetVisible && !showBatchSheet) tracked = decoded
                }
            },
        )
    }
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val cameraRef = remember { AtomicReference<Camera?>(null) }
    val autoZoomAllowed = remember { AtomicBoolean(true) }
    var useFrontCamera by remember { mutableStateOf(false) }
    var hasBothCameras by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var torchAvailable by remember { mutableStateOf(false) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(1f) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var focusTapCounter by remember { mutableIntStateOf(0) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var decoder by remember { mutableStateOf<BarcodeDecoder?>(null) }
    var decoderFailed by remember { mutableStateOf(false) }
    val disposed = remember { AtomicBoolean(false) }

    // The decoder is built off the main thread in parallel with camera binding, so the live
    // viewfinder opens instantaneously.
    LaunchedEffect(context) {
        val created = withContext(NonCancellable + Dispatchers.Default) {
            runCatching {
                val built = createBarcodeDecoder(context) { suggestedRatio ->
                    if (!suggestedRatio.isFinite() || !autoZoomAllowed.get()) {
                        false
                    } else {
                        val activeNow = cameraRef.get() ?: return@createBarcodeDecoder false
                        val immediateState = activeNow.cameraInfo.zoomState.value
                        if (immediateState != null && immediateState.maxZoomRatio <= immediateState.minZoomRatio) {
                            return@createBarcodeDecoder false
                        }
                        mainHandler.post {
                            val activeCamera = cameraRef.get() ?: return@post
                            if (!autoZoomAllowed.get()) return@post
                            val currentState = activeCamera.cameraInfo.zoomState.value
                            val minZ = currentState?.minZoomRatio ?: 1f
                            val maxZ = min(currentState?.maxZoomRatio ?: 5f, 5f)
                            if (maxZ <= minZ) return@post
                            val clamped = suggestedRatio.coerceIn(minZ, maxZ)
                            activeCamera.cameraControl.setZoomRatio(clamped)
                        }
                        true
                    }
                }
                if (disposed.get()) {
                    runCatching { built.close() }
                    null
                } else {
                    built
                }
            }
        }.getOrElse {
            if (!disposed.get()) {
                decoderFailed = true
                cameraError = "The barcode scanner could not be started on this device."
            }
            null
        }
        if (created == null) return@LaunchedEffect
        decoder = created
        analyzer.setDecoder(created)
    }

    DisposableEffect(Unit) {
        onDispose {
            // Order matters: stop frames, drain the frames already queued, then release the decoder.
            // Closing it while an analyze() is still inside Tasks.await(...) races the scanner.
            disposed.set(true)
            cameraRef.set(null)
            runCatching { cameraProvider?.unbindAll() }
            camera = null
            cameraProvider = null
            torchAvailable = false
            torchOn = false
            analyzer.setDecoder(null)
            val closing = decoder
            executor.shutdown()
            // shutdown() lets queued work finish; anything submitted after it runs last, so
            // close() cannot overtake an in-flight decode. Blocking the main thread on
            // awaitTermination instead would freeze the frame we are disposing on.
            val queued = runCatching {
                executor.execute { runCatching { closing?.close() } }
            }.isSuccess
            if (!queued) {
                // The executor was already shut down, so nothing can be in flight; close inline.
                runCatching { closing?.close() }
            }
        }
    }

    // Bind camera preview + analysis immediately once permission is granted, without waiting for
    // decoder initialization.
    LaunchedEffect(hasPermission, lifecycleOwner, useFrontCamera) {
        if (!hasPermission) return@LaunchedEffect
        val provider = suspendCancellableCoroutine<ProcessCameraProvider> { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    try {
                        cont.resume(future.get())
                    } catch (e: Exception) {
                        cont.cancel(e)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
        }
        cameraProvider = provider
        val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
        val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        hasBothCameras = hasBack && hasFront

        val selector = when {
            useFrontCamera && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
            hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
            hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
            else -> {
                cameraError = "This device has no camera that BokyQR can use."
                return@LaunchedEffect
            }
        }

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { it.setAnalyzer(executor, analyzer) }

        try {
            provider.unbindAll()
            val bound = provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
            camera = bound
            cameraRef.set(bound)
            torchAvailable = bound.cameraInfo.hasFlashUnit()
            if (!torchAvailable) torchOn = false
            bound.cameraControl.enableTorch(torchOn)
            autoZoomAllowed.set(true)
            cameraError = null
        } catch (_: Exception) {
            cameraRef.set(null)
            camera = null
            cameraError = "The camera could not be started on this device."
        }
    }

    DisposableEffect(camera, lifecycleOwner) {
        val activeCamera = camera
        if (activeCamera == null) {
            onDispose {}
        } else {
            val observer = Observer<ZoomState> { state ->
                zoomRatio = state.zoomRatio
                minZoom = state.minZoomRatio
                maxZoom = state.maxZoomRatio
            }
            activeCamera.cameraInfo.zoomState.observe(lifecycleOwner, observer)
            onDispose {
                activeCamera.cameraInfo.zoomState.removeObserver(observer)
            }
        }
    }

    LaunchedEffect(focusTapCounter) {
        if (focusTapCounter > 0) {
            delay(750L)
            focusTapOffset = null
        }
    }

    val analyzerPaused = viewModel.sheetVisible || showBatchSheet
    var wasPaused by remember { mutableStateOf(false) }
    LaunchedEffect(analyzerPaused, decoder) {
        analyzer.paused = analyzerPaused
        if (analyzerPaused) {
            tracked = null
        } else if (wasPaused) {
            analyzer.reset()
            autoZoomAllowed.set(true)
        }
        wasPaused = analyzerPaused
        decoder?.setAutoZoomEnabled(!analyzerPaused && autoZoomAllowed.get())
    }

    LaunchedEffect(viewModel.batchMode) {
        analyzer.batchMode = viewModel.batchMode
        if (!viewModel.batchMode) analyzer.reset()
    }

    LaunchedEffect(viewModel.scanFeedbackCounter) {
        if (viewModel.scanFeedbackCounter > 0 && viewModel.hapticFeedbackEnabled) {
            val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                HapticFeedbackConstants.CONFIRM
            } else {
                HapticFeedbackConstants.LONG_PRESS
            }
            view.performHapticFeedback(constant)
        }
    }

    // Resolved here, not inside the picker callback: a launcher result is not a composable scope.
    val galleryDisabledMessage = stringResource(R.string.gallery_disabled)
    val galleryUnreadableMessage = stringResource(R.string.gallery_unreadable)
    val galleryNoCodeMessage = stringResource(R.string.gallery_no_code)

    suspend fun decodeUriImage(uri: Uri, activeDecoder: BarcodeDecoder) {
        val bitmap = GalleryLoader.load(context, uri)
        if (bitmap == null) {
            viewModel.showNotice(galleryUnreadableMessage)
            return
        }
        val decoded = withContext(Dispatchers.Default) { activeDecoder.decodeStill(bitmap) }
        if (decoded == null) {
            viewModel.showNotice(galleryNoCodeMessage)
        } else {
            viewModel.onPayload(decoded.payload, decoded.format)
        }
    }

    // Handle images shared directly to BokyQR via Android's Share sheet.
    LaunchedEffect(viewModel.pendingSharedImageUri, decoder, decoderFailed) {
        val sharedUri = viewModel.pendingSharedImageUri ?: return@LaunchedEffect
        if (!galleryImportAllowed(viewModel.galleryImportEnabled)) {
            viewModel.consumeSharedImage()
            viewModel.showNotice(galleryDisabledMessage)
            return@LaunchedEffect
        }
        if (decoderFailed) {
            viewModel.consumeSharedImage()
            viewModel.showNotice(galleryUnreadableMessage)
            return@LaunchedEffect
        }
        val activeDecoder = decoder ?: return@LaunchedEffect
        viewModel.consumeSharedImage()
        decodeUriImage(sharedUri, activeDecoder)
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // The picker can hand back a result even after the setting was turned off (a rotation, or a
        // stale callback). :core.galleryImportAllowed is the enforcement point, not the button.
        if (!galleryImportAllowed(viewModel.galleryImportEnabled)) {
            viewModel.showNotice(galleryDisabledMessage)
            return@rememberLauncherForActivityResult
        }
        val activeDecoder = decoder
        if (activeDecoder == null) {
            viewModel.showNotice(galleryUnreadableMessage)
            return@rememberLauncherForActivityResult
        }
        scope.launch { decodeUriImage(uri, activeDecoder) }
    }

    var galleryEnabled by remember { mutableStateOf(viewModel.galleryImportEnabled) }
    LaunchedEffect(viewModel.sheetVisible) {
        galleryEnabled = viewModel.galleryImportEnabled
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(camera, minZoom, maxZoom) {
                        detectTransformGestures { _, _, zoomChange, _ ->
                            val activeCamera = camera ?: return@detectTransformGestures
                            if (zoomChange != 1f && maxZoom > minZoom) {
                                autoZoomAllowed.set(false)
                                decoder?.setAutoZoomEnabled(false)
                                val current = activeCamera.cameraInfo.zoomState.value?.zoomRatio ?: zoomRatio
                                val next = (current * zoomChange).coerceIn(minZoom, maxZoom)
                                activeCamera.cameraControl.setZoomRatio(next)
                            }
                        }
                    }
                    .pointerInput(camera) {
                        detectTapGestures { offset ->
                            val activeCamera = camera ?: return@detectTapGestures
                            focusTapOffset = offset
                            focusTapCounter++
                            val point = previewView.meteringPointFactory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(point).build()
                            activeCamera.cameraControl.startFocusAndMetering(action)
                        }
                    },
            ) {
                AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.camera_permission_rationale),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )
                if (permissionPermanentlyDenied) {
                    Text(
                        text = stringResource(R.string.camera_permission_permanently_denied_body),
                        color = Color.White.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Button(
                        onClick = { context.openAppDetailsSettings() },
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        Text(stringResource(R.string.camera_permission_open_settings))
                    }
                } else if (permissionRequested) {
                    TextButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text(stringResource(R.string.camera_permission_grant))
                    }
                }
            }
        }

        // Drawn above the preview and below the controls. The Canvas takes no pointer input, so
        // the buttons and gestures still receive their events.
        if (hasPermission) {
            ScanOverlay(tracked, focusTapOffset)
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .fillMaxWidth()
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.align(Alignment.End),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasPermission && torchAvailable) {
                    IconButton(
                        onClick = {
                            torchOn = !torchOn
                            camera?.cameraControl?.enableTorch(torchOn)
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape),
                    ) {
                        Icon(
                            imageVector = if (torchOn) Icons.Filled.FlashlightOff else Icons.Filled.FlashlightOn,
                            contentDescription = if (torchOn) "Torch off" else "Torch on",
                            tint = Color.White,
                        )
                    }
                }
                if (hasPermission && hasBothCameras) {
                    IconButton(
                        onClick = {
                            torchOn = false
                            useFrontCamera = !useFrontCamera
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Cameraswitch,
                            contentDescription = "Switch camera",
                            tint = Color.White,
                        )
                    }
                }
                if (viewModel.historyEnabled) {
                    IconButton(
                        onClick = onOpenHistory,
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape),
                    ) {
                        Icon(Icons.Filled.History, contentDescription = "History", tint = Color.White)
                    }
                }
                IconButton(
                    onClick = onOpenGenerator,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape),
                ) {
                    Icon(Icons.Filled.QrCode2, contentDescription = "Create QR code", tint = Color.White)
                }
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.background(Color.Black.copy(alpha = 0.35f), CircleShape),
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = "Settings", tint = Color.White)
                }
            }
            if (hasPermission) {
                Text(
                    text = if (viewModel.batchMode) {
                        "Batch mode: scan multiple codes in sequence"
                    } else {
                        "Point the camera at a QR code or barcode"
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp),
                    textAlign = TextAlign.Center,
                )
                FilterChip(
                    selected = viewModel.batchMode,
                    onClick = { viewModel.toggleBatchMode() },
                    label = {
                        Text(if (viewModel.batchMode) "Batch ON" else "Batch")
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = Color.Black.copy(alpha = 0.45f),
                        labelColor = Color.White,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (hasPermission && zoomRatio > minZoom + 0.05f) {
                Surface(
                    onClick = {
                        val resetTarget = 1f.coerceIn(minZoom, max(minZoom, maxZoom))
                        camera?.cameraControl?.setZoomRatio(resetTarget)
                        autoZoomAllowed.set(true)
                        decoder?.setAutoZoomEnabled(true)
                    },
                    color = Color.Black.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f× · Reset", zoomRatio),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            if (viewModel.batchItems.isNotEmpty()) {
                Button(onClick = { showBatchSheet = true }) {
                    Text("${viewModel.batchItems.size} scanned · Review")
                }
            }

            if (galleryEnabled) {
                Button(
                    onClick = {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                ) {
                    Text("Scan image from gallery")
                }
            }

            cameraError?.let { message ->
                Text(
                    text = message,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (showBatchSheet) {
        BatchSheet(
            viewModel = viewModel,
            onDismiss = { showBatchSheet = false },
        )
    }
}

/**
 * Whether the system will still prompt for the camera permission.
 *
 * `shouldShowRequestPermissionRationale` is false both before the first ask and after the user has
 * chosen "don't ask again", so [asked] distinguishes them: false once the user has actually been
 * prompted means the answer will never come from the dialog again, and the only way forward is the
 * app's settings page.
 */
private fun isPermanentlyDenied(context: android.content.Context, asked: Boolean): Boolean {
    val activity = context.findActivity() ?: return false
    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    return asked && !ActivityCompat.shouldShowRequestPermissionRationale(
        activity,
        Manifest.permission.CAMERA,
    )
}

/** Opens this app's entry in system settings, where a permanently denied permission can be granted. */
private fun android.content.Context.openAppDetailsSettings() {
    val intent = Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { startActivity(intent) }
}

/**
 * Draws the tracking border and optional tap-to-focus ring over the camera preview.
 *
 * The decoder reports corners in the coordinate space of the decoded image, and the preview is
 * FILL_CENTER: the image is scaled uniformly until it covers the view and centred, so the same
 * transform is applied to each corner here. Geometry is drawn and nothing else; the payload text
 * never reaches this function.
 *
 * With no live track, a centred viewfinder is drawn instead, so the screen keeps saying "point
 * the camera at a code" rather than showing a stale border.
 */
@Composable
private fun ScanOverlay(decoded: DecodedBarcode?, focusTap: Offset?) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val image = decoded
        var drewTrack = false
        if (image != null && image.imageWidth > 0 && image.imageHeight > 0) {
            val scale = max(size.width / image.imageWidth, size.height / image.imageHeight)
            val dx = (size.width - image.imageWidth * scale) / 2f
            val dy = (size.height - image.imageHeight * scale) / 2f
            val points = image.corners.map { Offset(dx + it.x * scale, dy + it.y * scale) }
            val path = when {
                points.size >= 3 -> Path().apply {
                    moveTo(points[0].x, points[0].y)
                    for (point in points.drop(1)) lineTo(point.x, point.y)
                    close()
                }
                // 1D barcode decoders (such as ZXing's OneDReader) report the two endpoints of the
                // scanned row; draw a direct line across the bars rather than a zero-height rect.
                points.size == 2 -> Path().apply {
                    moveTo(points[0].x, points[0].y)
                    lineTo(points[1].x, points[1].y)
                }
                points.isNotEmpty() -> Path().apply {
                    addRect(
                        Rect(
                            points.minOf { it.x },
                            points.minOf { it.y },
                            points.maxOf { it.x },
                            points.maxOf { it.y },
                        ),
                    )
                }
                else -> null
            }
            if (path != null) {
                drawPath(
                    path = path,
                    color = Color(0xFF00E676),
                    style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                drewTrack = true
            }
        }
        if (!drewTrack) {
            drawViewfinder()
        }
        focusTap?.let { tap ->
            drawCircle(
                color = Color.White.copy(alpha = 0.85f),
                radius = 28.dp.toPx(),
                center = tap,
                style = Stroke(width = 2.dp.toPx()),
            )
        }
    }
}

/**
 * A centred square of corner brackets, drawn while there is no track to outline. White rather
 * than green: it is an invitation to scan, not a result.
 */
private fun DrawScope.drawViewfinder() {
    val side = min(size.width, size.height) * 0.6f
    val left = (size.width - side) / 2f
    val top = (size.height - side) / 2f
    val right = left + side
    val bottom = top + side
    val arm = side * 0.2f
    val path = Path().apply {
        moveTo(left, top + arm)
        lineTo(left, top)
        lineTo(left + arm, top)

        moveTo(right - arm, top)
        lineTo(right, top)
        lineTo(right, top + arm)

        moveTo(right, bottom - arm)
        lineTo(right, bottom)
        lineTo(right - arm, bottom)

        moveTo(left + arm, bottom)
        lineTo(left, bottom)
        lineTo(left, bottom - arm)
    }
    drawPath(
        path = path,
        color = Color.White.copy(alpha = 0.85f),
        style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round),
    )
}