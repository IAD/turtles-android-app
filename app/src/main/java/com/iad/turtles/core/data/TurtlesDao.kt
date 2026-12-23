package com.iad.turtles.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TurtlesDao {
    @Transaction
    @Query("SELECT * FROM media_assets ORDER BY createdAt DESC, id DESC")
    fun observeAssets(): Flow<List<AssetWithFrames>>

    @Query("SELECT * FROM media_assets WHERE id = :assetId")
    fun observeAsset(assetId: Long): Flow<MediaAssetEntity?>

    @Transaction
    @Query("SELECT * FROM saved_frames WHERE assetId = :assetId ORDER BY id ASC")
    fun observeFramesWithDetections(assetId: Long): Flow<List<FrameWithDetections>>

    @Query("SELECT * FROM media_assets WHERE id = :assetId")
    suspend fun getAsset(assetId: Long): MediaAssetEntity?

    @Query("SELECT * FROM saved_frames WHERE assetId = :assetId ORDER BY id ASC")
    suspend fun getFrames(assetId: Long): List<SavedFrameEntity>

    @Query("SELECT * FROM detections WHERE savedFrameId = :frameId")
    suspend fun getDetections(frameId: Long): List<DetectionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAsset(asset: MediaAssetEntity): Long

    @Update
    suspend fun updateAsset(asset: MediaAssetEntity)

    @Query("UPDATE media_assets SET processingState = :state, error = :error WHERE id = :assetId")
    suspend fun updateAssetState(assetId: Long, state: ProcessingState, error: String?)

    @Query("UPDATE media_assets SET storageUri = :storageUri, width = :width, height = :height, durationMs = :durationMs WHERE id = :assetId")
    suspend fun updateAssetMedia(assetId: Long, storageUri: String?, width: Int, height: Int, durationMs: Long?)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFrame(frame: SavedFrameEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDetection(detection: DetectionEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDetections(detections: List<DetectionEntity>): List<Long>

    @Query("UPDATE detections SET publishState = :state WHERE id = :detectionId")
    suspend fun updatePublishState(detectionId: Long, state: String)

    @Query("DELETE FROM media_assets WHERE id = :assetId")
    suspend fun deleteAssetById(assetId: Long)
}
