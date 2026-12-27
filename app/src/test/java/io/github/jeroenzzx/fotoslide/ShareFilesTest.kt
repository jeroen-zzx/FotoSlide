package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.ShareFiles.Companion.commonType
import io.github.jeroenzzx.fotoslide.data.ShareFiles.Companion.safe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareFilesTest {
    @Test
    fun `a name from the server stays one path segment`() {
        assertEquals("IMG 1 & co.jpg", safe("IMG 1 & co.jpg"))
        assertEquals("_.._x.jpg", safe("../../x.jpg"))
        assertEquals("file", safe(".."))
        val long = safe("é".repeat(300) + ".jpeg")
        assertTrue(long.endsWith(".jpeg") && long.toByteArray().size < 250)
    }

    @Test
    fun `the type covers everything that is shared`() {
        assertEquals("image/png", commonType(listOf("image/png", "image/png")))
        assertEquals("image/*", commonType(listOf("image/png", "image/jpeg")))
        assertEquals("*/*", commonType(listOf("image/png", "video/mp4")))
    }
}
