package io.github.langkurst.ruru.sleep.sound

import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

/**
 * A map that many threads add to. Every change is applied to the latest contents and retried if another
 * thread got in first, so two adds at the same time never drop one (reading, adding, then storing back
 * the whole map would).
 */
@OptIn(ExperimentalAtomicApi::class)
class AtomicMap<V : Any> {
    private val ref = AtomicReference<Map<String, V>>(emptyMap())

    operator fun get(key: String): V? = ref.load()[key]

    fun containsKey(key: String): Boolean = ref.load().containsKey(key)

    fun put(key: String, value: V) {
        while (true) {
            val current = ref.load()
            if (ref.compareAndSet(current, current + (key to value))) return
        }
    }

    fun snapshot(): Map<String, V> = ref.load()
}
