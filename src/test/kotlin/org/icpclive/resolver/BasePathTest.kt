package org.icpclive.resolver

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BasePathTest {
    @Test
    fun `a base path is reduced to one spelling`() {
        assertEquals("/resolver", normalizeBasePath("/resolver"))
        assertEquals("/resolver", normalizeBasePath("resolver"))
        assertEquals("/resolver", normalizeBasePath("/resolver/"))
        assertEquals("/resolver", normalizeBasePath("  /resolver/  "))
        assertEquals("/a/b", normalizeBasePath("/a/b/"))
    }

    @Test
    fun `no base path at all is the root`() {
        assertEquals("", normalizeBasePath(""))
        assertEquals("", normalizeBasePath("/"))
        assertEquals("", normalizeBasePath("   "))
    }

    @Test
    fun `anything that is not a plain path is refused`() {
        // It ends up inside a `<base href>` attribute, so it has to be a path and nothing else.
        assertNull(normalizeBasePath("http://elsewhere/resolver"))
        assertNull(normalizeBasePath("/resolver?x=1"))
        assertNull(normalizeBasePath("/res\"olver"))
        assertNull(normalizeBasePath("/a//b"))
        assertNull(normalizeBasePath("/a b"))
        assertNull(normalizeBasePath("/../etc"))
    }
}
