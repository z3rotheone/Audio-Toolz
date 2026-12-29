package com.z3rotheone.avt.pics

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.z3rotheone.avt.AppViewModel
import com.z3rotheone.avt.History
import com.z3rotheone.avt.SaveResult
import com.z3rotheone.avt.Side
import com.z3rotheone.avt.media.Storage
import com.z3rotheone.avt.video.Caption
import com.z3rotheone.avt.video.Crop
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.TextHost
import com.z3rotheone.avt.video.freeHeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the photo editor knows and can do. The screen only draws this. */
class PicEditor(private val vm: AppViewModel) : TextHost {
    private val file = PicFile(vm.getApplication())

    var photo by mutableStateOf<Photo?>(null)
        private set

    private val history = History(Pic())
    val pic: Pic get() = history.now
    val canUndo: Boolean get() = history.canUndo
    val canRedo: Boolean get() = history.canRedo
    private var savedAs by mutableStateOf<Pic?>(null)

    /** True when leaving now would throw edits away. */
    val unsaved: Boolean get() = canUndo && pic != savedAs

    fun open(uri: Uri) = vm.work("Opening…") {
        val name = vm.storage.displayName(uri) ?: "Picture"
        val p = withContext(Dispatchers.IO) { file.open(uri, name) }
        photo = p
        captionId = 0
        savedAs = null
        history.edit(null) { Pic() }
        history.startHere()
    }

    /** Width over height of the picture as it is showing, before cropping. */
    val wholeAspect: Float
        get() = photo?.let { if (pic.sideways) it.height.toFloat() / it.width else it.width.toFloat() / it.height } ?: 1f

    /** Width over height of what will be saved. */
    val aspect: Float
        get() {
            val p = photo ?: return 1f
            val w = p.width * pic.crop.width
            val h = p.height * pic.crop.height
            return if (pic.sideways) h / w else w / h
        }

    // ---- Changing things ----

    private fun edit(key: String? = null, change: (Pic) -> Pic) {
        history.edit(key, change)
        tidy()
    }

    private fun tidy() {
        if (pic.captions.none { it.id == captionId }) captionId = 0
    }

    fun undo() {
        history.undo()
        tidy()
    }

    fun redo() {
        history.redo()
        tidy()
    }

    /** [c] is measured on the picture as it is in the file. */
    fun crop(c: Crop) = edit { it.copy(crop = if (c.isFull) Crop() else c) }
    fun turn() = edit { it.copy(turns = (it.turns + 1) % 4) }

    /** Mirrors what is on screen, whichever way the picture has been turned. */
    fun flip() = edit { it.copy(flip = !it.flip, turns = (4 - it.turns) % 4) }
    fun changeLook(key: String?, l: Look) = edit(key?.let { "look$it" }) { it.copy(look = l) }

    // ---- Text ----

    private var ids = 1L
    private var captionId by mutableLongStateOf(0L)
    override val captions: List<Caption> get() = pic.captions
    override val caption: Caption? get() = pic.captions.firstOrNull { it.id == captionId }
    override fun isShowing(c: Caption) = true

    // Adding a box and typing in it share a key, so one undo takes back both.
    override fun addCaption() {
        val c = Caption(ids++, "", y = pic.captions.freeHeight(0.5f))
        edit("textwords${c.id}") { it.copy(captions = it.captions + c) }
        captionId = c.id
    }

    override fun selectCaption(id: Long) {
        captionId = id
    }

    override fun changeCaption(key: String?, change: (Caption) -> Caption) {
        val id = captionId
        edit(key?.let { "text$it$id" }) { p -> p.copy(captions = p.captions.map { if (it.id == id) change(it) else it }) }
    }

    override fun removeCaption() {
        val id = captionId
        edit { p -> p.copy(captions = p.captions.filter { it.id != id }) }
    }

    override fun dropBlanks() {
        if (pic.captions.none { it.text.isBlank() }) return
        edit("textwords$captionId") { p -> p.copy(captions = p.captions.filter { it.text.isNotBlank() }) }
        history.settle()
    }

    // ---- Saving ----

    fun suggestedName(): String = "${photo?.name?.substringBeforeLast('.')?.ifBlank { null } ?: "Picture"} (edited)"

    fun size(s: PicSize): Pair<Int, Int> = photo?.let { file.size(it, pic, s) } ?: (0 to 0)

    fun save(rawName: String, format: PicFormat, size: PicSize) {
        val p = photo ?: return
        val e = pic
        vm.work("Saving…") {
            val name = "${Storage.cleanName(rawName)}.${format.ext}"
            val out = vm.newWorkFile(format.ext)
            try {
                val (w, h) = withContext(Dispatchers.Default) { file.write(p, e, size, format, out) }
                val saved = withContext(Dispatchers.IO) { vm.storage.save(out, name, format.mime, 0.0) }
                savedAs = e
                vm.finished(
                    SaveResult(
                        listOf(saved.file),
                        if (saved.usedFallback) Storage.defaultLabel(Side.PICS) else vm.storage.folderLabel(Side.PICS),
                        saved.usedFallback, "$w x $h"
                    )
                )
            } finally {
                out.delete()
            }
        }
    }
}
