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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private fun decodeFrame(image: ImageProxy): String? = image.use {
    val plane = it.planes[0]
    val data = ByteArray(plane.buffer.remaining())
    plane.buffer.get(data)
    QrCodec.decodeLuminance(data, plane.rowStride, it.width, it.height)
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

/** Camera with continuous decoding. Stops reporting after the first code until the screen is shown again. */
@Composable
private fun Camera(torch: Boolean, onCode: (String) -> Unit, onFailed: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val controller = remember { LifecycleCameraController(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val done = remember { AtomicBoolean(false) }
    val report by rememberUpdatedState(onCode)

    DisposableEffect(owner) {
        val main = ContextCompat.getMainExecutor(context)
        try {
            // The default 640 × 480 is too coarse for dense labels.
            controller.imageAnalysisResolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                .build()
            controller.imageAnalysisBackpressureStrategy = ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST
            controller.setImageAnalysisAnalyzer(executor) { image ->
                if (done.get()) image.close() else {
                    val text = runCatching { decodeFrame(image) }.getOrNull()
                    if (text != null && done.compareAndSet(false, true)) main.execute { report(text) }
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
    AndroidView({ PreviewView(it).apply { this.controller = controller } }, Modifier.fillMaxSize())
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
            val text = withContext(Dispatchers.Default) { decodePicture(context.applicationContext, uri) }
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
                    Camera(torch, ::show) { failed = true }
                    Box(Modifier.size(240.dp).border(3.dp, Color.White, RoundedCornerShape(24.dp)))
                    Text(stringResource(R.string.scan_frame), Modifier.align(Alignment.BottomCenter).padding(16.dp), color = Color.White)
                }
            }
        }
        ErrorText(if (notFound) stringResource(R.string.no_qr_found) else null)
        Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (granted && !failed) {
                OutlinedButton({ torch = !torch }, Modifier.weight(1f).heightIn(min = 52.dp)) {
                    Text(stringResource(if (torch) R.string.torch_off else R.string.torch_on))
                }
            }
            FilledTonalButton({
                notFound = false
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.from_gallery)) }
            if (countSession == null) OutlinedButton({ searching = true }, Modifier.weight(1f).heightIn(min = 52.dp)) { Text(stringResource(R.string.manual_search)) }
        }
    }
    if (searching) ItemChooser({ searching = false }) { searching = false; nav.navigate("item/${it.id}") }
}
