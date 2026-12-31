package io.github.langkurst.ruru.app.eq

import java.awt.Component
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.io.File
import javax.swing.Timer

/**
 * Drag and drop for the whole window: a file dragged over it lights the Equaliser page's drop zone ([state]), and dropping a
 * `.ruru-eq` or AutoEq text file hands it to [prompter] (the "Add this sound setting?" card). A file of another kind makes the zone say
 * what Ruru can add, for a moment, and changes nothing. Dropped text that holds a code or a `ruru://` link is taken too.
 *
 * This is AWT's own DropTarget on the window's content, so it needs nothing from the Compose layer and nothing is loaded until the
 * window exists. [attach] returns the target; [detach] takes it off again when the window closes.
 */
class WindowFileDrop(
    private val state: FileDropState,
    private val prompter: ProfilePrompter = ProfilePrompter.shared,
    private val read: (File) -> PickedText? = OpenedProfiles::readFile,
    private val otherShownMs: Int = 2_500,
) {
    private var settle: Timer? = null

    fun attach(component: Component): DropTarget {
        val target = DropTarget(component, DnDConstants.ACTION_COPY, listener, true)
        component.dropTarget = target
        return target
    }

    fun detach(component: Component) {
        settle?.stop()
        component.dropTarget = null
        state.set(DropHover.None)
    }

    /** What the drag carries as names, or null when it cannot be told yet (some systems only say at the drop). */
    internal fun namesOf(t: Transferable): List<String>? {
        if (!t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) return null
        val files = runCatching { t.getTransferData(DataFlavor.javaFileListFlavor) as? List<*> }.getOrNull() ?: return null
        return files.filterIsInstance<File>().map { it.name }
    }

    /** Takes a drop: a file first, then text. Returns whether anything was added. */
    internal fun accept(t: Transferable): Boolean {
        if (t.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            val files = runCatching { t.getTransferData(DataFlavor.javaFileListFlavor) as? List<*> }.getOrNull().orEmpty().filterIsInstance<File>()
            val file = files.firstOrNull { DropRules.addable(listOf(it.name)).isNotEmpty() } ?: return false
            val picked = read(file) ?: return false
            prompter.proposeText(picked.text, picked.fileName)
            return true
        }
        if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) {
            val text = runCatching { t.getTransferData(DataFlavor.stringFlavor) as? String }.getOrNull() ?: return false
            return prompter.proposeLink(text.trim()) || prompter.proposeShared(text)
        }
        return false
    }

    private fun showOther() {
        state.set(DropHover.Other)
        settle?.stop()
        settle = Timer(otherShownMs) { state.set(DropHover.None) }.apply { isRepeats = false; start() }
    }

    private val listener = object : DropTargetAdapter() {
        override fun dragEnter(e: DropTargetDragEvent) {
            settle?.stop()
            val names = namesOf(e.transferable)
            // A system that cannot say what is being dragged until the drop gets the benefit of the doubt.
            state.set(if (names == null) DropHover.Profile else DropRules.classify(names))
            e.acceptDrag(DnDConstants.ACTION_COPY)
        }

        override fun dragOver(e: DropTargetDragEvent) = e.acceptDrag(DnDConstants.ACTION_COPY)

        override fun dragExit(e: DropTargetEvent) = state.set(DropHover.None)

        override fun drop(e: DropTargetDropEvent) {
            e.acceptDrop(DnDConstants.ACTION_COPY)
            val taken = runCatching { accept(e.transferable) }.getOrDefault(false)
            e.dropComplete(taken)
            if (taken) state.set(DropHover.None) else showOther()
        }
    }
}
