package io.github.langkurst.ruru.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class OwlLookTest {
    @Test
    fun `a look survives being saved and read back`() {
        for (fur in OwlFur.entries) for (acc in OwlAccessory.entries) {
            val look = OwlLook(fur, acc)
            assertEquals(look, OwlLook.decode(look.encode()))
        }
    }

    @Test
    fun `anything unknown gives the plain brown owl`() {
        for (bad in listOf(null, "", "nonsense", "Pink:Rocket", ":")) assertEquals(OwlLook.Default, OwlLook.decode(bad), bad.toString())
        assertEquals(OwlLook(OwlFur.Rust, OwlAccessory.None), OwlLook.decode("Rust:Hat"))
    }
}
