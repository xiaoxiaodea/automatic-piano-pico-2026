package com.example.automatic_piano_pico.presentation.fullspace

import androidx.compose.runtime.Composable
import com.example.automatic_piano_pico.presentation.fullspace.components.LecternPage
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.Entity

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun BuildVariantPlaybackAutomation(
    viewModel: FullSpacePlayerViewModel,
    onComplete: () -> Unit,
) = Unit

@Suppress("UNUSED_PARAMETER")
internal fun applyBandStudyView(root: Entity) = Unit

@Suppress("UNUSED_PARAMETER")
internal fun applyLecternStudyView(transform: TransformComponent) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun BuildVariantLecternReview(
    playing: Boolean,
    switchPage: (LecternPage) -> Unit,
    toggle: () -> Unit,
) = Unit

internal fun studyingDrive(): Boolean = false
