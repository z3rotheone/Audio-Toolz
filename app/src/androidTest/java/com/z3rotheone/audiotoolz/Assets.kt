package com.z3rotheone.audiotoolz

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Copies a test sound out of the test APK so the app can open it like any other file. */
fun asset(name: String): Uri {
    val inst = InstrumentationRegistry.getInstrumentation()
    val dir = File(inst.targetContext.filesDir, "in").apply { mkdirs() }
    val f = File(dir, name)
    inst.context.assets.open(name).use { i -> f.outputStream().use { i.copyTo(it) } }
    return Uri.fromFile(f)
}
