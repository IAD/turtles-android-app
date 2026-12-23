package com.iad.turtles

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iad.turtles.core.data.RoomLibraryRepository
import com.iad.turtles.core.data.SettingsRepository
import com.iad.turtles.core.data.TurtlesDatabase
import com.iad.turtles.core.detection.Detection
import com.iad.turtles.core.detection.InferenceGate
import com.iad.turtles.core.detection.TurtleDetector
import com.iad.turtles.core.media.CropSaver
import com.iad.turtles.core.media.MediaStoreWriter
import com.iad.turtles.core.media.VideoFrameExtractor
import com.iad.turtles.feature.camera.CameraViewModel
import com.iad.turtles.feature.camera.PhotoResultState
import java.io.File
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CameraViewModelTest {
    @Test
    fun photoCaptureCompletesAfterCaptureStarted() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, TurtlesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val file = File(context.cacheDir, "camera_vm_test.jpg")
        try {
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            val writer = MediaStoreWriter(context)
            val detector = object : TurtleDetector {
                override suspend fun detect(bitmap: Bitmap, settings: com.iad.turtles.core.data.AppSettings): List<Detection> = emptyList()
                override fun close() = Unit
            }
            val viewModel = CameraViewModel(
                context = context,
                detector = detector,
                settingsRepository = SettingsRepository(context),
                mediaStoreWriter = writer,
                cropSaver = CropSaver(writer),
                libraryRepository = RoomLibraryRepository(db.dao(), context.contentResolver),
                inferenceGate = InferenceGate(),
                videoFrameExtractor = VideoFrameExtractor(context),
            )
            viewModel.onPhotoCaptureStarted()
            viewModel.onPhotoCaptured(file)
            val state = withTimeout(10_000) {
                viewModel.uiState.filter { it.photoResult !is PhotoResultState.Processing && it.photoResult !is PhotoResultState.Idle }.first()
            }
            assertTrue("Expected NoTurtle result, got ${state.photoResult}", state.photoResult is PhotoResultState.NoTurtle)
            viewModel.retakePhoto()
        } finally {
            file.delete()
            db.close()
        }
    }
}
