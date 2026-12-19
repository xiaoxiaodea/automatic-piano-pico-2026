package com.example.automatic_piano_pico.importing

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.automatic_piano_pico.library.AuthorizedFolder
import com.example.automatic_piano_pico.library.ImportLimits
import com.example.automatic_piano_pico.library.ScoreSourceType
import java.io.FileNotFoundException
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface FolderAccessManager {
    suspend fun persistSelection(uri: String): AuthorizedFolder

    suspend fun validate(folder: AuthorizedFolder): AuthorizedFolder

    suspend fun listFiles(folder: AuthorizedFolder): FolderListingResult
}

interface SourceInputOpener {
    fun open(documentUri: String): InputStream
}

class AndroidFolderAccessManager(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val maxSupportedFilesToList: Int = ImportLimits.MAX_FILES_PER_SCAN + 1,
) : FolderAccessManager, SourceInputOpener {
    private val applicationContext = context.applicationContext
    private val resolver = applicationContext.contentResolver

    override suspend fun persistSelection(uri: String): AuthorizedFolder =
        withContext(ioDispatcher) {
            val treeUri = Uri.parse(uri)
            resolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
            val document = DocumentFile.fromTreeUri(applicationContext, treeUri)
                ?: throw SecurityException("所选文件夹不可用。")
            if (!document.exists() || !document.canRead()) {
                throw SecurityException("无法读取所选文件夹。")
            }
            AuthorizedFolder(
                uri = uri,
                displayName = document.name ?: "已选择的曲谱文件夹",
                grantedAt = now(),
                lastScannedAt = null,
                accessible = true,
            )
        }

    override suspend fun validate(folder: AuthorizedFolder): AuthorizedFolder =
        withContext(ioDispatcher) {
            try {
                val uri = Uri.parse(folder.uri)
                val persisted =
                    resolver.persistedUriPermissions.any { permission ->
                        permission.uri == uri && permission.isReadPermission
                    }
                if (!persisted) {
                    return@withContext folder.copy(
                        accessible = false,
                        problem = "文件夹访问权限已失效，请重新选择文件夹。",
                    )
                }
                val document = DocumentFile.fromTreeUri(applicationContext, uri)
                if (document == null || !document.exists() || !document.canRead()) {
                    folder.copy(
                        accessible = false,
                        problem = "已授权的文件夹已被移除或无法读取。",
                    )
                } else {
                    folder.copy(
                        displayName = document.name ?: folder.displayName,
                        accessible = true,
                        problem = null,
                    )
                }
            } catch (error: SecurityException) {
                folder.copy(
                    accessible = false,
                    problem =
                        "文件夹访问权限不可用：" +
                            (error.message ?: "请重新选择文件夹"),
                )
            } catch (_: FileNotFoundException) {
                folder.copy(
                    accessible = false,
                    problem = "已授权的文件夹已被移除或无法读取。",
                )
            } catch (error: IllegalArgumentException) {
                folder.copy(
                    accessible = false,
                    problem =
                        "保存的文件夹授权无效：" +
                            (error.message ?: "请重新选择文件夹"),
                )
            } catch (error: RuntimeException) {
                folder.copy(
                    accessible = false,
                    problem =
                        "无法连接文件夹提供方：" +
                            (error.message ?: "请重新选择文件夹"),
                )
            }
        }

    override suspend fun listFiles(folder: AuthorizedFolder): FolderListingResult =
        withContext(ioDispatcher) {
            val validated = validate(folder)
            if (!validated.accessible) {
                return@withContext FolderListingResult.AccessDenied(
                    validated.problem ?: "文件夹访问不可用。"
                )
            }
            try {
                val tree =
                    DocumentFile.fromTreeUri(applicationContext, Uri.parse(folder.uri))
                        ?: return@withContext FolderListingResult.AccessDenied(
                            "所选文件夹不可用。"
                        )
                val files = mutableListOf<FolderFileDescriptor>()
                collectFiles(tree, files)
                FolderListingResult.Success(files)
            } catch (error: SecurityException) {
                FolderListingResult.AccessDenied(
                    "文件夹访问被拒绝：${error.message ?: "权限不可用"}"
                )
            } catch (error: FileNotFoundException) {
                FolderListingResult.AccessDenied(
                    "所选文件夹已被移除或不可用。"
                )
            } catch (error: RuntimeException) {
                FolderListingResult.AccessDenied(
                    "文件夹提供方无法列出此目录：" +
                        (error.message ?: "访问不可用")
                )
            }
        }

    override fun open(documentUri: String): InputStream {
        if (documentUri.startsWith(ASSET_PREFIX)) {
            val assetName = documentUri.removePrefix(ASSET_PREFIX)
            require('/' !in assetName && '\\' !in assetName && ".." !in assetName) {
                "Unsafe asset source"
            }
            return applicationContext.assets.open(assetName)
        }
        return resolver.openInputStream(Uri.parse(documentUri))
            ?: throw FileNotFoundException("无法打开源曲谱文件")
    }

    private fun collectFiles(
        directory: DocumentFile,
        output: MutableList<FolderFileDescriptor>,
    ): Boolean {
        directory.listFiles().forEach { document ->
            val name = document.name.orEmpty()
            if (name.startsWith(".")) return@forEach
            when {
                document.isDirectory -> {
                    if (!collectFiles(document, output)) return false
                }
                document.isFile && ScoreSourceType.fromFileName(name) != ScoreSourceType.UNKNOWN ->
                    output +=
                        FolderFileDescriptor(
                            documentUri = document.uri.toString(),
                            name = name,
                            mimeType = document.type,
                            size = document.length(),
                            lastModified = document.lastModified(),
                        )
            }
            if (output.size >= maxSupportedFilesToList) return false
        }
        return true
    }

    companion object {
        const val ASSET_PREFIX = "asset://"
    }
}
