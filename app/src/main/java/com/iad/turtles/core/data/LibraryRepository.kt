package com.iad.turtles.core.data

import android.content.ContentResolver
import android.net.Uri
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

interface LibraryRepository {
    fun observeAssets(): Flow<List<AssetWithFrames>>
    fun observeAsset(assetId: Long): Flow<MediaAssetEntity?>
    fun observeFramesWithDetections(assetId: Long): Flow<List<FrameWithDetections>>
    suspend fun getAsset(assetId: Long): MediaAssetEntity?
    suspend fun insertAsset(asset: MediaAssetEntity): Long
    suspend fun updateAsset(asset: MediaAssetEntity)
    suspend fun setAssetState(assetId: Long, state: ProcessingState, error: String? = null)
    suspend fun updateAssetMedia(assetId: Long, storageUri: String?, width: Int, height: Int, durationMs: Long?)
    suspend fun addFrameWithDetections(frame: SavedFrameEntity, detections: List<DetectionEntity>): Long
    suspend fun deleteAsset(assetId: Long)
    suspend fun deleteAssetRecord(assetId: Long)
}

@Singleton
class RoomLibraryRepository @Inject constructor(
    private val dao: TurtlesDao,
    private val contentResolver: ContentResolver,
) : LibraryRepository {
    override fun observeAssets(): Flow<List<AssetWithFrames>> = dao.observeAssets()

    override fun observeAsset(assetId: Long): Flow<MediaAssetEntity?> = dao.observeAsset(assetId)

    override fun observeFramesWithDetections(assetId: Long): Flow<List<FrameWithDetections>> =
        dao.observeFramesWithDetections(assetId)

    override suspend fun getAsset(assetId: Long): MediaAssetEntity? = dao.getAsset(assetId)

    override suspend fun insertAsset(asset: MediaAssetEntity): Long = dao.insertAsset(asset)

    override suspend fun updateAsset(asset: MediaAssetEntity) = dao.updateAsset(asset)

    override suspend fun setAssetState(assetId: Long, state: ProcessingState, error: String?) =
        dao.updateAssetState(assetId, state, error)

    override suspend fun updateAssetMedia(assetId: Long, storageUri: String?, width: Int, height: Int, durationMs: Long?) =
        dao.updateAssetMedia(assetId, storageUri, width, height, durationMs)

    override suspend fun addFrameWithDetections(frame: SavedFrameEntity, detections: List<DetectionEntity>): Long {
        val frameId = dao.insertFrame(frame)
        if (detections.isNotEmpty()) {
            dao.insertDetections(detections.map { it.copy(savedFrameId = frameId) })
        }
        return frameId
    }

    override suspend fun deleteAsset(assetId: Long) = withContext(Dispatchers.IO) {
        val asset = dao.getAsset(assetId)
        if (asset != null) {
            val ownedUris = linkedSetOf<String>()
            asset.storageUri?.let { if (asset.source != MediaSource.GALLERY_IMPORT) ownedUris.add(it) }
            val frames = dao.getFrames(assetId)
            for (frame in frames) {
                if (frameOwnedByApp(asset, frame)) ownedUris.add(frame.frameUri)
                for (detection in dao.getDetections(frame.id)) {
                    detection.cropUri?.let { ownedUris.add(it) }
                }
            }
            for (uri in ownedUris) {
                runCatching { contentResolver.delete(Uri.parse(uri), null, null) }
            }
        }
        dao.deleteAssetById(assetId)
    }

    override suspend fun deleteAssetRecord(assetId: Long) {
        dao.deleteAssetById(assetId)
    }

    companion object {
        /**
         * Gallery imports reference the user's original source URI; that URI must never be deleted.
         * Every other frame (camera photos, URL photos, video snapshots) was created by the app.
         */
        fun frameOwnedByApp(asset: MediaAssetEntity, frame: SavedFrameEntity): Boolean =
            !(asset.source == MediaSource.GALLERY_IMPORT && frame.isOriginal)
    }
}
