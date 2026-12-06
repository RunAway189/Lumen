package dev.odinportal.lumen.privileged

/** What turning Lumen's own accessibility service back on did (D-4). Only [Enabled] and [AlreadyOn] mean it is on. */
sealed interface AccessibilityEnableResult {
    /** It was off (or Android's accessibility switch was) and the service is listed and switched on now. */
    data object Enabled : AccessibilityEnableResult

    /** It was on already: nothing was written. */
    data object AlreadyOn : AccessibilityEnableResult

    /** The service wouldn't write: Lumen's service isn't an accessibility service of its package, or the list is malformed. */
    data object Refused : AccessibilityEnableResult

    /** No backend can write it now. */
    data class Unavailable(val state: PrivilegedState) : AccessibilityEnableResult

    data class Failed(val reason: String) : AccessibilityEnableResult
}

/**
 * The rules for putting Lumen's own accessibility service back in Android's enabled list after a force-stop took it out
 * (D-4, ADR-0019 amendment 2). The caller names nothing: the one component written is Lumen's package (the package the
 * privileged service runs for) and [PrivilegedApi.OWN_ACCESSIBILITY_SERVICE]. Every other entry of the list is kept as it
 * is, in its order; nothing is ever removed.
 */
internal object OwnAccessibilityPolicy {
    const val ENABLED_SERVICES = "enabled_accessibility_services"
    const val ACCESSIBILITY_ENABLED = "accessibility_enabled"
    const val SWITCH_ON = "1"

    /** Far more than every service a device could list; a longer value is left alone. */
    const val MAX_VALUE_LENGTH = 4_096

    const val REPLY_ALREADY_ON = 0
    const val REPLY_ENABLED = 1
    const val REPLY_REFUSED = -1
    const val REPLY_FAILED = -2

    /** What Android writes there: flattened component names joined by ':'. Anything else is never written back. */
    private val listPattern = Regex("[A-Za-z0-9_.$/:]*")

    /** Lumen's service as Android lists it, from [ownPackage]; null when that isn't a well-formed package name. */
    fun component(ownPackage: String): String? =
        if (AppFreezePolicy.isValidPackageName(ownPackage)) "$ownPackage/${PrivilegedApi.OWN_ACCESSIBILITY_SERVICE}" else null

    /** Whether [enabled] lists [component], in its full or short (`package/.Class`) form. */
    fun isListed(enabled: String?, component: String): Boolean {
        val wanted = parse(component) ?: return false
        return enabled.orEmpty().split(':').any { parse(it) == wanted }
    }

    /**
     * The list with [component] added at the end, or null when it is listed already. Fails with [Malformed] when the list
     * holds anything a flattened component name can't, or would grow past [MAX_VALUE_LENGTH].
     */
    fun withService(enabled: String?, component: String): String? {
        val current = enabled.orEmpty()
        if (!listPattern.matches(current) || parse(component) == null) throw Malformed()
        if (isListed(current, component)) return null
        val kept = current.trimEnd(':')
        val updated = if (kept.isEmpty()) component else "$kept:$component"
        if (updated.length > MAX_VALUE_LENGTH) throw Malformed()
        return updated
    }

    fun decodeReply(reply: Int): AccessibilityEnableResult = when (reply) {
        REPLY_ENABLED -> AccessibilityEnableResult.Enabled
        REPLY_ALREADY_ON -> AccessibilityEnableResult.AlreadyOn
        REPLY_REFUSED -> AccessibilityEnableResult.Refused
        REPLY_FAILED -> AccessibilityEnableResult.Failed("the accessibility list could not be written")
        else -> AccessibilityEnableResult.Failed("unknown reply $reply")
    }

    /** `package/Class` or `package/.Class` as (package, full class); null when it isn't one. */
    private fun parse(flattened: String): Pair<String, String>? {
        val slash = flattened.indexOf('/')
        if (slash <= 0 || slash == flattened.length - 1) return null
        val pkg = flattened.substring(0, slash)
        val cls = flattened.substring(slash + 1)
        return pkg to if (cls.startsWith(".")) pkg + cls else cls
    }

    class Malformed : Exception("the accessibility list holds something other than component names")
}
