package org.docscan.app

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat

@Composable
fun CameraScreen(vm: DocsViewModel, id: String, back: () -> Unit, onShot: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    if (!granted) {
        Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("Permission caméra requise")
            Button({ ask.launch(Manifest.permission.CAMERA) }) { Text("Autoriser") }
            TextButton(back) { Text("Retour") }
        }
        return
    }
    val owner = LocalLifecycleOwner.current
    val capture = remember { ImageCapture.Builder().build() }
    var error by remember { mutableStateOf<String?>(null) }
    Box(Modifier.fillMaxSize()) {
        AndroidView({ c ->
            PreviewView(c).also { pv ->
                val fut = ProcessCameraProvider.getInstance(c)
                fut.addListener({
                    val p = Preview.Builder().build().apply { setSurfaceProvider(pv.surfaceProvider) }
                    fut.get().apply {
                        unbindAll()
                        bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, p, capture)
                    }
                }, ContextCompat.getMainExecutor(c))
            }
        }, Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomCenter).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            error?.let { Text(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(back) { Text("Terminé") }
                Button({
                    val f = vm.repo.newPageFile(id)
                    capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(),
                        ContextCompat.getMainExecutor(ctx),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(o: ImageCapture.OutputFileResults) { vm.pending = f; onShot() }
                            override fun onError(e: ImageCaptureException) { error = e.message }
                        })
                }) { Text("Capturer") }
            }
        }
    }
}
