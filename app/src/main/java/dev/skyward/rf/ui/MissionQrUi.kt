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

/** The mission QR as it is shown on the command laptop or the lead phone. */
@Composable
fun MissionQrView(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { MissionQr.matrix(text, 512) }
    Canvas(
        modifier
            .background(Color.White)
            .padding(10.dp),
    ) {
        val n = matrix.size
        if (n == 0) return@Canvas
        val cell = size.minDimension / n
        for (y in 0 until n) {
            for (x in 0 until n) {
                if (matrix[y][x]) {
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
                            if (!found.get()) {
                                decode(proxy)?.let { text ->
                                    found.set(true)
                                    preview.post { onResult(text) }
                                }
                            }
                            proxy.close()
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
private fun decode(proxy: ImageProxy): String? {
    val media = proxy.image ?: return null
    if (media.planes.isEmpty()) return null
    val plane = media.planes[0]
    val buffer = plane.buffer.duplicate()
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val source = PlanarYUVLuminanceSource(
        data,
        plane.rowStride,
        media.height,
        0,
        0,
        media.width,
        media.height,
        false,
    )
    return runCatching {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
    }.getOrNull()
}
