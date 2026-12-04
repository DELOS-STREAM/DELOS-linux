package com.limelight.shell.platform

/**
 * Android's LruCache for DELOS for Linux: at most [maxSize] in the units of [sizeOf] (1 per entry unless overridden), the least
 * recently used entries dropped first. Thread safe, like Android's; [entryRemoved] hears every dropped or replaced value.
 */
open class LruCache<K : Any, V : Any>(private var maxSize: Int) {
    private val map = LinkedHashMap<K, V>(0, 0.75f, true)
    private var size = 0

    init { require(maxSize > 0) { "maxSize <= 0" } }

    operator fun get(key: K): V? {
        synchronized(this) { map[key]?.let { return it } }
        val created = create(key) ?: return null
        val previous = synchronized(this) {
            map.put(key, created)?.also { map[key] = it } ?: run { size += safeSizeOf(key, created); null }
        }
        if (previous != null) {
            entryRemoved(false, key, created, previous)
            return previous
        }
        trimToSize(maxSize)
        return created
    }

    fun put(key: K, value: V): V? {
        val previous = synchronized(this) {
            size += safeSizeOf(key, value)
            map.put(key, value)?.also { size -= safeSizeOf(key, it) }
        }
        if (previous != null) entryRemoved(false, key, previous, value)
        trimToSize(maxSize)
        return previous
    }

    fun remove(key: K): V? {
        val previous = synchronized(this) { map.remove(key)?.also { size -= safeSizeOf(key, it) } }
        if (previous != null) entryRemoved(false, key, previous, null)
        return previous
    }

    fun trimToSize(maxSize: Int) {
        while (true) {
            val (key, value) = synchronized(this) {
                if (size <= maxSize || map.isEmpty()) return
                val eldest = map.entries.iterator().next()
                map.remove(eldest.key)
                size -= safeSizeOf(eldest.key, eldest.value)
                eldest.key to eldest.value
            }
            entryRemoved(true, key, value, null)
        }
    }

    fun resize(maxSize: Int) {
        require(maxSize > 0) { "maxSize <= 0" }
        synchronized(this) { this.maxSize = maxSize }
        trimToSize(maxSize)
    }

    fun evictAll() = trimToSize(-1)

    @Synchronized fun size(): Int = size
    @Synchronized fun maxSize(): Int = maxSize
    @Synchronized fun snapshot(): Map<K, V> = LinkedHashMap(map)

    protected open fun sizeOf(key: K, value: V): Int = 1
    protected open fun create(key: K): V? = null
    protected open fun entryRemoved(evicted: Boolean, key: K, oldValue: V, newValue: V?) {}

    private fun safeSizeOf(key: K, value: V): Int = sizeOf(key, value).also { check(it >= 0) { "Negative size: $key=$value" } }
}
