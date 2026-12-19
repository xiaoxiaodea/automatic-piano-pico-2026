package com.example.automatic_piano_pico.importing

import android.app.Activity
import android.content.Intent
import java.lang.ref.WeakReference

sealed interface FolderPickResult {
    data class Selected(val treeUri: String) : FolderPickResult

    data object Cancelled : FolderPickResult

    data class Failed(val message: String) : FolderPickResult
}

interface FolderPicker {
    fun launch(onResult: (FolderPickResult) -> Unit)
}

class ActivityFolderPicker : FolderPicker {
    private var activityReference = WeakReference<Activity>(null)
    private var pendingResult: ((FolderPickResult) -> Unit)? = null

    fun attach(activity: Activity) {
        activityReference = WeakReference(activity)
    }

    fun detach(activity: Activity) {
        if (activityReference.get() === activity) {
            activityReference.clear()
            pendingResult?.invoke(FolderPickResult.Failed("文件夹选择器已关闭，未返回选择结果。"))
            pendingResult = null
        }
    }

    @Suppress("DEPRECATION")
    override fun launch(onResult: (FolderPickResult) -> Unit) {
        val activity = activityReference.get()
        if (activity == null || activity.isFinishing) {
            onResult(FolderPickResult.Failed("文件夹选择器暂不可用，请稍后重试。"))
            return
        }
        if (pendingResult != null) {
            onResult(FolderPickResult.Failed("已有文件夹选择操作正在进行。"))
            return
        }
        pendingResult = onResult
        val intent =
            Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
        runCatching {
            activity.startActivityForResult(intent, REQUEST_CODE)
        }.onFailure { error ->
            pendingResult = null
            onResult(
                FolderPickResult.Failed(
                    "无法打开系统文件夹选择器：${error.message ?: "未知错误"}"
                )
            )
        }
    }

    fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ): Boolean {
        if (requestCode != REQUEST_CODE) return false
        val callback = pendingResult ?: return true
        pendingResult = null
        val uri = data?.data
        callback(
            when {
                resultCode != Activity.RESULT_OK -> FolderPickResult.Cancelled
                uri == null -> FolderPickResult.Failed("系统选择器没有返回文件夹。")
                else -> FolderPickResult.Selected(uri.toString())
            }
        )
        return true
    }

    companion object {
        private const val REQUEST_CODE = 7401
    }
}
