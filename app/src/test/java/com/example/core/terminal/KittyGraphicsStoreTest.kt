package com.example.core.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KittyGraphicsStoreTest {
    @Test
    fun `tabs isolate pending chunks and images with identical IDs`() {
        val left = KittyGraphicsStore<String>(6) { it.length }
        val right = KittyGraphicsStore<String>(6) { it.length }
        assertNull(left.transmit("i=42,m=1;ab") { _, payload -> payload })
        assertNull(right.transmit("i=42,m=1;xy") { _, payload -> payload })
        assertEquals(42, left.transmit("m=0;c") { _, payload -> payload }?.id)
        assertEquals(42, right.transmit("m=0;z") { _, payload -> payload }?.id)
        assertEquals(listOf("abc"), left.images().map { it.image })
        assertEquals(listOf("xyz"), right.images().map { it.image })
        left.close()
        assertEquals(emptyList<String>(), left.images().map { it.image })
        assertEquals(listOf("xyz"), right.images().map { it.image })
    }

    @Test
    fun `eviction is deterministic and oversized images leave the cache intact`() {
        val store = KittyGraphicsStore<String>(6) { it.length }
        store.transmit("i=3;abc") { _, payload -> payload }
        store.transmit("i=1;xy") { _, payload -> payload }
        store.transmit("i=2;zz") { _, payload -> payload }
        assertNull(store.transmit("i=4;toolong") { _, payload -> payload })
        assertEquals(listOf(1, 2), store.images().map { it.id })
    }
}
