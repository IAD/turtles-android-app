package com.iad.turtles.core.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class MediaType { PHOTO, VIDEO }

enum class MediaSource { CAMERA_PHOTO, CAMERA_VIDEO, GALLERY_IMPORT, URL_IMPORT }

enum class ProcessingState { PENDING, PROCESSING, DONE, NOT_FOUND, FAILED, CANCELLED }

const val PUBLISH_STATE_NOT_PUBLISHED = "NOT_PUBLISHED"

@Entity(tableName = "media_assets")
data class MediaAssetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: MediaType,
    val source: MediaSource,
    val sourceUri: String?,
    val url: String?,
    val storageUri: String?,
    val width: Int,
    val height: Int,
    val durationMs: Long?,
    val processingState: ProcessingState,
    val createdAt: Long,
    val error: String?,
)

@Entity(
    tableName = "saved_frames",
    foreignKeys = [
        ForeignKey(
            entity = MediaAssetEntity::class,
            parentColumns = ["id"],
            childColumns = ["assetId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("assetId")],
)
data class SavedFrameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assetId: Long,
    val frameUri: String,
    val timestampMs: Long?,
    val width: Int,
    val height: Int,
    val isOriginal: Boolean,
    val createdAt: Long,
)

@Entity(
    tableName = "detections",
    foreignKeys = [
        ForeignKey(
            entity = SavedFrameEntity::class,
            parentColumns = ["id"],
            childColumns = ["savedFrameId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("savedFrameId")],
)
data class DetectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val savedFrameId: Long,
    val confidence: Float,
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
    val cropUri: String?,
    val publishState: String = PUBLISH_STATE_NOT_PUBLISHED,
)

data class FrameWithDetections(
    @Embedded val frame: SavedFrameEntity,
    @Relation(parentColumn = "id", entityColumn = "savedFrameId")
    val detections: List<DetectionEntity>,
)

data class AssetWithFrames(
    @Embedded val asset: MediaAssetEntity,
    @Relation(parentColumn = "id", entityColumn = "assetId")
    val frames: List<SavedFrameEntity>,
)
