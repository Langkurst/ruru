@file:Suppress("FunctionName", "ktlint:standard:function-naming")

package io.github.langkurst.ruru.platform.linux

import io.github.langkurst.ruru.link.LogRing
import io.github.langkurst.ruru.media.MediaAction
import io.github.langkurst.ruru.media.NowPlayingClock
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.exceptions.DBusException
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.Variant
import java.io.IOException

// The MPRIS interface (https://specifications.freedesktop.org/mpris-spec/latest/Player_Interface.html) for dbus-java.

@DBusInterfaceName("org.mpris.MediaPlayer2.Player")
interface MprisPlayerCalls : DBusInterface {
    fun Play()
    fun Pause()
    fun PlayPause()
    fun Next()
    fun Previous()

    /** Moves to [position] microseconds into the track named by [trackId] (mpris:trackid); the player ignores it if the track has changed. */
    fun SetPosition(trackId: DBusPath, position: Long)

    /** Sent when the player jumps to another position (a seek). Position is not announced as it moves. */
    class Seeked(path: String, val position: Long) : DBusSignal(path, position)
}

/** [MprisBus] over the session bus with dbus-java. A signal subscription is made for each player and dropped when the player goes. */
internal class DbusMpris : MprisBus {
    private val connection: DBusConnection by lazy {
        try {
            DBusConnectionBuilder.forSessionBus().build()
        } catch (e: DBusException) {
            throw IOException("Wubwob could not reach the session D-Bus: ${e.message}", e)
        }
    }

    private val lock = Any()
    private val subscriptions = HashMap<String, MutableList<AutoCloseable>>()
    private var onEvent: ((MprisEvent) -> Unit)? = null

    private fun <T : DBusInterface> remote(name: String, type: Class<T>): T =
        connection.getRemoteObject(name, PATH, type, false)

    override fun players(): List<String> {
        val names = connection.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java).ListNames()
        return names.filter { it.startsWith(MprisMapping.PREFIX) }.sorted()
    }

    override fun read(bus: String): MprisState? {
        return try {
            val props = remote(bus, Properties::class.java)
            val all = unwrapAll(props.GetAll(PLAYER))
            // Position is read on its own: many players leave it out or fail it, which is no reason to drop the rest.
            val position = try {
                MprisMapping.number(unwrap(props.Get<Any?>(PLAYER, "Position")))
            } catch (_: Exception) {
                null
            }
            subscribe(bus)
            MprisState(bus, all, position, NowPlayingClock.nowMs())
        } catch (_: Exception) {
            null
        }
    }

    override fun send(bus: String, action: MediaAction) {
        val player = remote(bus, MprisPlayerCalls::class.java)
        when (action) {
            MediaAction.PLAY -> player.Play()
            MediaAction.PAUSE -> player.Pause()
            MediaAction.NEXT -> player.Next()
            MediaAction.PREVIOUS -> player.Previous()
        }
    }

    override fun setPosition(bus: String, trackId: String, positionUs: Long) {
        remote(bus, MprisPlayerCalls::class.java).SetPosition(DBusPath(trackId), positionUs)
    }

    override fun listen(onEvent: (MprisEvent) -> Unit): AutoCloseable {
        synchronized(lock) { this.onEvent = onEvent }
        // Players coming and going: the bus tells us when an MPRIS name gains or loses its owner.
        val handler = DBusSigHandler<DBus.NameOwnerChanged> { signal ->
            if (signal.name.startsWith(MprisMapping.PREFIX)) {
                if (signal.newOwner.isNullOrEmpty()) drop(signal.name)
                onEvent(MprisEvent.PlayersChanged)
            }
        }
        val names = connection.addSigHandler(DBus.NameOwnerChanged::class.java, handler)
        return AutoCloseable {
            runCatching { names.close() }
            synchronized(lock) {
                this.onEvent = null
                subscriptions.values.flatten().forEach { runCatching { it.close() } }
                subscriptions.clear()
            }
        }
    }

    private fun subscribe(bus: String) {
        synchronized(lock) {
            if (onEvent == null || bus in subscriptions) return
            val list = ArrayList<AutoCloseable>()
            try {
                val obj = remote(bus, Properties::class.java)
                list += connection.addSigHandler(
                    Properties.PropertiesChanged::class.java, bus, obj,
                    DBusSigHandler<Properties.PropertiesChanged> { if (it.interfaceName == PLAYER) onEvent?.invoke(MprisEvent.PlayerChanged(bus)) },
                )
                val player = remote(bus, MprisPlayerCalls::class.java)
                list += connection.addSigHandler(
                    MprisPlayerCalls.Seeked::class.java, bus, player,
                    DBusSigHandler<MprisPlayerCalls.Seeked> { onEvent?.invoke(MprisEvent.Seeked(bus)) },
                )
            } catch (e: Exception) {
                LogRing.add('W', "Linux-Media", "Could not listen to $bus: ${e.message}".take(300))
            }
            subscriptions[bus] = list
        }
    }

    private fun drop(bus: String) {
        synchronized(lock) { subscriptions.remove(bus) }?.forEach { runCatching { it.close() } }
    }

    private companion object {
        const val PATH = "/org/mpris/MediaPlayer2"
        const val PLAYER = "org.mpris.MediaPlayer2.Player"
    }
}

/** D-Bus variants (and the maps and lists of them) as plain Kotlin values. */
internal fun unwrap(v: Any?): Any? = when (v) {
    is Variant<*> -> unwrap(v.value)
    is Map<*, *> -> v.entries.associate { (k, x) -> k.toString() to unwrap(x) }
    is List<*> -> v.map(::unwrap)
    is Array<*> -> v.map(::unwrap)
    else -> v
}

internal fun unwrapAll(props: Map<String, Variant<*>>): Map<String, Any?> = props.mapValues { (_, v) -> unwrap(v) }
