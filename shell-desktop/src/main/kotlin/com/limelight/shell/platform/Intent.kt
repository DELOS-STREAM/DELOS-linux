package com.limelight.shell.platform

/**
 * Android's Intent as the shell uses it on the desktop: a request with a target name ([className], the Android
 * activity's class name) and extras. [Context.startActivity] hands it to DELOS for Linux's host, which routes it by
 * [className] (for example the stream activity's extras start a stream there), with the same extra names as Android.
 */
class Intent(var action: String? = null) {
    constructor(other: Intent) : this(other.action) {
        className = other.className
        flags = other.flags
        data = other.data
        extras.putAll(other.extras)
    }

    /** Android's constructor of a view request: [action] on [data] (an art:// link given to DELOS for Linux). */
    constructor(action: String, data: Uri) : this(action) {
        this.data = data
    }

    /** The address the intent acts on (an art:// link), as Android's getData. */
    var data: Uri? = null
        private set

    var className: String? = null
        private set
    var flags: Int = 0
        private set
    private val extras = LinkedHashMap<String, Any?>()

    fun setClassName(@Suppress("UNUSED_PARAMETER") context: Context, className: String): Intent = apply { this.className = className }
    fun setFlags(flags: Int): Intent = apply { this.flags = flags }
    fun addFlags(flags: Int): Intent = apply { this.flags = this.flags or flags }
    fun putExtra(name: String, value: String?): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: Int): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: Long): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: Boolean): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: ByteArray?): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: Intent?): Intent = apply { extras[name] = value }
    fun putExtra(name: String, value: java.io.Serializable?): Intent = apply { extras[name] = value }
    fun putStringArrayListExtra(name: String, value: ArrayList<String>?): Intent = apply { extras[name] = value }
    fun hasExtra(name: String): Boolean = extras.containsKey(name)
    fun getSerializableExtra(name: String): java.io.Serializable? = extras[name] as? java.io.Serializable
    fun getByteArrayExtra(name: String): ByteArray? = extras[name] as? ByteArray
    /** The [Intent] extra [name] (Android's getParcelableExtra for a nested intent). */
    fun getIntentExtra(name: String): Intent? = extras[name] as? Intent
    @Suppress("UNCHECKED_CAST")
    fun getStringArrayListExtra(name: String): ArrayList<String>? = extras[name] as? ArrayList<String>
    fun getStringExtra(name: String): String? = extras[name] as? String
    fun getIntExtra(name: String, def: Int): Int = extras[name] as? Int ?: def
    fun getLongExtra(name: String, def: Long): Long = extras[name] as? Long ?: def
    fun getBooleanExtra(name: String, def: Boolean): Boolean = extras[name] as? Boolean ?: def
    fun removeExtra(name: String) { extras.remove(name) }

    companion object {
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_CLEAR_TASK = 0x00008000
        const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
        const val FLAG_ACTIVITY_NO_ANIMATION = 0x00010000
        const val FLAG_ACTIVITY_MULTIPLE_TASK = 0x08000000
        const val FLAG_ACTIVITY_REORDER_TO_FRONT = 0x00020000
    }
}
