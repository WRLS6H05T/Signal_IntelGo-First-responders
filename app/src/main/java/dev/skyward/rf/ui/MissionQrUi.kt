package dev.skyward.rf.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.skyward.rf.fr.MissionQr
import dev.skyward.rf.ui.theme.Sky
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The mission QR as it is shown on the command laptop or the lead phone.
 *
 * The matrix is built off the main thread and every failure is contained: encoding on the
 * draw path froze the screen while the dialog opened, and an exception there took the app
 * down. While it builds, or if it fails, the box says so instead of blocking or crashing.
 */
@Composable
fun MissionQrView(text: String, modifier: Modifier = Modifier) {
    var matrix by remember(text) { mutableStateOf<Array<BooleanArray>?>(null) }
    var failed by remember(text) { mutableStateOf(false) }
    LaunchedEffect(text) {
        val built = withContext(Dispatchers.Default) {
            runCatching { MissionQr.modules(text) }.getOrNull()
        }
        failed = built == null || built.isEmpty()
        matrix = built?.takeIf { it.isNotEmpty() }
    }
    Box(
        modifier
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        val m = matrix
        if (m == null) {
            Text(
                if (failed) "QR CODE FAILED" else "BUILDING CODE…",
                color = Color.Black,
                fontSize = 11.sp,
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val n = m.size
                val cell = size.minDimension / n
                for (y in 0 until n) {
                    for (x in 0 until n) {
                        if (m[y][x]) {
                            drawRect(
                                color = Color.Black,
                                topLeft = Offset(x * cell, y * cell),
                                size = Size(cell + 0.5f, cell + 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The camera end of the mission key: point it at the code on the command laptop or the lead
 * phone and the key and team are read in one frame. The analyser stops at the first decode so
 * a code held in front of the lens is not applied twice.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun QrScanScreen(onResult: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted) runCatching { permission.launch(Manifest.permission.CAMERA) }
    }

    if (!granted) {
        Column(
            Modifier.fillMaxSize().background(Sky.bg).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Camera permission is needed to scan the mission QR.", color = Sky.text)
            Button(onClick = onClose) { Text("CLOSE") }
        }
        return
    }

    val executor = remember { Executors.newSingleThreadExecutor() }
    val found = remember { AtomicBoolean(false) }
    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val preview = PreviewView(ctx)
                val future = ProcessCameraProvider.getInstance(ctx)
                future.addListener({
                    runCatching {
                        val provider = future.get()
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                        analysis.setAnalyzer(executor) { proxy ->
                            try {
                                if (!found.get()) {
                                    // A bad frame must never escape the analyzer thread: an
                                    // uncaught throw there ends the whole app.
                                    val text = runCatching { decode(proxy) }.getOrNull()
                                    if (text != null) {
                                        found.set(true)
                                        preview.post { runCatching { onResult(text) } }
                                    }
                                }
                            } finally {
                                proxy.close()
                            }
                        }
                        val view = Preview.Builder().build().also {
                            it.setSurfaceProvider(preview.surfaceProvider)
                        }
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            view,
                            analysis,
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
                preview
            },
        )
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Sky.surface.copy(alpha = 0.85f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text("POINT AT THE MISSION QR", color = Sky.cyan)
            Text("the key and team load from the code", color = Sky.textDim)
        }
        Button(
            onClick = onClose,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
        ) { Text("CANCEL") }
    }
}

@ExperimentalGetImage
private fun decode(proxy: ImageProxy): String? = runCatching {
    val media = proxy.image ?: return null
    if (media.planes.isEmpty()) return null
    val plane = media.planes[0]
    val buffer = plane.buffer.duplicate()
    val width = media.width
    val height = media.height
    val stride = plane.rowStride
    // The luminance source needs one full stride per row. A frame whose buffer is shorter
    // than that, or whose stride is under its width, is skipped rather than thrown on.
    if (width <= 0 || height <= 0 || stride < width || dataLength(buffer) < stride * height) {
        return null
    }
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val source = PlanarYUVLuminanceSource(
        data,
        stride,
        height,
        0,
        0,
        width,
        height,
        false,
    )
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
}.getOrNull()

private fun dataLength(buffer: java.nio.ByteBuffer): Int = buffer.remaining()
