package io.github.langkurst.ruru.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.langkurst.ruru.app.settings.MemorySettingsStore
import io.github.langkurst.ruru.ui.pages.OwlEditor
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

class OwlLookSheetTest {
    /** Every fur with an accessory, then the editor panel: saved under build/ to look at. */
    @Test
    fun `contact sheet of owl looks and the editor`() {
        val accessories = OwlAccessory.entries
        val store = OwlLookStore(MemorySettingsStore()).also { it.set(OwlLook(OwlFur.Rust, OwlAccessory.Crown)) }
        val h = MotionHarness.open(8 * 150, 150 * OwlFur.entries.size + 300) {
            Column {
                for ((i, fur) in OwlFur.entries.withIndex()) Row {
                    for (a in accessories) Canvas(Modifier.padding(4.dp).size(142.dp)) {
                        drawOwl(stillPose(OwlMood.Awake), small = false, OwlLook(fur, accessories[(a.ordinal + i) % accessories.size]))
                    }
                }
                CompositionLocalProvider(LocalOwlLookStore provides store) { OwlEditor(Modifier.padding(12.dp)) }
            }
        } ?: return
        try {
            val bytes = h.advance(50).encodeToData(EncodedImageFormat.PNG)?.bytes
            assertTrue(bytes != null && bytes.size > 20_000)
            val out = File(System.getProperty("user.dir"), "build/owl-looks.png")
            out.parentFile.mkdirs()
            out.writeBytes(bytes!!)
            println("OWL LOOKS: ${out.absolutePath}")
        } finally {
            h.close()
        }
    }
}
