package com.z3rotheone.avt.video

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.History
import com.z3rotheone.avt.SaveResult
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.dsp.MixPart
import com.z3rotheone.avt.dsp.MusicTrack
import com.z3rotheone.avt.dsp.PcmClip
import com.z3rotheone.avt.dsp.VideoMix
import com.z3rotheone.avt.media.AudioDecoder
import com.z3rotheone.avt.media.AudioException
import com.z3rotheone.avt.media.Storage
import com.z3rotheone.avt.media.WavSink
import com.z3rotheone.avt.ui.fileSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

fun Song.track() = MusicTrack(pcm, offset, volume, loop, fadeOut)

/** Everything the video editor knows and can do. The screen only draws this. */
class VideoEditor(private val vm: AppViewModel) : TextHost {
    private val app = vm.getApplication<android.app.Application>()
    private val probe = VideoProbe(app)
    private val decoder = AudioDecoder(app)
    private val exporter = VideoExporter(app)
    val thumbs = Thumbs(app, vm.viewModelScope, probe)
    val preview = VideoPreview(app, ::previewChanged) { vm.message = it }

    private val history = History(Project())
    val project: Project get() = history.now

    /** Playhead, in seconds of the finished video. */
    var position by mutableDoubleStateOf(0.0)
        private set
    var playing by mutableStateOf(false)
        private set

    private var ids = 1L
    private fun nextId() = ids++

    /** The clip under the playhead: the one every clip tool works on. */
    val index: Int get() = project.indexAt(position)
    val current: Clip? get() = project.clips.getOrNull(index)

    var captionId by mutableLongStateOf(0L)
        private set
    override val captions: List<Caption> get() = project.captions
    override val caption: Caption? get() = project.captions.firstOrNull { it.id == captionId }

    // ---- How far the timeline is zoomed in ----

    /** Dp of screen for one second of video, or 0 until the timeline has been measured. */
    var scale by mutableFloatStateOf(0f)
        private set

    /** Whether you have pinched yet. */
    var zoomed by mutableStateOf(false)
        private set

    /** Picks a scale that suits the video, unless you have already chosen one. */
    fun fitScale(screen: Float) {
        if (scale == 0f && project.seconds > 0) scale = Zoom.start(project.seconds, screen)
    }

    fun zoomBy(by: Float, screen: Float) {
        zoomed = true
        scale = (scale * by).coerceIn(Zoom.least(project.seconds, screen), Zoom.MOST)
    }

    /**
     * How far from the very end of a clip to stop so that its last frame shows, not the next clip's
     * first. Zoomed in it is less, so that it never looks like a gap.
     */
    val hair: Double get() = if (scale > 0) min(0.04, 1.5 / scale) else 0.04

    // ---- Changing things, with undo ----

    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo
    private var savedAs by mutableStateOf<Project?>(null)

    /** True when leaving now would throw edits away. */
    val unsaved: Boolean get() = canUndo && project !== savedAs

    private fun edit(key: String? = null, at: Double = position, change: (Project) -> Project) {
        val before = project
        if (history.edit(key, change)) show(before, at)
    }

    fun undo() {
        val before = project
        if (history.undo()) show(before, position)
    }

    fun redo() {
        val before = project
        if (history.redo()) show(before, position)
    }

    /** Brings the preview up to date after the project changed from [before]. */
    private fun show(before: Project, at: Double) {
        val p = project
        if (p.captions.none { it.id == captionId }) captionId = 0
        val same = p.clips.map(::cut) == before.clips.map(::cut)
        if (same) {
            preview.update(p)
            // A speed change moves everything along, but the same frame is still showing.
            if (loading == null) position = preview.position
        } else {
            position = at.coerceIn(0.0, p.seconds)
            reload()
        }
        p.clips.forEach(thumbs::load)
    }

    private var loading: Job? = null

    /** Loads the clips again a moment later, so holding a button down only does it once. */
    private fun reload() {
        loading?.cancel()
        loading = vm.viewModelScope.launch {
            delay(80)
            loading = null
            preview.load(project, position)
        }
    }

    /** The parts of a clip that decide what has to be loaded into the player. */
    private fun cut(c: Clip) = listOf(c.id, c.uri, c.start, c.end)

    // ---- Playing ----

    private fun previewChanged() {
        playing = preview.isPlaying
        if (!trimming && loading == null) position = preview.position
    }

    /** Called on every screen refresh while playing. */
    fun tick() {
        if (trimming || loading != null) return
        position = preview.position
        preview.keepTogether()
    }

    fun togglePlay() {
        if (playing) preview.pause() else preview.play()
        playing = preview.isPlaying
    }

    fun pause() = preview.pause()

    fun seek(sec: Double) {
        position = sec.coerceIn(0.0, project.seconds)
        // A reload on its way will land on the new position by itself.
        if (loading == null) preview.seek(position)
    }

    fun scrub(on: Boolean) {
        if (on) preview.pause()
        preview.scrub(on)
    }

    // ---- Clips ----

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        vm.work("Opening…") { cancelled ->
            val made = ArrayList<Clip>()
            val problems = ArrayList<String>()
            uris.forEachIndexed { i, uri ->
                if (cancelled()) throw CancellationException()
                val name = vm.storage.displayName(uri) ?: "Clip"
                if (uris.size > 1) vm.progress("Opening ${i + 1} of ${uris.size}")(i.toFloat() / uris.size)
                try {
                    made += withContext(Dispatchers.IO) { probe.read(uri, name, nextId()) }
                } catch (e: AudioException) {
                    problems += if (uris.size > 1) "$name: ${e.message}" else e.message.orEmpty()
                }
            }
            if (made.isNotEmpty()) {
                val first = project.clips.isEmpty()
                val at = project.seconds
                if (!zoomed) scale = 0f
                edit(at = at) { it.copy(clips = it.clips + made) }
                // Opening the first video isn't something to undo.
                if (first) history.startHere()
            }
            if (problems.isNotEmpty()) vm.message = problems.joinToString("\n")
        }
    }

    private fun changeClip(key: String?, id: Long = current?.id ?: 0, change: (Clip) -> Clip) =
        edit(key?.let { "$it$id" }) { p -> p.copy(clips = p.clips.map { if (it.id == id) change(it) else it }) }

    val canSplit: Boolean
        get() {
            val c = current ?: return false
            val into = position - project.starts[index]
            return into > Clip.SHORTEST && c.seconds - into > Clip.SHORTEST
        }

    fun split() {
        if (!canSplit) return
        val i = index
        val c = project.clips[i]
        val into = position - project.starts[i]
        val (a, b) = if (c.photo) {
            c.copy(end = c.start + into) to c.copy(id = nextId(), end = c.start + c.seconds - into)
        } else {
            val cut = c.start + into * c.speed
            c.copy(end = cut) to c.copy(id = nextId(), start = cut)
        }
        edit { p -> p.copy(clips = p.clips.take(i) + a + b + p.clips.drop(i + 1)) }
    }

    fun delete() {
        val i = index
        if (i !in project.clips.indices) return
        edit(at = project.starts[i]) { p -> p.copy(clips = p.clips.filterIndexed { n, _ -> n != i }) }
    }

    fun duplicate() {
        val c = current ?: return
        val i = index
        val copy = c.copy(id = nextId())
        edit(at = project.starts[i] + c.seconds) { p -> p.copy(clips = p.clips.take(i + 1) + copy + p.clips.drop(i + 1)) }
    }

    fun move(by: Int) {
        val i = index
        val to = i + by
        if (i !in project.clips.indices || to !in project.clips.indices) return
        val list = project.clips.toMutableList().apply { add(to, removeAt(i)) }
        val at = list.take(to).sumOf { it.seconds }
        edit(at = at) { it.copy(clips = list) }
    }

    fun changeSpeed(v: Float) {
        val c = current ?: return
        if (!c.photo) changeClip("speed") { it.copy(speed = v.coerceIn(0.25f, 4f)) }
    }

    fun turn() = changeClip(null) { it.copy(turns = (it.turns + 1) % 4) }

    /** Mirrors what is on screen, whichever way the clip has been turned. */
    fun flip() = changeClip(null) { it.copy(flip = !it.flip, turns = (4 - it.turns) % 4) }
    fun muteClip(on: Boolean) = changeClip(null) { it.copy(mute = on) }

    fun placeClip(zoomBy: Float, dx: Float, dy: Float) = changeClip("place") {
        val z = (it.zoom * zoomBy).coerceIn(1f, 6f)
        it.copy(zoom = z, panX = (it.panX + dx).coerceIn(-z, z), panY = (it.panY + dy).coerceIn(-z, z))
    }

    fun resetPlace() = changeClip(null) { it.copy(zoom = 1f, panX = 0f, panY = 0f) }

    /** Keeps only part of a clip's picture. [c] is measured on the picture as it is in the file. */
    fun crop(id: Long, c: Crop) = changeClip(null, id) { it.copy(crop = if (c.isFull) Crop() else c) }

    // ---- Trimming ----

    /** True while an edge of a clip is under a finger. */
    var trimming by mutableStateOf(false)
        private set

    fun peekTrim(c: Clip, sourceSec: Double) {
        trimming = true
        preview.peek(c, sourceSec)
    }

    /** Sets where a clip starts and ends in its source. Repeated taps of a [nudge] button undo as one. */
    fun trim(id: Long, start: Double, end: Double, startMoved: Boolean, nudge: Boolean = false) {
        trimming = false
        val i = project.clips.indexOfFirst { it.id == id }
        val c = project.clips.getOrNull(i) ?: return
        val (a, b) = limits(c, start, end)
        val length = (b - a) / c.speed
        val at = project.starts[i] + if (startMoved) 0.0 else max(0.0, length - hair)
        if (a == c.start && b == c.end) {
            // Nothing changed, but the preview was showing the uncut source.
            position = at.coerceIn(0.0, project.seconds)
            reload()
            return
        }
        edit(if (nudge) "trim$id$startMoved" else null, at) { p -> p.copy(clips = p.clips.map { if (it.id == id) it.copy(start = a, end = b) else it }) }
    }

    fun limits(c: Clip, start: Double, end: Double): Pair<Double, Double> {
        val a = start.coerceIn(0.0, max(0.0, c.length - Clip.SHORTEST))
        val b = end.coerceIn(min(a + Clip.SHORTEST, c.length), c.length)
        return a to b
    }

    // ---- Sound ----

    fun mute(on: Boolean) = edit { it.copy(mute = on) }
    fun changeVolume(v: Float) = edit("volume") { it.copy(volume = v.coerceIn(0f, 1f)) }

    fun attach(uri: Uri) = vm.work("Opening…") { cancelled ->
        val name = vm.storage.displayName(uri) ?: "Audio"
        val d = withContext(Dispatchers.Default) {
            decoder.decode(uri, vm.newWorkFile("pcm"), VideoMix.RATE, vm.progress("Opening $name"), cancelled)
        }
        edit { it.copy(song = Song(name, d.clip)) }
    }

    fun changeSong(key: String?, change: (Song) -> Song) = edit(key?.let { "song$it" }) { it.copy(song = it.song?.let(change)) }
    fun removeSong() = edit { it.copy(song = null) }

    // ---- Look and shape ----

    fun changeShape(s: Shape) = edit { it.copy(shape = s) }
    fun changeFill(on: Boolean) = edit { it.copy(fill = on) }
    fun changeLook(key: String?, l: Look) = edit(key?.let { "look$it" }) { it.copy(look = l) }
    fun fadeIn(on: Boolean) = edit { it.copy(fadeIn = on) }
    fun fadeOut(on: Boolean) = edit { it.copy(fadeOut = on) }
    fun fadeCuts(on: Boolean) = edit { it.copy(fadeCuts = on) }

    // ---- Text ----

    override fun isShowing(c: Caption): Boolean = c.shownAt(position)

    // Adding a box and typing in it share a key, so one undo takes back both.
    override fun addCaption() {
        val c = Caption(nextId(), "", y = project.captions.freeHeight(0.82f))
        edit("textwords${c.id}") { it.copy(captions = it.captions + c) }
        captionId = c.id
    }

    override fun dropBlanks() {
        if (project.captions.none { it.text.isBlank() }) return
        edit("textwords$captionId") { p -> p.copy(captions = p.captions.filter { it.text.isNotBlank() }) }
        history.settle()
    }

    override fun selectCaption(id: Long) {
        captionId = id
        val c = caption ?: return
        // Jump to where it can be seen.
        if (!c.shownAt(position)) seek(c.from)
    }

    override fun changeCaption(key: String?, change: (Caption) -> Caption) {
        val id = captionId
        edit(key?.let { "text$it$id" }) { p -> p.copy(captions = p.captions.map { if (it.id == id) change(it) else it }) }
    }

    override fun removeCaption() {
        val id = captionId
        edit { p -> p.copy(captions = p.captions.filter { it.id != id }) }
    }

    // ---- Saving ----

    fun suggestedName(): String {
        val base = project.clips.firstOrNull()?.name?.substringBeforeLast('.')?.ifBlank { null } ?: "Video"
        return "$base (edited)"
    }

    /** The settings that would really be used, or null if the video can't fit in the limit. */
    fun spec(cap: SizeCap, side: Int, fps: Int, q: VideoQuality): VideoSpec? {
        val f = project.facts()
        return if (cap.bytes == null) Plan.spec(f, side, fps, q) else Plan.fit(f, side, fps, cap.bytes)
    }

    fun best(cap: SizeCap): VideoSpec? {
        val f = project.facts()
        if (cap.bytes != null) return Plan.best(f, cap.bytes, VideoProbe::canMake)
        val side = sides(f).first()
        return Plan.spec(f, side, rates(f, side).first(), VideoQuality.BEST)
    }

    fun sides(f: SourceFacts = project.facts()): List<Int> {
        val all = Plan.sides(f)
        return all.filter { s -> Plan.size(s, f.aspect).let { VideoProbe.canMake(it.first, it.second, 24) } }.ifEmpty { all }
    }

    fun rates(f: SourceFacts = project.facts(), side: Int): List<Int> {
        val all = Plan.rates(f)
        return all.filter { r -> Plan.size(side, f.aspect).let { VideoProbe.canMake(it.first, it.second, r) } }
            .ifEmpty { all.takeLast(1) }
    }

    fun save(rawName: String, cap: SizeCap, chosen: VideoSpec) {
        val p = project
        if (p.clips.isEmpty()) return
        preview.pause()
        vm.work("Getting ready…") { cancelled ->
            val name = Storage.cleanName(rawName)
            // Room for the soundtrack, the finished video, and the copy that goes in your folder.
            val need = (if (p.hasSound) p.seconds * VideoMix.RATE * 4 else 0.0) + chosen.bytes(p.seconds) * 2.1
            if (need > app.cacheDir.usableSpace) throw AudioException(
                "Not enough free space. This needs about ${fileSize(need.toLong())} " +
                    "while it works. Free some up, or pick a smaller size."
            )
            val sound = if (p.hasSound) {
                vm.newWorkFile("wav").also { mixTo(it, p, vm.progress("Mixing the sound"), cancelled) }
            } else null
            // The video hardware can only do one job at a time on some phones.
            preview.player.stop()
            try {
                val done = make(p, chosen, cap.bytes, sound, cancelled)
                val saved = withContext(Dispatchers.IO) {
                    vm.storage.save(done.file, "$name.mp4", "video/mp4", p.seconds)
                }
                savedAs = p
                vm.finished(
                    SaveResult(
                        listOf(saved.file),
                        if (saved.usedFallback) Storage.defaultLabel(Side.VIDEO) else vm.storage.folderLabel(Side.VIDEO),
                        saved.usedFallback,
                        "${Plan.name(done.spec.shortSide)}  ·  ${done.spec.fps} FPS"
                    )
                )
            } finally {
                sound?.delete()
                if (project === p) preview.load(p, position)
            }
        }
    }

    class Made(val file: File, val spec: VideoSpec)

    /**
     * Makes the video, and when there is a size limit keeps at it until the file is under it:
     * smaller if the encoder overshot, and once more at higher quality if there is room to spare.
     */
    suspend fun make(p: Project, first: VideoSpec, cap: Long?, sound: File?, cancelled: () -> Boolean): Made {
        var spec = first
        var good: Made? = null
        var before: Long? = null // size of the last try at this picture size, if it was too big
        var pass = 1
        try {
            while (true) {
                val label = when {
                    pass == 1 -> "Making your video"
                    good != null -> "Using the space left for more quality"
                    else -> "Getting it under ${cap!! / 1_000_000} MB"
                }
                vm.progress(label)(0f)
                val out = vm.newWorkFile("mp4")
                try {
                    exporter.export(p, spec, sound, out, vm.progress(label), cancelled)
                } catch (e: Throwable) {
                    out.delete()
                    if (good != null && e is AudioException) return good
                    throw e
                }
                val got = out.length()
                Log.i("AVT", "pass $pass: $spec -> $got bytes, limit $cap")
                if (cap == null) return Made(out, spec)

                if (got <= cap) {
                    good?.file?.delete()
                    good = Made(out, spec)
                    val roomy = got < cap * 0.86 && spec.videoBps < spec.ceilingBps * 0.97
                    if (!roomy || pass >= 3) return good
                    val next = Plan.correct(spec, got, cap, p.seconds, 0.95)
                    if (next < spec.videoBps * 1.08) return good
                    spec = spec.copy(videoBps = next)
                } else {
                    out.delete()
                    if (good != null) return good
                    if (pass >= 8) throw AudioException(
                        "This video couldn't be squeezed under ${cap / 1_000_000} MB. Trim it shorter and try again."
                    )
                    val next = Plan.correct(spec, got, cap, p.seconds, 0.93)
                    val f = p.facts()
                    val smaller = Plan.sides(f).firstOrNull { it < spec.shortSide }?.let { Plan.fit(f, it, spec.fps, cap) }
                    // Asked for less and got the same: a busy picture has reached the encoder's
                    // floor at this size, so only a smaller picture will help.
                    val stuck = before.let { it != null && got > it * 0.93 }
                    spec = if (smaller != null && (stuck || next < Plan.cleanBps(spec.width, spec.height, spec.fps) * 0.25)) {
                        before = null
                        smaller
                    } else {
                        before = got
                        spec.copy(videoBps = next)
                    }
                }
                pass++
            }
        } catch (e: Throwable) {
            good?.file?.delete()
            throw e
        }
    }

    /** Mixes the clips' own sound and the attached song into one file as long as the video. */
    suspend fun mixTo(out: File, p: Project, onProgress: (Float) -> Unit, cancelled: () -> Boolean) =
        withContext(Dispatchers.Default) {
            val temp = ArrayList<File>()
            try {
                val sounds = decodeSounds(p, temp, { onProgress(it * 0.6f) }, cancelled)
                val parts = p.clips.mapIndexed { i, c ->
                    val gain = p.gainOf(c)
                    val s = sounds[c.id]
                    val joins = i > 0 && !p.fadeCuts && p.clips[i - 1].runsInto(c)
                    if (s == null) MixPart(null, 0.0, c.end - c.start, c.speed, 0f, joins)
                    else MixPart(s.first, c.start - s.second, c.end - s.second, c.speed, gain, joins)
                }
                WavSink(out, VideoMix.RATE, false).use { sink ->
                    VideoMix.render(
                        parts, p.song?.track(), sink::write, { onProgress(0.6f + it * 0.4f) }, cancelled,
                        cutFade = if (p.fadeCuts) Project.DIP else 0.0
                    )
                    sink.finish()
                }
            } catch (e: Throwable) {
                out.delete()
                throw e
            } finally {
                temp.forEach { it.delete() }
            }
        }

    /** For each clip that is heard: its decoded sound, and what source time that sound starts at. */
    private fun decodeSounds(
        p: Project, temp: MutableList<File>, onProgress: (Float) -> Unit, cancelled: () -> Boolean
    ): Map<Long, Pair<PcmClip, Double>> {
        val heard = p.clips.filter { p.gainOf(it) > 0f }
        // Pieces of the same file that touch or nearly touch are decoded in one go, which is
        // quicker and leaves no seam where a clip was only split.
        val runs = ArrayList<MutableList<Clip>>()
        for ((_, same) in heard.groupBy { it.uri }) {
            var run: MutableList<Clip>? = null
            var reach = 0.0
            for (c in same.sortedBy { it.start }) {
                if (run == null || c.start > reach + 5) {
                    run = mutableListOf()
                    runs += run
                    reach = c.end
                }
                run += c
                reach = max(reach, c.end)
            }
        }
        val out = HashMap<Long, Pair<PcmClip, Double>>()
        runs.forEachIndexed { i, run ->
            val from = run.minOf { it.start }
            val to = run.maxOf { it.end }
            val file = vm.newWorkFile("pcm")
            temp += file
            try {
                val d = decoder.decode(
                    run[0].uri, file, VideoMix.RATE, { onProgress((i + it) / runs.size) }, cancelled,
                    (from * 1e6).toLong(), (to * 1e6).toLong()
                )
                run.forEach { out[it.id] = d.clip to from }
            } catch (e: AudioException) {
                // No sound in this stretch: the picture still matters, so carry on in silence.
                Log.w("AVT", "No sound for ${run[0].name}: ${e.message}")
            }
        }
        return out
    }

    fun close() {
        loading?.cancel()
        thumbs.clear()
        preview.release()
    }
}
