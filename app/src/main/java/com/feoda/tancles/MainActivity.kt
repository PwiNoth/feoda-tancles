package com.feoda.tancles

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.hardware.camera2.CameraCharacteristics
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.util.Rational
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.core.CameraControl
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.feoda.tancles.databinding.ActivityMainBinding
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.sqrt

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var imageCapture: ImageCapture? = null
    private val processingExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startCamera()
        } else {
            Toast.makeText(this, "Permission caméra refusée", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.shutterButton.setOnClickListener { takePhoto() }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startCamera()
        } else {
            requestPermission.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        processingExecutor.shutdown()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(binding.viewFinder.surfaceProvider)
            }

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(4032, 3024),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                    )
                )
                .build()

            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(resolutionSelector)
                .build()
            imageCapture = capture

            // Cadrage 1:1 commun à l'aperçu et à la photo
            val viewPort = ViewPort.Builder(
                Rational(1, 1),
                binding.viewFinder.display?.rotation ?: Surface.ROTATION_0
            ).build()

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(capture)
                .setViewPort(viewPort)
                .build()

            try {
                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    useCaseGroup
                )
                applyFixedFocal(camera.cameraInfo, camera.cameraControl)
                binding.viewFinder.post { applyPreviewFilter() }
            } catch (e: Exception) {
                Log.e(TAG, "Échec de liaison caméra", e)
                Toast.makeText(this, "Caméra indisponible", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    // Règle le zoom pour obtenir une focale équivalente de 35 mm
    private fun applyFixedFocal(info: CameraInfo, control: CameraControl) {
        val camera2Info = Camera2CameraInfo.from(info)
        val sensor = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
        ) ?: return
        val focals = camera2Info.getCameraCharacteristic(
            CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
        ) ?: return

        // Facteur de conversion vers le plein format (diagonale 43,27 mm)
        val diagonal = sqrt(sensor.width * sensor.width + sensor.height * sensor.height)
        val cropFactor = 43.27f / diagonal
        val equivalentMm = focals.first() * cropFactor

        val state = info.zoomState.value ?: return
        val zoom = (TARGET_EQUIVALENT_MM / equivalentMm)
            .coerceIn(state.minZoomRatio, state.maxZoomRatio)
        control.setZoomRatio(zoom)
    }

    private fun applyPreviewFilter() {
        val textureView = binding.viewFinder.getChildAt(0) as? TextureView ?: return

        val grayscale = ColorMatrix().apply { setSaturation(0f) }
        val c = FeodaProcessor.CONTRAST
        val t = (1f - c) * 128f
        grayscale.postConcat(
            ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, t,
                    0f, c, 0f, 0f, t,
                    0f, 0f, c, 0f, t,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        grayscale.postConcat(FeodaProcessor.levelsMatrix())

        textureView.setLayerPaint(
            Paint().apply { colorFilter = ColorMatrixColorFilter(grayscale) }
        )
    }

    private fun flashShutter() {
        binding.flashOverlay.animate().cancel()
        binding.flashOverlay.alpha = 1f
        binding.flashOverlay.animate().alpha(0f).setDuration(180).start()
    }

    private fun takePhoto() {
        val capture = imageCapture ?: run {
            Toast.makeText(this, "Caméra pas encore prête", Toast.LENGTH_SHORT).show()
            return
        }

        flashShutter()

        // Le callback s'exécute sur le thread de fond, pas sur l'interface
        capture.takePicture(
            processingExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val processed = try {
                        val rawBitmap = image.toBitmap()
                        val rotation = image.imageInfo.rotationDegrees
                        FeodaProcessor.process(rawBitmap, rotation)
                    } catch (e: Exception) {
                        Log.e(TAG, "Échec du traitement de l'image", e)
                        showToast("Échec du traitement de la photo")
                        return
                    } finally {
                        image.close()
                    }

                    saveBitmap(processed)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.e(TAG, "Échec de la capture", exception)
                    showToast("Échec de la capture")
                }
            }
        )
    }

    private fun saveBitmap(bitmap: Bitmap) {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .format(System.currentTimeMillis())

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Feoda_$timestamp.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Feoda")
            }
        }

        var uri: Uri? = null
        try {
            uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                showToast("Échec de l'enregistrement")
                return
            }

            val written = contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
            } ?: false

            if (!written) {
                throw IOException("Écriture JPEG impossible")
            }
            showToast("Photo enregistrée")
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission refusée pour l'enregistrement", e)
            deletePendingEntry(uri)
            showToast("Permission de stockage refusée")
        } catch (e: IOException) {
            Log.e(TAG, "Échec de l'écriture de la photo", e)
            deletePendingEntry(uri)
            showToast("Échec de l'enregistrement")
        }
    }

    private fun deletePendingEntry(uri: Uri?) {
        if (uri == null) return
        runCatching { contentResolver.delete(uri, null, null) }
    }

    private fun showToast(message: String) {
        runOnUiThread {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG = "FeodaTancles"
        private const val TARGET_EQUIVALENT_MM = 35f
    }
}
