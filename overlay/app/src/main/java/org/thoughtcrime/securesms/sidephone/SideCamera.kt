package org.thoughtcrime.securesms.sidephone

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.sidephone.ui.CameraScreen
import org.signal.core.util.logging.Log

private const val TAG = "SideCamera"

/** Rear camera only. The Sidephone has no front camera, so there is nothing to switch to. */
@Composable
fun SideCamera(onPhoto: (ByteArray) -> Unit, onCancel: () -> Unit) {
  val context = LocalContext.current
  val owner = LocalLifecycleOwner.current
  val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
  val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
  val main = remember { ContextCompat.getMainExecutor(context) }
  var ready by remember { mutableStateOf(false) }
  var message by remember { mutableStateOf<String?>(null) }

  DisposableEffect(owner) {
    var provider: ProcessCameraProvider? = null
    var gone = false
    val future = ProcessCameraProvider.getInstance(context)
    future.addListener({
      if (gone) return@addListener
      try {
        provider = future.get()
        val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
        provider?.unbindAll()
        provider?.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
        ready = true
      } catch (e: Exception) {
        Log.w(TAG, "Camera did not start", e)
        message = "The camera did not start. Close other camera apps and try again."
      }
    }, main)
    onDispose { gone = true; provider?.unbindAll() }
  }

  CameraScreen(
    preview = { AndroidView({ view }, it) },
    ready = ready,
    message = message,
    onShutter = {
      ready = false
      capture.takePicture(main, object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
          val bytes = image.use { val b = it.planes[0].buffer; ByteArray(b.remaining()).also(b::get) }
          onPhoto(bytes)
        }

        override fun onError(e: ImageCaptureException) {
          Log.w(TAG, "Capture failed", e)
          message = "The photo was not taken. Try again."
          ready = true
        }
      })
    },
    onCancel = onCancel
  )
}
