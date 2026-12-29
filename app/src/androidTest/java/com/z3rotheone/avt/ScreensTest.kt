package com.z3rotheone.avt

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.z3rotheone.avt.dsp.FloatBuf
import com.z3rotheone.avt.media.AudioDecoder
import com.z3rotheone.avt.media.WavSink
import com.z3rotheone.avt.ui.ShareTo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Walks through every tool the way a person would, checks the saved file, and takes pictures. */
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context = inst.targetContext
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.getExternalFilesDir(null), "shots").apply { mkdirs() }
    private val vm get() = rule.activity.vm

    @Before
    fun setUp() = rule.runOnUiThread { vm.useDefaultFolder() }

    @After
    fun tidy() {
        rule.runOnUiThread { vm.goHome() }
        vm.storage.recent().forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(700)
        val b = inst.uiAutomation.takeScreenshot()
        File(shots, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun openWith(tool: Tool, uri: Uri) {
        rule.runOnUiThread { vm.offer(uri) }
        rule.waitForIdle()
        // A video waits on the home screen, because it could go either way.
        if (vm.page == Page.HOME) tap("Audio")
        rule.onNodeWithText(tool.title).performScrollTo().performClick()
        idle()
        rule.waitUntil(20_000) { vm.file != null || vm.mergeFiles.isNotEmpty() }
    }

    private fun idle() = rule.waitUntil(60_000) { vm.busy == null }

    private fun tap(text: String) = rule.onNodeWithText(text).performClick()
    private fun reach(text: String) = rule.onNodeWithText(text).performScrollTo()

    /** Presses Save, then Save again on the sheet, and returns how long each new file really is. */
    private fun save(label: String = "Save", shotName: String? = null): List<Double> {
        rule.onNodeWithText(label).assertIsEnabled().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("File name").fetchSemanticsNodes().isNotEmpty() }
        if (shotName != null) shot(shotName)
        rule.onAllNodesWithText("Save").run { get(fetchSemanticsNodes().lastIndex) }.performScrollTo().performClick()
        rule.waitUntil(60_000) { vm.result != null || vm.message != null }
        assertEquals(null, vm.message)
        val files = vm.result!!.files
        val decoder = AudioDecoder(context)
        val lengths = files.mapIndexed { i, f ->
            val c = decoder.decode(f.uri, File(context.cacheDir, "check$i.pcm")).clip
            Log.i("AT", "saved ${f.name} really=${c.seconds} listed=${f.seconds} bytes=${f.bytes}")
            assertEquals("length shown for ${f.name}", c.seconds, f.seconds, 0.06)
            c.seconds
        }
        return lengths
    }

    private fun checkPlayback() {
        // Straight to the model: the test clock never settles while the playhead is moving.
        rule.runOnUiThread { vm.togglePlay() }
        Thread.sleep(1500)
        rule.runOnUiThread { vm.syncPosition() }
        Log.i("AT", "after 1.5 s playing=${vm.playing} position=${vm.position}")
        assertTrue("playhead did not move: ${vm.position}", vm.position > 0.4)
        rule.runOnUiThread { vm.togglePlay() }
        rule.waitUntil(3_000) { !vm.playing }
        rule.onNodeWithContentDescription("Play").assertExists()
    }

    @Test
    fun home() {
        for (s in Side.entries) rule.onNodeWithText(s.label).assertExists()
        rule.onNodeWithContentDescription("AVT").assertExists()
        shot("01-home")
        tap("Audio")
        for (t in Tool.entries) if (t.side == Side.AUDIO) rule.onNodeWithText(t.title).assertExists()
        shot("02-audio")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitForIdle()
        assertEquals(Page.HOME, vm.page)
        tap("Saved files")
        shot("03-saved-files")
        device.pressBack()
        rule.waitUntil(3_000) { vm.page == Page.HOME }
        // A sound goes straight to the audio tools, a video asks which side, a picture opens.
        rule.runOnUiThread { vm.offer(asset("song.mp3")) }
        rule.onNodeWithText("Pick a tool to use on it").assertExists()
        shot("04-shared-song")
        rule.runOnUiThread { vm.offer(asset("clip.mp4")) }
        rule.onNodeWithText("clip.mp4").assertExists()
        shot("05-shared-video")
        rule.runOnUiThread { vm.offer(asset("photo.jpg")) }
        rule.waitUntil(10_000) { vm.pics?.photo != null }
        assertEquals(Tool.PICS, vm.tool)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(3_000) { vm.tool == null }
        assertEquals(Page.HOME, vm.page)
        assertEquals(null, vm.incoming)
    }

    @Test
    fun backGoesToWhereYouCameFrom() {
        openWith(Tool.TRIM, asset("low.wav"))
        rule.onNodeWithContentDescription("Back").performClick()
        rule.waitUntil(3_000) { vm.tool == null }
        assertEquals(Page.AUDIO, vm.page)
        rule.waitForIdle() // the test clock only draws the new page when asked
        device.pressBack()
        rule.waitUntil(3_000) { vm.page == Page.HOME }
    }

    @Test
    fun trim() {
        openWith(Tool.TRIM, asset("song.mp3"))
        assertEquals(20.0, vm.trimEnd, 0.1)
        rule.onNodeWithContentDescription("Waveform. Tap to move the playhead.").performTouchInput {
            down(Offset(22.dp.toPx(), centerY)); moveBy(Offset(width * 0.25f, 0f)); up()
        }
        rule.waitForIdle()
        assertTrue("start handle did not move: ${vm.trimStart}", vm.trimStart > 3)
        rule.onNodeWithContentDescription("Waveform. Tap to move the playhead.").performTouchInput {
            down(Offset(width - 22.dp.toPx(), centerY)); moveBy(Offset(-width * 0.2f, 0f)); up()
        }
        rule.waitForIdle()
        assertTrue("end handle did not move: ${vm.trimEnd}", vm.trimEnd < 17)
        rule.onNodeWithContentDescription("Start later").performClick()
        checkPlayback()
        assertTrue(vm.position >= vm.trimStart)
        val wave = rule.onNodeWithContentDescription("Waveform. Tap to move the playhead.")
        wave.performTouchInput {
            pinch(Offset(centerX - 40, centerY), Offset(centerX - 300, centerY), Offset(centerX + 40, centerY), Offset(centerX + 300, centerY))
        }
        shot("09-trim-zoomed")
        repeat(4) { rule.onNodeWithContentDescription("Zoom out").run { if (fetchSemanticsNode().config.getOrNull(SemanticsProperties.Disabled) == null) performClick() }; rule.waitForIdle() }
        rule.runOnUiThread { vm.setFades(1f, 2f) }
        shot("10-trim")
        val want = vm.trimEnd - vm.trimStart
        val got = save(shotName = "11-save-sheet").single()
        assertEquals(want, got, 0.1)
        shot("12-saved")
        tap("Done")
        reach("Cut this part out").performClick()
        shot("13-trim-cut-out")
        assertEquals(20.0 - want, save().single(), 0.12)
    }

    @Test
    fun merge() {
        openWith(Tool.MERGE, asset("song.mp3"))
        rule.runOnUiThread { vm.load(listOf(asset("low.wav"), asset("clip.mp4"))) }
        rule.waitUntil(30_000) { vm.mergeFiles.size == 3 && vm.busy == null }
        assertEquals(29.0, vm.seconds, 0.2)
        reach("Crossfade").performClick()
        rule.waitForIdle()
        assertEquals(29.0 - 1.5 - 1.5, vm.seconds, 0.2)
        rule.onNodeWithContentDescription("Play").performScrollTo()
        checkPlayback()
        shot("20-merge")
        val want = vm.seconds
        assertEquals(want, save("Save as one file").single(), 0.12)
    }

    @Test
    fun split() {
        openWith(Tool.SPLIT, asset("gaps.mp3"))
        rule.runOnUiThread { vm.seek(3.0) }
        tap("Add cut here")
        rule.runOnUiThread { vm.seek(6.0) }
        tap("Add cut here")
        shot("30-split-cuts")
        val got = save("Save 3 pieces")
        assertEquals(3, got.size)
        got.forEach { assertEquals(3.0, it, 0.1) }
        shot("31-split-saved")
        tap("Done")
        reach("Silence").performClick()
        rule.waitForIdle()
        assertEquals(3, vm.pieces.size)
        shot("32-split-silence")
        reach("Equal").performClick()
        shot("33-split-parts")
        reach("Length").performClick()
        shot("34-split-length")
    }

    @Test
    fun pitch() {
        openWith(Tool.PITCH, asset("song.mp3"))
        repeat(3) { rule.onNodeWithContentDescription("Higher").performClick() }
        assertEquals(3f, vm.semitones)
        checkPlayback()
        shot("40-pitch")
        assertEquals(20.0, save().single(), 0.12)
    }

    @Test
    fun speed() {
        openWith(Tool.SPEED, asset("song.mp3"))
        tap("1.25x")
        checkPlayback()
        shot("41-speed")
        assertEquals(16.0, save().single(), 0.12)
    }

    @Test
    fun reverb() {
        openWith(Tool.REVERB, asset("clip.mp4"))
        tap("Hall")
        checkPlayback()
        shot("42-reverb")
        assertTrue(save().single() > 6.8)
    }

    @Test
    fun noise() {
        openWith(Tool.NOISE, asset("voice.m4a"))
        rule.waitUntil(20_000) { vm.noiseReady }
        checkPlayback()
        shot("43-noise")
        reach("I'll show you").performClick()
        rule.waitUntil(20_000) { vm.noiseReady }
        shot("44-noise-manual")
        assertEquals(10.76, save().single(), 0.12)
    }

    @Test
    fun videoToAudio() {
        openWith(Tool.EXTRACT, asset("clip.mp4"))
        shot("50-video")
        assertEquals(6.0, save(shotName = "51-video-save").single(), 0.12)
        tap("Done")
        rule.runOnUiThread { vm.copyOriginal = true }
        assertEquals(6.0, save().single(), 0.12)
        assertTrue(vm.result!!.files.single().name.endsWith(".m4a"))
    }

    /** One tap to a text message, and a plain answer when Discord isn't on the phone. */
    @Test
    fun quickShare() {
        openWith(Tool.TRIM, asset("low.wav"))
        save()
        shot("80-quick-share")
        tap("Discord")
        rule.waitUntil(5_000) { vm.message != null }
        assertEquals("Discord isn't installed on this phone.", vm.message)
        rule.runOnUiThread { vm.message = null }
        val sms = ShareTo.TEXT.app(context)
        Log.i("AT", "texting app: $sms")
        assertNotNull(sms)
        rule.waitForIdle()
        tap("Text message")
        val opened = device.wait(Until.hasObject(By.pkg(sms!!)), 10_000)
        Thread.sleep(3000)
        inst.uiAutomation.takeScreenshot().let { b ->
            File(shots, "81-text-message.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        device.pressHome()
        assertTrue("$sms did not open", opened)
    }

    /** Finds a real newer release, downloads it, and gets as far as Android's own installer. */
    @Test
    fun updates() {
        fun check(installed: Int) {
            rule.waitUntil(40_000) { !vm.checkingForUpdate } // the app also looks by itself when it opens
            rule.runOnUiThread {
                vm.updater.installed = installed
                vm.checkForUpdate()
            }
            rule.waitUntil(40_000) { !vm.checkingForUpdate }
        }
        check(Int.MAX_VALUE)
        assertEquals(null, vm.update)
        assertTrue("${vm.message}", vm.message!!.startsWith("You have the newest version"))
        rule.runOnUiThread { vm.message = null }
        check(0)
        assertTrue("no update found, message: ${vm.message}", vm.update != null)
        Log.i("AT", "found ${vm.update}")
        shot("85-update")
        tap("Update")
        rule.waitUntil(90_000) { vm.busy == null }
        assertEquals(null, vm.message)
        val apk = File(context.cacheDir, "update/AVT.apk")
        val inside = context.packageManager.getPackageArchiveInfo(apk.path, 0)!!
        Log.i("AT", "downloaded ${inside.packageName} ${inside.versionName}")
        assertEquals(context.packageName, inside.packageName)
        assertEquals(vm.update!!.version, androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(inside).toInt())
        Thread.sleep(3000)
        inst.uiAutomation.takeScreenshot().let { b ->
            File(shots, "86-installer.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        device.pressBack()
        device.pressHome()
    }

    @Test
    fun badVideoExplainsItself() {
        rule.runOnUiThread { vm.offer(asset("silent.mp4")) }
        tap("Audio")
        rule.onNodeWithText(Tool.EXTRACT.title).performScrollTo().performClick()
        rule.waitUntil(10_000) { vm.message != null }
        rule.onNode(hasText("no sound", substring = true)).assertExists()
        shot("52-no-sound")
        tap("OK")
        shot("53-empty")
    }

    /** A five-minute recording: how long things take, and that Cancel really stops and cleans up. */
    @Test
    fun longFileAndCancel() {
        val wav = File(context.filesDir, "in/long.wav").apply { parentFile!!.mkdirs() }
        WavSink(wav, 44100, false).use { s ->
            val r = java.util.Random(1)
            val b = FloatBuf()
            for (i in 0 until 44100 * 300) {
                val on = (i / 44100) % 4 < 3
                val v = (if (on) Math.sin(i * 0.05).toFloat() * 0.3f else 0f) + r.nextGaussian().toFloat() * 0.01f
                b.add(v, v)
                if (b.frames == 8192) { s.write(b); b.clear() }
            }
            s.write(b)
            s.finish()
        }
        var t = System.nanoTime()
        openWith(Tool.NOISE, Uri.fromFile(wav))
        rule.waitUntil(60_000) { vm.noiseReady }
        Log.i("AT", "5 min: open and learn ${(System.nanoTime() - t) / 1_000_000} ms")
        val before = vm.recent.size
        rule.runOnUiThread { vm.save("cancel me") }
        Thread.sleep(700)
        val services = device.executeShellCommand("dumpsys activity services com.z3rotheone.avt")
        assertTrue("not kept alive in the background: $services", services.contains("isForeground=true"))
        shot("70-saving")
        rule.runOnUiThread { vm.cancelWork() }
        Thread.sleep(1500)
        assertEquals(before, vm.recent.size)
        assertEquals(null, vm.result)
        val left = File(context.cacheDir, "work").list()!!.toList()
        Log.i("AT", "left in cache after cancel: $left")
        assertTrue(left.none { it.endsWith(".mp3") })
        t = System.nanoTime()
        rule.runOnUiThread { vm.save("long clean") }
        rule.waitUntil(180_000) { vm.result != null || vm.message != null }
        Log.i("AT", "5 min: noise reduction and MP3 ${(System.nanoTime() - t) / 1_000_000} ms")
        assertEquals(null, vm.message)
        assertEquals(300.0, vm.result!!.files.single().seconds, 0.1)
        rule.runOnUiThread { vm.goHome() }
        rule.waitForIdle()
        val rest = File(context.cacheDir, "work").list()!!.toList()
        assertTrue("left behind: $rest", rest.isEmpty())
        wav.delete()
    }

    /** Picks a real folder with Android's own picker, then saves into it. */
    @Test
    fun chooseSaveFolder() {
        device.executeShellCommand("mkdir -p /sdcard/Music/MyTunes")
        tap("Saved files")
        tap("Change")
        device.wait(Until.hasObject(By.pkg("com.google.android.documentsui")), 8_000)
        Thread.sleep(1500)
        fun pic(n: String) = inst.uiAutomation.takeScreenshot().let { b ->
            File(shots, "$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        pic("60-folder-picker")
        for (step in listOf("Music", "MyTunes")) {
            val o = device.wait(Until.findObject(By.text(step)), 5_000)
            if (o == null) pic("6x-missing-$step")
            assertNotNull("no $step in the picker", o)
            o.click()
            Thread.sleep(1200)
        }
        pic("61-folder-picker")
        val use = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)use this folder"))), 5_000)
        assertNotNull(use)
        use.click()
        val allow = device.wait(Until.findObject(By.text(java.util.regex.Pattern.compile("(?i)allow"))), 5_000)
        assertNotNull(allow)
        allow.click()
        rule.waitUntil(8_000) { vm.hasCustomFolder }
        assertEquals("Music/MyTunes", vm.folderLabel)
        shot("62-home-folder")
        openWith(Tool.TRIM, asset("low.wav"))
        assertEquals(3.0, save().single(), 0.1)
        assertTrue(!vm.result!!.usedFallback)
        val ls = device.executeShellCommand("ls /sdcard/Music/MyTunes")
        Log.i("AT", "folder now holds: $ls")
        assertTrue(ls.contains("low (trimmed).mp3"))
        shot("63-saved-in-folder")
        // The folder disappears: the file must still land somewhere, with an explanation.
        device.executeShellCommand("rm -r /sdcard/Music/MyTunes")
        tap("Done")
        assertEquals(3.0, save().single(), 0.1)
        assertTrue(vm.result!!.usedFallback)
        shot("64-folder-gone")
    }
}
