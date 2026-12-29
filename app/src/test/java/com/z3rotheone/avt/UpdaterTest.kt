package com.z3rotheone.avt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdaterTest {
    private val repo = "https://github.com/z3rotheone/Audio-Toolz/releases"

    @Test
    fun readsTheNewestRelease() {
        assertEquals(Update(27, "1.0.27", "$repo/download/v1.0.27/AVT.apk"), Updater.parse("$repo/tag/v1.0.27"))
    }

    @Test
    fun ignoresAnythingElse() {
        assertNull(Updater.parse(repo)) // nothing released yet
        assertNull(Updater.parse("$repo/tag/beta"))
        assertNull(Updater.parse("$repo/tag/v1.0.27-test"))
        assertNull(Updater.parse("https://github.com/login"))
    }
}
