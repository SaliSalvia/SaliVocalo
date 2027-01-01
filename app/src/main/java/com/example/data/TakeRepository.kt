package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.dsp.QualityMode
import com.example.dsp.writeWav24
import com.example.util.fa
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

data class StoreSnapshot(
    val ready: Boolean = false,
    val takes: List<Take> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val counter: Int = 0,
)

data class PickedAudioFile(
    val name: String,
    val bytes: ByteArray,
)

/** Local offline repository for takes, multi-segment vocal chunks, lyrics, settings, and exports. */
class TakeRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val stateFile = File(context.filesDir, "salviavocalo_v1.json")
    private val backupFile = File(context.filesDir, "salviavocalo_v1.bak")
    private val stateTmp = File(context.filesDir, "salviavocalo_v1.tmp")
    private val takesDir = File(context.filesDir, "takes").apply { mkdirs() }
    private val draftDir = File(context.filesDir, "draft").apply { mkdirs() }
    private val shareDir = File(context.cacheDir, "share").apply { mkdirs() }

    /** Writes run one at a time, in order, off the main thread. */
    private val persistScope = CoroutineScope(
        SupervisorJob() + Executors.newSingleThreadExecutor { r ->
            Thread(r, "salvia-persist").apply { isDaemon = true }
        }.asCoroutineDispatcher(),
    )

    private val keptIds = mutableSetOf<String>()

    private val _state = MutableStateFlow(StoreSnapshot())
    val state: StateFlow<StoreSnapshot> = _state.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        var corrupt = false
        val loaded = readState(stateFile) ?: readState(backupFile) ?: run {
            corrupt = stateFile.exists()
            PersistedState()
        }
        _state.value = StoreSnapshot(
            ready = true,
            takes = loaded.takes,
            settings = loaded.settings,
            counter = loaded.counter,
        )
        // Only sweep orphan folders when the index was read cleanly. After a corrupt index
        // the files on disk may be the only copy of the user's takes, so they are kept.
        if (!corrupt) {
            val known = loaded.takes.map { it.id }.toSet()
            takesDir.listFiles()?.forEach { dir ->
                if (dir.isDirectory && dir.name !in known && dir.name !in keptIds) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    private fun readState(file: File): PersistedState? = try {
        if (file.exists()) json.decodeFromString<PersistedState>(file.readText(Charsets.UTF_8)) else null
    } catch (_: Exception) {
        null
    }

    private fun persist(snapshot: StoreSnapshot) {
        val payload = PersistedState(
            takes = snapshot.takes,
            settings = snapshot.settings,
            counter = snapshot.counter,
        )
        val text = try {
            json.encodeToString(PersistedState.serializer(), payload)
        } catch (_: Exception) {
            return
        }
        persistScope.launch {
            try {
                stateTmp.writeText(text, Charsets.UTF_8)
                if (stateFile.exists()) {
                    runCatching { stateFile.copyTo(backupFile, overwrite = true) }
                }
                if (!stateTmp.renameTo(stateFile)) {
                    stateFile.writeText(text, Charsets.UTF_8)
                    stateTmp.delete()
                }
            } catch (_: Exception) {
                // Best-effort offline persistence.
            }
        }
    }

    fun newTakeId(): String {
        val id = "${System.currentTimeMillis().toString(36)}${UUID.randomUUID().toString().take(6)}"
        keptIds.add(id)
        return id
    }

    fun newSegmentId(): String = UUID.randomUUID().toString().replace("-", "").take(8)

    fun getTake(id: String): Take? = _state.value.takes.firstOrNull { it.id == id }

    fun getSettings(): AppSettings = _state.value.settings

    fun addTake(
        id: String,
        createdAt: Long,
        durationSec: Double,
        beatName: String?,
        expectedLag: Int,
        lyrics: String = "",
        segments: List<VocalSegment> = emptyList(),
        qualityMode: QualityMode = _state.value.settings.qualityMode,
    ): Take {
        lateinit var created: Take
        _state.update { current ->
            val nextCounter = current.counter + 1
            created = Take(
                id = id,
                title = "برداشت ${fa(nextCounter)}",
                createdAt = createdAt,
                status = TakeStatus.RECORDED,
                durationSec = durationSec,
                beatName = beatName,
                expectedLag = expectedLag,
                lyrics = lyrics,
                segments = segments,
                qualityMode = qualityMode,
            )
            val next = current.copy(
                takes = listOf(created) + current.takes,
                counter = nextCounter,
            )
            persist(next)
            next
        }
        return created
    }

    fun updateTake(id: String, transform: (Take) -> Take) {
        _state.update { current ->
            val next = current.copy(
                takes = current.takes.map { if (it.id == id) transform(it) else it },
            )
            persist(next)
            next
        }
    }

    fun deleteTake(id: String): () -> Unit {
        val currentTakes = _state.value.takes
        val index = currentTakes.indexOfFirst { it.id == id }
        if (index < 0) return {}
        val removed = currentTakes[index]
        keptIds.add(id)
        _state.update { current ->
            val next = current.copy(takes = current.takes.filterNot { it.id == id })
            persist(next)
            next
        }
        return {
            _state.update { current ->
                if (current.takes.any { it.id == id }) return@update current
                val mutable = current.takes.toMutableList()
                mutable.add(index.coerceAtMost(mutable.size), removed)
                val next = current.copy(takes = mutable)
                persist(next)
                next
            }
        }
    }

    /** Removes the files of a deleted take once the undo window is over. */
    fun purgeTakeFilesIfAbsent(id: String) {
        if (_state.value.takes.any { it.id == id }) return
        keptIds.remove(id)
        persistScope.launch {
            runCatching { File(takesDir, id).deleteRecursively() }
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _state.update { current ->
            val next = current.copy(settings = transform(current.settings))
            persist(next)
            next
        }
    }

    private fun fileFor(takeId: String, name: String): File {
        val dir = File(takesDir, takeId).apply { mkdirs() }
        return File(dir, name)
    }

    suspend fun writeFile(takeId: String, name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        fileFor(takeId, name).writeBytes(bytes)
    }

    /** Streams a 24-bit WAV straight to disk so long masters never sit in memory as one big byte array. */
    suspend fun writeWav(takeId: String, name: String, channels: Array<FloatArray>, sampleRate: Int) = withContext(Dispatchers.IO) {
        fileFor(takeId, name).outputStream().buffered(1 shl 16).use { out ->
            writeWav24(out, channels, sampleRate)
        }
    }

    suspend fun deleteFile(takeId: String, name: String) = withContext(Dispatchers.IO) {
        runCatching { File(File(takesDir, takeId), name).delete() }
    }

    suspend fun readFile(takeId: String, name: String): ByteArray? = withContext(Dispatchers.IO) {
        val target = File(File(takesDir, takeId), name)
        if (target.exists() && target.isFile) target.readBytes() else null
    }

    suspend fun writeDraftFile(name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        File(draftDir, name).writeBytes(bytes)
    }

    suspend fun readDraftFile(name: String): ByteArray? = withContext(Dispatchers.IO) {
        val f = File(draftDir, name)
        if (f.exists() && f.isFile) f.readBytes() else null
    }

    /** Saves the unsaved recording workspace and drops draft files that are no longer referenced. */
    suspend fun saveDraft(meta: DraftState, beatBytes: ByteArray?) = withContext(Dispatchers.IO) {
        val dir = draftDir.apply { mkdirs() }
        val beatFile = File(dir, DRAFT_BEAT)
        if (beatBytes != null && meta.beatName != null) beatFile.writeBytes(beatBytes)
        File(dir, DRAFT_META).writeText(json.encodeToString(DraftState.serializer(), meta), Charsets.UTF_8)
        val keep = meta.segments.map { it.fileName }.toMutableSet()
        keep.add(DRAFT_META)
        if (meta.beatName != null && beatBytes != null) keep.add(DRAFT_BEAT)
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in keep) runCatching { f.delete() }
        }
    }

    suspend fun readDraft(): Pair<DraftState, ByteArray?>? = withContext(Dispatchers.IO) {
        val metaFile = File(draftDir, DRAFT_META)
        if (!metaFile.exists()) return@withContext null
        val meta = try {
            json.decodeFromString<DraftState>(metaFile.readText(Charsets.UTF_8))
        } catch (_: Exception) {
            return@withContext null
        }
        val beat = File(draftDir, DRAFT_BEAT).takeIf { it.exists() && meta.beatName != null }?.readBytes()
        meta to beat
    }

    suspend fun copySegmentToTake(takeId: String, fileName: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        fileFor(takeId, fileName).writeBytes(bytes)
    }

    suspend fun clearDraft() = withContext(Dispatchers.IO) {
        draftDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    suspend fun readPickedAudio(uri: Uri): PickedAudioFile? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var displayName = "beat"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) displayName = cursor.getString(idx) ?: "beat"
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return@withContext null
        PickedAudioFile(name = displayName, bytes = bytes)
    }

    suspend fun shareTakeFile(takeId: String, fileName: String, exportName: String, mimeType: String) =
        withContext(Dispatchers.IO) {
            val source = File(File(takesDir, takeId), fileName)
            if (!source.exists()) throw IllegalStateException("File missing")
            val safeName = exportName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val staged = File(shareDir, safeName)
            source.copyTo(staged, overwrite = true)

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", staged)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, exportName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

    private companion object {
        const val DRAFT_META = "draft.json"
        const val DRAFT_BEAT = "beat.bin"
    }
}
