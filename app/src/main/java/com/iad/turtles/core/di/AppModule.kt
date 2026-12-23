package com.iad.turtles.core.di

import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetManager
import androidx.room.Room
import com.iad.turtles.core.data.LibraryRepository
import com.iad.turtles.core.data.RoomLibraryRepository
import com.iad.turtles.core.data.TurtlesDao
import com.iad.turtles.core.data.TurtlesDatabase
import com.iad.turtles.core.data.DetectionDefaults
import com.iad.turtles.core.detection.OnnxTurtleDetector
import com.iad.turtles.core.detection.TurtleDetector
import com.iad.turtles.core.network.MediaDownloader
import com.iad.turtles.core.network.UrlMediaDownloader
import com.iad.turtles.core.publishing.FacebookPublisherStub
import com.iad.turtles.core.publishing.FramePublisher
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    @Singleton
    abstract fun bindTurtleDetector(impl: OnnxTurtleDetector): TurtleDetector

    @Binds
    @Singleton
    abstract fun bindLibraryRepository(impl: RoomLibraryRepository): LibraryRepository

    @Binds
    @Singleton
    abstract fun bindFramePublisher(impl: FacebookPublisherStub): FramePublisher

    @Binds
    @Singleton
    abstract fun bindMediaDownloader(impl: UrlMediaDownloader): MediaDownloader
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    fun provideContentResolver(@ApplicationContext context: Context): ContentResolver = context.contentResolver

    @Provides
    fun provideAssetManager(@ApplicationContext context: Context): AssetManager = context.assets

    @Provides
    @Singleton
    fun provideDetector(assetManager: AssetManager): OnnxTurtleDetector =
        OnnxTurtleDetector(assetManager, DetectionDefaults.MODEL_ASSET_PATH, DetectionDefaults.MODEL_INPUT_SIZE)

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): TurtlesDatabase =
        Room.databaseBuilder(context, TurtlesDatabase::class.java, "turtles.db")
            .fallbackToDestructiveMigration(dropAllTables = true)
            .build()

    @Provides
    fun provideDao(database: TurtlesDatabase): TurtlesDao = database.dao()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
}
