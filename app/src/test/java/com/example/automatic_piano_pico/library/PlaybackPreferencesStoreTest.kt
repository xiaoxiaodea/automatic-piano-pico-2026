package com.example.automatic_piano_pico.library

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackPreferencesStoreTest {
    @Test
    fun defaultsEnableBandAndSpatialAudio() {
        val prefs = FakeSharedPreferences()
        val store = PreferencesPlaybackPreferencesStore(prefs)

        assertTrue(store.preferences.value.bandEnabled)
        assertTrue(store.preferences.value.spatialAudioEnabled)
    }

    @Test
    fun bandAndSpatialAudioPreferencesRoundTripAcrossStoreInstances() {
        val prefs = FakeSharedPreferences()
        val writer = PreferencesPlaybackPreferencesStore(prefs)

        writer.update(
            PlaybackPreferences(
                lastPlayedPieceId = "demo_canon",
                positionSeconds = 12.5,
                speed = 1.25,
                mode = PlaybackMode.REPEAT_ALL,
                audioOffsetSeconds = -0.02,
                bandEnabled = false,
                spatialAudioEnabled = false,
            )
        )
        assertEquals(1, prefs.applyCount)

        // Writing an identical snapshot skips redundant SharedPreferences.apply().
        writer.update(writer.preferences.value)
        assertEquals(1, prefs.applyCount)

        val reader = PreferencesPlaybackPreferencesStore(prefs)
        val restored = reader.preferences.value
        assertEquals("demo_canon", restored.lastPlayedPieceId)
        assertEquals(12.5, restored.positionSeconds, 0.0001)
        assertEquals(1.25, restored.speed, 0.0001)
        assertEquals(PlaybackMode.REPEAT_ALL, restored.mode)
        assertEquals(-0.02, restored.audioOffsetSeconds, 0.0001)
        assertFalse(restored.bandEnabled)
        assertFalse(restored.spatialAudioEnabled)
    }
}

private class FakeSharedPreferences : SharedPreferences {
    private val values = linkedMapOf<String, Any?>()
    var applyCount = 0
        private set

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(key: String?, defValue: String?): String? =
        (values[key] as? String) ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (values[key] as? Set<String>)?.toMutableSet() ?: defValues

    override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue

    override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue

    override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue

    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        (values[key] as? Boolean) ?: defValue

    override fun contains(key: String?): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = Editor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?,
    ) = Unit

    private inner class Editor : SharedPreferences.Editor {
        private val pending = linkedMapOf<String, Any?>()
        private var clearRequested = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
            apply {
                if (key != null) pending[key] = values?.toSet()
            }

        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = value
        }

        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) pending[key] = null
        }

        override fun clear(): SharedPreferences.Editor = apply {
            clearRequested = true
            pending.clear()
        }

        override fun commit(): Boolean {
            flush()
            return true
        }

        override fun apply() {
            applyCount += 1
            flush()
        }

        private fun flush() {
            if (clearRequested) values.clear()
            pending.forEach { (k, v) ->
                if (v == null) values.remove(k) else values[k] = v
            }
        }
    }
}
