package com.iad.turtles

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.iad.turtles.core.data.DetectionEntity
import com.iad.turtles.core.data.MediaAssetEntity
import com.iad.turtles.core.data.MediaSource
import com.iad.turtles.core.data.MediaType
import com.iad.turtles.core.data.ProcessingState
import com.iad.turtles.core.data.RoomLibraryRepository
import com.iad.turtles.core.data.SavedFrameEntity
import com.iad.turtles.core.data.TurtlesDatabase
import com.iad.turtles.core.media.MediaStoreWriter
import com.iad.turtles.core.media.UprightImageDecoder
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomDatabaseTest {
    @Test
    fun insertsAndCascadesDeletes() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, TurtlesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.dao()
            val assetId = dao.insertAsset(
                MediaAssetEntity(
                    type = MediaType.PHOTO,
                    source = MediaSource.CAMERA_PHOTO,
                    sourceUri = null,
                    url = null,
                    storageUri = "content://app/frame",
                    width = 800,
                    height = 600,
                    durationMs = null,
                    processingState = ProcessingState.DONE,
                    createdAt = 100L,
                    error = null,
                ),
            )
            val frameId = dao.insertFrame(
                SavedFrameEntity(
                    assetId = assetId,
                    frameUri = "content://app/frame",
                    timestampMs = null,
                    width = 800,
                    height = 600,
                    isOriginal = true,
                    createdAt = 100L,
                ),
            )
            dao.insertDetection(
                DetectionEntity(
                    savedFrameId = frameId,
                    confidence = 0.9f,
                    x1 = 0.1f,
                    y1 = 0.2f,
                    x2 = 0.5f,
                    y2 = 0.6f,
                    cropUri = "content://app/crop",
                ),
            )
            assertEquals(1, dao.observeAssets().first().size)
            val frames = dao.observeFramesWithDetections(assetId).first()
            assertEquals(1, frames.size)
            assertEquals(1, frames.first().detections.size)
            assertEquals(0.9f, frames.first().detections.first().confidence, 1e-5f)

            dao.deleteAssetById(assetId)
            assertTrue(dao.observeAssets().first().isEmpty())
            assertTrue(dao.observeFramesWithDetections(assetId).first().isEmpty())
            assertTrue(dao.getFrames(assetId).isEmpty())
        } finally {
            db.close()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class MediaStoreOwnershipTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val resolver get() = context.contentResolver

    @Test
    fun repositoryDeletesOnlyAppOwnedFiles() = runBlocking {
        val writer = MediaStoreWriter(context)
        val db = Room.inMemoryDatabaseBuilder(context, TurtlesDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        var sourceUri: String? = null
        var cropUri: String? = null
        try {
            // Simulate a gallery source file that must never be deleted by the app.
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            sourceUri = writer.saveBitmap(bitmap, MediaStoreWriter.PICTURES_TURTLES, "gallery_source_${System.nanoTime()}.jpg")
                .toString()
            cropUri = writer.saveBitmap(bitmap, MediaStoreWriter.PICTURES_CROPS, "turtle_crop_${System.nanoTime()}.jpg")
                .toString()
            bitmap.recycle()

            val dao = db.dao()
            val assetId = dao.insertAsset(
                MediaAssetEntity(
                    type = MediaType.PHOTO,
                    source = MediaSource.GALLERY_IMPORT,
                    sourceUri = sourceUri,
                    url = null,
                    storageUri = null,
                    width = 64,
                    height = 48,
                    durationMs = null,
                    processingState = ProcessingState.DONE,
                    createdAt = 1L,
                    error = null,
                ),
            )
            val frameId = dao.insertFrame(
                SavedFrameEntity(
                    assetId = assetId,
                    frameUri = sourceUri,
                    timestampMs = null,
                    width = 64,
                    height = 48,
                    isOriginal = true,
                    createdAt = 1L,
                ),
            )
            dao.insertDetection(
                DetectionEntity(
                    savedFrameId = frameId,
                    confidence = 0.95f,
                    x1 = 0.1f,
                    y1 = 0.1f,
                    x2 = 0.9f,
                    y2 = 0.9f,
                    cropUri = cropUri,
                ),
            )
            val repository = RoomLibraryRepository(dao, resolver)
            repository.deleteAsset(assetId)

            assertTrue("Gallery source must remain readable", exists(Uri.parse(sourceUri)))
            assertTrue("App-created crop should be deleted", !exists(Uri.parse(cropUri)))
            assertTrue(dao.observeAssets().first().isEmpty())
        } finally {
            db.close()
            sourceUri?.let { runCatching { resolver.delete(Uri.parse(it), null, null) } }
            cropUri?.let { runCatching { resolver.delete(Uri.parse(it), null, null) } }
        }
    }

    @Test
    fun writerDeletesOnlyRequestedItem() {
        val writer = MediaStoreWriter(context)
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val owned = writer.saveBitmap(bitmap, MediaStoreWriter.PICTURES_TURTLES, "owned_${System.nanoTime()}.jpg").toString()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "foreign_${System.nanoTime()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Turtles/")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val foreignUri = resolver.insert(collection, values)!!
        resolver.openOutputStream(foreignUri)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        resolver.update(foreignUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        val foreign = foreignUri.toString()
        try {
            assertTrue(exists(Uri.parse(owned)))
            assertTrue(exists(Uri.parse(foreign)))
            writer.delete(owned)
            assertTrue(!exists(Uri.parse(owned)))
            assertTrue("Unrelated MediaStore item must remain", exists(Uri.parse(foreign)))
        } finally {
            writer.delete(owned)
            writer.delete(foreign)
            bitmap.recycle()
        }
    }

    private fun exists(uri: Uri): Boolean = runCatching {
        resolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
    }.getOrDefault(false)
}

@RunWith(AndroidJUnit4::class)
class UprightImageDecoderTest {
    @Test
    fun appliesExifRotation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "exif_rotation_test.jpg")
        val source = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        for (x in 0 until 100) {
            for (y in 0 until 50) {
                source.setPixel(x, y, if (x < 50 && y < 25) Color.RED else Color.BLUE)
            }
        }
        try {
            file.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            source.recycle()
            val exif = ExifInterface(file.absolutePath)
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            exif.saveAttributes()

            val decoded = UprightImageDecoder.decodeFile(file)
            assertNotNull(decoded)
            decoded!!
            assertEquals(50, decoded.width)
            assertEquals(100, decoded.height)
            // Top-left quadrant of the original becomes top-right after a clockwise 90 degree rotation.
            val topRight = decoded.getPixel(decoded.width - 5, 5)
            val topLeft = decoded.getPixel(5, 5)
            assertTrue("Top-right should be red-ish: ${Integer.toHexString(topRight)}", Color.red(topRight) > 180 && Color.blue(topRight) < 100)
            assertTrue("Top-left should be blue-ish: ${Integer.toHexString(topLeft)}", Color.blue(topLeft) > 100)
            decoded.recycle()
        } finally {
            file.delete()
        }
    }
}
