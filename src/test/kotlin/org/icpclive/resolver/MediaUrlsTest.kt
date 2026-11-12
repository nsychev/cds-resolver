package org.icpclive.resolver

import kotlin.test.Test
import kotlin.test.assertEquals

class MediaUrlsTest {
    @Test
    fun `a media url moves under the base path`() {
        assertEquals(
            "src: url('/resolver/media/font.ttf') format('truetype');",
            withMediaUnder("/resolver", "src: url('/media/font.ttf') format('truetype');"),
        )
        assertEquals("url(\"/r/media/a.png\")", withMediaUnder("/r", "url(\"/media/a.png\")"))
        assertEquals("url(/r/media/a.png)", withMediaUnder("/r", "url(/media/a.png)"))
        assertEquals("URL( '/r/media/a.png' )", withMediaUnder("/r", "URL( '/media/a.png' )"))
    }

    @Test
    fun `at the root nothing is touched`() {
        val css = "src: url('/media/font.ttf');"
        assertEquals(css, withMediaUnder("", css))
    }

    @Test
    fun `a url that only looks like one of ours is left alone`() {
        // Another host's path happens to contain the same text, and moving it would break it.
        assertEquals("url('https://cdn.example/media/a.png')", withMediaUnder("/r", "url('https://cdn.example/media/a.png')"))
        assertEquals("url('/assets/media/a.png')", withMediaUnder("/r", "url('/assets/media/a.png')"))
        // And a word in prose is not a url at all.
        assertEquals("the /media/ directory", withMediaUnder("/r", "the /media/ directory"))
    }
}
