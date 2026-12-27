package com.sunosave.app.extract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SunoLinksTest {
    private val id = "62cd2904-a9ad-41fc-8097-c85cebe08586"

    @Test
    fun findsLinkInsideSharedText() {
        val text = "You Are the Room by antic\nhttps://suno.com/song/$id?sh=abc"
        assertEquals("https://suno.com/song/$id?sh=abc", SunoLinks.findFirst(text))
    }

    @Test
    fun acceptsLinksWithoutSchemeAndUpgradesHttp() {
        assertNotNull(SunoLinks.normalize("suno.com/song/$id"))
        assertEquals("https://suno.com/song/$id", SunoLinks.normalize("http://suno.com/song/$id"))
        assertEquals(id, SunoLinks.extractClipId("https://suno.com/song/$id"))
    }

    @Test
    fun shortLinksAreRecognized() {
        val link = SunoLinks.normalize("https://suno.com/s/AbCdEf")!!
        assertTrue(SunoLinks.isShortLink(link))
        assertNull(SunoLinks.extractClipId(link))
    }

    @Test
    fun rejectsOtherHostsAndEmptyPaths() {
        assertNull(SunoLinks.normalize("https://example.com/song/$id"))
        assertNull(SunoLinks.normalize("https://suno.com/"))
        assertNull(SunoLinks.normalize("https://suno.com/profile"))
        assertFalse(SunoLinks.normalize("https://suno.com/song/$id")!!.contains("evil"))
    }
}
