@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class)

package io.github.langkurst.ruru.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File

/**
 * A control drawn off screen on the app's own night background with a clock the test moves ([advance]), so an animation can be looked at in the middle.
 * [capture] saves the frame under shots/motion-<name>.png (the folder is not committed). Without the native Skia library it gives null and the test is skipped.
 */
internal class MotionHarness private constructor(private val scene: ImageComposeScene, val width: Int, val height: Int, private val dark: Boolean) {
    private var clock = 1_000_000_000L
    private var last: Image = scene.render(clock)

    /** Moves the clock on by [ms] in 240 Hz frames and returns the last frame. The frames in between are freed at once: they are large, and the whole suite makes thousands. */
    fun advance(ms: Int): Image {
        var left = ms * 1_000_000L
        var between: Image? = null
        while (left > 0) {
            val step = minOf(left, 4_166_667L)
            clock += step
            left -= step
            between?.close()
            last = scene.render(clock).also { between = it }
        }
        return last
    }

    fun press(x: Float, y: Float) = scene.sendPointerEvent(PointerEventType.Press, Offset(x, y))
    fun move(x: Float, y: Float) = scene.sendPointerEvent(PointerEventType.Move, Offset(x, y))
    fun release(x: Float, y: Float) = scene.sendPointerEvent(PointerEventType.Release, Offset(x, y))

    /** A key goes down and up (Tab moves the focus on, Enter and Space press the focused button). */
    fun key(key: androidx.compose.ui.input.key.Key) {
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, androidx.compose.ui.input.key.KeyEventType.KeyDown))
        scene.sendKeyEvent(androidx.compose.ui.input.key.KeyEvent(key, androidx.compose.ui.input.key.KeyEventType.KeyUp))
    }

    /** What a screen reader's "activate" does on the first button: runs its click action. Returns whether the button had one. */
    fun activateFirstButton(): Boolean {
        var done = false
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            if (!done && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Role) == androidx.compose.ui.semantics.Role.Button) {
                val action = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsActions.OnClick)?.action
                if (action != null) { action(); done = true }
            }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        advance(20)
        return done
    }

    /** Every text on screen, as the semantics tree has it. */
    fun texts(): List<String> {
        val out = ArrayList<String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }?.let { out += it }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return out
    }

    /** Where the element whose text is exactly [text] is, in pixels. */
    fun boundsOfText(text: String): androidx.compose.ui.geometry.Rect? {
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            if (found == null && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text } == text) found = n.boundsInRoot
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return found
    }

    /** Where the element with this accessibility description is, in pixels. */
    fun boundsOfDescription(text: String): androidx.compose.ui.geometry.Rect? {
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            if (found == null && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription)?.joinToString("") == text) found = n.boundsInRoot
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return found
    }

    /** The words of the element that has the keyboard focus (what a screen reader would say), or null when nothing is focused. */
    fun focusedText(): String? {
        var found: String? = null
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            if (found == null && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true) {
                found = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { it.text }
                    ?: n.children.mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString("") { t -> t.text } }.joinToString("")
            }
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.rootSemanticsNode) }
        return found
    }

    /** Where the first progress bar is (the Now playing bar), in pixels. */
    fun progressBounds(): androidx.compose.ui.geometry.Rect? {
        var found: androidx.compose.ui.geometry.Rect? = null
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            if (found == null && n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo) != null) found = n.boundsInRoot
            n.children.forEach(::walk)
        }
        scene.semanticsOwners.forEach { walk(it.unmergedRootSemanticsNode) }
        return found
    }

    /** Pixels of [image] as ARGB. */
    fun pixels(image: Image): IntArray {
        val bitmap = image.toComposeImageBitmap()
        return IntArray(width * height).also { bitmap.readPixels(it, 0, 0, width, height) }
    }

    /** How many pixels in the rectangle are lighter than [level] (0 to 255) in red. */
    fun lighter(image: Image, x0: Int, y0: Int, x1: Int, y1: Int, level: Int = 150): Int {
        val p = pixels(image)
        var n = 0
        for (y in y0 until minOf(y1, height)) for (x in x0 until minOf(x1, width)) if (((p[y * width + x] shr 16) and 0xFF) > level) n++
        return n
    }

    fun capture(name: String, image: Image) {
        val dir = File(System.getProperty("user.dir")).resolve("../../shots")
        dir.mkdirs()
        val bytes = image.encodeToData(EncodedImageFormat.PNG)?.bytes ?: return
        dir.resolve("motion-$name.png").writeBytes(bytes)
    }

    fun close() = scene.close()

    companion object {
        fun open(width: Int = 300, height: Int = 80, dark: Boolean = true, reduceMotion: Boolean = false, content: @Composable () -> Unit): MotionHarness? = try {
            RecomposeProbe.enabled = false
            val scene = ImageComposeScene(width = width, height = height, density = Density(1f), coroutineContext = Dispatchers.Unconfined) {
                RuruTheme(dark = dark, reduceMotion = reduceMotion) {
                    Box(Modifier.size(width.dp, height.dp).background(Ruru.colors.night)) {
                        // The test moves the clock, so nothing may wait in real time.
                        CompositionLocalProvider(LocalClockRests provides false) { content() }
                    }
                }
            }
            MotionHarness(scene, width, height, dark)
        } catch (e: Throwable) {
            if (e is AssertionError) throw e
            org.junit.Assume.assumeNoException("no native Skia here", e)
            null
        }
    }
}
