package io.github.langkurst.ruru.ui

/** Where the tray menu's window goes. Pure numbers, so it is tested without a screen. */
object TrayPopupPlacement {
    /** A screen's usable area (the screen without the taskbar), in the same pixels the window is placed in. */
    data class Area(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private const val MARGIN = 8

    /**
     * The top-left corner for a window of [width] by [height] opened by a click at ([clickX], [clickY]): centred on the click, above it when the
     * click is in the lower half of the screen (the tray usually is) and below it otherwise, and always kept [MARGIN] inside [area].
     */
    fun place(clickX: Int, clickY: Int, width: Int, height: Int, area: Area): Pair<Int, Int> {
        val minX = area.left + MARGIN
        val minY = area.top + MARGIN
        val x = (clickX - width / 2).coerceIn(minX, maxOf(minX, area.right - width - MARGIN))
        val above = clickY > (area.top + area.bottom) / 2
        val wantedY = if (above) clickY - height - MARGIN else clickY + MARGIN
        val y = wantedY.coerceIn(minY, maxOf(minY, area.bottom - height - MARGIN))
        return x to y
    }
}
