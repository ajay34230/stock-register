package com.stockregister.app.ui.scan

import android.Manifest
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.Size
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.lifecycle.compose.LifecycleResumeEffect
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.stockregister.app.R
import com.stockregister.app.qr.QrCodec
import com.stockregister.app.ui.*
import com.stockregister.app.ui.components.*
import com.stockregister.app.ui.stock.ItemChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Pixels of a camera image, in the direction the sensor delivers them. */
internal data class Area(val left: Int, val top: Int, val width: Int, val height: Int)

private val FRAME = 240.dp
/** Room around the guide frame that is read too, as a share of its side. */
private const val MARGIN = 0.25f

/**
 * The part of a camera image under the guide frame, a square of [frame] in the middle of the preview, with a margin.
 * [seen] is the part of the image the preview may show; the preview fills [viewWidth] x [viewHeight] with it and cuts
 * the rest off evenly. [rotation] is how far the image must be turned clockwise to stand upright.
 */
internal fun guideArea(seen: Area, rotation: Int, viewWidth: Int, viewHeight: Int, frame: Float): Area {
    val sideways = rotation % 180 != 0
    val uprightWidth = if (sideways) seen.height else seen.width
    val uprightHeight = if (sideways) seen.width else seen.height
    val scale = maxOf(viewWidth.toFloat() / uprightWidth, viewHeight.toFloat() / uprightHeight)
    // The frame, the preview and the cut are all centred, so only the size of the area depends on the scale.
    val side = (minOf(frame, viewWidth.toFloat(), viewHeight.toFloat()) * (1 + 2 * MARGIN) / scale).toInt()
    // Pixels outside the preview are not read, even inside the margin.
    val width = minOf(side, (viewWidth / scale).toInt(), uprightWidth).coerceAtLeast(1)
    val height = minOf(side, (viewHeight / scale).toInt(), uprightHeight).coerceAtLeast(1)
    val w = if (sideways) height else width
    val h = if (sideways) width else height
    return Area(seen.left + (seen.width - w) / 2, seen.top + (seen.height - h) / 2, w, h)
}

/** Copies [area] out of a luminance plane whose rows are [rowStride] bytes apart. */
internal fun cropRows(plane: ByteBuffer, rowStride: Int, area: Area): ByteArray {
    val out = ByteArray(area.width * area.height)
    val source = plane.duplicate()
    for (row in 0 until area.height) {
        source.position((area.top + row) * rowStride + area.left)
        source.get(out, row * area.width, area.width)
    }
    return out
}

private fun decodeFrame(image: ImageProxy, view: IntSize, frame: Float): String? {
    val plane = image.planes[0]
    // CameraX reports the part of the image that the preview shows as its crop rectangle.
    val seen = image.cropRect.let { Area(it.left, it.top, it.width(), it.height()) }
    val area = guideArea(seen, image.imageInfo.rotationDegrees, view.width, view.height, frame)
    return QrCodec.decodeLuminance(cropRows(plane.buffer, plane.rowStride, area), area.width, area.width, area.height)
}

/** Reads a chosen picture, scaled so very large photos still fit in memory. */
fun decodePicture(context: Context, uri: Uri): String? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2400) sample *= 2
    var text: String? = null
    // A second, smaller pass often reads noisy camera photos.
    for (factor in listOf(sample, sample * 2)) {
        val options = BitmapFactory.Options().apply { inSampleSize = factor }
        val bitmap = context.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) } ?: break
        text = QrCodec.decode(bitmap)
        if (text != null) break
    }
    text
}.getOrNull()

/** Camera with continuous decoding, except while [paused]. Stops reporting after the first code until the screen is shown again. */
@Composable
private fun Camera(torch: Boolean, paused: Boolean, onCode: (String) -> Unit, onFailed: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember { LifecycleCameraController(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }
    val report by rememberUpdatedState(onCode)
    val waiting by rememberUpdatedState(paused)
    val view = remember { AtomicReference(IntSize.Zero) }
    val frame = with(LocalDensity.current) { FRAME.toPx() }

    DisposableEffect(owner) {
        val main = ContextCompat.getMainExecutor(context)
        try {
            // The default 640 × 480 is too coarse for dense labels.
            controller.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            controller.setImageAnalysisAnalyzer(executor) { image ->
                image.use {
                    val size = view.get()
                    if (done.get() || waiting || size.width == 0 || size.height == 0) return@use
                    val text = runCatching { decodeFrame(it, size, frame) }.getOrNull() ?: return@use
                    // Asked again on the main thread: the search may have opened while this picture was read.
                    main.execute { if (!waiting && done.compareAndSet(false, true)) report(text) }
                }
            }
            controller.bindToLifecycle(owner)
            controller.initializationFuture.addListener({
                runCatching { controller.initializationFuture.get() }.onFailure { onFailed() }
            }, main)
        } catch (e: Exception) {
            onFailed()
        }
        onDispose {
            done.set(true)
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            executor.shutdown()
        }
    }
    LaunchedEffect(torch) { runCatching { controller.enableTorch(torch) } }
    AndroidView({ PreviewView(it).apply { this.controller = controller } }, Modifier.fillMaxSize().onSizeChanged { view.set(it) })
}

/** Wraps to a second line where the words need it, so the camera keeps most of a small screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanButtons(torch: Boolean, onTorch: (() -> Unit)?, onGallery: () -> Unit, onSearch: (() -> Unit)?) {
    FlowRow(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val each = Modifier.weight(1f).heightIn(min = 52.dp)
        if (onTorch != null) OutlinedButton(onTorch, each, contentPadding = TightButton) {
            Text(stringResource(if (torch) R.string.torch_off else R.string.torch_on), textAlign = TextAlign.Center)
        }
        FilledTonalButton(onGallery, each, contentPadding = TightButton) { Text(stringResource(R.string.from_gallery), textAlign = TextAlign.Center) }
        if (onSearch != null) OutlinedButton(onSearch, each, contentPadding = TightButton) {
            Text(stringResource(R.string.manual_search), textAlign = TextAlign.Center)
        }
    }
}

/** With [countSession], codes go back to that stock count instead of the result page. */
@Composable
fun ScanScreen(countSession: String? = null) {
    val graph = LocalGraph.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var refused by rememberSaveable { mutableStateOf(false) }
    var torch by rememberSaveable { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var notFound by remember { mutableStateOf(false) }
    var reading by remember { mutableStateOf(false) }

    fun show(text: String) {
        if (countSession != null) {
            graph.countScan.value = text
            nav.popBackStack()
            return
        }
        graph.scanned.value = text
        nav.navigate("result") { launchSingleTop = true }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; refused = !it }
    // The permission may have been changed in the phone settings meanwhile.
    LifecycleResumeEffect(Unit) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            // The camera waits, so that one picture never gives two results.
            reading = true
            val text = withContext(Dispatchers.Default) { decodePicture(context.applicationContext, uri) }
            reading = false
            if (text == null) notFound = true else show(text)
        }
    }
    LaunchedEffect(Unit) { if (!granted && !refused) permission.launch(Manifest.permission.CAMERA) }

    Page(stringResource(if (countSession == null) R.string.tab_scan else R.string.count_scan),
        onBack = if (countSession == null) null else ({ nav.popBackStack(); Unit }), scroll = false) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            when {
                failed -> Empty(stringResource(R.string.camera_failed))
                !granted -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Empty(stringResource(R.string.camera_needed))
                    Button({ permission.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.camera_allow)) }
                    // Android stops showing its question after repeated refusals.
                    if (refused) TextButton({
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                    }) { Text(stringResource(R.string.open_settings)) }
                }
                else -> {
                    Camera(torch, searching || reading, ::show) { failed = true }
                    Box(Modifier.size(FRAME).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
                    Text(stringResource(R.string.scan_frame), Modifier.align(Alignment.BottomCenter).padding(16.dp), color = Color.White)
                }
            }
        }
        ErrorText(if (notFound) stringResource(R.string.no_qr_found) else null)
        ScanButtons(
            torch,
            onTorch = if (granted && !failed) ({ torch = !torch }) else null,
            onGallery = {
                notFound = false
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onSearch = if (countSession == null) ({ searching = true }) else null,
        )
    }
    if (searching) ItemChooser({ searching = false }) { searching = false; nav.navigate("item/${it.id}") }
}
