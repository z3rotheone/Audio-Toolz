package com.z3rotheone.avt

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.z3rotheone.avt.dsp.ClipSource
import com.z3rotheone.avt.dsp.Cuts
import com.z3rotheone.avt.dsp.FxParams
import com.z3rotheone.avt.dsp.JoinSource
import com.z3rotheone.avt.dsp.NoiseParams
import com.z3rotheone.avt.dsp.NoiseProfile
import com.z3rotheone.avt.dsp.NoiseReducer
import com.z3rotheone.avt.dsp.PcmClip
import com.z3rotheone.avt.dsp.PcmSource
import com.z3rotheone.avt.dsp.Peaks
import com.z3rotheone.avt.dsp.ReverbParams
import com.z3rotheone.avt.media.AudioDecoder
import com.z3rotheone.avt.media.OutFormat
import com.z3rotheone.avt.media.PlayWindow
import com.z3rotheone.avt.media.PreviewPlayer
import com.z3rotheone.avt.media.Quality
import com.z3rotheone.avt.media.Renderer
import com.z3rotheone.avt.media.SavedFile
import com.z3rotheone.avt.media.Storage
import com.z3rotheone.avt.pics.PicEditor
import com.z3rotheone.avt.video.VideoEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max

/** The three buttons on the home screen. */
enum class Side(val label: String, val blurb: String) {
    AUDIO("Audio", "Trim, merge, pitch, reverb and more"),
    VIDEO("Video", "Cut, crop, join, add music and text"),
    PICS("Pics", "Crop, flip, filters and text")
}

/** What shows when no tool is open. */
enum class Page { HOME, AUDIO, SAVED }

enum class Tool(val title: String, val blurb: String, val side: Side = Side.AUDIO) {
    TRIM("Trim", "Keep the part you want"),
    MERGE("Merge", "Join files into one"),
    SPLIT("Split", "Break one file into pieces"),
    PITCH("Pitch", "Make it higher or lower"),
    SPEED("Speed", "Slow it down or speed it up"),
    REVERB("Reverb", "Add room and echo"),
    NOISE("Noise reduction", "Clean up hiss and hum"),
    EXTRACT("Video to audio", "Save a video's sound"),
    VIDEO("Video editor", "Cut, crop, join, add music and text", Side.VIDEO),
    PICS("Photo editor", "Crop, flip, filters and text", Side.PICS);

    /** Tools where you can flip between the original and the changed sound. */
    val canCompare: Boolean get() = this == PITCH || this == SPEED || this == REVERB || this == NOISE
}

class LoadedFile(val uri: Uri, val name: String, val clip: PcmClip, val canCopy: Boolean) {
    val baseName: String get() = name.substringBeforeLast('.').ifBlank { "audio" }
}

data class Incoming(val uri: Uri, val name: String, val side: Side)

class Busy(val label: String, val progress: Float)

class SaveResult(
    val files: List<SavedFile>,
    val folder: String,
    val usedFallback: Boolean,
    /** Extra detail for videos and pictures, such as "1080p  ·  30 FPS" or "3000 x 4000". */
    val note: String? = null
)

enum class SplitMode(val label: String) {
    MARKS("My cuts"), PARTS("Equal"), LENGTH("Length"), SILENCE("Silence")
}

enum class JoinMode(val label: String) { STRAIGHT("Back to back"), CROSSFADE("Crossfade"), GAP("Gap") }

enum class Room(val label: String, val params: ReverbParams) {
    ROOM("Room", ReverbParams(0.30f, 0.25f, 0.55f, 5f)),
    STUDIO("Studio", ReverbParams(0.35f, 0.50f, 0.25f, 12f)),
    HALL("Hall", ReverbParams(0.45f, 0.72f, 0.40f, 22f)),
    CATHEDRAL("Cathedral", ReverbParams(0.60f, 0.93f, 0.30f, 40f))
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val storage = Storage(app)
    private val decoder = AudioDecoder(app)
    private val workDir = File(app.cacheDir, "work").apply {
        deleteRecursively() // left over from last time
        mkdirs()
    }
    private val counter = AtomicInteger()

    // ---- What's on screen ----
    var page by mutableStateOf(Page.HOME)
    var tool by mutableStateOf<Tool?>(null)
        private set
    var file by mutableStateOf<LoadedFile?>(null)
        private set
    val mergeFiles = mutableStateListOf<LoadedFile>()
    var busy by mutableStateOf<Busy?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var result by mutableStateOf<SaveResult?>(null)
        private set
    var incoming by mutableStateOf<Incoming?>(null)
        private set
    var recent by mutableStateOf(storage.recent())
        private set
    var folderLabel by mutableStateOf(storage.folderLabel())
        private set
    var hasCustomFolder by mutableStateOf(storage.folder != null)
        private set

    /** The video editor, while that tool is open. */
    var editor by mutableStateOf<VideoEditor?>(null)
        private set

    /** The photo editor, while that is open. */
    var pics by mutableStateOf<PicEditor?>(null)
        private set

    // ---- Preview ----
    var playing by mutableStateOf(false)
        private set
    /** Playhead in seconds of the original recording. */
    var position by mutableDoubleStateOf(0.0)
        private set
    var hearOriginal by mutableStateOf(false)
        private set
    private val player = PreviewPlayer(app) {
        playing = false
        syncPosition()
    }

    // ---- Tool settings ----
    var trimStart by mutableDoubleStateOf(0.0)
        private set
    var trimEnd by mutableDoubleStateOf(0.0)
        private set
    var trimRemove by mutableStateOf(false)
        private set
    var fadeIn by mutableFloatStateOf(0f)
        private set
    var fadeOut by mutableFloatStateOf(0f)
        private set

    var splitMode by mutableStateOf(SplitMode.MARKS)
        private set
    val marks = mutableStateListOf<Double>()
    var splitParts by mutableIntStateOf(2)
    var splitLength by mutableIntStateOf(60)
    var silenceDb by mutableFloatStateOf(-40f)
    var silenceGap by mutableFloatStateOf(0.6f)

    var semitones by mutableFloatStateOf(0f)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var keepPitch by mutableStateOf(true)
        private set

    var room by mutableStateOf<Room?>(Room.STUDIO)
        private set
    var reverb by mutableStateOf(Room.STUDIO.params)
        private set

    var noiseStrength by mutableFloatStateOf(0.6f)
        private set
    var noiseManual by mutableStateOf(false)
        private set
    var noiseStart by mutableDoubleStateOf(0.0)
        private set
    var noiseEnd by mutableDoubleStateOf(0.0)
        private set
    var noiseLowCut by mutableStateOf(false)
        private set
    private var autoProfile by mutableStateOf<NoiseProfile?>(null)
    private var manualProfile by mutableStateOf<NoiseProfile?>(null)
    private var learnJob: Job? = null

    var joinMode by mutableStateOf(JoinMode.STRAIGHT)
        private set
    var joinSeconds by mutableFloatStateOf(2f)
        private set

    var format by mutableStateOf(storage.format)
        private set
    var quality by mutableStateOf(storage.quality)
        private set
    /** Video tool: copy the sound as it is instead of converting it. */
    var copyOriginal by mutableStateOf(false)

    private var cancelFlag = AtomicBoolean(false)

    // ---- Updates ----

    val updater = Updater(app)
    var update by mutableStateOf<Update?>(null)
        private set
    var checkingForUpdate by mutableStateOf(false)
        private set

    /** Quietly looks for a new version when the app opens. */
    fun checkForUpdateIfDue() {
        if (updater.isDue()) checkForUpdate(quiet = true)
    }

    fun checkForUpdate(quiet: Boolean = false) {
        if (checkingForUpdate) return
        checkingForUpdate = true
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { updater.check() } }
            checkingForUpdate = false
            r.onSuccess {
                update = it
                if (it == null && !quiet) message = "You have the newest version (${updater.versionName})."
            }.onFailure {
                Log.w("AVT", "Couldn't check for updates", it)
                if (!quiet) message = "Couldn't check for updates. Make sure you're online and try again."
            }
        }
    }

    fun installUpdate() {
        val u = update ?: return
        work("Downloading AVT ${u.name}") { cancelled ->
            val apk = withContext(Dispatchers.IO) {
                updater.download(u, progress("Downloading AVT ${u.name}"), cancelled)
            }
            updater.install(apk)
        }
    }

    // ---- Moving around ----

    /** Opens a tool. Returns the file it should start with, if one is waiting. */
    fun open(t: Tool): Incoming? {
        closeFiles()
        resetSettings()
        if (t == Tool.VIDEO) editor = VideoEditor(this)
        if (t == Tool.PICS) pics = PicEditor(this)
        tool = t
        // Where Back goes from here.
        page = if (t.side == Side.AUDIO) Page.AUDIO else Page.HOME
        val waiting = incoming
        incoming = null
        if (waiting != null) load(listOf(waiting.uri))
        return waiting
    }

    /** Closes the open tool and goes back to where it was opened from. */
    fun leaveTool() {
        cancelWork()
        closeFiles()
        tool = null
        result = null
    }

    fun goHome() {
        leaveTool()
        page = Page.HOME
        // Only a video still has a choice to make there.
        if (incoming?.side != Side.VIDEO) incoming = null
    }

    /** Takes a file from somewhere else and goes to the part of the app that can use it. */
    fun offer(uri: Uri) {
        goHome()
        val f = Incoming(uri, storage.displayName(uri) ?: "Your file", Storage.sideOf(storage.typeOf(uri)))
        incoming = f
        when (f.side) {
            Side.AUDIO -> page = Page.AUDIO
            // A video can be edited or just used for its sound, so home asks which.
            Side.VIDEO -> Unit
            Side.PICS -> open(Tool.PICS)
        }
    }


    fun dismissIncoming() {
        incoming = null
    }

    fun dismissResult() {
        result = null
    }

    private fun closeFiles() {
        editor?.close()
        editor = null
        pics = null
        learnJob?.cancel()
        player.unload()
        playing = false
        position = 0.0
        val gone = listOfNotNull(file) + mergeFiles
        file = null
        mergeFiles.clear()
        gone.forEach { it.clip.file.delete() }
        if (busy == null) workDir.listFiles()?.forEach { it.delete() }
    }

    private fun resetSettings() {
        trimStart = 0.0; trimEnd = 0.0; trimRemove = false; fadeIn = 0f; fadeOut = 0f
        splitMode = SplitMode.MARKS; marks.clear(); splitParts = 2; splitLength = 60
        silenceDb = -40f; silenceGap = 0.6f
        semitones = 0f; speed = 1f; keepPitch = true
        room = Room.STUDIO; reverb = Room.STUDIO.params
        noiseStrength = 0.6f; noiseManual = false; noiseLowCut = false
        autoProfile = null; manualProfile = null
        joinMode = JoinMode.STRAIGHT; joinSeconds = 2f
        copyOriginal = false
        hearOriginal = false
    }

    // ---- Opening files ----

    internal fun newWorkFile(ext: String) = File(workDir, "${counter.incrementAndGet()}.$ext")

    fun load(uris: List<Uri>) {
        val t = tool ?: return
        if (uris.isEmpty()) return
        if (t == Tool.VIDEO) {
            editor?.add(uris)
            return
        }
        if (t == Tool.PICS) {
            pics?.open(uris.first())
            return
        }
        val merge = t == Tool.MERGE
        val list = if (merge) uris else uris.take(1)
        work("Opening…") { cancelled ->
            val problems = ArrayList<String>()
            list.forEachIndexed { i, uri ->
                val name = storage.displayName(uri) ?: "Audio"
                val label = if (list.size > 1) "Opening ${i + 1} of ${list.size}" else "Opening $name"
                try {
                    val rate = if (merge) mergeFiles.firstOrNull()?.clip?.sampleRate else null
                    val d = withContext(Dispatchers.Default) {
                        decoder.decode(uri, newWorkFile("pcm"), rate, progress(label), cancelled)
                    }
                    if (tool != t) {
                        d.clip.file.delete()
                        return@work
                    }
                    val f = LoadedFile(uri, name, d.clip, d.canCopy)
                    if (merge) {
                        mergeFiles.add(f)
                        reloadMerge()
                    } else showFile(f)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    problems.add(if (list.size > 1) "$name: ${friendly(e)}" else friendly(e))
                }
            }
            if (problems.isNotEmpty()) message = problems.joinToString("\n")
        }
    }

    private fun showFile(f: LoadedFile) {
        player.unload()
        file?.clip?.file?.delete()
        file = f
        position = 0.0
        trimStart = 0.0
        trimEnd = f.clip.seconds
        marks.clear()
        noiseStart = 0.0
        noiseEnd = minOf(1.0, f.clip.seconds)
        noiseManual = false
        autoProfile = null
        manualProfile = null
        copyOriginal = false
        splitLength = when {
            f.clip.seconds > 600 -> 300
            f.clip.seconds > 90 -> 60
            f.clip.seconds > 20 -> 10
            else -> 2
        }
        player.load { ClipSource(f.clip) }
        if (tool == Tool.NOISE) learnNoise()
        sync()
    }

    // ---- Preview ----

    val seconds: Double
        get() = if (tool == Tool.MERGE) mergeSeconds else file?.clip?.seconds ?: 0.0

    private val rate: Int
        get() = (file?.clip ?: mergeFiles.firstOrNull()?.clip)?.sampleRate ?: 48_000

    fun togglePlay() {
        if (playing) player.pause() else {
            player.play()
            playing = player.isPlaying
        }
    }

    fun pause() {
        player.pause()
        editor?.pause()
    }

    fun seek(sec: Double) {
        val s = sec.coerceIn(0.0, seconds)
        position = s
        player.seek((s * rate).toLong())
    }

    /** Plays one stretch, for auditioning a split piece. */
    fun playPiece(from: Double, to: Double) {
        player.pause()
        player.window = PlayWindow((from * rate).toLong(), (to * rate).toLong())
        player.seek((from * rate).toLong())
        player.play()
        playing = player.isPlaying
    }

    fun syncPosition() {
        position = player.position.toDouble() / rate
    }

    fun compare(original: Boolean) {
        hearOriginal = original
        sync()
    }

    /** Hands the current settings to the player. */
    private fun sync() {
        player.fx = if (hearOriginal) FxParams() else fx()
        player.window = if (tool == Tool.TRIM && file != null) {
            PlayWindow(
                frames(trimStart), frames(trimEnd),
                if (trimRemove) 0 else frames(fadeIn.toDouble()),
                if (trimRemove) 0 else frames(fadeOut.toDouble()),
                trimRemove
            )
        } else null
    }

    private fun frames(sec: Double) = (sec * rate).toLong()

    private fun fx(): FxParams = when (tool) {
        Tool.PITCH -> FxParams(semitones = semitones)
        Tool.SPEED -> FxParams(speed = speed, keepPitch = keepPitch)
        Tool.REVERB -> FxParams(reverb = reverb)
        Tool.NOISE -> FxParams(
            noise = noiseProfile?.let { NoiseParams(it, noiseStrength, noiseLowCut) }
        )
        else -> FxParams()
    }

    // ---- Trim ----

    fun setTrim(start: Double, end: Double) {
        val total = seconds
        val gap = minOf(0.05, total)
        trimStart = start.coerceIn(0.0, max(0.0, total - gap))
        trimEnd = end.coerceIn(trimStart + gap, total)
        val len = (trimEnd - trimStart).toFloat()
        fadeIn = fadeIn.coerceAtMost(len / 2)
        fadeOut = fadeOut.coerceAtMost(len / 2)
        sync()
    }

    fun moveTrimStart(to: Double) = setTrim(to.coerceAtMost(trimEnd - 0.05), trimEnd)
    fun moveTrimEnd(to: Double) = setTrim(trimStart, to.coerceAtLeast(trimStart + 0.05))

    fun chooseTrimRemove(remove: Boolean) {
        trimRemove = remove
        sync()
    }

    fun setFades(inSec: Float, outSec: Float) {
        val half = ((trimEnd - trimStart) / 2).toFloat()
        fadeIn = inSec.coerceIn(0f, half)
        fadeOut = outSec.coerceIn(0f, half)
        sync()
    }

    val trimmedSeconds: Double
        get() = if (trimRemove) seconds - (trimEnd - trimStart) else trimEnd - trimStart

    // ---- Split ----

    fun chooseSplit(mode: SplitMode) {
        splitMode = mode
        player.window = null
    }

    fun addMark(at: Double) {
        if (at < 0.05 || at > seconds - 0.05 || marks.any { abs(it - at) < 0.05 }) return
        marks.add(at)
        marks.sort()
    }

    fun moveMark(index: Int, to: Double) {
        if (index !in marks.indices) return
        val lo = (marks.getOrNull(index - 1) ?: 0.0) + 0.05
        val hi = (marks.getOrNull(index + 1) ?: seconds) - 0.05
        if (hi > lo) marks[index] = to.coerceIn(lo, hi)
    }

    fun removeMark(at: Double) {
        marks.remove(at)
    }

    fun clearMarks() = marks.clear()

    val cuts: List<Double>
        get() {
            val c = file?.clip ?: return emptyList()
            return when (splitMode) {
                SplitMode.MARKS -> marks.toList()
                SplitMode.PARTS -> Cuts.equalParts(c.seconds, splitParts)
                SplitMode.LENGTH -> Cuts.every(c.seconds, splitLength.toDouble())
                SplitMode.SILENCE -> Cuts.atSilence(c.peaks, silenceDb, silenceGap.toDouble())
            }
        }

    // ---- Pitch and speed ----

    fun changePitch(v: Float) {
        semitones = v.coerceIn(-12f, 12f)
        sync()
    }

    fun changeSpeed(v: Float) {
        speed = v.coerceIn(0.25f, 3f)
        sync()
    }

    fun chooseKeepPitch(v: Boolean) {
        keepPitch = v
        sync()
    }

    // ---- Reverb ----

    fun chooseRoom(r: Room) {
        room = r
        reverb = r.params
        sync()
    }

    fun changeReverb(p: ReverbParams) {
        if (p.size != reverb.size || p.damping != reverb.damping) room = null
        reverb = p
        sync()
    }

    // ---- Noise ----

    private val noiseProfile: NoiseProfile? get() = if (noiseManual) manualProfile else autoProfile
    val noiseReady: Boolean get() = noiseProfile != null

    private fun learnNoise() {
        val clip = file?.clip ?: return
        val manual = noiseManual
        val a = frames(noiseStart)
        val b = frames(noiseEnd)
        learnJob?.cancel()
        learnJob = viewModelScope.launch {
            if (manual) delay(120) // wait for the drag to settle
            val p = withContext(Dispatchers.Default) {
                runCatching {
                    ClipSource(clip).use {
                        if (manual) NoiseReducer.learnFrom(it, a, b) else NoiseReducer.learnAuto(it)
                    }
                }.getOrNull()
            } ?: return@launch
            if (manual) manualProfile = p else autoProfile = p
            sync()
        }
    }

    fun changeNoiseStrength(v: Float) {
        noiseStrength = v
        sync()
    }

    fun chooseNoiseLowCut(v: Boolean) {
        noiseLowCut = v
        sync()
    }

    fun chooseNoiseManual(v: Boolean) {
        noiseManual = v
        if (noiseProfile == null) learnNoise()
        sync()
    }

    fun setNoiseRange(start: Double, end: Double) {
        val total = seconds
        val gap = minOf(0.15, total)
        noiseStart = start.coerceIn(0.0, max(0.0, total - gap))
        noiseEnd = end.coerceIn(noiseStart + gap, total)
        learnNoise()
    }

    fun moveNoiseStart(to: Double) = setNoiseRange(to.coerceAtMost(noiseEnd - 0.15), noiseEnd)
    fun moveNoiseEnd(to: Double) = setNoiseRange(noiseStart, to.coerceAtLeast(noiseStart + 0.15))

    // ---- Merge ----

    private fun joinFrames(rate: Int): Long = when (joinMode) {
        JoinMode.STRAIGHT -> 0L
        JoinMode.CROSSFADE -> (joinSeconds * rate).toLong()
        JoinMode.GAP -> -(joinSeconds * rate).toLong()
    }

    private fun mergeSource(files: List<LoadedFile>, join: Long): PcmSource =
        JoinSource(files.map { ClipSource(it.clip) }, join)

    var mergePeaks by mutableStateOf<Peaks?>(null)
        private set
    var mergeStarts by mutableStateOf<List<Double>>(emptyList())
        private set
    private var mergeSeconds by mutableDoubleStateOf(0.0)

    private fun reloadMerge() {
        val files = mergeFiles.toList()
        if (files.isEmpty()) {
            player.unload()
            playing = false
            mergePeaks = null
            mergeStarts = emptyList()
            mergeSeconds = 0.0
            position = 0.0
            return
        }
        val r = files.first().clip.sampleRate
        val join = joinFrames(r)
        val layout = JoinSource(files.map { ClipSource(it.clip) }, join).use { s ->
            mergeSeconds = s.frames.toDouble() / r
            s.starts.map { it.toDouble() / r }
        }
        val n = (mergeSeconds * Peaks.PER_SECOND).toInt() + 1
        val pk = FloatArray(n)
        val rms = FloatArray(n)
        files.forEachIndexed { i, f ->
            val at = (layout[i] * Peaks.PER_SECOND).toInt()
            for (k in 0 until f.clip.peaks.size) {
                val j = at + k
                if (j < n) {
                    pk[j] = max(pk[j], f.clip.peaks.peak[k])
                    rms[j] = max(rms[j], f.clip.peaks.rms[k])
                }
            }
        }
        mergePeaks = Peaks(pk, rms)
        mergeStarts = layout
        player.load { mergeSource(files, join) }
        playing = false
        position = 0.0
        sync()
    }

    fun moveMerge(index: Int, by: Int) {
        val to = index + by
        if (index !in mergeFiles.indices || to !in mergeFiles.indices) return
        mergeFiles.add(to, mergeFiles.removeAt(index))
        reloadMerge()
    }

    fun removeMerge(index: Int) {
        if (index !in mergeFiles.indices) return
        val f = mergeFiles.removeAt(index)
        reloadMerge()
        f.clip.file.delete()
    }

    fun chooseJoin(mode: JoinMode) {
        joinMode = mode
        reloadMerge()
    }

    fun previewJoinSeconds(v: Float) {
        joinSeconds = v
    }

    fun applyJoinSeconds() = reloadMerge()

    // ---- Saving ----

    fun chooseFormat(f: OutFormat) {
        format = f
        storage.format = f
        copyOriginal = false
    }

    fun chooseQuality(q: Quality) {
        quality = q
        storage.quality = q
    }

    fun chooseFolder(uri: Uri) {
        runCatching { storage.chooseFolder(uri) }
            .onFailure { message = "That folder can't be used. Pick a different one." }
        folderLabel = storage.folderLabel()
        hasCustomFolder = storage.folder != null
    }

    fun useDefaultFolder() {
        storage.useDefaultFolder()
        folderLabel = storage.folderLabel()
        hasCustomFolder = false
    }

    fun suggestedName(): String {
        val base = file?.baseName ?: mergeFiles.firstOrNull()?.baseName ?: "audio"
        return when (tool) {
            Tool.TRIM -> "$base (trimmed)"
            Tool.MERGE -> "$base (merged)"
            Tool.PITCH -> "$base (pitch ${signed(semitones)})"
            Tool.SPEED -> "$base (${trimZeros(speed)}x)"
            Tool.REVERB -> "$base (reverb)"
            Tool.NOISE -> "$base (cleaned)"
            else -> base
        }
    }

    val pieces: List<Pair<Double, Double>> get() = Cuts.pieces(seconds, cuts)

    fun save(rawName: String) {
        val t = tool ?: return
        player.pause()
        val base = Storage.cleanName(rawName)
        val fmt = format
        val q = quality
        val fx = fx()
        val f = file
        val copy = t == Tool.EXTRACT && copyOriginal && f != null

        class Piece(val name: String, val mono: Boolean, val source: () -> PcmSource)

        val jobs: List<Piece> = when {
            t == Tool.MERGE -> {
                val files = mergeFiles.toList()
                if (files.isEmpty()) return
                val join = joinFrames(files.first().clip.sampleRate)
                listOf(Piece(base, files.all { it.clip.mono }) { mergeSource(files, join) })
            }
            f == null -> return
            t == Tool.TRIM -> listOf(Piece(base, f.clip.mono) { trimSource(f.clip) })
            t == Tool.SPLIT -> {
                val parts = pieces
                val digits = max(2, parts.size.toString().length)
                parts.mapIndexed { i, (a, b) ->
                    Piece("$base ${(i + 1).toString().padStart(digits, '0')}", f.clip.mono) {
                        ClipSource(f.clip, frames(a), frames(b))
                    }
                }
            }
            // Reverb spreads a mono recording across both sides.
            else -> listOf(Piece(base, f.clip.mono && t != Tool.REVERB) { ClipSource(f.clip) })
        }

        work("Saving…") { cancelled ->
            val saved = ArrayList<SavedFile>()
            var fallback = false
            try {
                jobs.forEachIndexed { i, job ->
                    val report = progress(if (jobs.size > 1) "Saving ${i + 1} of ${jobs.size}" else "Saving…")
                    val done = withContext(Dispatchers.Default) {
                        val ext = if (copy) OutFormat.M4A else fmt
                        val tmp = newWorkFile(ext.ext)
                        try {
                            var length = 0.0
                            if (copy) {
                                decoder.copyAac(f!!.uri, tmp, report, cancelled)
                                length = f.clip.seconds
                            } else {
                                length = job.source().use { src ->
                                    Renderer.render(src, fx, tmp, fmt, q, job.mono, report, cancelled)
                                }
                            }
                            storage.save(tmp, "${job.name}.${ext.ext}", ext.mime, length)
                        } finally {
                            tmp.delete()
                        }
                    }
                    saved.add(done.file)
                    if (done.usedFallback) fallback = true
                }
            } finally {
                if (saved.isNotEmpty()) recent = storage.recent()
            }
            result = SaveResult(saved, if (fallback) Storage.defaultLabel(Side.AUDIO) else folderLabel, fallback)
        }
    }

    private fun trimSource(clip: PcmClip): PcmSource {
        val a = frames(trimStart)
        val b = frames(trimEnd)
        val fi = frames(fadeIn.toDouble())
        val fo = frames(fadeOut.toDouble())
        if (!trimRemove) return ClipSource(clip, a, b, fi, fo)
        val parts = ArrayList<PcmSource>()
        if (a > 0) parts.add(ClipSource(clip, 0, a))
        if (b < clip.frames) parts.add(ClipSource(clip, b, clip.frames))
        if (parts.isEmpty()) return ClipSource(clip, 0, 0)
        // A hundredth of a second of overlap hides the join.
        return JoinSource(parts, clip.sampleRate / 100L)
    }

    val canSave: Boolean
        get() = busy == null && when (tool) {
            Tool.MERGE -> mergeFiles.size >= 2
            Tool.SPLIT -> file != null && pieces.size >= 2
            Tool.TRIM -> file != null && trimmedSeconds >= 0.05
            Tool.NOISE -> file != null && noiseReady
            Tool.VIDEO -> editor?.project?.clips?.isNotEmpty() == true
            Tool.PICS -> pics?.photo != null
            null -> false
            else -> file != null
        }

    // ---- Recent files ----

    fun editRecent(f: SavedFile) {
        if (checkExists(f)) offer(f.uri)
    }

    fun checkExists(f: SavedFile): Boolean {
        if (storage.exists(f.uri)) return true
        forgetRecent(f)
        message = "${f.name} isn't there any more. It may have been moved or deleted."
        return false
    }

    fun forgetRecent(f: SavedFile) {
        storage.forget(f.uri)
        recent = storage.recent()
    }

    // ---- Background work ----

    /** Shows a finished save. */
    internal fun finished(r: SaveResult) {
        recent = storage.recent()
        result = r
    }

    internal fun work(label: String, block: suspend (cancelled: () -> Boolean) -> Unit) {
        if (busy != null) return
        val flag = AtomicBoolean(false)
        cancelFlag = flag
        busy = Busy(label, 0f)
        val app = getApplication<Application>()
        WorkService.start(app)
        viewModelScope.launch {
            try {
                block { flag.get() }
            } catch (e: CancellationException) {
                // The user stopped it.
            } catch (e: Exception) {
                message = friendly(e)
            } catch (e: OutOfMemoryError) {
                message = "Your phone ran out of memory. Close some apps and try again."
            } finally {
                if (cancelFlag === flag) busy = null
                // Unless something new has started since this was cancelled.
                if (busy == null) WorkService.stop(app)
            }
        }
    }

    fun cancelWork() {
        cancelFlag.set(true)
        cancelFlag = AtomicBoolean(false)
        busy = null
    }

    internal fun progress(label: String): (Float) -> Unit {
        val flag = cancelFlag
        var last = -1
        return { p ->
            val pct = (p * 100).toInt()
            if (pct != last && !flag.get()) {
                last = pct
                viewModelScope.launch {
                    if (cancelFlag === flag && busy != null) busy = Busy(label, p.coerceIn(0f, 1f))
                }
            }
        }
    }

    private fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            "ENOSPC" in m -> "Your phone is out of storage space."
            e is java.net.UnknownHostException || e is java.net.SocketTimeoutException ->
                "Couldn't connect. Make sure you're online and try again."
            e is java.io.IOException && m.isNotBlank() && !m.contains("Exception") -> m
            else -> "Something went wrong with this file. Try a different format, or a different file."
        }
    }

    init {
        checkForUpdateIfDue()
    }

    override fun onCleared() {
        cancelFlag.set(true)
        editor?.close()
        player.unload()
    }

    companion object {
        fun signed(v: Float): String = when {
            abs(v) < 0.005f -> "0"
            v > 0 -> "+" + trimZeros(v)
            else -> "-" + trimZeros(-v)
        }

        fun trimZeros(v: Float): String =
            String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }
}
