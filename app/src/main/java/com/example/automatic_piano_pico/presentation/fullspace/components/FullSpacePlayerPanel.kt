package com.example.automatic_piano_pico.presentation.fullspace.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.automatic_piano_pico.R
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.PlaybackMode
import com.example.automatic_piano_pico.playback.PlaybackState
import com.example.automatic_piano_pico.presentation.PlayerUiState
import com.example.automatic_piano_pico.presentation.components.Cabinet
import com.example.automatic_piano_pico.presentation.components.CabinetButton
import com.example.automatic_piano_pico.presentation.components.CabinetFrame
import com.example.automatic_piano_pico.presentation.components.PieceArtwork
import com.example.automatic_piano_pico.presentation.components.RollRow
import com.example.automatic_piano_pico.presentation.components.cabinetSegmentColors
import com.example.automatic_piano_pico.presentation.components.caption
import com.example.automatic_piano_pico.presentation.components.rollTime
import com.example.automatic_piano_pico.presentation.fullspace.BuildVariantLecternReview
import com.example.automatic_piano_pico.presentation.fullspace.fullSpacePlaybackActionDisplayLabel
import com.example.automatic_piano_pico.presentation.fullspace.isFullSpacePlaybackActionEnabled
import com.example.automatic_piano_pico.presentation.fullspace.isFullSpaceStopEnabled
import com.example.automatic_piano_pico.presentation.fullspace.roll.PianoRollTimeline
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Slider
import com.pico.spatial.ui.design.SliderDefaults
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.SwitchDefaults
import com.pico.spatial.ui.design.Text
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class LecternPage(val label: String) {
    PERFORM("演奏"),
    ROLLS("琴卷柜"),
    SETTINGS("设置"),
}

@Composable
internal fun FullSpacePlayerPanel(
    pieces: List<LibraryPiece>,
    selectedPieceId: String?,
    loadingPieceId: String?,
    playerState: PlayerUiState?,
    roll: PianoRollTimeline,
    playbackMode: PlaybackMode,
    errorMessage: String?,
    collapsed: Boolean,
    spatialAudioEnabled: Boolean,
    bandEnabled: Boolean,
    onSetBandEnabled: (Boolean) -> Unit,
    onToggleCollapsed: () -> Unit,
    onSelectPiece: (String) -> Unit,
    onPreviousPiece: () -> Unit,
    onNextPiece: () -> Unit,
    onTogglePlayback: () -> Unit,
    onStop: () -> Unit,
    onSetPlaybackMode: (PlaybackMode) -> Unit,
    onSetSpeed: (Double) -> Unit,
    onSetAudioOffsetSeconds: (Double) -> Unit,
    onSetSpatialAudioEnabled: (Boolean) -> Unit,
    onSeekTo: (Double) -> Unit,
    onSeekBy: (Double) -> Unit,
    onExitFullSpace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedPiece = remember(pieces, selectedPieceId) {
        pieces.firstOrNull { it.id == selectedPieceId } ?: pieces.firstOrNull()
    }
    val caption = remember(selectedPiece) { selectedPiece?.caption() }
    var page by rememberSaveable { mutableStateOf(LecternPage.PERFORM) }
    BuildVariantLecternReview(
        playing = playerState?.playbackState == PlaybackState.PLAYING,
        switchPage = { page = it },
        toggle = onToggleCollapsed,
    )
    val folded = collapsed && pieces.isNotEmpty() && errorMessage == null
    val canPlay = isFullSpacePlaybackActionEnabled(playerState, loadingPieceId)
    val playLabel = fullSpacePlaybackActionDisplayLabel(playerState?.playbackState, playerState?.playbackPending == true)
    val position = playerState?.position ?: 0.0
    val duration = playerState?.duration ?: 0.0
    var scrubPositionSeconds by remember(selectedPieceId, loadingPieceId) { mutableStateOf<Double?>(null) }
    val displayPosition = scrubPositionSeconds ?: position
    CabinetFrame(modifier.width(if (folded) 440.dp else 600.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = if (folded) 26.dp else 29.dp, vertical = if (folded) 20.dp else 29.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (folded) 12.dp else 14.dp),
            ) {
                val artSize = if (folded) 46.dp else 78.dp
                PieceArtwork(
                    selectedPiece, Modifier.size(artSize).border(1.dp, Cabinet.Rails, CircleShape).padding(3.dp)
                        .border(2.dp, Cabinet.Inlay, CircleShape).padding(3.dp),
                    cornerRadius = artSize,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!folded && selectedPiece != null) {
                        Text(playbackStatus(playerState, loadingPieceId), color = Cabinet.Brass,
                            style = PicoTheme.typography.labelLarge)
                    }
                    Text(
                        caption?.name ?: "自动钢琴", color = Cabinet.Ivory,
                        style = if (folded) PicoTheme.typography.titleMedium else PicoTheme.typography.headlineMedium,
                        maxLines = if (folded) 1 else 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (folded) "${rollTime(position)} / ${rollTime(duration)}" else caption?.byline.orEmpty(),
                        style = PicoTheme.typography.bodyMedium, color = Cabinet.Muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (folded) {
                    CabinetButton(playLabel, onTogglePlayback, enabled = canPlay, primary = true, compact = true)
                    CabinetButton("展开", onToggleCollapsed, compact = true)
                } else {
                    if (pieces.isNotEmpty() && errorMessage == null) {
                        CabinetButton("收起", onToggleCollapsed, compact = true)
                    }
                    CabinetButton("返回曲库", onExitFullSpace, compact = true)
                }
            }
            errorMessage?.let {
                Text(it, Modifier.heightIn(max = 96.dp).verticalScroll(rememberScrollState()),
                    color = Cabinet.Warning, style = PicoTheme.typography.bodyLarge)
            }
            if (
                !folded &&
                    errorMessage == null &&
                    loadingPieceId == null &&
                    playerState != null &&
                    !playerState.audioReady &&
                    playerState.playbackState != PlaybackState.ERROR
            ) {
                Text(
                    text =
                        if (playerState.playbackPending) {
                            "正在加载琴声采样，准备完成后将自动开始演奏…"
                        } else {
                            "正在加载 88 键钢琴采样…"
                        },
                    color = Cabinet.Muted,
                    style = PicoTheme.typography.bodyMedium,
                )
            }
            if (pieces.isEmpty()) {
                Text("暂无可演奏的曲目，请返回曲库导入曲谱。", color = Cabinet.Muted)
            } else if (!folded) {
                SegmentControl(modifier = Modifier.fillMaxWidth(), backgroundColor = Cabinet.Recess) {
                    LecternPage.entries.forEach { entry ->
                        SegmentItem(
                            selected = page == entry,
                            onClick = { page = entry },
                            title = { Text(entry.label) },
                            colors = cabinetSegmentColors(),
                        )
                    }
                }
                when (page) {
                    LecternPage.PERFORM -> {
                        LecternRoll(roll, displayPosition)
                        Timeline(
                            position = displayPosition,
                            duration = duration,
                            ready = loadingPieceId == null,
                            onScrubChange = { scrubPositionSeconds = it },
                            onScrubFinish = {
                                val target = scrubPositionSeconds
                                scrubPositionSeconds = null
                                if (target != null) onSeekTo(target)
                            },
                        )
                        val playing = playerState?.playbackState == PlaybackState.PLAYING
                        val canSeek = duration > 0 && loadingPieceId == null
                        val canSwitchRoll = pieces.size > 1 && loadingPieceId == null
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CabinetButton(
                                "上一首",
                                {
                                    scrubPositionSeconds = null
                                    onPreviousPiece()
                                },
                                enabled = canSwitchRoll,
                            )
                            CabinetButton(
                                playLabel, onTogglePlayback, primary = true, enabled = canPlay,
                                icon = if (playing) R.drawable.saloon_ic_player_pause else R.drawable.saloon_ic_player_play,
                            )
                            CabinetButton(
                                "下一首",
                                {
                                    scrubPositionSeconds = null
                                    onNextPiece()
                                },
                                enabled = canSwitchRoll,
                            )
                        }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CabinetButton(
                                "−10 秒",
                                {
                                    scrubPositionSeconds = null
                                    onSeekBy(-10.0)
                                },
                                enabled = canSeek,
                                compact = true,
                            )
                            CabinetButton(
                                "停止",
                                {
                                    scrubPositionSeconds = null
                                    onStop()
                                },
                                enabled = isFullSpaceStopEnabled(playerState, loadingPieceId),
                                compact = true,
                            )
                            CabinetButton(
                                "+10 秒",
                                {
                                    scrubPositionSeconds = null
                                    onSeekBy(10.0)
                                },
                                enabled = canSeek,
                                compact = true,
                            )
                        }
                    }
                    LecternPage.ROLLS -> {
                        val scroll = rememberLazyListState(
                            initialFirstVisibleItemIndex = pieces.indexOf(selectedPiece).coerceAtLeast(0),
                        )
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 288.dp), state = scroll) {
                            itemsIndexed(pieces, key = { _, piece -> piece.id }) { index, piece ->
                                val selected = piece.id == selectedPieceId
                                RollRow(piece, index + 1, selected,
                                    onSelect = {
                                        onSelectPiece(piece.id)
                                        page = LecternPage.PERFORM
                                    },
                                    enabled = !selected && loadingPieceId == null,
                                    loading = piece.id == loadingPieceId, rowHeight = 72.dp,
                                )
                            }
                        }
                    }
                    LecternPage.SETTINGS ->
                        PlaybackSettings(
                            playerState?.speed, playerState?.audioOffsetSeconds, playbackMode, spatialAudioEnabled,
                            bandEnabled, onSetPlaybackMode, onSetSpeed, onSetAudioOffsetSeconds,
                            onSetSpatialAudioEnabled, onSetBandEnabled,
                        )
                }
            }
        }
    }
}

@Composable
private fun Timeline(
    position: Double,
    duration: Double,
    ready: Boolean,
    onScrubChange: (Double) -> Unit,
    onScrubFinish: () -> Unit,
) {
    val end = duration.toFloat().coerceAtLeast(.001f)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rollTime(position), color = Cabinet.Ivory, style = PicoTheme.typography.titleMedium)
        Slider(
            value = position.toFloat().coerceIn(0f, end),
            onValueChange = { onScrubChange(it.toDouble()) },
            onValueChangeFinished = onScrubFinish,
            valueRange = 0f..end, enabled = duration > 0 && ready,
            modifier = Modifier.weight(1f).semantics { contentDescription = "演奏进度" },
            colors = SliderDefaults.sliderColors(
                trackColor = Color(0x33FFFFFF), progressColor = Cabinet.Bronze,
                progressHighColor = Cabinet.Brass, thumbColor = Cabinet.Brass, thumbHighColor = Cabinet.Ivory,
            ),
        )
        Text(rollTime(duration), color = Cabinet.Muted, style = PicoTheme.typography.titleMedium)
    }
}

@Composable
private fun PlaybackSettings(
    speed: Double?,
    offsetSeconds: Double?,
    playbackMode: PlaybackMode,
    spatialAudioEnabled: Boolean,
    bandEnabled: Boolean,
    onSetPlaybackMode: (PlaybackMode) -> Unit,
    onSetSpeed: (Double) -> Unit,
    onSetAudioOffsetSeconds: (Double) -> Unit,
    onSetSpatialAudioEnabled: (Boolean) -> Unit,
    onSetBandEnabled: (Boolean) -> Unit,
) {
    Column(
        Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Setting("播放方式")
        SegmentControl(modifier = Modifier.fillMaxWidth(), backgroundColor = Cabinet.Recess) {
            PlaybackMode.entries.forEach { mode ->
                SegmentItem(
                    selected = playbackMode == mode, onClick = { onSetPlaybackMode(mode) },
                    title = { Text(mode.displayLabel()) }, colors = cabinetSegmentColors(),
                )
            }
        }
        if (speed != null) {
            Setting("演奏速度")
            SegmentControl(modifier = Modifier.fillMaxWidth(), backgroundColor = Cabinet.Recess) {
                PLAYBACK_SPEEDS.forEach { rate ->
                    SegmentItem(
                        selected = abs(speed - rate) < .001, onClick = { onSetSpeed(rate) },
                        title = { Text(rate.toString().removeSuffix(".0") + "×", maxLines = 1) },
                        colors = cabinetSegmentColors(),
                    )
                }
            }
        }
        SoundSwitch("空间音频", "转头时，琴声保持在钢琴的位置", spatialAudioEnabled, onSetSpatialAudioEnabled)
        SoundSwitch("自动乐队", "木琴与鼓跟随钢琴演奏", bandEnabled, onSetBandEnabled)
        if (offsetSeconds != null) {
            val offset = (offsetSeconds * 1000).roundToInt()
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Setting("音画同步 · $offset 毫秒", Modifier.weight(1f))
                CabinetButton("−10 毫秒", { onSetAudioOffsetSeconds(offsetSeconds - .01) },
                    enabled = offset > -250, compact = true)
                CabinetButton("重置", { onSetAudioOffsetSeconds(0.0) }, enabled = offset != 0, compact = true)
                CabinetButton("+10 毫秒", { onSetAudioOffsetSeconds(offsetSeconds + .01) },
                    enabled = offset < 250, compact = true)
            }
        }
    }
}

@Composable
private fun Setting(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = Cabinet.Ivory, style = PicoTheme.typography.titleMedium)
}

@Composable
private fun SoundSwitch(label: String, description: String, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Setting(label)
            Text(description, color = Cabinet.Muted, style = PicoTheme.typography.bodyMedium)
        }
        Switch(
            checked = enabled, onCheckedChange = onChange,
            modifier = Modifier.semantics { contentDescription = label },
            colors = SwitchDefaults.switchColors(
                checkedTrackColor = Color(0xFFB88847), checkedThumbColor = Cabinet.Ivory,
                uncheckedTrackColor = Cabinet.Enamel, uncheckedThumbColor = Cabinet.Muted,
            ),
        )
    }
}

private val PLAYBACK_SPEEDS = listOf(.5, .75, 1.0, 1.25, 1.5, 2.0)

private fun playbackStatus(
    playerState: PlayerUiState?,
    loadingPieceId: String?,
): String =
    when {
        loadingPieceId != null -> "正在装入琴卷…"
        playerState == null -> "正在准备演奏…"
        !playerState.audioReady && playerState.playbackPending -> "正在加载琴声，完成后自动演奏…"
        playerState.playbackPending -> "正在准备演奏…"
        !playerState.audioReady -> "正在加载琴声…"
        else -> playerState.playbackState.displayLabel()
    }

private fun PlaybackMode.displayLabel(): String =
    when (this) {
        PlaybackMode.SEQUENTIAL -> "顺序"
        PlaybackMode.REPEAT_ONE -> "单曲循环"
        PlaybackMode.REPEAT_ALL -> "列表循环"
    }

private fun PlaybackState.displayLabel(): String =
    when (this) {
        PlaybackState.UNLOADED -> "等待加载"
        PlaybackState.READY -> "准备就绪"
        PlaybackState.PLAYING -> "正在演奏"
        PlaybackState.PAUSED -> "已暂停"
        PlaybackState.STOPPED -> "已停止"
        PlaybackState.COMPLETED -> "演奏完成"
        PlaybackState.ERROR -> "播放出现问题"
    }
