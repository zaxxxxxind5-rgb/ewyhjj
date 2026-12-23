package com.example.android.files

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.core.database.DownloadDao
import com.example.core.database.DownloadRecordEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class SafDocumentItem(
    val uri: Uri,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isDirectory: Boolean
)

data class FileOperationOutcome(
    val success: Boolean,
    val operation: String,
    val detailMessage: String,
    val uri: Uri? = null,
    val sizeBytes: Long = -1L,
    val verified: Boolean = false,
    val limitationNote: String? = null
)

data class UploadPreparationResult(
    val ready: Boolean,
    val uri: Uri?,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val message: String
)

class FileAndDownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao
) {
    companion object {
        private const val TAG = "FileAndDownloadManager"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<Long, Job>()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun getDownloadsFolder(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "nyvora_downloads")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun getPersistedSafRoots(): List<Uri> {
        return context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri }
    }

    suspend fun listSafChildren(treeUri: Uri): List<SafDocumentItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<SafDocumentItem>()
        try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
            )
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(idIdx)
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    val mime = cursor.getString(mimeIdx) ?: "application/octet-stream"
                    result.add(
                        SafDocumentItem(
                            uri = childUri,
                            name = cursor.getString(nameIdx) ?: "Unnamed",
                            mimeType = mime,
                            sizeBytes = cursor.getLong(sizeIdx),
                            isDirectory = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        )
                    )
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list SAF children for $treeUri", e)
        }
        result.sortedWith(compareByDescending<SafDocumentItem> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    suspend fun searchAccessibleFiles(query: String): List<SafDocumentItem> = withContext(Dispatchers.IO) {
        val clean = query.trim().lowercase()
        val items = mutableListOf<SafDocumentItem>()
        for (root in getPersistedSafRoots()) {
            items.addAll(listSafChildren(root).filter { it.name.lowercase().contains(clean) })
        }
        // Also search NYVORA's local downloads folder
        getDownloadsFolder().listFiles()?.forEach { file ->
            if (clean.isEmpty() || file.name.lowercase().contains(clean)) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                items.add(
                    SafDocumentItem(
                        uri = uri,
                        name = file.name,
                        mimeType = guessMimeType(file.name),
                        sizeBytes = file.length(),
                        isDirectory = file.isDirectory
                    )
                )
            }
        }
        items
    }

    fun renameSafDocument(documentUri: Uri, newName: String): Boolean {
        return try {
            DocumentsContract.renameDocument(context.contentResolver, documentUri, newName.trim()) != null
        } catch (e: Exception) {
            Log.e(TAG, "Rename failed", e)
            false
        }
    }

    fun deleteSafDocument(documentUri: Uri): Boolean {
        return try {
            DocumentsContract.deleteDocument(context.contentResolver, documentUri)
        } catch (e: Exception) {
            Log.e(TAG, "Delete failed", e)
            false
        }
    }

    fun openFileSafely(uri: Uri, mimeType: String): Boolean {
        return try {
            val resolvedMime = mimeType.ifBlank { guessMimeType(uri.toString()) }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, resolvedMime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            // Note: For APKs, standard ACTION_VIEW hands off cleanly to Android PackageInstaller for user approval.
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open $uri", e)
            false
        }
    }

    fun shareFile(uri: Uri, mimeType: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share via").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Share failed", e)
            false
        }
    }

    fun startDownload(url: String, customFileName: String? = null) {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) return

        val fileName = customFileName?.takeIf { it.isNotBlank() }
            ?: Uri.parse(cleanUrl).lastPathSegment?.takeIf { it.isNotBlank() }
            ?: "download_${System.currentTimeMillis()}"
        val destFile = File(getDownloadsFolder(), fileName)

        scope.launch {
            val id = downloadDao.insertDownload(
                DownloadRecordEntity(
                    url = cleanUrl,
                    fileName = fileName,
                    localPath = destFile.absolutePath,
                    mimeType = guessMimeType(fileName),
                    status = "QUEUED"
                )
            )
            launchDownloadJob(id)
        }
    }

    fun pauseDownload(id: Long) {
        activeJobs[id]?.cancel()
        activeJobs.remove(id)
        scope.launch {
            val existing = downloadDao.getById(id) ?: return@launch
            downloadDao.updateDownload(
                existing.copy(status = "PAUSED", updatedAt = System.currentTimeMillis())
            )
        }
    }

    fun resumeDownload(id: Long) {
        launchDownloadJob(id)
    }

    fun cancelAndDeleteDownload(id: Long) {
        activeJobs[id]?.cancel()
        activeJobs.remove(id)
        scope.launch {
            val existing = downloadDao.getById(id)
            if (existing != null) {
                runCatching { File(existing.localPath).delete() }
            }
            downloadDao.deleteDownload(id)
        }
    }

    private fun launchDownloadJob(id: Long) {
        if (activeJobs[id]?.isActive == true) return
        val job = scope.launch {
            val record = downloadDao.getById(id) ?: return@launch
            val file = File(record.localPath)
            val existingBytes = if (file.exists()) file.length() else 0L

            downloadDao.updateDownload(
                record.copy(status = "DOWNLOADING", bytesDownloaded = existingBytes, errorMessage = null, updatedAt = System.currentTimeMillis())
            )

            try {
                val requestBuilder = Request.Builder().url(record.url)
                if (existingBytes > 0L) {
                    requestBuilder.addHeader("Range", "bytes=$existingBytes-")
                }

                httpClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (!response.isSuccessful && response.code != 206) {
                        downloadDao.updateDownload(
                            record.copy(
                                status = "FAILED",
                                errorMessage = "HTTP ${response.code}",
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                        return@launch
                    }
                    val body = response.body ?: throw IllegalStateException("Empty response body")
                    val append = response.code == 206 && existingBytes > 0L
                    val total = if (append && body.contentLength() > 0L) {
                        existingBytes + body.contentLength()
                    } else {
                        body.contentLength()
                    }

                    var downloaded = if (append) existingBytes else 0L
                    var lastReport = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(file, append).use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastReport > 350L) {
                                    lastReport = now
                                    downloadDao.updateDownload(
                                        record.copy(
                                            bytesDownloaded = downloaded,
                                            totalBytes = total,
                                            status = "DOWNLOADING",
                                            updatedAt = now
                                        )
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    val verifiedExists = file.exists() && file.length() > 0L
                    downloadDao.updateDownload(
                        record.copy(
                            bytesDownloaded = file.length(),
                            totalBytes = if (total > 0L) total else file.length(),
                            status = if (verifiedExists) "COMPLETED" else "FAILED",
                            errorMessage = if (verifiedExists) null else "File verification failed after write",
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                downloadDao.updateDownload(
                    record.copy(
                        status = "FAILED",
                        errorMessage = e.localizedMessage ?: "Download error",
                        updatedAt = System.currentTimeMillis()
                    )
                )
            } finally {
                activeJobs.remove(id)
            }
        }
        activeJobs[id] = job
    }

    fun describeStorageAccessLimitation(pathOrUri: String): String? {
        val lower = pathOrUri.lowercase()
        return when {
            "android/data" in lower || "android/obb" in lower ->
                "Android 11–15 scoped storage blocks third-party access to protected app-private folders (Android/data and Android/obb)."
            lower.startsWith("/storage/") && getPersistedSafRoots().isEmpty() ->
                "Direct filesystem paths require Storage Access Framework (SAF) folder permission from the user."
            else -> null
        }
    }

    fun createSafFolder(treeUri: Uri, folderName: String): FileOperationOutcome {
        val cleanName = folderName.trim()
        if (cleanName.isEmpty()) {
            return FileOperationOutcome(false, "create_folder", "Folder name cannot be empty.")
        }
        return try {
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                cleanName
            )
            if (created != null) {
                FileOperationOutcome(true, "create_folder", "Created folder \"$cleanName\".", uri = created, verified = true)
            } else {
                FileOperationOutcome(false, "create_folder", "Document provider did not create folder \"$cleanName\".")
            }
        } catch (e: Exception) {
            Log.e(TAG, "createSafFolder failed", e)
            FileOperationOutcome(false, "create_folder", "Could not create folder \"$cleanName\": ${e.localizedMessage}")
        }
    }

    fun createSafDocument(
        treeUri: Uri,
        mimeType: String,
        displayName: String,
        initialContent: ByteArray? = null
    ): FileOperationOutcome {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) {
            return FileOperationOutcome(false, "create_file", "File name cannot be empty.")
        }
        val resolvedMime = mimeType.ifBlank { guessMimeType(cleanName) }
        return try {
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                resolvedMime,
                cleanName
            ) ?: return FileOperationOutcome(false, "create_file", "Provider declined to create \"$cleanName\".")

            if (initialContent != null) {
                context.contentResolver.openOutputStream(created)?.use { it.write(initialContent) }
            }
            val verifiedSize = queryUriSize(created)
            FileOperationOutcome(
                success = true,
                operation = "create_file",
                detailMessage = "Created \"$cleanName\" (${verifiedSize.coerceAtLeast(0L)} bytes).",
                uri = created,
                sizeBytes = verifiedSize,
                verified = verifiedSize >= 0L
            )
        } catch (e: Exception) {
            Log.e(TAG, "createSafDocument failed", e)
            FileOperationOutcome(false, "create_file", "Could not create \"$cleanName\": ${e.localizedMessage}")
        }
    }

    suspend fun copySafDocument(
        sourceUri: Uri,
        destTreeUri: Uri,
        targetName: String,
        mimeType: String? = null
    ): FileOperationOutcome = withContext(Dispatchers.IO) {
        val cleanName = targetName.trim().ifEmpty { "copied_${System.currentTimeMillis()}" }
        val resolvedMime = mimeType?.takeIf { it.isNotBlank() }
            ?: context.contentResolver.getType(sourceUri)
            ?: guessMimeType(cleanName)
        try {
            val destParentId = DocumentsContract.getTreeDocumentId(destTreeUri)
            val destParentUri = DocumentsContract.buildDocumentUriUsingTree(destTreeUri, destParentId)
            val created = DocumentsContract.createDocument(
                context.contentResolver,
                destParentUri,
                resolvedMime,
                cleanName
            ) ?: return@withContext FileOperationOutcome(false, "copy", "Could not create destination file \"$cleanName\".")

            var totalCopied = 0L
            val input = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext FileOperationOutcome(false, "copy", "Source file is not readable.")
            input.use { src ->
                val out = context.contentResolver.openOutputStream(created)
                    ?: return@withContext FileOperationOutcome(false, "copy", "Destination file is not writable.")
                out.use { dst ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = src.read(buffer)
                        if (read == -1) break
                        dst.write(buffer, 0, read)
                        totalCopied += read
                    }
                    dst.flush()
                }
            }
            val actualSize = queryUriSize(created)
            val verified = actualSize >= 0L && (actualSize == totalCopied || totalCopied == 0L)
            FileOperationOutcome(
                success = true,
                operation = "copy",
                detailMessage = "Copied \"$cleanName\" ($totalCopied bytes verified=$verified).",
                uri = created,
                sizeBytes = if (actualSize >= 0L) actualSize else totalCopied,
                verified = verified
            )
        } catch (e: Exception) {
            Log.e(TAG, "copySafDocument failed", e)
            FileOperationOutcome(false, "copy", "Copy failed for \"$cleanName\": ${e.localizedMessage}")
        }
    }

    suspend fun moveSafDocument(
        sourceUri: Uri,
        sourceParentUri: Uri?,
        destTreeUri: Uri,
        targetName: String,
        mimeType: String? = null
    ): FileOperationOutcome = withContext(Dispatchers.IO) {
        val destParentId = runCatching { DocumentsContract.getTreeDocumentId(destTreeUri) }.getOrNull()
        val destParentUri = destParentId?.let { DocumentsContract.buildDocumentUriUsingTree(destTreeUri, it) }

        // Strategy 1: Native SAF moveDocument (Android 7+) when same provider supports move
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && sourceParentUri != null && destParentUri != null) {
            val movedUri = runCatching {
                DocumentsContract.moveDocument(context.contentResolver, sourceUri, sourceParentUri, destParentUri)
            }.getOrNull()
            if (movedUri != null) {
                val sz = queryUriSize(movedUri)
                return@withContext FileOperationOutcome(
                    success = true,
                    operation = "move",
                    detailMessage = "Moved \"$targetName\" via document provider.",
                    uri = movedUri,
                    sizeBytes = sz,
                    verified = sz >= 0L
                )
            }
        }

        // Strategy 2: Safe Copy + Verify + Delete fallback
        val copied = copySafDocument(sourceUri, destTreeUri, targetName, mimeType)
        if (!copied.success || !copied.verified) {
            return@withContext FileOperationOutcome(
                success = false,
                operation = "move",
                detailMessage = "Move aborted safely because copy verification failed: ${copied.detailMessage}",
                limitationNote = "Original file was preserved intact."
            )
        }
        val deletedOld = deleteSafDocument(sourceUri)
        if (deletedOld) {
            copied.copy(operation = "move", detailMessage = "Moved and verified \"$targetName\" (${copied.sizeBytes} bytes).")
        } else {
            copied.copy(
                operation = "move",
                limitationNote = "Destination copy succeeded and was verified, but the source provider did not allow removing the original file.",
                detailMessage = "Copied \"$targetName\" to destination; original could not be deleted automatically."
            )
        }
    }

    /**
     * Queries MediaStore collections readable under Android scoped storage without broad storage permissions.
     */
    suspend fun queryMediaStoreAccessibleFiles(
        category: String = "downloads",
        query: String = "",
        limit: Int = 25
    ): List<SafDocumentItem> = withContext(Dispatchers.IO) {
        val collection: Uri = when (category.lowercase()) {
            "images", "photos" -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            "video", "videos" -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            "audio", "music" -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Downloads.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Files.getContentUri("external")
            }
        }
        val cleanQuery = query.trim().lowercase()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE
        )
        val out = mutableListOf<SafDocumentItem>()
        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext() && out.size < limit) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "Unnamed" else "Unnamed"
                    if (cleanQuery.isNotEmpty() && !name.lowercase().contains(cleanQuery)) continue
                    val id = if (idIdx >= 0) cursor.getLong(idIdx) else continue
                    val uri = Uri.withAppendedPath(collection, id.toString())
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: guessMimeType(name) else guessMimeType(name)
                    val sz = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    out.add(SafDocumentItem(uri, name, mime, sz, isDirectory = false))
                }
            }
        }.onFailure {
            Log.w(TAG, "MediaStore query failed for $category", it)
        }
        out
    }

    fun verifyFileExistsAndSize(pathOrUri: String, expectedMinBytes: Long = 0L): FileOperationOutcome {
        val limitation = describeStorageAccessLimitation(pathOrUri)
        if (limitation != null) {
            return FileOperationOutcome(false, "verify", limitation, verified = false, limitationNote = limitation)
        }
        return if (pathOrUri.startsWith("content://")) {
            val uri = Uri.parse(pathOrUri)
            val size = queryUriSize(uri)
            val ok = size >= expectedMinBytes && size >= 0L
            FileOperationOutcome(
                success = ok,
                operation = "verify",
                detailMessage = if (ok) "Verified content URI exists ($size bytes)." else "Content URI missing or unreadable.",
                uri = uri,
                sizeBytes = size,
                verified = ok
            )
        } else {
            val file = File(pathOrUri)
            val exists = file.exists()
            val sz = if (exists) file.length() else -1L
            val ok = exists && sz >= expectedMinBytes
            FileOperationOutcome(
                success = ok,
                operation = "verify",
                detailMessage = if (ok) "Verified file \"${file.name}\" exists ($sz bytes)." else "File not found or smaller than expected ($sz bytes).",
                sizeBytes = sz,
                verified = ok
            )
        }
    }

    fun prepareFileForUpload(uri: Uri, maxSizeBytes: Long = 25L * 1024L * 1024L): UploadPreparationResult {
        return try {
            var name = uri.lastPathSegment ?: "attachment"
            var size = -1L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nIdx >= 0) cursor.getString(nIdx)?.let { name = it }
                    if (sIdx >= 0 && !cursor.isNull(sIdx)) size = cursor.getLong(sIdx)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: guessMimeType(name)
            val readable = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.read() != -2 } ?: false
            }.getOrDefault(false)

            when {
                !readable -> UploadPreparationResult(false, uri, name, mime, size, "Selected file could not be opened for reading.")
                size > maxSizeBytes -> UploadPreparationResult(
                    false, uri, name, mime, size,
                    "File \"$name\" (${size / (1024 * 1024)} MB) exceeds the upload limit of ${maxSizeBytes / (1024 * 1024)} MB."
                )
                else -> UploadPreparationResult(true, uri, name, mime, size, "Prepared \"$name\" ($mime, ${size.coerceAtLeast(0L)} bytes) for upload.")
            }
        } catch (e: Exception) {
            UploadPreparationResult(false, uri, "attachment", "*/*", -1L, "Failed preparing file for upload: ${e.localizedMessage}")
        }
    }

    private fun queryUriSize(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                val idx = c.getColumnIndex(OpenableColumns.SIZE)
                if (c.moveToFirst() && idx >= 0 && !c.isNull(idx)) c.getLong(idx) else -1L
            } ?: -1L
        } catch (_: Exception) {
            -1L
        }
    }

    private fun guessMimeType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "txt", "md", "log" -> "text/plain"
            "json" -> "application/json"
            else -> "*/*"
        }
    }
}
