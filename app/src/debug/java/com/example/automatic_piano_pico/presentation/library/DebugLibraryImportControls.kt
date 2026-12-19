package com.example.automatic_piano_pico.presentation.library

import androidx.compose.runtime.Composable
import com.example.automatic_piano_pico.presentation.components.CabinetButton

@Composable
internal fun DebugLibraryImportControls(
    actionInProgress: Boolean,
    onImportBuiltInExample: () -> Unit,
    onImportDemoCollection: () -> Unit,
) {
    CabinetButton("导入内置测试曲目 · 开发", onImportBuiltInExample, enabled = !actionInProgress)
    CabinetButton("导入演示曲目合集 · 开发", onImportDemoCollection, enabled = !actionInProgress)
}
