package com.iad.turtles.core.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

@Singleton
class SettingsRepository @Inject constructor(@ApplicationContext private val context: Context) {
    private object Keys {
        val confidence = floatPreferencesKey("confidence")
        val iou = floatPreferencesKey("iou")
        val maxDetections = intPreferencesKey("maxDetections")
        val maxCrops = intPreferencesKey("maxCrops")
        val analysisIntervalMs = longPreferencesKey("analysisIntervalMs")
        val confirmations = intPreferencesKey("confirmations")
        val cooldownMs = longPreferencesKey("cooldownMs")
        val rearmMs = longPreferencesKey("rearmMs")
        val offlineFrameIntervalMs = longPreferencesKey("offlineFrameIntervalMs")
        val offlineSegmentGapMs = longPreferencesKey("offlineSegmentGapMs")
        val cropJpegQuality = intPreferencesKey("cropJpegQuality")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val defaults = AppSettings()
        AppSettings(
            confidenceThreshold = prefs[Keys.confidence] ?: defaults.confidenceThreshold,
            iouThreshold = prefs[Keys.iou] ?: defaults.iouThreshold,
            maxDetections = prefs[Keys.maxDetections] ?: defaults.maxDetections,
            maxCropsPerFrame = prefs[Keys.maxCrops] ?: defaults.maxCropsPerFrame,
            analysisIntervalMs = prefs[Keys.analysisIntervalMs] ?: defaults.analysisIntervalMs,
            confirmations = prefs[Keys.confirmations] ?: defaults.confirmations,
            cooldownMs = prefs[Keys.cooldownMs] ?: defaults.cooldownMs,
            rearmMs = prefs[Keys.rearmMs] ?: defaults.rearmMs,
            offlineFrameIntervalMs = prefs[Keys.offlineFrameIntervalMs] ?: defaults.offlineFrameIntervalMs,
            offlineSegmentGapMs = prefs[Keys.offlineSegmentGapMs] ?: defaults.offlineSegmentGapMs,
            cropJpegQuality = prefs[Keys.cropJpegQuality] ?: defaults.cropJpegQuality,
        )
    }

    suspend fun setConfidenceThreshold(value: Float) {
        context.settingsDataStore.edit { it[Keys.confidence] = value.coerceIn(0f, 1f) }
    }

    suspend fun setIouThreshold(value: Float) {
        context.settingsDataStore.edit { it[Keys.iou] = value.coerceIn(0f, 1f) }
    }

    suspend fun setMaxCrops(value: Int) {
        context.settingsDataStore.edit { it[Keys.maxCrops] = value.coerceAtLeast(1) }
    }

    suspend fun setAnalysisIntervalMs(value: Long) {
        context.settingsDataStore.edit { it[Keys.analysisIntervalMs] = value.coerceAtLeast(50L) }
    }

    suspend fun setConfirmations(value: Int) {
        context.settingsDataStore.edit { it[Keys.confirmations] = value.coerceAtLeast(1) }
    }

    suspend fun setCooldownMs(value: Long) {
        context.settingsDataStore.edit { it[Keys.cooldownMs] = value.coerceAtLeast(0L) }
    }

    suspend fun setRearmMs(value: Long) {
        context.settingsDataStore.edit { it[Keys.rearmMs] = value.coerceAtLeast(0L) }
    }

    suspend fun reset() {
        context.settingsDataStore.edit { it.clear() }
    }
}
