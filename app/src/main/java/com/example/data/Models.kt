package com.example.data

import com.example.dsp.DEFAULT_TARGET_LUFS
import com.example.dsp.QualityMode
import kotlinx.serialization.Serializable

@Serializable
enum class TakeStatus {
    RECORDED,
    DONE,
}

/** One recorded vocal punch-in chunk positioned on the song's beat timeline. */
@Serializable
data class VocalSegment(
    val id: String,
    val label: String,
    val startSample: Int,
    val durationSamples: Int,
    val fileName: String,
    val rawBeatStart: Int = 0,
)

@Serializable
data class Take(
    val id: String,
    val title: String,
    val createdAt: Long,
    val status: TakeStatus = TakeStatus.RECORDED,
    val durationSec: Double,
    val beatName: String? = null,
    val expectedLag: Int = 0,
    val lag: Int? = null,
    val lufs: Double? = null,
    val truePeakDb: Double? = null,
    val targetLufs: Int? = null,
    val peaks: List<Float>? = null,
    val hasMp3: Boolean = false,
    val lyrics: String = "",
    val segments: List<VocalSegment> = emptyList(),
    val qualityMode: QualityMode = QualityMode.PLUS,
)

@Serializable
data class AppSettings(
    val targetLufs: Int = DEFAULT_TARGET_LUFS,
    val monitorGain: Float = 0.2f,
    val qualityMode: QualityMode = QualityMode.PLUS,
    val preRollSec: Int = 5,
    val lyricsFontScale: Int = 1, // 0=کوچک, 1=متوسط, 2=بزرگ, 3=خیلی بزرگ
)

/** Unsaved recording workspace kept on disk so an interrupted session is restored on next launch. */
@Serializable
data class DraftState(
    val lyrics: String = "",
    val beatName: String? = null,
    val segments: List<VocalSegment> = emptyList(),
)

@Serializable
data class PersistedState(
    val takes: List<Take> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val counter: Int = 0,
)

val LUFS_TARGETS = listOf(-16, -14, -12, -9)
val MONITOR_GAINS = listOf(0.15f, 0.2f, 0.25f)
val PRE_ROLL_OPTIONS = listOf(3, 5, 8)

object TakeFiles {
    const val RAW = "raw.wav"
    const val BEAT = "beat.bin"
    const val MASTER = "master.wav"
    const val MP3 = "master.mp3"

    fun segmentFile(segId: String): String = "seg_$segId.wav"
}
