package com.iad.turtles.core.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [MediaAssetEntity::class, SavedFrameEntity::class, DetectionEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TurtlesDatabase : RoomDatabase() {
    abstract fun dao(): TurtlesDao
}
