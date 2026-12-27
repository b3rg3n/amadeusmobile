package ru.bergen.amadeus

import android.widget.Toast
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import kotlinx.coroutines.isActive

@Composable
internal fun ChatCamera(close: () -> Unit, captured: (File) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = ContextCompat.getMainExecutor(context)
    val camera = remember(context) { LifecycleCameraController(context).apply {
        setEnabledUseCases(CameraController.IMAGE_CAPTURE)
    } }
    var ready by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    fun fail() {
        Toast.makeText(context, "Не удалось получить снимок. Попробуйте выбрать фото из галереи.", Toast.LENGTH_LONG).show()
        close()
    }
    DisposableEffect(camera, owner) {
        var disposed = false
        val init = camera.initializationFuture
        init.addListener({
            if (!disposed) try {
                init.get()
                if (!camera.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) {
                    camera.cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA
                }
                camera.bindToLifecycle(owner)
                ready = true
            } catch (_: Exception) { fail() }
        }, executor)
        onDispose {
            disposed = true
            camera.unbind()
        }
    }
    val scope = rememberCoroutineScope()
    fun shoot() {
        saving = true
        val file = try {
            File.createTempFile("shot-", ".jpg", File(context.cacheDir, "camera").apply { mkdirs() })
        } catch (_: Exception) { fail(); return }
        try {
            camera.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                        if (scope.isActive) captured(file) else file.delete()
                    }
                    override fun onError(exception: ImageCaptureException) {
                        file.delete()
                        if (scope.isActive) fail()
                    }
                })
        } catch (_: Exception) { file.delete(); fail() }
    }
    Dialog({ if (!saving) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = {
                PreviewView(it).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FIT_CENTER
                    controller = camera
                }
            })
            Box(Modifier.fillMaxWidth().padding(12.dp)) {
                TextButton(close, enabled = !saving, modifier = Modifier.align(Alignment.CenterStart)) {
                    Text("Отмена", color = Color.White)
                }
                Button(::shoot, enabled = ready && !saving, shape = CircleShape,
                    modifier = Modifier.align(Alignment.Center).size(76.dp), contentPadding = PaddingValues(0.dp)) {
                    if (saving) CircularProgressIndicator() else Text("Снять")
                }
            }
        }
    }
}
