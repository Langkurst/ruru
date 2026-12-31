package io.github.langkurst.ruru.desktop

import io.github.langkurst.ruru.app.AppModel
import io.github.langkurst.ruru.app.AppState
import io.github.langkurst.ruru.app.HeadphoneNames
import io.github.langkurst.ruru.app.HeadphoneNaming
import io.github.langkurst.ruru.app.BatteryNotices
import io.github.langkurst.ruru.app.Phase
import io.github.langkurst.ruru.app.quickModes
import io.github.langkurst.ruru.link.Words
import io.github.langkurst.ruru.ui.resolve
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.awt.BasicStroke
import java.awt.CheckboxMenuItem
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Image
import java.awt.MenuItem
import java.awt.MouseInfo
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.PopupMenu
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.swing.SwingUtilities

/**
 * The tray icon and its menu, built from the system's own menu (AWT), not the UI toolkit, so the
 * tray costs little memory. Shows the battery and lets you switch listening mode without the window.
 */
internal class TrayMenu(
    private val model: AppModel,
    private val scope: CoroutineScope,
    private val onOpen: () -> Unit,
    private val onQuit: () -> Unit,
    private val voice: BatteryVoice,
    /** Opens the menu in the app's own look. Left out, the tray uses the system's menu. */
    private val popupHost: TrayPopupHost? = null,
) {
    private val popup = PopupMenu()
    private val icon = TrayIcon(markImage(64), "Ruru", if (popupHost == null) popup else null).apply {
        isImageAutoSize = true
        addActionListener { onOpen() } // double-click on Windows, click elsewhere
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun install() {
        if (popupHost != null) {
            icon.addMouseListener(object : MouseAdapter() {
                // A right click (the system's "popup" click) opens the menu next to the pointer, which is where the tray icon is.
                override fun mouseReleased(e: MouseEvent) {
                    if (!e.isPopupTrigger && e.button != MouseEvent.BUTTON3) return
                    val at = MouseInfo.getPointerInfo()?.location ?: return
                    popupHost.show(at.x, at.y)
                }
            })
        }
        SystemTray.getSystemTray().add(icon)
        scope.launch {
            model.controller
                .flatMapLatest { c -> c.state.combine(voice.enabled) { state, speaks -> TrayView.of(state, speaks) } }
                .distinctUntilChanged()
                .collectLatest { view -> SwingUtilities.invokeLater { render(view) } }
        }
        // A system notification when a charge finishes or the battery runs low, once each.
        val notices = BatteryNotices()
        scope.launch {
            model.controller
                .flatMapLatest { c -> c.state.map { BatteryReading.of(it) } }
                .distinctUntilChanged()
                .collect { r ->
                    val name = r.name ?: Words("notice_default_name").resolve()
                    when (notices.next(r.percent, r.charging)) {
                        BatteryNotices.Notice.CHARGED -> notify(
                            Words("notice_charged_title").resolve(),
                            Words("notice_charged_text", name).resolve(),
                            TrayIcon.MessageType.INFO,
                        )
                        BatteryNotices.Notice.LOW -> notify(
                            Words("notice_low_title").resolve(),
                            Words("notice_low_text", name, r.percent ?: 0).resolve(),
                            TrayIcon.MessageType.WARNING,
                        )
                        null -> Unit
                    }
                }
        }
    }

    /** The themed menu could not open: from now on the tray uses the system's own menu. */
    fun useSystemMenu() {
        SwingUtilities.invokeLater { icon.popupMenu = popup }
    }

    /** The one-time notice after the window first closes to the tray. */
    fun notifyStillRunning() {
        scope.launch { notify("Ruru", Words("desktop_tray_notice").resolve(), TrayIcon.MessageType.INFO) }
    }

    private fun notify(title: String, text: String, type: TrayIcon.MessageType) =
        SwingUtilities.invokeLater { runCatching { icon.displayMessage(title, text, type) } }

    /** What the battery notices need; no reading while the headphones aren't connected. */
    private data class BatteryReading(val percent: Int?, val charging: Boolean?, val name: String?) {
        companion object {
            fun of(state: AppState): BatteryReading {
                val h = state.headset
                if (state.phase != Phase.Connected) return BatteryReading(null, null, null)
                val name = HeadphoneNames.shared.displayName(state)
                return BatteryReading(h.batteryPercent, h.isCharging, name)
            }
        }
    }

    private fun render(view: TrayView) {
        icon.toolTip = view.tooltip
        popup.removeAll()
        view.status?.let { popup.add(MenuItem(it).apply { isEnabled = false }) }
        if (view.modes.isNotEmpty()) {
            popup.addSeparator()
            for ((index, name, selected) in view.modes) {
                popup.add(CheckboxMenuItem(name, selected).apply {
                    addItemListener { model.controller.value.setMode(index) }
                })
            }
        }
        view.sayLabel?.let { label ->
            popup.addSeparator()
            popup.add(MenuItem(label).apply { addActionListener { voice.sayNow() } })
        }
        popup.addSeparator()
        popup.add(MenuItem(view.openLabel).apply { addActionListener { onOpen() } })
        popup.add(MenuItem(view.quitLabel).apply { addActionListener { onQuit() } })
    }

    /** Only what the menu shows, so it is rebuilt only when that changes. */
    private data class TrayView(
        val tooltip: String,
        val status: String?,
        val modes: List<Triple<Int, String, Boolean>>,
        val openLabel: String,
        val quitLabel: String,
        /** "Say battery level", while the headphones are connected and its switch is on. */
        val sayLabel: String? = null,
    ) {
        companion object {
            suspend fun of(state: AppState, speaks: Boolean): TrayView {
                val h = state.headset
                val open = Words("tray_open").resolve()
                val quit = Words("tray_quit").resolve()
                return when (val p = state.phase) {
                    Phase.Connected -> {
                        val name = if (h.info == null && h.connection.deviceName == null) Words("tray_default_name").resolve() else HeadphoneNames.shared.displayName(state)
                        val current = h.modes.firstOrNull { it.index == h.currentModeIndex }?.name
                        val charging = h.isCharging == true
                        val battery = h.batteryPercent
                        TrayView(
                            tooltip = listOfNotNull(
                                name,
                                battery?.let { Words(if (charging) "tray_tip_battery_charging" else "tray_tip_battery", it).resolve() },
                                current,
                            ).joinToString(Words("list_separator").resolve()),
                            status = battery?.let { Words(if (charging) "battery_percent_charging" else "battery_percent", it).resolve() } ?: name,
                            modes = quickModes(h).map { Triple(it.index, it.name, it.index == h.currentModeIndex) },
                            openLabel = open,
                            quitLabel = quit,
                            sayLabel = if (speaks && battery != null) Words("tray_say_battery").resolve() else null,
                        )
                    }
                    is Phase.Connecting -> TrayView(
                        Words("tray_tip_connecting", HeadphoneNaming.sentenceName(p.name)).resolve(), Words("connecting_title", HeadphoneNaming.sentenceName(p.name)).resolve(), emptyList(), open, quit,
                    )
                    is Phase.Failed -> TrayView(
                        Words("tray_tip_failed").resolve(), Words("failed_title", HeadphoneNaming.sentenceName(p.name)).resolve(), emptyList(), open, quit,
                    )
                    is Phase.NoHeadset -> TrayView(
                        Words("tray_tip_none").resolve(), Words("tray_status_none").resolve(), emptyList(), open, quit,
                    )
                    Phase.Starting -> TrayView("Ruru", Words("header_looking").resolve(), emptyList(), open, quit)
                    Phase.Unsupported -> TrayView("Ruru", Words("tray_status_unsupported").resolve(), emptyList(), open, quit)
                }
            }
        }
    }

    internal companion object {
        /** The app's mark, drawn with Java2D from the same numbers as art/ruru.svg (400 viewBox; art/mark/icons.py writes both). */
        fun markImage(size: Int): Image {
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.scale(size / 400.0, size / 400.0)
            fun ring(degrees: Double) = Arc2D.Double(88.0, 104.0, 224.0, 224.0, 225.0, -degrees, Arc2D.OPEN)
            g.paint = RadialGradientPaint(200f, 400f, 330f, floatArrayOf(0f, 1f), arrayOf(Color(0x4A1D10), Color(0x120D0B)))
            g.fill(RoundRectangle2D.Double(0.0, 0.0, 400.0, 400.0, 176.0, 176.0))
            g.stroke = BasicStroke(54f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.color = Color(0x5A4239)
            g.draw(ring(270.0))
            g.paint = GradientPaint(60f, 60f, Color(0xFF7A4A), 300f, 340f, Color(0xF03A12))
            g.draw(ring(189.0))
            g.color = Color.WHITE
            g.fill(Ellipse2D.Double(290.61 - 42, 150.17 - 42, 84.0, 84.0))
            g.dispose()
            return img
        }
    }
}
