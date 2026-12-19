package com.example.automatic_piano_pico.presentation.library.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.automatic_piano_pico.R
import com.example.automatic_piano_pico.importing.BuiltInDemoCatalog
import com.example.automatic_piano_pico.library.ImportStatus
import com.example.automatic_piano_pico.library.LibraryPiece
import com.example.automatic_piano_pico.library.LibraryTask
import com.example.automatic_piano_pico.presentation.components.Cabinet
import com.example.automatic_piano_pico.presentation.components.CabinetButton
import com.example.automatic_piano_pico.presentation.components.CabinetFrame
import com.example.automatic_piano_pico.presentation.components.InlayRule
import com.example.automatic_piano_pico.presentation.components.Lyre
import com.example.automatic_piano_pico.presentation.components.PieceArtwork
import com.example.automatic_piano_pico.presentation.components.RollRow
import com.example.automatic_piano_pico.presentation.components.cabinetSegmentColors
import com.example.automatic_piano_pico.presentation.components.caption
import com.example.automatic_piano_pico.presentation.components.rollTime
import com.example.automatic_piano_pico.presentation.library.LibrarySortMode
import com.example.automatic_piano_pico.presentation.library.LibraryUiState
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.SearchFieldDefaults
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

internal data class LibraryActions(
    val onChooseFolder: () -> Unit,
    val onRescan: () -> Unit,
    val onDismissMessage: () -> Unit,
    val onSearchQueryChange: (String) -> Unit,
    val onSortModeChange: (LibrarySortMode) -> Unit,
    val onSelectPiece: (String) -> Unit,
    val onRetryTask: (String) -> Unit,
    val onCancelTask: (String) -> Unit,
    val onCancelBatch: (String) -> Unit,
    val onReconvertPiece: (String) -> Unit,
    val onRequestDeletePiece: (String) -> Unit,
    val onCancelDelete: () -> Unit,
    val onConfirmDeletePiece: (String) -> Unit,
    val onEnterFullSpace: () -> Unit,
)

@Composable
internal fun LibraryContent(
    state: LibraryUiState,
    actions: LibraryActions,
    pendingDeletePieceId: String?,
    modifier: Modifier = Modifier,
    developerActions: @Composable () -> Unit = {},
) {
    var managing by rememberSaveable { mutableStateOf(false) }
    val catalogScroll = rememberLazyListState()
    val managerScroll = rememberLazyListState()
    val piece = state.featuredPiece
    val focus = LocalFocusManager.current
    val openStage = {
        if (piece != null && !state.actionInProgress) {
            actions.onCancelDelete()
            // A filtered or sorted first result need not be first in the backing repository.
            actions.onSelectPiece(piece.id)
            actions.onEnterFullSpace()
        }
    }
    LaunchedEffect(state.searchQuery, state.sortMode) {
        catalogScroll.scrollToItem(0)
    }
    LaunchedEffect(piece?.id) {
        if (pendingDeletePieceId != null && pendingDeletePieceId != piece?.id) actions.onCancelDelete()
    }
    CabinetFrame(modifier.sizeIn(minWidth = 480.dp, minHeight = 460.dp).fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val narrow = maxWidth < 940.dp
            val small = maxWidth < 710.dp
            val short = maxHeight < 588.dp
            Column(
                Modifier.fillMaxSize().padding(
                    horizontal = if (narrow) 26.dp else 40.dp,
                    vertical = if (short) 24.dp else 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(if (short || narrow) 12.dp else 22.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (!small) {
                        Lyre(55.dp)
                        Column {
                            Text("自动钢琴", color = Cabinet.Ivory,
                                style = PicoTheme.typography.headlineLarge.copy(letterSpacing = 4.sp))
                            Text("PLAYER PIANO", color = Cabinet.Brass,
                                style = PicoTheme.typography.labelMedium.copy(fontFamily = FontFamily.Serif, letterSpacing = 3.sp))
                        }
                        InlayRule(Modifier.weight(1f), ornate = true)
                    }
                    SearchField(
                        value = state.searchQuery,
                        onValueChange = {
                            if (managing) {
                                actions.onCancelDelete()
                                managing = false
                            }
                            actions.onSearchQueryChange(it)
                        },
                        onSearch = { focus.clearFocus() },
                        modifier = if (small) Modifier.weight(1f) else Modifier.width(if (narrow) 268.dp else 335.dp),
                        placeholder = { Text("搜索曲名或作曲家", maxLines = 1) },
                        leadingContent = {
                            Icon(painterResource(R.drawable.saloon_ic_search), null, Modifier.size(20.dp), tint = Cabinet.Muted)
                        },
                        colors = SearchFieldDefaults.searchFieldColors(
                            textColor = Cabinet.Ivory, placeholderColor = Cabinet.Muted,
                            backgroundColor = Color(0xFF0C191B), focusedColor = Color(0xFF203638),
                        ),
                    )
                    CabinetButton(
                        if (managing) "返回目录" else "曲库管理",
                        onClick = {
                            focus.clearFocus()
                            actions.onCancelDelete()
                            managing = !managing
                        },
                        icon = R.drawable.saloon_ic_folder,
                    )
                }
                if (state.message != null && !state.collectionNotice) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(state.message, Modifier.weight(1f), color = Cabinet.Ivory, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CabinetButton("知道了", actions.onDismissMessage, compact = true)
                    }
                }
                if (narrow || short) {
                    CompactSelection(piece, state.actionInProgress, openStage)
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                    if (!narrow && !short) {
                        AlbumCover(
                            piece, state, openStage,
                            Modifier.weight(.4f).fillMaxHeight(),
                        )
                    }
                    Box(Modifier.weight(.6f).fillMaxHeight()) {
                        if (managing) {
                            Management(state, actions, managerScroll, pendingDeletePieceId, developerActions)
                        } else {
                            Catalog(state, actions, catalogScroll, small)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactSelection(piece: LibraryPiece?, busy: Boolean, openStage: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PieceArtwork(piece, Modifier.size(50.dp), 10.dp)
        Text(piece?.caption()?.name ?: "自动钢琴", Modifier.weight(1f),
            color = Cabinet.Ivory, style = PicoTheme.typography.titleLarge,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        CabinetButton("进入演奏厅", openStage, primary = true, compact = true, enabled = piece != null && !busy)
    }
}

private val CoverFade = Brush.verticalGradient(
    .22f to Color.Transparent, .51f to Color(0x66081516),
    .72f to Color(0xFB071315), 1f to Color(0xFF061012),
)

@Composable
private fun AlbumCover(piece: LibraryPiece?, state: LibraryUiState, openStage: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    BoxWithConstraints(modifier.clip(shape).background(Cabinet.Recess).border(1.dp, Cabinet.Rails, shape)) {
        val tall = maxHeight >= 485.dp
        val noMatch = state.totalPieceCount > 0
        val caption = piece?.caption()
        Crossfade(
            targetState = piece, modifier = Modifier.fillMaxWidth().fillMaxHeight(.80f),
            animationSpec = tween(260), label = "Cover change",
        ) { cover ->
            PieceArtwork(cover, Modifier.fillMaxSize(), 0.dp)
        }
        Box(Modifier.matchParentSize().background(CoverFade)
            .padding(7.dp).border(1.dp, Cabinet.Inlay, RoundedCornerShape(12.dp)))
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 30.dp)
                .padding(bottom = if (tall) 30.dp else 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (tall) {
                Row(Modifier.fillMaxWidth(.72f), verticalAlignment = Alignment.CenterVertically) {
                    InlayRule(Modifier.weight(1f))
                    Lyre(36.dp)
                    InlayRule(Modifier.weight(1f))
                }
            }
            Text(
                caption?.name ?: when {
                    state.loading -> "正在整理曲库…"
                    noMatch -> "未找到匹配曲目"
                    else -> "还没有琴卷"
                },
                style = PicoTheme.typography.headlineLarge, color = Cabinet.Ivory,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(
                caption?.byline ?: if (noMatch) "试试其他曲名或作曲家" else "从曲库管理导入曲谱",
                style = PicoTheme.typography.bodyLarge, color = Cabinet.Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            CabinetButton(
                "进入演奏厅", openStage,
                modifier = Modifier.padding(top = if (tall) 18.dp else 8.dp).fillMaxWidth(),
                primary = true, trailing = R.drawable.saloon_ic_arrow_right,
                enabled = piece != null && !state.actionInProgress,
            )
        }
    }
}

@Composable
private fun Catalog(state: LibraryUiState, actions: LibraryActions, scroll: LazyListState, small: Boolean) {
    val featuredId = state.featuredPiece?.id
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!small) {
                Heading("琴卷柜")
                Text("${state.pieces.size} 卷", color = Cabinet.Muted, style = PicoTheme.typography.bodyLarge)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                SegmentControl(
                    modifier = Modifier.widthIn(max = 432.dp).fillMaxWidth(),
                    backgroundColor = Cabinet.Recess,
                ) {
                    LibrarySortMode.entries.forEach { mode ->
                        SegmentItem(
                            selected = state.sortMode == mode,
                            onClick = { actions.onSortModeChange(mode) },
                            colors = cabinetSegmentColors(),
                            title = { Text(mode.displayLabel(), maxLines = 1) },
                        )
                    }
                }
            }
        }
        if (state.pieces.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when {
                    state.loading -> Heading("正在整理曲库…")
                    state.totalPieceCount > 0 -> CabinetButton("清空搜索", { actions.onSearchQueryChange("") })
                    else -> CabinetButton("选择曲谱文件夹", actions.onChooseFolder, enabled = !state.actionInProgress)
                }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // Use whole rows at rest, including after a window resize.
                val rows = (maxHeight / 86.dp).roundToInt().coerceAtLeast(1)
                val rowHeight = (maxHeight / rows).coerceIn(72.dp, 102.dp)
                LazyColumn(Modifier.fillMaxSize(), state = scroll) {
                    itemsIndexed(state.pieces, key = { _, piece -> piece.id }) { index, piece ->
                        RollRow(piece, index + 1, piece.id == featuredId,
                            onSelect = { actions.onSelectPiece(piece.id) }, rowHeight = rowHeight)
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(title: String) {
    Text(title, color = Cabinet.Ivory, style = PicoTheme.typography.headlineMedium)
}

@Composable
private fun Management(
    state: LibraryUiState,
    actions: LibraryActions,
    scroll: LazyListState,
    pendingDeletePieceId: String?,
    developerActions: @Composable () -> Unit,
) {
    val piece = state.featuredPiece
    val folder = state.folder
    val available = !state.actionInProgress
    val tasks = state.tasks.filter { !it.status.isTerminal || it.canRetry() }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = scroll,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Heading("曲谱文件夹")
        }
        item {
            Text(
                when {
                    folder == null -> "支持 MIDI、MusicXML、MXL 和 Performance JSON"
                    folder.accessible -> "已连接 · ${folder.displayName}"
                    else -> folder.problem ?: "文件夹访问权限已失效"
                },
                color = if (folder?.accessible == false) Cabinet.Warning else Cabinet.Muted,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CabinetButton(if (folder == null) "选择文件夹" else "更换文件夹", actions.onChooseFolder, enabled = available)
                CabinetButton("重新扫描", actions.onRescan, enabled = available && folder?.accessible == true)
            }
        }
        if (piece != null) {
            item { HorizontalDivider(color = Cabinet.Inlay) }
            item { Heading("当前琴卷") }
            item {
                val date = remember(piece.createdAt) {
                    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(piece.createdAt))
                }
                Text("${piece.caption().name} · ${rollTime(piece.duration)} · ${piece.noteCount} 个音符 · $date 加入",
                    color = Cabinet.Muted)
            }
            piece.programIndex?.let { BuiltInDemoCatalog.programPieces.getOrNull(it)?.credit }?.let { credit ->
                item { Text(credit, color = Cabinet.Muted, style = PicoTheme.typography.bodyMedium) }
            }
            item {
                if (pendingDeletePieceId == piece.id) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("仅从应用曲库移除，保留原始曲谱文件。", color = Cabinet.Warning)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CabinetButton("取消", actions.onCancelDelete)
                            CabinetButton("确认移除", { actions.onConfirmDeletePiece(piece.id) },
                                enabled = available, danger = true)
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CabinetButton("重新转换", { actions.onReconvertPiece(piece.id) }, enabled = available)
                        CabinetButton("从曲库移除", { actions.onRequestDeletePiece(piece.id) }, enabled = available)
                    }
                }
            }
        }
        item { HorizontalDivider(color = Cabinet.Inlay) }
        item { Heading("导入进度") }
        if (tasks.isEmpty()) {
            item { Text("暂无待处理任务", color = Cabinet.Muted) }
        } else {
            items(tasks, key = { it.id }) { task ->
                ImportTaskRow(task, actions)
            }
        }
        item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { developerActions() } }
    }
}

@Composable
private fun ImportTaskRow(task: LibraryTask, actions: LibraryActions) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(task.originalName, style = PicoTheme.typography.titleMedium, color = Cabinet.Ivory)
        Text("${task.status.displayLabel()} · ${task.progress.coerceIn(0, 100)}%",
            color = if (task.status == ImportStatus.FAILED) Cabinet.Warning else Cabinet.Muted)
        task.errorMessage?.let { Text(it, color = Cabinet.Warning) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (task.canRetry()) CabinetButton("重试", { actions.onRetryTask(task.id) })
            if (!task.status.isTerminal) {
                CabinetButton("取消", { actions.onCancelTask(task.id) })
                CabinetButton("取消批次", { actions.onCancelBatch(task.batchId) })
            }
        }
    }
}

private fun ImportStatus.displayLabel(): String =
    when (this) {
        ImportStatus.DISCOVERED -> "已发现"
        ImportStatus.COPYING -> "正在复制"
        ImportStatus.QUEUED -> "等待处理"
        ImportStatus.CONVERTING -> "正在转换"
        ImportStatus.VALIDATING -> "正在校验"
        ImportStatus.READY -> "可播放"
        ImportStatus.WAITING_FOR_CONVERTER -> "等待转换器"
        ImportStatus.FAILED -> "失败"
        ImportStatus.CANCELLED -> "已取消"
        ImportStatus.OUTDATED -> "需要更新"
        ImportStatus.UNKNOWN -> "未知保存状态"
    }

private fun LibraryTask.canRetry(): Boolean =
    (status == ImportStatus.FAILED || status == ImportStatus.CANCELLED) &&
        errorCode !in setOf("FOLDER_PERMISSION_LOST", "SCAN_FILE_LIMIT", "UNSUPPORTED_SOURCE")

private fun LibrarySortMode.displayLabel(): String =
    when (this) {
        LibrarySortMode.RECENT_IMPORT -> "最近导入"
        LibrarySortMode.TITLE -> "曲名"
        LibrarySortMode.DURATION -> "时长"
        LibrarySortMode.RECENT_PLAYED -> "最近播放"
    }
