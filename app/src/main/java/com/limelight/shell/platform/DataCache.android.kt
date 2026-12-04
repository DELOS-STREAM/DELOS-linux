package com.limelight.shell.platform

/** The memory cache of decoded images and lookups; DELOS for Linux has a class with the same API (shell-desktop platform). */
typealias LruCache<K, V> = android.util.LruCache<K, V>
