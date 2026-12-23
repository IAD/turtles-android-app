package com.iad.turtles

import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.RoomLibraryRepository
import com.iad.turtles.core.data.SettingsRepository
import com.iad.turtles.core.data.TurtlesDatabase
import com.iad.turtles.core.detection.InferenceGate
import com.iad.turtles.core.detection.OnnxTurtleDetector
import com.iad.turtles.core.media.CropSaver
import com.iad.turtles.core.media.MediaStoreWriter
import com.iad.turtles.core.media.VideoFrameExtractor
import com.iad.turtles.core.network.DownloadedMedia
import com.iad.turtles.core.network.MediaDownloader
import com.iad.turtles.feature.importer.ImportMediaProcessor
import com.iad.turtles.feature.importer.ImportOutcome
import com.iad.turtles.feature.importer.ProgressReporter
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImportProcessorTest {
    @Test
    fun galleryPhotoImportSavesCropsAndKeepsSourceUntouched() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val db = Room.inMemoryDatabaseBuilder(context, TurtlesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val writer = MediaStoreWriter(context)
        var sourceUri: Uri? = null
        try {
            val bytes = instrumentation.context.assets.open("yak-4.jpg").use { it.readBytes() }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "import_test_${System.nanoTime()}.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Turtles/")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)!!
            resolver.openOutputStream(uri)!!.use { it.write(bytes) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            sourceUri = uri

            val dao = db.dao()
            val repository = RoomLibraryRepository(dao, resolver)
            val originalCropCount = countAppCrops()
            val processor = ImportMediaProcessor(
                context = context,
                detector = OnnxTurtleDetector(context.assets),
                inferenceGate = InferenceGate(),
                settingsRepository = SettingsRepository(context),
                libraryRepository = repository,
                mediaStoreWriter = writer,
                cropSaver = CropSaver(writer),
                videoFrameExtractor = VideoFrameExtractor(context),
                mediaDownloader = object : MediaDownloader {
                    override suspend fun download(url: String, onProgress: suspend (Long, Long?) -> Unit): DownloadedMedia =
                        error("Network must not be used for gallery imports")
                    override fun cleanup(file: File) = Unit
                },
            )
            val outcome = processor.importFromUri(
                uri = uri,
                mimeType = "image/jpeg",
                reporter = ProgressReporter { _, _ -> },
            )
            assertTrue("Expected successful import, got $outcome", outcome is ImportOutcome.Success)
            val assetId = (outcome as ImportOutcome.Success).assetId
            val asset = dao.getAsset(assetId)
            assertNotNull(asset)
            assertEquals(MediaSource.GALLERY_IMPORT, asset!!.source)
            assertNull("Gallery import must not copy storageUri", asset.storageUri)
            assertEquals(uri.toString(), asset.sourceUri)

            val frames = dao.observeFramesWithDetections(assetId).first()
            assertEquals(1, frames.size)
            assertTrue(frames.first().frame.isOriginal)
            assertEquals(uri.toString(), frames.first().frame.frameUri)
            assertTrue(frames.first().detections.isNotEmpty())
            val detection = frames.first().detections.first()
            assertTrue(detection.confidence > 0.85f)
            assertNotNull(detection.cropUri)
            assertTrue(exists(Uri.parse(detection.cropUri)))
            assertTrue("Crop count should increase", countAppCrops() > originalCropCount)
            assertTrue("Source must still be readable", exists(uri))

            repository.deleteAsset(assetId)
            assertTrue("Imported gallery source must never be deleted", exists(uri))
            assertFalse("App-created crop must be deleted", exists(Uri.parse(detection.cropUri)))
            assertTrue(dao.observeAssets().first().isEmpty())
        } finally {
            db.close()
            sourceUri?.let { runCatching { resolver.delete(it, null, null) } }
        }
    }

    private fun exists(uri: Uri): Boolean = runCatching {
        resolver().openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)

    private fun resolver() = InstrumentationRegistry.getInstrumentation().targetContext.contentResolver

    private fun countAppCrops(): Int {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val projection = arrayOf(MediaStore.Images.Media._ID)
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("Pictures/Turtles/Crops%")
        return context.contentResolver.query(
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            projection,
            selection,
            args,
            null,
        )?.use { it.count } ?: 0
    }
}
