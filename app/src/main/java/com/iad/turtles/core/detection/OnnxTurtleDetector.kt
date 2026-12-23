package com.iad.turtles.core.detection

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.iad.turtles.core.data.AppSettings
import com.iad.turtles.core.data.DetectionDefaults
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

interface TurtleDetector : AutoCloseable {
    suspend fun detect(bitmap: Bitmap, settings: AppSettings = AppSettings()): List<Detection>
}

/**
 * ONNX Runtime YOLO11n detector. One session and one executor shared for the whole app.
 * Preprocessing buffers and the letterboxed bitmap are reused between calls.
 */
class OnnxTurtleDetector(
    private val assetManager: AssetManager,
    private val modelAssetPath: String = DetectionDefaults.MODEL_ASSET_PATH,
    private val inputSize: Int = DetectionDefaults.MODEL_INPUT_SIZE,
) : TurtleDetector {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "turtle-inference").apply { isDaemon = true }
    }
    private val dispatcher = executor.asCoroutineDispatcher()

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var inputName: String = ""
    private var outputName: String = ""
    private var preparedBitmap: Bitmap? = null
    private var canvas: Canvas? = null
    private val drawPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pixels = IntArray(inputSize * inputSize)
    private val inputFloats = FloatArray(3 * inputSize * inputSize)
    private val directBuffer: ByteBuffer =
        ByteBuffer.allocateDirect(3 * inputSize * inputSize * Float.SIZE_BYTES).order(ByteOrder.nativeOrder())
    private val floatBuffer: FloatBuffer = directBuffer.asFloatBuffer()

    override suspend fun detect(bitmap: Bitmap, settings: AppSettings): List<Detection> =
        withContext(dispatcher) {
            ensureInitialized()
            val source = if (bitmap.config == Bitmap.Config.ARGB_8888) {
                bitmap
            } else {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    ?: throw IllegalStateException("Unable to copy bitmap for inference")
            }
            try {
                val transform = LetterboxTransform.create(source.width, source.height, inputSize)
                val prepared = prepareBitmap(source, transform)
                prepared.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
                YoloPreprocessor.argbPixelsToNchw(pixels, inputSize, inputFloats)
                floatBuffer.clear()
                floatBuffer.put(inputFloats)
                floatBuffer.clear()

                val shape = longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong())
                val ort = env ?: error("Detector is closed")
                val ortSession = session ?: error("Detector is not initialized")
                val tensor = OnnxTensor.createTensor(ort, floatBuffer, shape)
                try {
                    ortSession.run(mapOf(inputName to tensor)).use { result ->
                        val outputTensor = result.get(outputName).orElse(null) as? OnnxTensor
                            ?: result.get(0) as? OnnxTensor
                            ?: error("Model returned no tensor output")
                        val data = readFloats(outputTensor)
                        val outputShape = outputTensor.info.shape
                        return@withContext YoloPostprocessor.postprocess(
                            data = data,
                            shape = outputShape,
                            transform = transform,
                            confidenceThreshold = settings.confidenceThreshold,
                            iouThreshold = settings.iouThreshold,
                            maxDetections = settings.maxDetections,
                        )
                    }
                } finally {
                    tensor.close()
                }
            } finally {
                if (source !== bitmap) source.recycle()
            }
        }

    private fun ensureInitialized() {
        if (session != null) return
        val environment = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions()
        options.setIntraOpNumThreads(DetectionDefaults.ONNX_INTRA_OP_THREADS)
        options.setInterOpNumThreads(1)
        val bytes = assetManager.open(modelAssetPath).use { it.readBytes() }
        val created = environment.createSession(bytes, options)
        options.close()
        val inputInfo = created.inputInfo.entries.firstOrNull()
            ?: error("Model has no inputs")
        inputName = inputInfo.key
        val inputShape = (inputInfo.value.info as? ai.onnxruntime.TensorInfo)?.shape
            ?: error("Model input is not a tensor")
        if (!inputShape.contentEquals(longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong()))) {
            created.close()
            error("Unexpected model input shape: ${inputShape.contentToString()}")
        }
        val outputEntry = created.outputInfo.entries.firstOrNull()
            ?: error("Model has no outputs")
        outputName = outputEntry.key
        env = environment
        session = created
        val bitmap = Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888)
        preparedBitmap = bitmap
        canvas = Canvas(bitmap)
    }

    private fun prepareBitmap(source: Bitmap, transform: LetterboxTransform): Bitmap {
        val prepared = preparedBitmap ?: Bitmap.createBitmap(inputSize, inputSize, Bitmap.Config.ARGB_8888).also {
            preparedBitmap = it
            canvas = Canvas(it)
        }
        val c = canvas ?: Canvas(prepared).also { canvas = it }
        drawPaint.isFilterBitmap = true
        prepared.eraseColor(YoloPreprocessor.PADDING_ARGB)
        val src = Rect(0, 0, source.width, source.height)
        val dst = RectF(
            transform.padX.toFloat(),
            transform.padY.toFloat(),
            (transform.padX + transform.resizedWidth).toFloat(),
            (transform.padY + transform.resizedHeight).toFloat(),
        )
        c.drawBitmap(source, src, dst, drawPaint)
        return prepared
    }

    private fun readFloats(tensor: OnnxTensor): FloatArray {
        val buffer = tensor.floatBuffer ?: error("Model output is not float32")
        val array = FloatArray(buffer.remaining())
        buffer.get(array)
        return array
    }

    override fun close() {
        try {
            dispatcher.close()
        } catch (_: Exception) {
        }
        if (!executor.isShutdown) executor.shutdown()
        runCatching { session?.close() }
        session = null
        runCatching { preparedBitmap?.recycle() }
        preparedBitmap = null
    }
}
