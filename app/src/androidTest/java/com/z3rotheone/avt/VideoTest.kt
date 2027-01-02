package com.z3rotheone.avt

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Rect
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.z3rotheone.avt.media.SavedFile
import com.z3rotheone.avt.video.CaptionPainter
import com.z3rotheone.avt.video.Crop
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
import kotlin.math.max
import kotlin.math.roundToInt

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
        if (names[0].endsWith(".mp4")) {
            ui { vm.offer(asset(names[0])) }
            rule.onNodeWithText("Video").performClick()
        } else ui { vm.open(Tool.VIDEO); vm.load(listOf(asset(names[0]))) }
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

    private val line get() = rule.onNodeWithContentDescription("Timeline. Swipe to move, pinch to zoom.")

    /** Taps a tool in the row, wherever it has to scroll to. */
    private fun tool(name: String) {
        rule.onNodeWithText(name).performScrollTo().performClick()
        rule.waitForIdle()
    }

    /** Slide the strip to move, fling it, pinch it, and cut where it lands. */
    @Test
    fun timelineSlidesAndZooms() {
        open("sync.mp4")
        Thread.sleep(1500)
        shot("110-timeline")
        val far = ed.scale
        Log.i("AT", "zoom starts at $far dp for a second")
        line.performTouchInput {
            down(Offset(centerX + 60.dp.toPx(), 50.dp.toPx())); repeat(6) { moveBy(Offset(-20.dp.toPx(), 0f), 40) }
            // Resting before letting go means no fling.
            repeat(4) { moveBy(Offset(0f, 0.5f), 60) }; up()
        }
        rule.waitForIdle()
        val slow = ed.position
        Log.i("AT", "after sliding 120 dp: $slow")
        assertEquals(120 / far.toDouble(), slow, 0.6)
        line.performTouchInput { swipeLeft(centerX + 100.dp.toPx(), centerX - 60.dp.toPx(), 90) }
        rule.waitForIdle()
        Log.i("AT", "after a fling: ${ed.position}")
        assertTrue("the fling should carry on: ${ed.position}", ed.position > slow + 160 / far + 0.3)

        ui { ed.seek(2.6) }
        line.performTouchInput {
            val y = 50.dp.toPx()
            pinch(Offset(centerX - 20, y), Offset(centerX - 420, y), Offset(centerX + 20, y), Offset(centerX + 420, y), 400)
        }
        rule.waitForIdle()
        Log.i("AT", "pinched to ${ed.scale}, playhead ${ed.position}")
        assertTrue("pinching should zoom in: ${ed.scale}", ed.scale > far * 5)
        assertEquals("the spot under the playhead should stay put", 2.6, ed.position, 0.02)
        Thread.sleep(2500)
        shot("111-timeline-zoomed")
        ui { ed.zoomBy(100f, 411f) }
        Thread.sleep(2500)
        shot("112-timeline-frames")
        // This far in, a finger's width is a few hundredths of a second.
        line.performTouchInput {
            down(Offset(centerX + 60.dp.toPx(), 50.dp.toPx())); repeat(10) { moveBy(Offset(-5.dp.toPx(), 0f), 40) }
            repeat(4) { moveBy(Offset(0f, 0.5f), 60) }; up()
        }
        rule.waitForIdle()
        val fine = ed.position - 2.6
        Log.i("AT", "closest zoom ${ed.scale}: 50 dp moved $fine s")
        assertTrue("$fine", fine in 0.02..0.07)
        val at = ed.position
        rule.onNodeWithText("Split").performClick()
        rule.waitForIdle()
        assertEquals(at, ed.project.clips[0].seconds, 0.002)
        // Tap a spot to go there.
        ui { ed.seek(0.0); ed.zoomBy(0.0001f, 411f) }
        Thread.sleep(500)
        shot("113-timeline-far")
        line.performTouchInput { click(Offset(centerX + 50.dp.toPx(), 50.dp.toPx())) }
        rule.waitForIdle()
        Log.i("AT", "tapped 50 dp along at ${ed.scale}: ${ed.position}")
        assertEquals(50.0 / ed.scale, ed.position, 0.15)
        // The very end still shows a picture.
        ui { ed.seek(ed.project.seconds) }
        Thread.sleep(1500)
        shot("114-timeline-end")
        assertPicture("at the very end")
    }

    /**
     * Drags on the strip, starting [from] dp right of the line and going [by] dp, not counting the
     * first bit that only tells a drag from a tap. Rests before letting go, so nothing flings.
     */
    private fun slide(from: Float, by: Float, holding: () -> Unit = {}) {
        line.performTouchInput {
            down(Offset(centerX + from.dp.toPx(), 50.dp.toPx()))
            moveBy(Offset((if (by < 0) -30 else 30).dp.toPx(), 0f), 40)
            repeat(10) { moveBy(Offset((by / 10).dp.toPx(), 0f), 40) }
            repeat(4) { moveBy(Offset(0f, 0.5f), 60) }
        }
        rule.waitForIdle()
        holding()
        line.performTouchInput { up() }
        rule.waitForIdle()
    }

    private fun tapStrip(at: Float) {
        line.performTouchInput { click(Offset(centerX + at.dp.toPx(), 50.dp.toPx())) }
        rule.waitForIdle()
    }

    /** How bright the strip is between two places, in dp from the line. */
    private fun bright(from: Float, to: Float): Double {
        rule.waitForIdle()
        Thread.sleep(900)
        val b = inst.uiAutomation.takeScreenshot().copy(Bitmap.Config.ARGB_8888, false)
        val r = line.fetchSemanticsNode().boundsInWindow
        val d = context.resources.displayMetrics.density
        var sum = 0L
        var n = 0
        for (x in (r.center.x + from * d).toInt() until (r.center.x + to * d).toInt() step 3)
            for (y in (r.top + 32 * d).toInt() until (r.top + 68 * d).toInt() step 3) {
                val p = b.getPixel(x, y)
                sum += (p shr 16 and 255) + (p shr 8 and 255) + (p and 255)
                n++
            }
        return sum / 3.0 / n
    }

    private fun previewNow(): Bitmap {
        Thread.sleep(1000)
        val r = rule.onNodeWithContentDescription("Video preview").fetchSemanticsNode().boundsInWindow
        return Bitmap.createBitmap(
            inst.uiAutomation.takeScreenshot(), r.left.toInt() + 2, r.top.toInt() + 2, r.width.toInt() - 4, r.height.toInt() - 4
        )
    }

    /** How far the preview is from [want] once it has settled. Decoding is slow on the test machine, so it gets a while. */
    private fun settles(want: Bitmap): Double {
        var off = 999.0
        for (i in 1..5) {
            off = difference(want, previewNow())
            // Right once isn't enough, it has to stay right.
            if (off < 14) return max(off, difference(want, previewNow()))
        }
        return off
    }

    private fun sourceFrame(uri: Uri, sec: Double): Bitmap = MediaMetadataRetriever().run {
        setDataSource(context, uri)
        getFrameAtTime((sec * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() }
    }

    private val ends get() = rule.onAllNodesWithText("Drag the white ends").fetchSemanticsNodes().isNotEmpty()

    /** Stopping a little short of a cut lands on it, and a white end let go near the line lands on that. */
    @Test
    fun snapsToCutsAndToTheLine() {
        open("clip.mp4", "sync.mp4")
        Thread.sleep(1500)
        val s = ed.scale
        val (first, second) = ed.project.clips
        assertEquals(6.0, first.seconds, 0.02)
        val cut = first.seconds

        ui { ed.seek(cut - 2) }
        slide(0f, -(2 * s - 6)) { shot("150-snap-cut") }
        Log.i("AT", "at $s dp a second, stopped 6 dp short of $cut: ${ed.position}")
        assertEquals(cut, ed.position, 0.002)
        assertEquals(1, ed.index)
        assertTrue("the next video should be showing", settles(sourceFrame(second.uri, 0.0)) < 14)
        // From there a small move isn't held back.
        slide(0f, 5f)
        Log.i("AT", "5 dp back from the cut: ${ed.position}")
        assertEquals(cut - 5 / s, ed.position, 0.03)
        // Well short of it nothing pulls.
        ui { ed.seek(cut - 2) }
        slide(0f, -(2 * s - 16))
        assertEquals(cut - 16 / s, ed.position, 0.03)

        // With a clip's white ends out, its own end is its last frame, so the ends stay where they are.
        ui { ed.seek(cut - 2) }
        tapStrip(-30f)
        assertTrue(ends)
        // More than once, as the player used to skip on to the next video only now and then.
        val lastFrame = sourceFrame(first.uri, cut - 0.03)
        val offs = List(5) {
            ui { ed.seek(cut - 2) }
            slide(0f, -(2 * s - 6))
            Log.i("AT", "own end: ${ed.position}, clip ${ed.index}")
            assertEquals(0, ed.index)
            assertEquals(cut, ed.position, 0.045)
            assertTrue(ends)
            settles(lastFrame)
        }
        shot("151-snap-own-end")
        Log.i("AT", "last frame differs by $offs")
        assertTrue("its last frame should be showing: $offs", offs.all { it < 14 })

        // The right end of the first video, to the line.
        ui { ed.seek(4.0) }
        slide(2 * s + 8, -(2 * s - 6)) {
            assertTrue(ed.trimming)
            shot("152-snap-end-to-line")
        }
        Log.i("AT", "right end let go 6 dp from the line: ${ed.project.clips[0].end}")
        assertEquals(4.0, ed.project.clips[0].end, 0.001)
        assertEquals(4.0, ed.position, 0.045)
        shot("153-cut-off-between")
        val kept = settles(sourceFrame(first.uri, 3.93))
        Log.i("AT", "after trimming, the last frame kept differs by $kept")
        assertTrue("$kept", kept < 14)
        // And from there it can be moved a little.
        slide(8f, 5f)
        assertEquals(4 + 5 / s, ed.project.clips[0].end.toFloat(), 0.06f)
        ui { ed.undo(); ed.undo() }
        assertEquals(cut, ed.project.clips[0].seconds, 0.001)

        // The left end of the second one.
        ui { ed.seek(cut + 1.5) }
        tapStrip(20f)
        assertTrue(ends)
        slide(-1.5f * s - 8, 1.5f * s - 6)
        Log.i("AT", "left end let go 6 dp from the line: ${ed.project.clips[1].start}")
        assertEquals(1.5, ed.project.clips[1].start, 0.001)
        assertEquals(cut, ed.position, 0.002)
        ui { ed.undo() }

        // Quick swipes that would stop close to the cut stop on it.
        tapStrip(0f)
        val landed = listOf(60, 75, 90, 110, 130, 160, 200, 240).map { ms ->
            ui { ed.seek(1.0) }
            line.performTouchInput { swipeLeft(centerX + 60.dp.toPx(), centerX - 20.dp.toPx(), ms.toLong()) }
            rule.waitForIdle()
            ed.position
        }
        Log.i("AT", "swipes from 1.0 landed at $landed")
        assertTrue("$landed", landed.any { abs(it - cut) < 0.002 })
        assertTrue("none should stop just beside it: $landed", landed.none { abs(it - cut) in 0.01..(20.0 / s) })
    }

    /** Trimming darkens the part that goes and leaves it where it was, ready to be pulled back in. */
    @Test
    fun cutOffPartsStayInSight() {
        open("clip.mp4")
        ui { ed.seek(3.0) }
        Thread.sleep(2500)
        val s = ed.scale
        val before = bright(22f, 120f)
        tool("Trim")
        rule.onNodeWithText("Cut after").performClick()
        rule.waitForIdle()
        assertEquals(3.0, ed.project.seconds, 0.02)
        shot("154-cut-off-end")
        val dark = bright(22f, 120f)
        Log.i("AT", "strip right of the line: $before before, $dark after cutting it off")
        assertEquals("darkened, but there", 0.34, dark / before, 0.07)
        // Pull some of it back.
        slide(9f, 60f) {
            shot("155-pulling-back")
            val back = bright(22f, 50f)
            val rest = bright(85f, 120f)
            Log.i("AT", "while pulling back: $back inside, $rest outside")
            assertTrue("$back", back > before * 0.8)
            assertTrue("$rest", rest < before * 0.5)
        }
        assertEquals(3 + 60 / s, ed.project.seconds.toFloat(), 0.06f)
        // Tapping the dark part brings the white ends out.
        rule.onNodeWithContentDescription("Done").performClick()
        ui { ed.seek(ed.project.seconds) }
        assertTrue(!ends)
        tapStrip(70f)
        assertTrue(ends)
        assertEquals(ed.project.seconds, ed.position, 0.05)

        // The start: the mute button makes way for what was cut off, and comes back.
        ui { ed.seek(1.0) }
        rule.onNodeWithText("Mute clip audio").assertExists()
        slide(-s - 8, s - 6)
        assertEquals(1.0, ed.project.clips.single().start, 0.001)
        shot("156-cut-off-start")
        rule.onNodeWithText("Mute clip audio").assertDoesNotExist()
        assertTrue("the cut-off start should show", bright(-60f, -22f) in before * 0.2..before * 0.5)
        tapStrip(30f)
        assertTrue(!ends)
        rule.onNodeWithText("Mute clip audio").assertExists()
        shot("157-mute-back")
        val (_, m) = save("cut off both ends")
        assertEquals(ed.project.seconds, m.sec, 0.12)
    }

    /** A photo's ends snap too, and a photo can be pulled out longer than it was. */
    @Test
    fun photoEndsSnap() {
        open("photo.jpg")
        Thread.sleep(1200)
        val s = ed.scale
        ui { ed.seek(2.0) }
        tapStrip(-20f)
        assertTrue(ends)
        // This end starts out close to the side of the screen, which mustn't make the strip run off.
        slide(2 * s + 8, -(2 * s - 6)) { shot("158-photo-snap") }
        assertEquals(2.0, ed.project.clips.single().seconds, 0.001)
        slide(8f, 100f) { shot("159-photo-longer") }
        assertEquals(2 + 100 / s, ed.project.clips.single().seconds.toFloat(), 0.06f)
    }

    /** The preview and the saved file both have to be exactly the part inside the crop box. */
    @Test
    fun cropsWhatTheBoxShows() {
        open("sync.mp4")
        ui { ed.seek(2.6) }
        tool("Crop")
        Thread.sleep(700)
        shot("115-crop")
        rule.onNodeWithText("1:1").performScrollTo().performClick()
        rule.waitForIdle()
        shot("116-crop-square")
        rule.onNodeWithText("Free").performScrollTo().performClick()
        val box = rule.onNodeWithContentDescription("Crop box. Drag the corners.")
        // Pull the bottom right corner in, wherever the picture ended up on this screen.
        box.performTouchInput {
            val w = width - 60.dp.toPx()
            val h = w * 9 / 16
            val side = h / w // the square is this wide, as a part of the picture
            down(Offset(centerX + w * side / 2, centerY + h / 2)); repeat(5) { moveBy(Offset(-w * 0.02f, -h * 0.05f)) }; up()
        }
        rule.waitForIdle()
        shot("117-crop-dragged")
        rule.onNodeWithContentDescription("Apply crop").performClick()
        rule.waitForIdle()
        var c = ed.project.clips.single()
        Log.i("AT", "cropped to ${c.crop}")
        assertTrue("${c.crop}", c.crop.left in 0.15f..0.3f && c.crop.right in 0.55f..0.72f && c.crop.bottom in 0.65f..0.85f && c.crop.top < 0.01f)
        matches("crop")
        tool("Rotate")
        matches("crop turned")
        tool("Flip")
        matches("crop turned flipped")
        // Opening it again shows the same box on the turned picture, and leaving it changes nothing.
        val before = ed.project
        tool("Crop")
        shot("118-crop-again")
        rule.onNodeWithContentDescription("Apply crop").performClick()
        rule.waitForIdle()
        c = ed.project.clips.single()
        assertEquals(before.clips.single().crop.left, c.crop.left, 1e-4f)
        assertEquals(before.clips.single().crop.bottom, c.crop.bottom, 1e-4f)
    }

    /** Quick swipes back and forth over several clips, as when looking for a spot in a long project. */
    @Test
    fun flingsAcrossClips() {
        open("sync.mp4", "tall.mp4", "photo.jpg", "busy.mp4")
        ui { ed.seek(0.0) }
        ui { ed.changeFill(true) } // so the tall clip covers the whole frame too
        val before = ed.project
        val total = before.seconds
        var most = 0.0
        repeat(6) {
            line.performTouchInput { swipeLeft(centerX + 150.dp.toPx(), centerX - 110.dp.toPx(), 70) }
            rule.waitForIdle()
            most = maxOf(most, ed.position)
        }
        Log.i("AT", "flung to $most of $total")
        assertTrue("flinging should get to the end: $most of $total", most > total - 0.2)
        repeat(3) {
            line.performTouchInput { swipeRight(centerX - 110.dp.toPx(), centerX + 150.dp.toPx(), 70) }
            rule.waitForIdle()
        }
        Log.i("AT", "and back to ${ed.position}")
        assertTrue("${ed.position}", ed.position < most - 3)
        // Nothing got trimmed or moved, and the player still shows and plays the right thing.
        assertEquals(before, ed.project)
        for (t in listOf(2.6, 9.5, 13.0, 18.0)) {
            ui { ed.seek(t) }
            Thread.sleep(900)
            assertPicture("at $t s, clip ${ed.index + 1}")
        }
        ui { ed.seek(7.0) }
        rule.runOnUiThread { ed.togglePlay() }
        Thread.sleep(3000)
        rule.runOnUiThread { ed.tick(); ed.togglePlay() }
        Log.i("AT", "played over a cut to ${ed.position}, clip ${ed.index + 1}")
        assertTrue("${ed.position}", ed.position > 8.2)
        rule.waitUntil(5_000) { !ed.playing }
        shot("127-after-flings")
        assertEquals(null, vm.message)
    }

    /** Phones store upright video lying down with a note to turn it, and photos often the same. */
    @Test
    fun cropsPhoneVideosAndPhotos() {
        open("turned.mp4")
        val c = ed.project.clips.single()
        assertEquals(360, c.width); assertEquals(640, c.height)
        ui { ed.crop(c.id, Crop(0.1f, 0.2f, 0.75f, 0.62f)) }
        matches("phone video")
        shot("126-crop-phone-video")
        tool("Rotate")
        matches("phone video turned")
        ui { vm.goHome(); vm.open(Tool.VIDEO); vm.load(listOf(asset("photo.jpg"))) }
        rule.waitUntil(20_000) { vm.busy == null && vm.editor?.project?.clips?.size == 1 }
        rule.waitForIdle()
        ui { ed.crop(ed.project.clips.single().id, Crop(0.05f, 0.1f, 0.9f, 0.55f)) }
        matches("photo")
        tool("Flip")
        tool("Rotate")
        matches("photo flipped turned")
    }

    /** Compares the screen and a saved frame with the same part of the original, edited by hand. */
    private fun matches(name: String) {
        val c = ed.project.clips.single()
        val t = 2.6
        ui { ed.seek(t) }
        Thread.sleep(1200)
        val source = if (c.photo) ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(c.uri.path!!))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        } else MediaMetadataRetriever().run {
            setDataSource(context, c.uri)
            getFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() }
        }
        val r = Rect(
            (c.crop.left * source.width).roundToInt(), (c.crop.top * source.height).roundToInt(),
            (c.crop.right * source.width).roundToInt(), (c.crop.bottom * source.height).roundToInt()
        )
        val m = Matrix().apply { if (c.flip) postScale(-1f, 1f); postRotate(90f * c.turns) }
        val want = Bitmap.createBitmap(source, r.left, r.top, r.width(), r.height(), m, true)

        val b = inst.uiAutomation.takeScreenshot()
        val box = rule.onNodeWithContentDescription("Video preview").fetchSemanticsNode().boundsInWindow
        val seen = Bitmap.createBitmap(b, box.left.toInt() + 2, box.top.toInt() + 2, box.width.toInt() - 4, box.height.toInt() - 4)
        assertEquals("$name: shape on screen", want.width.toFloat() / want.height, box.width / box.height, 0.03f)
        val onScreen = difference(want, seen)

        val (f, size) = save(name)
        done()
        val shown = if (size.turn % 180 == 0) size.w to size.h else size.h to size.w
        assertEquals("$name: shape saved", want.width.toFloat() / want.height, shown.first.toFloat() / shown.second, 0.03f)
        val got = MediaMetadataRetriever().run {
            setDataSource(context, f.uri)
            getFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() }
        }
        val inFile = difference(want, got)
        Log.i("AT", "$name: ${want.width}x${want.height}, saved $shown, off by $onScreen on screen and $inFile in the file (of 255)")
        for ((n, p) in listOf("want" to want, "seen" to seen, "got" to got)) {
            File(shots, "match-$name-$n.png").outputStream().use { p.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertTrue("$name on screen is off by $onScreen", onScreen < 14)
        assertTrue("$name in the file is off by $inFile", inFile < 14)
    }

    /** Average difference in colour, compared small so that only the picture counts and not the noise. */
    private fun difference(a: Bitmap, b: Bitmap): Double {
        fun small(x: Bitmap) = Bitmap.createScaledBitmap(x.copy(Bitmap.Config.ARGB_8888, false), 24, 24, true)
        val p = small(a)
        val q = small(b)
        var sum = 0L
        for (x in 0 until 24) for (y in 0 until 24) {
            val i = p.getPixel(x, y)
            val j = q.getPixel(x, y)
            for (s in intArrayOf(0, 8, 16)) sum += abs((i shr s and 255) - (j shr s and 255))
        }
        return sum / (24.0 * 24 * 3)
    }

    /** Add text gives an empty box to type in. Nothing to delete first, and nothing left behind. */
    @Test
    fun textStartsEmpty() {
        open("sync.mp4")
        ui { ed.seek(2.6) }
        tool("Text")
        assertEquals("", ed.caption!!.text)
        rule.onNodeWithText("Your text").assertDoesNotExist()
        Thread.sleep(1200)
        shot("119-text-typing")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        assertEquals("an empty box should not stay", 0, ed.project.captions.size)
        assertTrue("and should leave nothing to undo", !ed.canUndo)

        tool("Text")
        rule.onNodeWithContentDescription("Words").performTextInput("First line")
        Thread.sleep(600)
        shot("120-text-typed")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        shot("121-text-panel")
        assertEquals("First line", ed.project.captions.single().text)
        rule.onNodeWithText("Add text").performClick()
        rule.waitForIdle()
        assertEquals("", ed.caption!!.text)
        rule.onNodeWithContentDescription("Words").performTextInput("Second")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        assertEquals(listOf("First line", "Second"), ed.project.captions.map { it.text })
        assertTrue("the second should not cover the first", abs(ed.project.captions[0].y - ed.project.captions[1].y) > 0.08f)
        shot("122-text-two")
        ui { ed.undo() }
        assertEquals("one undo takes back the box and its words", 1, ed.project.captions.size)
        rule.onNodeWithContentDescription("Done").performClick()
        // Tapping words on the picture opens the text tool on them.
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Video preview").performTouchInput {
            click(Offset(centerX, height * ed.project.captions[0].y))
        }
        rule.waitForIdle()
        rule.onNodeWithText("Change words").assertExists()
    }

    /** Words turned with the slider look the same in the file, and can be tapped where they really are. */
    @Test
    fun turnsWords() {
        open("sync.mp4")
        ui { ed.seek(2.6) }
        tool("Text")
        rule.onNodeWithContentDescription("Words").performTextInput("SIDEWAYS")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        ui { ed.changeCaption(null) { it.copy(y = 0.5f, size = 0.12f) } }
        shot("144-text-sliders")
        fun turn(to: Float) {
            rule.onNodeWithContentDescription("Rotate").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(to) }
            rule.waitForIdle()
        }
        // Whole degrees, and close to level or halfway snaps to it.
        turn(20.4f); assertEquals(20f, ed.caption!!.angle, 0f)
        shot("145-text-turned")
        turn(1.8f); assertEquals(0f, ed.caption!!.angle, 0f)
        turn(-43.5f); assertEquals(-45f, ed.caption!!.angle, 0f)
        // By hand.
        rule.onNodeWithContentDescription("Rotate").performTouchInput { swipeRight(centerX - 60, centerX + 120, 300) }
        rule.waitForIdle()
        Log.i("AT", "slid to ${ed.caption!!.angle} degrees")
        assertTrue("${ed.caption!!.angle}", ed.caption!!.angle > 20f)
        turn(90f)
        assertEquals(90f, ed.caption!!.angle, 0f)
        // Undo takes all of the turning back at once, and nothing else.
        rule.onNodeWithContentDescription("Undo").performClick()
        rule.waitForIdle()
        assertEquals(0f, ed.caption!!.angle, 0f)
        assertEquals(0.12f, ed.caption!!.size, 0f)
        rule.onNodeWithContentDescription("Redo").performClick()
        rule.waitForIdle()
        assertEquals(90f, ed.caption!!.angle, 0f)
        shot("146-text-upright")
        val c = ed.caption!!
        val box = rule.onNodeWithContentDescription("Video preview").fetchSemanticsNode().size
        val long = CaptionPainter.bounds(c, box.width.toFloat(), box.height.toFloat()).width()
        fun hit(dx: Float, dy: Float) =
            CaptionPainter.hit(c, box.width / 2f + dx, box.height / 2f + dy, box.width.toFloat(), box.height.toFloat())
        assertTrue("the end of the words, now above the middle", hit(0f, -long * 0.4f) && hit(0f, long * 0.4f))
        assertTrue("where the end was before turning", !hit(long * 0.4f, 0f) && !hit(-long * 0.4f, 0f))
        rule.onNodeWithContentDescription("Done").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Change words").assertDoesNotExist()
        rule.onNodeWithContentDescription("Video preview").performTouchInput { click(Offset(centerX, centerY - long * 0.4f)) }
        rule.waitForIdle()
        rule.onNodeWithText("Change words").assertExists()
        rule.onNodeWithContentDescription("Done").performClick()
        rule.waitForIdle()

        Thread.sleep(800)
        val r = rule.onNodeWithContentDescription("Video preview").fetchSemanticsNode().boundsInWindow
        val seen = Bitmap.createBitmap(
            inst.uiAutomation.takeScreenshot(), r.left.toInt() + 2, r.top.toInt() + 2, r.width.toInt() - 4, r.height.toInt() - 4
        )
        val (f, _) = save("turned words")
        fun frame(uri: Uri) = MediaMetadataRetriever().run {
            setDataSource(context, uri)
            getFrameAtTime(2_600_000, MediaMetadataRetriever.OPTION_CLOSEST)!!.also { release() }.copy(Bitmap.Config.ARGB_8888, false)
        }
        val got = frame(f.uri)
        val plain = frame(ed.project.clips.single().uri)
        val off = difference(seen, got)
        // The part of the picture that changed is where the words are: tall and narrow, in the middle.
        var x0 = got.width; var x1 = 0; var y0 = got.height; var y1 = 0
        for (y in 0 until got.height) for (x in 0 until got.width) {
            val i = got.getPixel(x, y)
            val j = plain.getPixel(x, y)
            val d = intArrayOf(0, 8, 16).sumOf { s -> abs((i shr s and 255) - (j shr s and 255)) }
            if (d > 330) { x0 = minOf(x0, x); x1 = maxOf(x1, x); y0 = minOf(y0, y); y1 = maxOf(y1, y) }
        }
        Log.i("AT", "turned words cover $x0..$x1 by $y0..$y1 of ${got.width}x${got.height}, screen and file differ by $off")
        assertTrue("screen and file differ by $off", off < 14)
        assertTrue("not standing up", y1 - y0 > (x1 - x0) * 2)
        assertEquals(got.width / 2f, (x0 + x1) / 2f, 12f)
        assertEquals(got.height / 2f, (y0 + y1) / 2f, 12f)
    }

    /** Opens every tool once, for a look at each panel. */
    @Test
    fun everyPanel() {
        open("sync.mp4", "tall.mp4", "photo.jpg")
        ui { ed.seek(2.6); ed.split() }
        ui { ed.seek(1.3) }
        var n = 125
        for (t in listOf("Trim", "Speed", "Fade", "Canvas", "Music", "Volume", "Filter", "Adjust")) {
            tool(t)
            shot("${n++}-panel-${t.lowercase()}")
            rule.onNodeWithContentDescription("Done").performClick()
            rule.waitForIdle()
        }
        rule.onNodeWithText("Later").performScrollTo()
        shot("133-tools-end")
        val order = ed.project.clips.map { it.id }
        tool("Later")
        assertEquals(listOf(order[1], order[0], order[2], order[3]), ed.project.clips.map { it.id })
        tool("Copy")
        assertEquals(5, ed.project.clips.size)
        // The photo at the end has a length instead of a speed.
        ui { ed.seek(ed.project.seconds - 1) }
        tool("Trim")
        rule.onNodeWithText("Show for").assertExists()
        shot("134-panel-photo")
        assertTrue(ed.current!!.photo)
    }

    @Test
    fun fullScreen() {
        open("sync.mp4")
        ui { ed.seek(2.6) }
        rule.onNodeWithContentDescription("Full screen").performClick()
        rule.waitForIdle()
        Thread.sleep(2500)
        shot("123-full-screen")
        assertPicture("full screen")
        rule.onNodeWithContentDescription("Leave full screen").performClick()
        rule.waitForIdle()
        Thread.sleep(2000)
        shot("124-full-screen-left")
        assertPicture("after full screen")
        rule.onNodeWithText("Split").assertExists()
    }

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
        rule.onNodeWithText("Delete").performScrollTo().performClick()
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
        // At the start of the video its left end sits under the playhead, in the middle.
        val y = 50.dp
        // Until a clip is tapped there is nothing to grab, so a swipe that starts there is only a swipe.
        line.performTouchInput {
            down(Offset(centerX - 8.dp.toPx(), y.toPx())); repeat(4) { moveBy(Offset(-width * 0.05f, 0f), 40) }
            repeat(4) { moveBy(Offset(0f, 0.5f), 60) }; up()
        }
        rule.waitForIdle()
        assertEquals(8.0, ed.project.seconds, 0.05)
        assertTrue("the swipe should have moved the video", ed.position > 0.8)
        ui { ed.seek(0.0) }
        line.performTouchInput { click(Offset(centerX + 70.dp.toPx(), y.toPx())) }
        rule.waitForIdle()
        assertEquals("tapping the clip you are on shouldn't move you", 0.0, ed.position, 0.01)
        rule.onNodeWithText("Drag the white ends").assertExists()
        line.performTouchInput {
            down(Offset(centerX - 8.dp.toPx(), y.toPx())); repeat(5) { moveBy(Offset(width * 0.05f, 0f)) }
        }
        assertTrue(ed.trimming)
        shot("95-video-trimming")
        line.performTouchInput { up() }
        rule.waitForIdle()
        val c = ed.project.clips.single()
        Log.i("AT", "trimmed to ${c.start}..${c.end}")
        assertTrue("start ${c.start}", c.start in 1.2..2.2)
        assertEquals("the new start should be under the playhead", 0.0, ed.position, 0.05)
        ui { ed.seek(ed.project.seconds) }
        line.performTouchInput {
            down(Offset(centerX + 8.dp.toPx(), y.toPx())); repeat(5) { moveBy(Offset(-width * 0.05f, 0f)) }; up()
        }
        rule.waitForIdle()
        val d = ed.project.clips.single()
        assertTrue("end ${d.end}", d.end in 5.8..7.0)
        val (_, m) = save("trimmed ends")
        assertEquals(d.seconds, m.sec, 0.1)
    }

    @Test
    fun muteAndAttachAudio() {
        open("sync.mp4")
        rule.onNodeWithText("Mute clip audio").performClick()
        assertTrue(ed.project.mute)
        rule.onNodeWithText("Unmute clip audio").performClick()
        assertTrue(!ed.project.mute)
        tool("Volume")
        rule.onNodeWithText("Mute the video").performClick()
        assertTrue(ed.project.mute)
        shot("96-video-volume")
        rule.onNodeWithContentDescription("Done").performClick()
        val (_, quiet) = save("muted")
        assertTrue("a muted video should have no sound track", !quiet.sound)
        done()
        ui { ed.attach(asset("song.mp3")) }
        rule.waitUntil(20_000) { vm.busy == null && ed.project.song != null }
        tool("Music")
        shot("96-video-music")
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
        tool("Canvas")
        rule.onNodeWithText("9:16").performScrollTo().performClick()
        rule.onNodeWithText("Fill the frame").performClick()
        ui { ed.seek(7.2) }
        shot("98-video-shape")
        assertPicture("after a photo and a tall video")
        rule.onNodeWithContentDescription("Done").performClick()
        tool("Filter")
        rule.onNodeWithText("Warm").performScrollTo().performClick()
        shot("98-video-filter")
        rule.onNodeWithContentDescription("Done").performClick()
        tool("Adjust")
        shot("98-video-adjust")
        rule.onNodeWithContentDescription("Done").performClick()
        ui { ed.changeLook("b", ed.project.look.copy(brightness = 0.2f)); ed.fadeIn(true); ed.fadeOut(true); ed.fadeCuts(true) }
        tool("Text")
        rule.onNodeWithContentDescription("Words").performTextInput("Hello from AVT")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        assertEquals("Hello from AVT", ed.caption!!.text)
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
            rule.onNodeWithText("Video").performClick()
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
        ui { vm.open(Tool.VIDEO); vm.load(listOf(asset("song.mp3"))) }
        rule.waitUntil(10_000) { vm.message != null }
        assertEquals("There's no video in this file.", vm.message)
        shot("104-video-empty")
        ui { vm.message = null }
        shot("105-video-empty")
    }
}
