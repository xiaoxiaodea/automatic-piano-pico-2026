package com.example.automatic_piano_pico.presentation.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.example.automatic_piano_pico.platform.appServices
import com.example.automatic_piano_pico.presentation.library.components.LibraryActions
import com.example.automatic_piano_pico.presentation.library.components.LibraryContent

@Composable
fun LibraryScreen(
    onEnterFullSpace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val services = context.appServices
    val viewModel =
        remember {
            LibraryViewModel(
                repository = services.libraryRepository,
                folderAccessManager = services.folderAccessManager,
                folderPicker = services.folderPicker,
                importCoordinator = services.importCoordinator,
                selectedPieceStore = services.selectedPieceStore,
                playbackPreferencesStore = services.playbackPreferencesStore,
                playbackSession = services.fullSpacePlaybackSession,
            )
        }
    var pendingDeletePieceId by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(viewModel) {
        onDispose(viewModel::dispose)
    }

    LibraryContent(
        state = viewModel.uiState,
        actions =
            LibraryActions(
                onChooseFolder = viewModel::chooseFolder,
                onRescan = viewModel::rescan,
                onDismissMessage = viewModel::dismissMessage,
                onSearchQueryChange = viewModel::setSearchQuery,
                onSortModeChange = viewModel::setSortMode,
                onSelectPiece = viewModel::selectPiece,
                onRetryTask = viewModel::retry,
                onCancelTask = viewModel::cancel,
                onCancelBatch = viewModel::cancelBatch,
                onReconvertPiece = viewModel::reconvert,
                onRequestDeletePiece = { pendingDeletePieceId = it },
                onCancelDelete = { pendingDeletePieceId = null },
                onConfirmDeletePiece = { pieceId ->
                    pendingDeletePieceId = null
                    viewModel.deletePiece(pieceId)
                },
                onEnterFullSpace = onEnterFullSpace,
            ),
        pendingDeletePieceId = pendingDeletePieceId,
        modifier = modifier,
        developerActions = {
            DebugLibraryImportControls(
                actionInProgress = viewModel.uiState.actionInProgress,
                onImportBuiltInExample = viewModel::importBuiltInExample,
                onImportDemoCollection = viewModel::importDemoCollection,
            )
        },
    )
}
