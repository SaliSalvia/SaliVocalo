package com.example.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.example.dsp.QualityMode
import com.example.util.fa
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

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
    private val takesDir = File(context.filesDir, "takes").apply { mkdirs() }
    private val draftDir = File(context.filesDir, "draft").apply { mkdirs() }
    private val shareDir = File(context.cacheDir, "share").apply { mkdirs() }

    private val keptIds = mutableSetOf<String>()

    private val _state = MutableStateFlow(StoreSnapshot())
    val state: StateFlow<StoreSnapshot> = _state.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        val loaded = try {
            if (stateFile.exists()) {
                json.decodeFromString<PersistedState>(stateFile.readText(Charsets.UTF_8))
            } else {
                PersistedState()
            }
        } catch (_: Exception) {
            PersistedState()
        }
        _state.value = StoreSnapshot(
            ready = true,
            takes = loaded.takes,
            settings = loaded.settings,
            counter = loaded.counter,
        )
        val known = loaded.takes.map { it.id }.toSet()
        takesDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name !in known && dir.name !in keptIds) {
                dir.deleteRecursively()
            }
        }
    }

    private fun persist(snapshot: StoreSnapshot) {
        try {
            val payload = PersistedState(
                takes = snapshot.takes,
                settings = snapshot.settings,
                counter = snapshot.counter,
            )
            val tmp = File(context.filesDir, "salviavocalo_v1.tmp")
            tmp.writeText(json.encodeToString(PersistedState.serializer(), payload), Charsets.UTF_8)
            if (!tmp.renameTo(stateFile)) {
                stateFile.writeText(json.encodeToString(PersistedState.serializer(), payload), Charsets.UTF_8)
                tmp.delete()
            }
        } catch (_: Exception) {
            // Best-effort offline persistence.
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

    suspend fun copySegmentToTake(takeId: String, fileName: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        fileFor(takeId, fileName).writeBytes(bytes)
    }

    suspend fun clearDraft() = withContext(Dispatchers.IO) {
        draftDir.listFiles()?.forEach { it.delete() }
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
}
