package com.example.automatic_piano_pico.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

interface SelectedPieceStore {
    val selectedPieceId: StateFlow<String?>

    fun select(pieceId: String?)
}

class PreferencesSelectedPieceStore(context: Context) : SelectedPieceStore {
    private val preferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val mutableSelectedPieceId =
        MutableStateFlow(preferences.getString(KEY_SELECTED_PIECE_ID, null))

    override val selectedPieceId: StateFlow<String?> = mutableSelectedPieceId

    override fun select(pieceId: String?) {
        if (pieceId == null) {
            preferences.edit().remove(KEY_SELECTED_PIECE_ID).apply()
        } else {
            preferences.edit().putString(KEY_SELECTED_PIECE_ID, pieceId).apply()
        }
        mutableSelectedPieceId.value = pieceId
    }

    companion object {
        private const val PREFERENCES_NAME = "library-selection"
        private const val KEY_SELECTED_PIECE_ID = "selected-piece-id"
    }
}
