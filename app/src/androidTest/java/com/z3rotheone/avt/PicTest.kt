package com.z3rotheone.avt

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.z3rotheone.avt.media.SavedFile
import com.z3rotheone.avt.pics.PicEditor
import com.z3rotheone.avt.pics.PicFormat
import com.z3rotheone.avt.pics.PicSize
import com.z3rotheone.avt.ui.ShareTo
import com.z3rotheone.avt.video.CaptionStyle
import com.z3rotheone.avt.video.Crop
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.Style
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

/** Edits real pictures, saves them, and compares what came out with the same edit done by hand. */
@RunWith(AndroidJUnit4::class)
class PicTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val shots = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
    private val vm get() = rule.activity.vm
    private val ed: PicEditor get() = vm.pics!!

    @Before
    fun setUp() = rule.runOnUiThread { vm.useDefaultFolder() }

    @After
    fun tidy() {
        rule.runOnUiThread { vm.goHome() }
        vm.storage.recent().forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
    }

    private fun ui(block: () -> Unit) {
        rule.runOnUiThread(block)
        rule.waitForIdle()
    }

    private fun shot(name: String): Bitmap {
        rule.waitForIdle()
        Thread.sleep(800)
        val b = inst.uiAutomation.takeScreenshot()
        File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return b
    }

    private fun open(uri: Uri) {
        ui { vm.offer(uri) }
        rule.waitUntil(30_000) { vm.busy == null && vm.pics?.photo != null }
        rule.waitForIdle()
        assertEquals(null, vm.message)
    }

    private fun tool(name: String) {
        rule.onNodeWithText(name).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun decode(uri: Uri): Bitmap = ImageDecoder.decodeBitmap(
        if (uri.scheme == "file") ImageDecoder.createSource(File(uri.path!!))
        else ImageDecoder.createSource(context.contentResolver, uri)
    ) { d, _, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }

    private fun wait(): SavedFile {
        rule.waitUntil(90_000) { vm.busy == null && (vm.result != null || vm.message != null) }
        assertEquals(null, vm.message)
        return vm.result!!.files.single()
    }

    private fun save(name: String, format: PicFormat, size: PicSize = PicSize.FULL): Pair<SavedFile, Bitmap> {
        ui { ed.save(name, format, size) }
        val f = wait()
        return f to decode(f.uri)
    }

    /** The same edit, done the plain way. */
    private fun byHand(source: Bitmap): Bitmap {
        val e = ed.pic
        val x = (e.crop.left * source.width).toInt()
        val y = (e.crop.top * source.height).toInt()
        val w = (e.crop.width * source.width).toInt().coerceAtMost(source.width - x)
        val h = (e.crop.height * source.height).toInt().coerceAtMost(source.height - y)
        val m = Matrix().apply { if (e.flip) postScale(-1f, 1f); postRotate(90f * e.turns) }
        val b = Bitmap.createBitmap(source, x, y, w, h, m, true)
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, 0f, 0f, Paint().apply { colorFilter = ColorMatrixColorFilter(e.look.forCanvas()) })
        return out
    }

    private fun difference(a: Bitmap, b: Bitmap, n: Int = 32): Double {
        val p = Bitmap.createScaledBitmap(a, n, n, true)
        val q = Bitmap.createScaledBitmap(b, n, n, true)
        var sum = 0L
        for (x in 0 until n) for (y in 0 until n) {
            val i = p.getPixel(x, y)
            val j = q.getPixel(x, y)
            for (s in intArrayOf(0, 8, 16)) sum += abs((i shr s and 255) - (j shr s and 255))
        }
        return sum / (n.toDouble() * n * 3)
    }

    /** What the picture looks like on screen right now. */
    private fun onScreen(b: Bitmap): Bitmap {
        val r = rule.onNodeWithContentDescription("Picture").fetchSemanticsNode().boundsInWindow
        return Bitmap.createBitmap(b, r.left.toInt() + 1, r.top.toInt() + 1, r.width.toInt() - 2, r.height.toInt() - 2)
            .copy(Bitmap.Config.ARGB_8888, false)
    }

    @Test
    fun cropTurnFlipAndFilter() {
        val uri = asset("photo.jpg")
        open(uri)
        val source = decode(uri)
        Log.i("AT", "photo ${ed.photo!!.width}x${ed.photo!!.height}, on screen from ${ed.photo!!.small.width}x${ed.photo!!.small.height}")
        assertEquals(source.width, ed.photo!!.width); assertEquals(source.height, ed.photo!!.height)
        val plain = shot("130-pics-open")
        assertTrue("just opened: ${difference(source, onScreen(plain))}", difference(source, onScreen(plain)) < 6)

        tool("Crop")
        shot("131-pics-crop")
        rule.onNodeWithText("4:3").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Crop box. Drag the corners.").performTouchInput {
            down(center); repeat(5) { moveBy(Offset(0f, -height * 0.03f)) }; up()
        }
        shot("132-pics-crop-moved")
        rule.onNodeWithContentDescription("Apply crop").performClick()
        rule.waitForIdle()
        Log.i("AT", "crop ${ed.pic.crop}")
        assertTrue("${ed.pic.crop}", ed.pic.crop.centerY < 0.47f && ed.pic.crop.width > 0.99f)
        tool("Rotate")
        tool("Flip")
        tool("Filter")
        rule.onNodeWithText("Vivid").performClick()
        val screen = shot("133-pics-filter")
        val want = byHand(source)
        val seen = difference(want, onScreen(screen))
        rule.onNodeWithContentDescription("Done").performClick()
        tool("Adjust")
        shot("134-pics-adjust")
        rule.onNodeWithContentDescription("Done").performClick()

        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Save picture").fetchSemanticsNodes().isNotEmpty() }
        shot("135-pics-save")
        rule.onNodeWithText("Save picture").performScrollTo().performClick()
        val f = wait()
        val got = decode(f.uri)
        val off = difference(want, got)
        Log.i("AT", "saved ${f.name} ${got.width}x${got.height} ${f.bytes} bytes in ${vm.result!!.folder}, off by $seen on screen, $off in the file")
        assertEquals("photo (edited).jpg", f.name)
        assertEquals("Pictures/AVT", vm.result!!.folder)
        assertTrue(abs(got.width - want.width) <= 1 && abs(got.height - want.height) <= 1)
        assertTrue("on screen: $seen", seen < 6)
        assertTrue("in the file: $off", off < 4)
        shot("136-pics-saved")
        rule.onNodeWithText("Discord").assertExists()

        // Straight into a text message.
        val sms = ShareTo.TEXT.app(context)
        rule.onNodeWithText("Text message").performClick()
        val device = UiDevice.getInstance(inst)
        val opened = device.wait(Until.hasObject(By.pkg(sms!!)), 10_000)
        Thread.sleep(2500)
        inst.uiAutomation.takeScreenshot().let { b ->
            File(shots, "137-pics-text-message.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        device.pressHome()
        assertTrue("$sms did not open", opened)
    }

    @Test
    fun wordsLandWhereYouPutThem() {
        open(asset("photo.jpg"))
        tool("Text")
        assertEquals("", ed.caption!!.text)
        Thread.sleep(1200)
        shot("138-pics-typing")
        rule.onNodeWithContentDescription("Words").performTextInput("Look at this")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Picture").performTouchInput {
            down(center); repeat(6) { moveBy(Offset(0f, -height * 0.06f)) }; up()
        }
        rule.waitForIdle()
        val c = ed.caption!!
        Log.i("AT", "words at ${c.x}, ${c.y}")
        assertTrue("${c.y}", c.y in 0.1f..0.25f)
        rule.onNodeWithContentDescription("Text color 6").performScrollTo().performClick()
        shot("139-pics-text")
        rule.onNodeWithContentDescription("Done").performClick()
        val screen = onScreen(shot("140-pics-text-done"))
        val (f, got) = save("words", PicFormat.PNG)
        assertTrue(f.name.endsWith(".png"))
        assertEquals(900, max(got.width, got.height))
        // Green letters in the band where they were put, and nowhere else, on screen and in the file.
        fun green(b: Bitmap, from: Float, to: Float): Int {
            var n = 0
            for (y in (b.height * from).toInt() until (b.height * to).toInt() step 2) for (x in 0 until b.width step 2) {
                val p = b.getPixel(x, y)
                if (Color.red(p) < 130 && Color.green(p) > 190 && Color.blue(p) in 90..160) n++
            }
            return n
        }
        val here = green(got, c.y - 0.05f, c.y + 0.05f)
        Log.i("AT", "green in the file $here, elsewhere ${green(got, c.y + 0.08f, 1f)}, on screen ${green(screen, c.y - 0.05f, c.y + 0.05f)}")
        assertTrue("$here", here > 500)
        assertTrue(green(got, c.y + 0.08f, 1f) < here / 20)
        assertTrue("screen and file differ by ${difference(screen, got, 48)}", difference(screen, got, 48) < 6)
        ui { vm.dismissResult() }
        // Leaving now loses nothing, so it shouldn't ask.
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(3_000) { vm.tool == null }
    }

    /** Every style of words, turned, comes out in the picture the way it looks on screen. */
    @Test
    fun turnedWordsMatch() {
        open(asset("photo.jpg"))
        tool("Text")
        rule.onNodeWithContentDescription("Words").performTextInput("On a slant")
        rule.onNodeWithContentDescription("Done typing").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Rotate").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(-30f) }
        rule.waitForIdle()
        assertEquals(-30f, ed.caption!!.angle, 0f)
        shot("147-pics-text-turned")
        for (s in CaptionStyle.entries) {
            ui { ed.changeCaption(null) { it.copy(style = s, size = 0.14f) } }
            rule.onNodeWithContentDescription("Done").performClick()
            val screen = onScreen(shot("148-pics-turned-${s.name.lowercase()}"))
            val (_, got) = save("turned ${s.name}", PicFormat.PNG)
            val off = difference(screen, got, 64)
            Log.i("AT", "$s turned: screen and file differ by $off")
            assertTrue("$s: $off", off < 6)
            ui { vm.dismissResult() }
            tool("Text")
        }
    }

    @Test
    fun seeThroughPicturesStayThatWay() {
        val b = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        Canvas(b).drawCircle(150f, 100f, 80f, Paint().apply { color = Color.RED })
        val file = File(context.filesDir, "in/round.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        open(Uri.fromFile(file))
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Save picture").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Save picture").performScrollTo().performClick()
        val png = decode(wait().uri)
        assertEquals("a PNG should save as a PNG with its clear parts still clear", 0, Color.alpha(png.getPixel(3, 3)))
        assertEquals(Color.RED, png.getPixel(150, 100))
        ui { vm.dismissResult() }
        val (_, jpg) = save("round jpg", PicFormat.JPG)
        val corner = jpg.getPixel(3, 3)
        assertTrue("clear parts of a JPG should turn white, not black", Color.red(corner) > 245 && Color.blue(corner) > 245)
    }

    /** A 48 megapixel photo, the size a phone's main camera takes. */
    @Test
    fun hugePhoto() {
        val file = File(context.filesDir, "in/huge.jpg").apply { parentFile!!.mkdirs() }
        Bitmap.createBitmap(8000, 6000, Bitmap.Config.ARGB_8888).run {
            val c = Canvas(this)
            val p = Paint()
            for (i in 0 until 8) for (j in 0 until 6) {
                p.color = Color.rgb(40 + i * 28, 40 + j * 35, 200 - i * 20)
                c.drawRect(i * 1000f, j * 1000f, i * 1000f + 1000, j * 1000f + 1000, p)
            }
            file.outputStream().use { compress(Bitmap.CompressFormat.JPEG, 90, it) }
            recycle()
        }
        var t = System.nanoTime()
        open(Uri.fromFile(file))
        Log.i("AT", "48 MP: opened in ${(System.nanoTime() - t) / 1_000_000} ms")
        ui { ed.crop(Crop(0.125f, 0f, 1f, 1f)); ed.turn(); ed.changeLook(null, Look(Style.WARM)) }
        t = System.nanoTime()
        ui { ed.save("huge", PicFormat.JPG, PicSize.FULL) }
        val f = wait()
        Log.i("AT", "48 MP: saved ${vm.result!!.note}, ${f.bytes} bytes in ${(System.nanoTime() - t) / 1_000_000} ms")
        val (w, h) = vm.result!!.note!!.split(" x ").map { it.toInt() }
        assertEquals("turned on its side", 6000 / 7000.0, w.toDouble() / h, 0.01)
        ui { vm.dismissResult() }
        rule.onNodeWithText("Save").performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Save picture").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Small").performClick()
        shot("143-pics-save-sizes")
        rule.onNodeWithText("Save picture").performScrollTo().performClick()
        val small = decode(wait().uri)
        Log.i("AT", "48 MP saved small: ${small.width}x${small.height}, ${vm.result!!.files.single().bytes} bytes")
        assertEquals(1080, max(small.width, small.height))
        file.delete()
    }

    /** Home, Pics, Android's gallery, and a picture to edit. */
    @Test
    fun picksFromTheGallery() {
        val r = context.contentResolver
        val item = r.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "gallery picture.jpg")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/Test")
        })!!
        inst.context.assets.open("photo.jpg").use { i -> r.openOutputStream(item)!!.use { i.copyTo(it) } }
        try {
            Thread.sleep(1500)
            rule.onNodeWithText("Pics").performClick()
            val device = UiDevice.getInstance(inst)
            val pick = device.wait(Until.findObject(By.desc(Pattern.compile("(?i).*(photo|image|media).* taken.*"))), 15_000)
            Thread.sleep(800)
            inst.uiAutomation.takeScreenshot().let { b ->
                File(shots, "141-pics-gallery.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            assertNotNull("no picture in the gallery picker", pick)
            pick.click()
            // Some versions want a second tap to confirm.
            device.wait(Until.findObject(By.text(Pattern.compile("(?i)(add|done).*"))), 2_500)?.click()
            rule.waitUntil(20_000) { vm.busy == null && vm.pics?.photo != null }
            assertEquals(null, vm.message)
            shot("142-pics-from-gallery")
        } finally {
            r.delete(item, null, null)
        }
    }

    @Test
    fun undoAndAsking() {
        open(asset("photo.jpg"))
        tool("Rotate")
        tool("Rotate")
        assertEquals(2, ed.pic.turns)
        rule.onNodeWithContentDescription("Undo").performClick()
        assertEquals(1, ed.pic.turns)
        rule.onNodeWithContentDescription("Redo").performClick()
        assertEquals(2, ed.pic.turns)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Leave without saving?").assertExists()
        rule.onNodeWithText("Leave").performClick()
        rule.waitUntil(3_000) { vm.tool == null }
        assertEquals(null, vm.pics)
        ui { vm.offer(asset("broken.mp3")) }
        ui { vm.open(Tool.PICS); vm.load(listOf(asset("broken.mp3"))) }
        rule.waitUntil(10_000) { vm.message != null }
        Log.i("AT", "not a picture: ${vm.message}")
        assertTrue(vm.message!!.startsWith("That picture couldn't be opened"))
    }
}
