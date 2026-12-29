package com.z3rotheone.avt

import android.content.ContentValues
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
import android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO
import android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT
import android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
import android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION
import android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.z3rotheone.avt.media.SavedFile
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.Plan
import com.z3rotheone.avt.video.Shape
import com.z3rotheone.avt.video.SizeCap
import com.z3rotheone.avt.video.Style
import com.z3rotheone.avt.video.VideoEditor
import com.z3rotheone.avt.video.VideoQuality
import com.z3rotheone.avt.video.VideoSpec
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.regex.Pattern
import kotlin.math.abs

/** Edits real videos, saves them, and measures what came out. */
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val shots = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
    private val keep = File(shots, "files").apply { mkdirs() }
    private val vm get() = rule.activity.vm
    private val ed: VideoEditor get() = vm.editor!!

    private class Facts(val w: Int, val h: Int, val turn: Int, val sec: Double, val frames: Int, val sound: Boolean, val bytes: Long) {
        val fps get() = frames / sec
        override fun toString() = "${w}x$h turn=$turn ${"%.3f".format(sec)}s $frames frames ${"%.2f".format(fps)}fps sound=$sound $bytes bytes"
    }

    @Before
    fun setUp() = rule.runOnUiThread {
        vm.useDefaultFolder()
        vm.storage.videoCap = SizeCap.NONE
    }

    @After
    fun tidy() {
        rule.runOnUiThread { vm.goHome() }
        vm.storage.recent().forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
    }

    private fun shot(name: String, settle: Boolean = true) {
        if (settle) rule.waitForIdle()
        Thread.sleep(900)
        val b = inst.uiAutomation.takeScreenshot()
        File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun ui(block: () -> Unit) {
        rule.runOnUiThread(block)
        rule.waitForIdle()
    }

    private fun open(vararg names: String) {
        ui { vm.offer(asset(names[0])) }
        rule.onNodeWithText(Tool.VIDEO.title).performScrollTo().performClick()
        rule.waitUntil(20_000) { vm.busy == null && vm.editor?.project?.clips?.size == 1 }
        rule.waitForIdle() // the test clock only draws the screen when asked
        if (names.size > 1) {
            ui { ed.add(names.drop(1).map { asset(it) }) }
            rule.waitUntil(20_000) { vm.busy == null && ed.project.clips.size == names.size }
        }
        assertEquals(null, vm.message)
    }

    private fun measure(uri: Uri, bytes: Long): Facts = MediaMetadataRetriever().run {
        setDataSource(context, uri)
        fun n(k: Int) = extractMetadata(k)?.toIntOrNull() ?: 0
        Facts(
            n(METADATA_KEY_VIDEO_WIDTH), n(METADATA_KEY_VIDEO_HEIGHT), n(METADATA_KEY_VIDEO_ROTATION),
            n(METADATA_KEY_DURATION) / 1000.0, n(METADATA_KEY_VIDEO_FRAME_COUNT),
            extractMetadata(METADATA_KEY_HAS_AUDIO) == "yes", bytes
        ).also { release() }
    }

    /** Saves with these settings and returns the finished file, also kept for a closer look later. */
    private fun save(name: String, cap: SizeCap = SizeCap.NONE, spec: VideoSpec = ed.best(cap)!!): Pair<SavedFile, Facts> {
        val t = System.nanoTime()
        ui { ed.save(name, cap, spec) }
        rule.waitUntil(240_000) { vm.busy == null && (vm.result != null || vm.message != null) }
        assertEquals(null, vm.message)
        val f = vm.result!!.files.single()
        val copy = File(keep, f.name)
        context.contentResolver.openInputStream(f.uri)!!.use { i -> copy.outputStream().use { i.copyTo(it) } }
        val m = measure(f.uri, copy.length())
        Log.i("AT", "$name asked $spec")
        Log.i("AT", "$name got $m in ${(System.nanoTime() - t) / 1_000_000} ms, listed ${f.bytes} bytes, note ${vm.result!!.note}")
        assertEquals(copy.length(), f.bytes)
        return f to m
    }

    private fun done() = ui { vm.dismissResult() }

    @Test
    fun opensPlaysAndSavesInStep() {
        open("sync.mp4")
        assertEquals(8.0, ed.project.seconds, 0.05)
        Thread.sleep(1500)
        shot("90-video-open")
        assertPicture("after opening")
        rule.runOnUiThread { ed.togglePlay() }
        Thread.sleep(2500)
        rule.runOnUiThread { ed.tick() }
        Log.i("AT", "after 2.5 s playing=${ed.playing} position=${ed.position}")
        assertTrue("the preview did not play: ${ed.position}", ed.position > 0.7)
        rule.runOnUiThread { ed.togglePlay() }
        rule.waitUntil(5_000) { !ed.playing }
        shot("91-video-paused")
        assertPicture("after playing")
        val (_, m) = save("sync out")
        assertEquals(640, m.w); assertEquals(360, m.h)
        assertEquals(8.0, m.sec, 0.1)
        assertTrue("frames ${m.frames}", m.frames in 236..242)
        assertTrue(m.sound)
        shot("92-video-saved")
    }

    @Test
    fun cutsSpeedsAndReorders() {
        open("sync.mp4")
        ui { ed.seek(2.0) }
        rule.onNodeWithText("Split").performClick()
        ui { ed.seek(5.0) }
        rule.onNodeWithText("Split").performClick()
        rule.waitForIdle()
        assertEquals(3, ed.project.clips.size)
        ui { ed.seek(3.0) }
        shot("93-video-split")
        rule.onNodeWithText("Delete").performClick()
        rule.waitForIdle()
        assertEquals(5.0, ed.project.seconds, 0.05)
        ui { ed.undo() }
        assertEquals(8.0, ed.project.seconds, 0.05)
        ui { ed.redo() }
        assertEquals(5.0, ed.project.seconds, 0.05)
        // second piece twice as fast, then in front
        ui { ed.seek(3.0); ed.changeSpeed(2f) }
        assertEquals(3.5, ed.project.seconds, 0.05)
        ui { ed.move(-1) }
        assertEquals(2f, ed.project.clips[0].speed)
        shot("94-video-moved")
        assertPicture("after moving a clip")
        val (_, m) = save("cut speed reorder")
        assertEquals(3.5, m.sec, 0.1)
        assertTrue("${m.fps}", abs(m.fps - 30) < 1.5)
    }

    @Test
    fun trimsByDraggingTheEnds() {
        open("sync.mp4")
        val line = rule.onNodeWithContentDescription("Timeline. Tap to move the playhead.")
        line.performTouchInput {
            down(Offset(20.dp.toPx(), 30.dp.toPx())); moveBy(Offset(width * 0.1f, 0f)); moveBy(Offset(width * 0.1f, 0f))
        }
        assertTrue(ed.trimming)
        shot("95-video-trimming")
        line.performTouchInput { up() }
        rule.waitForIdle()
        val c = ed.project.clips.single()
        Log.i("AT", "trimmed to ${c.start}..${c.end}")
        assertTrue("start ${c.start}", c.start in 1.2..2.6)
        line.performTouchInput {
            down(Offset(width - 20.dp.toPx(), 30.dp.toPx())); moveBy(Offset(-width * 0.1f, 0f)); moveBy(Offset(-width * 0.05f, 0f)); up()
        }
        rule.waitForIdle()
        val d = ed.project.clips.single()
        assertTrue("end ${d.end}", d.end < 7.6)
        val (_, m) = save("trimmed ends")
        assertEquals(d.seconds, m.sec, 0.1)
    }

    @Test
    fun muteAndAttachAudio() {
        open("sync.mp4")
        rule.onNodeWithText("Sound").performClick()
        rule.onNodeWithText("Mute the video").performClick()
        assertTrue(ed.project.mute)
        val (_, quiet) = save("muted")
        assertTrue("a muted video should have no sound track", !quiet.sound)
        done()
        ui { ed.attach(asset("song.mp3")) }
        rule.waitUntil(20_000) { vm.busy == null && ed.project.song != null }
        shot("96-video-sound")
        rule.runOnUiThread { ed.togglePlay() }
        Thread.sleep(1500)
        rule.runOnUiThread { ed.togglePlay() }
        rule.waitUntil(5_000) { !ed.playing }
        val (_, m) = save("muted with song")
        assertTrue(m.sound)
        assertEquals(8.0, m.sec, 0.1)
        done()
        ui { ed.mute(false); ed.changeSong(null) { it.copy(offset = 17.0, volume = 0.5f) } }
        val (_, both) = save("both sounds loop")
        assertEquals(8.0, both.sec, 0.1)
    }

    @Test
    fun photosTallVideosShapesLooksAndText() {
        open("photo.jpg", "tall.mp4", "sync.mp4")
        val (photo, tall) = ed.project.clips
        Log.i("AT", "photo ${photo.width}x${photo.height}, tall ${tall.width}x${tall.height} ${tall.fps}fps")
        assertTrue(photo.height > photo.width)
        assertEquals(720, tall.width); assertEquals(1280, tall.height)
        assertEquals(60f, tall.fps, 1f)
        assertEquals(listOf(60, 30, 24), Plan.rates(ed.project.facts()))
        shot("97-video-photo")
        ui { ed.trim(photo.id, 0.0, 1.5, startMoved = true) }
        rule.onNodeWithText("Shape").performClick()
        rule.onNodeWithText("9:16").performClick()
        rule.onNodeWithText("Fill the frame").performClick()
        ui { ed.seek(7.2) }
        shot("98-video-shape")
        assertPicture("after a photo and a tall video")
        rule.onNodeWithText("Look").performClick()
        rule.onNodeWithText("Warm").performClick()
        ui { ed.changeLook("b", ed.project.look.copy(brightness = 0.2f)); ed.fadeIn(true); ed.fadeOut(true); ed.fadeCuts(true) }
        rule.onNodeWithText("Text").performClick()
        rule.onNodeWithText("Add text").performClick()
        ui { ed.changeCaption("words") { it.copy(text = "Hello from AVT") } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Hello from AVT").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("Video preview").performTouchInput {
            down(Offset(centerX, height * 0.82f)); moveBy(Offset(0f, -height * 0.15f)); moveBy(Offset(0f, -height * 0.15f)); up()
        }
        rule.waitForIdle()
        Log.i("AT", "caption at ${ed.caption!!.x}, ${ed.caption!!.y}")
        assertTrue("caption did not move: ${ed.caption!!.y}", ed.caption!!.y < 0.65f)
        ui { ed.seek(7.2) }
        Thread.sleep(800)
        shot("99-video-text")
        val f = ed.project.facts()
        val (saved, m) = save("photo tall text", spec = Plan.spec(f, 360, 30, VideoQuality.GOOD))
        assertEquals(1.5 + 4 + 8, m.sec, 0.15)
        val shown = if (m.turn % 180 == 0) m.w to m.h else m.h to m.w
        assertEquals(360 to 640, shown)
        assertTrue("${m.fps}", abs(m.fps - 30) < 1.5)
        MediaMetadataRetriever().run {
            setDataSource(context, saved.uri)
            for (t in listOf(0.05, 0.75, 3.0, 7.2, 13.4)) getFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)?.let { b ->
                File(shots, "frame-$t.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            release()
        }
    }

    /** The promise that matters: under the limit, and not wastefully far under it. */
    @Test
    fun squeezesUnderALimit() {
        open("busy.mp4")
        val f = ed.project.facts()
        for (cap in listOf(400_000L, 1_000_000L, 2_500_000L)) {
            val spec = Plan.best(f, cap)!!
            val made = runBlocking {
                withContext(Dispatchers.Main) {
                    val sound = vm.newWorkFile("wav").also { ed.mixTo(it, ed.project, {}, { false }) }
                    ed.make(ed.project, spec, cap, sound) { false }
                }
            }
            val got = made.file.length()
            made.file.copyTo(File(keep, "cap $cap.mp4"), true)
            Log.i("AT", "limit $cap: first plan $spec, final ${made.spec} -> $got bytes = ${got * 100 / cap}%")
            assertTrue("$got is over $cap", got <= cap)
            val best = made.spec.videoBps >= made.spec.ceilingBps * 0.97
            assertTrue("only ${got * 100 / cap}% of the limit used", got > cap * 0.7 || best)
        }
    }

    /** The way people really start: tap the tool, pick from the phone's gallery. */
    @Test
    fun picksFromTheGallery() {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "gallery clip.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Test")
        }
        val r = context.contentResolver
        val item = r.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        inst.context.assets.open("tall.mp4").use { i -> r.openOutputStream(item)!!.use { i.copyTo(it) } }
        try {
            Thread.sleep(1500)
            rule.onNodeWithText(Tool.VIDEO.title).performScrollTo().performClick()
            val device = UiDevice.getInstance(inst)
            val pick = device.wait(Until.findObject(By.descContains("ideo taken")), 15_000)
            Thread.sleep(1000)
            raw("106-gallery")
            assertNotNull("no video in the gallery picker", pick)
            pick.click()
            Thread.sleep(1500)
            raw("107-gallery-picked")
            val add = device.wait(Until.findObject(By.text(Pattern.compile("(?i)(add|done).*"))), 5_000)
            assertNotNull("no Add button in the gallery picker", add)
            add.click()
            rule.waitUntil(20_000) { vm.busy == null && vm.editor?.project?.clips?.size == 1 }
            Log.i("AT", "from the gallery: ${ed.project.clips}")
            assertEquals(null, vm.message)
            assertEquals(4.0, ed.project.seconds, 0.1)
            rule.waitForIdle()
            Thread.sleep(1500)
            shot("108-gallery-open")
            assertPicture("from the gallery")
            val (_, m) = save("from gallery", SizeCap.MB10)
            assertTrue(m.bytes <= 10_000_000)
        } finally {
            r.delete(item, null, null)
        }
    }

    private fun raw(name: String) {
        val b = inst.uiAutomation.takeScreenshot()
        File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The preview has to show a picture, not a black box. Reads the colours back off the screen. */
    private fun assertPicture(where: String) {
        val b = inst.uiAutomation.takeScreenshot()
        val box = rule.onNodeWithContentDescription("Video preview").fetchSemanticsNode().boundsInWindow
        var lit = 0
        for (i in 1..9) for (j in 1..9) {
            val p = b.getPixel((box.left + box.width * i / 10).toInt(), (box.top + box.height * j / 10).toInt())
            if (android.graphics.Color.red(p) + android.graphics.Color.green(p) + android.graphics.Color.blue(p) > 120) lit++
        }
        Log.i("AT", "$where: $lit of 81 spots lit")
        assertTrue("$where: the preview is black", lit > 40)
    }

    @Test
    fun saveSheetChoices() {
        open("tall.mp4")
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Unlimited").fetchSemanticsNodes().isNotEmpty() }
        shot("100-video-save")
        rule.onNodeWithText("10 MB").performClick()
        rule.waitForIdle()
        assertEquals(SizeCap.MB10, vm.storage.videoCap)
        rule.onNodeWithText("Under 10 MB").assertExists()
        shot("101-video-save-10mb")
        rule.onNodeWithText("480p").performClick()
        rule.onNodeWithText("30").performClick()
        rule.waitForIdle()
        shot("102-video-save-custom")
        rule.onNodeWithText("Save video").performScrollTo().performClick()
        rule.waitUntil(120_000) { vm.busy == null && (vm.result != null || vm.message != null) }
        assertEquals(null, vm.message)
        val r = vm.result!!
        val m = measure(r.files.single().uri, r.files.single().bytes)
        Log.i("AT", "from the sheet: $m, ${r.note}, ${r.folder}")
        val shown = if (m.turn % 180 == 0) m.w to m.h else m.h to m.w
        assertEquals(480 to 854, shown)
        assertTrue(m.bytes <= 10_000_000)
        assertEquals("Movies/AVT", r.folder)
        assertTrue("${m.fps}", abs(m.fps - 30) < 1.5)
        shot("103-video-result")
    }

    @Test
    fun askBeforeLosingEdits() {
        open("sync.mp4")
        ui { ed.changeLook(null, Look(Style.MONO)) }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Leave without saving?").assertExists()
        rule.onNodeWithText("Keep editing").performClick()
        assertNotNull(vm.editor)
        ui { ed.changeShape(Shape.SQUARE); ed.pause() }
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Leave").performClick()
        rule.waitUntil(5_000) { vm.tool == null }
        assertEquals(null, vm.editor)
    }

    @Test
    fun notAVideo() {
        ui { vm.offer(asset("song.mp3")) }
        rule.onNodeWithText(Tool.VIDEO.title).performScrollTo().performClick()
        rule.waitUntil(10_000) { vm.message != null }
        assertEquals("There's no video in this file.", vm.message)
        shot("104-video-empty")
        ui { vm.message = null }
        shot("105-video-empty")
    }
}
