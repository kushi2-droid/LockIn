package com.krushi.systemd.logging

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.krushi.systemd.config.SystemDConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.nio.charset.StandardCharsets
import java.time.LocalDate

data class DebugTestLogSummary(
    val enabled: Boolean = false,
    val fileCount: Int = 0,
    val todayBytes: Long = 0L,
    val folderPath: String = "Downloads/LockIn"
)

private data class MediaLogEntry(
    val uri: Uri,
    val displayName: String,
    val date: LocalDate,
    val partIndex: Int,
    val sizeBytes: Long
)

/**
 * Automatic debug-only MediaStore logger (`Downloads/LockIn/lockin_log_DATE.txt`).
 * Release builds perform zero file I/O and log no app usage.
 */
object DebugMonitorLogger {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ioMutex = Mutex()
    private val stateLock = Any()
    private val pendingWriteJobs = mutableListOf<Job>()

    private val _summary = MutableStateFlow(
        DebugTestLogSummary(enabled = SystemDConfig.isDebugLogEnabled)
    )
    val summary: StateFlow<DebugTestLogSummary> = _summary.asStateFlow()

    private var lastStateKey: MonitorStateKey? = null
    private var cachedTodayDate: LocalDate? = null
    private var cachedPartIndex: Int = 1
    private var cachedUri: Uri? = null
    private var cachedSizeBytes: Long = 0L

    fun logStateChangeIfNeeded(
        context: Context,
        epochMs: Long,
        packageName: String?,
        className: String?,
        lockShown: Boolean,
        reason: String
    ) {
        if (!SystemDConfig.isDebugLogEnabled) return
        val nextKey = MonitorStateKey(
            packageName = packageName,
            className = className,
            lockShown = lockShown,
            reason = reason
        )
        val changed = synchronized(stateLock) {
            if (lastStateKey == nextKey) {
                false
            } else {
                lastStateKey = nextKey
                true
            }
        }
        if (!changed) return
        enqueueLine(
            context = context,
            line = TestLogFormatter.formatLine(
                epochMs = epochMs,
                event = "STATE",
                packageName = packageName,
                className = className,
                lockShown = lockShown,
                reason = reason
            )
        )
    }

    fun logEntryTrigger(
        context: Context,
        epochMs: Long,
        packageName: String,
        className: String?,
        lockShown: Boolean,
        reason: String
    ) {
        if (!SystemDConfig.isDebugLogEnabled) return
        enqueueLine(
            context = context,
            line = TestLogFormatter.formatLine(
                epochMs = epochMs,
                event = "ENTRY",
                packageName = packageName,
                className = className,
                lockShown = lockShown,
                reason = reason
            )
        )
    }

    fun logLifecycleEvent(
        context: Context,
        epochMs: Long,
        event: String,
        reason: String? = null
    ) {
        if (!SystemDConfig.isDebugLogEnabled) return
        if (event == "SERVICE_STOP") {
            synchronized(stateLock) { lastStateKey = null }
        }
        enqueueLine(
            context = context,
            line = TestLogFormatter.formatLine(
                epochMs = epochMs,
                event = event,
                reason = reason
            )
        )
    }

    fun logSmsEvent(
        context: Context,
        epochMs: Long,
        event: String,
        smsKind: String,
        reason: String? = null
    ) {
        if (!SystemDConfig.isDebugLogEnabled) return
        val cleanReason = listOfNotNull("kind=$smsKind", reason?.takeIf { it.isNotBlank() })
            .joinToString(" ")
        enqueueLine(
            context = context,
            line = TestLogFormatter.formatLine(
                epochMs = epochMs,
                event = event,
                reason = cleanReason
            )
        )
    }

    suspend fun refreshSummary(context: Context): DebugTestLogSummary = withContext(Dispatchers.IO) {
        if (!SystemDConfig.isDebugLogEnabled) {
            return@withContext DebugTestLogSummary(enabled = false)
        }
        awaitPendingWrites()
        val appContext = context.applicationContext
        ioMutex.withLock {
            val today = LocalDate.now()
            cleanupExpiredLocked(appContext, today)
            val entries = queryLogEntries(appContext)
            val todayEntries = entries.filter { it.date == today }
            val result = DebugTestLogSummary(
                enabled = true,
                fileCount = entries.size,
                todayBytes = todayEntries.sumOf { it.sizeBytes }
            )
            _summary.value = result
            result
        }
    }

    suspend fun getShareableLatestLogUri(context: Context): Uri? = withContext(Dispatchers.IO) {
        if (!SystemDConfig.isDebugLogEnabled) return@withContext null
        awaitPendingWrites()
        val appContext = context.applicationContext
        ioMutex.withLock {
            val today = LocalDate.now()
            val entries = queryLogEntries(appContext)
            entries
                .sortedWith(compareByDescending<MediaLogEntry> { it.date }.thenByDescending { it.partIndex })
                .firstOrNull { it.date == today }?.uri
                ?: entries.maxWithOrNull(compareBy<MediaLogEntry> { it.date }.thenBy { it.partIndex })?.uri
        }
    }

    suspend fun deleteAllLogs(context: Context): Int = withContext(Dispatchers.IO) {
        if (!SystemDConfig.isDebugLogEnabled) return@withContext 0
        awaitPendingWrites()
        val appContext = context.applicationContext
        ioMutex.withLock {
            val entries = queryLogEntries(appContext)
            var deleted = 0
            for (entry in entries) {
                runCatching {
                    deleted += appContext.contentResolver.delete(entry.uri, null, null)
                }
            }
            cachedTodayDate = null
            cachedPartIndex = 1
            cachedUri = null
            cachedSizeBytes = 0L
            synchronized(stateLock) { lastStateKey = null }
            _summary.value = DebugTestLogSummary(enabled = true, fileCount = 0, todayBytes = 0L)
            deleted
        }
    }

    private fun enqueueLine(context: Context, line: String) {
        val appContext = context.applicationContext
        val job = scope.launch {
            ioMutex.withLock {
                appendLineLocked(appContext, line)
            }
        }
        synchronized(stateLock) {
            pendingWriteJobs.add(job)
        }
        job.invokeOnCompletion {
            synchronized(stateLock) {
                pendingWriteJobs.remove(job)
            }
        }
    }

    private suspend fun awaitPendingWrites() {
        while (true) {
            val snapshot = synchronized(stateLock) { pendingWriteJobs.toList() }
            if (snapshot.isEmpty()) return
            snapshot.forEach { it.join() }
        }
    }

    private fun appendLineLocked(context: Context, line: String) {
        val today = LocalDate.now()
        val payload = (line + "\n").toByteArray(StandardCharsets.UTF_8)
        if (cachedTodayDate != today) {
            cachedTodayDate = today
            cachedUri = null
            cachedPartIndex = 1
            cachedSizeBytes = 0L
            cleanupExpiredLocked(context, today)
        }

        var targetUri = cachedUri
        if (targetUri == null) {
            val existingToday = queryLogEntries(context)
                .filter { it.date == today }
                .maxByOrNull { it.partIndex }
            if (existingToday != null) {
                cachedPartIndex = existingToday.partIndex
                cachedSizeBytes = existingToday.sizeBytes
                targetUri = existingToday.uri
                cachedUri = targetUri
            }
        }

        if (targetUri != null && cachedSizeBytes + payload.size > SystemDConfig.TEST_LOG_MAX_BYTES) {
            cachedPartIndex += 1
            cachedSizeBytes = 0L
            cachedUri = null
            targetUri = null
        }

        if (targetUri == null) {
            targetUri = insertNewLogFile(context, today, cachedPartIndex)
            cachedUri = targetUri
            cachedSizeBytes = 0L
        }

        if (targetUri == null) return

        val wrote = tryWriteAppend(context, targetUri, payload)
        if (!wrote) {
            // Handle external user deletion by refreshing MediaStore entry once.
            val fresh = insertNewLogFile(context, today, cachedPartIndex)
            cachedUri = fresh
            cachedSizeBytes = 0L
            if (fresh != null && tryWriteAppend(context, fresh, payload)) {
                cachedSizeBytes += payload.size
            }
        } else {
            cachedSizeBytes += payload.size
        }

        val currentSummary = _summary.value
        _summary.value = currentSummary.copy(
            enabled = true,
            todayBytes = cachedSizeBytes,
            fileCount = maxOf(currentSummary.fileCount, 1)
        )
    }

    private fun tryWriteAppend(context: Context, uri: Uri, bytes: ByteArray): Boolean {
        return try {
            context.contentResolver.openOutputStream(uri, "wa")?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: return false
            true
        } catch (_: FileNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun insertNewLogFile(context: Context, date: LocalDate, partIndex: Int): Uri? {
        val displayName = TestLogFormatter.buildFileName(date, partIndex)
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/LockIn"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
        }
        return runCatching {
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull()
    }

    private fun cleanupExpiredLocked(context: Context, today: LocalDate) {
        val entries = queryLogEntries(context)
        for (entry in entries) {
            if (TestLogFormatter.isExpiredForRetention(
                    fileDate = entry.date,
                    todayDate = today,
                    keepDays = SystemDConfig.TEST_LOG_RETENTION_DAYS
                )
            ) {
                runCatching {
                    context.contentResolver.delete(entry.uri, null, null)
                }
            }
        }
    }

    private fun queryLogEntries(context: Context): List<MediaLogEntry> {
        val list = ArrayList<MediaLogEntry>()
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.SIZE
        )
        val selection = "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("lockin_log_%")
        runCatching {
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndexOrThrow(MediaStore.Downloads.SIZE)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx) ?: continue
                    val parsed = TestLogFormatter.parseLogFileDateAndPart(name) ?: continue
                    val id = cursor.getLong(idIdx)
                    val cursorSize = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                    val statSize = runCatching {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize }
                    }.getOrNull()?.takeIf { it >= 0L }
                    val size = statSize ?: cursorSize
                    list.add(
                        MediaLogEntry(
                            uri = uri,
                            displayName = name,
                            date = parsed.first,
                            partIndex = parsed.second,
                            sizeBytes = size
                        )
                    )
                }
            }
        }
        return list
    }
}
