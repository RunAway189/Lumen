package dev.odinportal.lumen.home.launch

import android.content.Context
import android.content.res.Resources
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/** What [ForceStopMatch] needs of an on-screen view; [AccessibilityNodeInfo] in the app, fake trees in tests. */
interface UiNode {
    val viewId: String?
    val text: CharSequence?
    val description: CharSequence?
    val isVisible: Boolean
    val isClickable: Boolean
    val isEnabled: Boolean
    val parent: UiNode?
    val children: List<UiNode>
    fun click(): Boolean
}

class AccessibilityUiNode(private val node: AccessibilityNodeInfo) : UiNode {
    override val viewId: String? get() = node.viewIdResourceName
    override val text: CharSequence? get() = node.text
    override val description: CharSequence? get() = node.contentDescription
    override val isVisible: Boolean get() = node.isVisibleToUser
    override val isClickable: Boolean get() = node.isClickable
    override val isEnabled: Boolean get() = node.isEnabled
    override val parent: UiNode? get() = node.parent?.let(::AccessibilityUiNode)
    override val children: List<UiNode> get() = (0 until node.childCount).mapNotNull { node.getChild(it)?.let(::AccessibilityUiNode) }
    override fun click(): Boolean = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
}

/**
 * Settings' words for the App info Force stop button and its confirmation. [localForceStop] and [localConfirm] come from
 * the Settings app's own resources (so they are in the device's language); the English words are only a last resort.
 */
class ForceStopLabels(
    val localForceStop: Set<String>,
    val localConfirm: Set<String>,
) {
    val forceStop: Set<String> = normalised(localForceStop + ENGLISH_FORCE_STOP)
    val confirm: Set<String> = normalised(localConfirm + ENGLISH_CONFIRM)
    internal val hasLocalForceStop = localForceStop.any { it.isNotBlank() }

    companion object {
        val ENGLISH_FORCE_STOP = setOf("Force stop")
        val ENGLISH_CONFIRM = setOf("OK")

        /** Case, spacing and a trailing "?" or "…" don't matter (old Settings showed buttons in capitals). */
        fun normalise(text: CharSequence): String =
            text.toString().replace(' ', ' ').trim().trimEnd('?', '？', '…', '.').trim()
                .replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

        private fun normalised(texts: Set<String>) = texts.filter { it.isNotBlank() }.map(::normalise).toSet()
    }
}

/**
 * Finds the App info Force stop button and the confirmation's OK, in any language: by view id first (with Settings'
 * own label when it can be checked), then by Settings' own label, and by the id alone only when nothing contradicts it.
 */
object ForceStopMatch {
    /**
     * App info's action buttons (SettingsLib ActionButtonsPreference since Android 10: button3 is Force stop), and the
     * older ids. An id alone never presses a button whose label is a different known word (button2 is Uninstall).
     */
    val FORCE_STOP_IDS = setOf(
        "com.android.settings:id/button3",
        "com.android.settings:id/force_stop_button",
        "com.android.settings:id/right_button",
    )

    /** The confirmation is an AlertDialog: its positive button. Not Settings' own button1 (App info's Open). */
    val CONFIRM_IDS = setOf("android:id/button1")

    private const val MAX_NODES = 800

    fun forceStopButton(roots: List<UiNode>, labels: ForceStopLabels): UiNode? =
        find(roots, FORCE_STOP_IDS, labels.forceStop, idAloneOk = { label -> label == null || !labels.hasLocalForceStop })

    /** The confirmation's positive button: a dialog's button1 is OK whatever it says. */
    fun confirmButton(roots: List<UiNode>, labels: ForceStopLabels): UiNode? =
        find(roots, CONFIRM_IDS, labels.confirm, idAloneOk = { true })

    /**
     * The best match over [roots]: id and label, then label, then id with [idAloneOk] (given the node's own label, null
     * when it has none). Each comes back as the view that takes the click (Compose puts the label inside it).
     */
    private fun find(roots: List<UiNode>, ids: Set<String>, labels: Set<String>, idAloneOk: (String?) -> Boolean): UiNode? {
        var byLabel: UiNode? = null
        var byId: UiNode? = null
        for (node in visible(roots)) {
            val idMatch = node.viewId in ids
            val label = label(node)
            val labelMatch = label != null && label in labels
            if (idMatch && labelMatch) return clickable(node)
            if (labelMatch && byLabel == null) byLabel = clickable(node)
            if (idMatch && byId == null && idAloneOk(label)) byId = clickable(node)
        }
        return byLabel ?: byId
    }

    /** The node's own text or description, else its single labelled descendant's (a button holding a text view). */
    private fun label(node: UiNode): String? {
        own(node)?.let { return it }
        val inside = mutableListOf<String>()
        val queue = ArrayDeque(node.children)
        var visited = 0
        while (queue.isNotEmpty() && visited < 20) {
            val child = queue.removeFirst()
            visited++
            own(child)?.let(inside::add)
            queue.addAll(child.children)
        }
        return inside.singleOrNull()
    }

    private fun own(node: UiNode): String? =
        (node.text?.takeIf { it.isNotBlank() } ?: node.description?.takeIf { it.isNotBlank() })
            ?.let(ForceStopLabels::normalise)

    private fun visible(roots: List<UiNode>): Sequence<UiNode> = sequence {
        val queue = ArrayDeque(roots)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisible) yield(node)
            queue.addAll(node.children)
        }
    }

    /** The node itself when it takes clicks, else the nearest ancestor that does. */
    private fun clickable(node: UiNode): UiNode? {
        var current: UiNode? = node
        var depth = 0
        while (current != null && depth < 6) {
            if (current.isClickable) return current
            current = current.parent
            depth++
        }
        return null
    }
}

/** Reads [ForceStopLabels] from the Settings app's own resources, in the device's language. */
object SettingsLabels {
    const val SETTINGS = "com.android.settings"

    fun read(context: Context): ForceStopLabels {
        val settings = runCatching { context.packageManager.getResourcesForApplication(SETTINGS) }.getOrNull()
        fun settingsString(name: String): String? = settings?.let { res ->
            val id = res.getIdentifier(name, "string", SETTINGS)
            if (id == 0) null else runCatching { res.getString(id) }.getOrNull()
        }
        return ForceStopLabels(
            localForceStop = setOfNotNull(settingsString("force_stop")),
            localConfirm = setOfNotNull(
                settingsString("dlg_ok"),
                settingsString("okay"),
                runCatching { Resources.getSystem().getString(android.R.string.ok) }.getOrNull(),
            ),
        )
    }
}

/**
 * One Force stop in progress on the App info page: press the button, then the confirmation. [pressedButton] says whether
 * the confirmation may be open (a clean give-up then needs one more Back). Main thread.
 */
class ForceStop(
    private val labels: ForceStopLabels,
    private val onDone: (Boolean) -> Unit,
) {
    var pressedButton = false
        private set
    private var finished = false

    /** [settingsRoots]: the root views of the windows Settings has on screen now. */
    fun step(settingsRoots: List<UiNode>) {
        if (finished || settingsRoots.isEmpty()) return
        if (!pressedButton) {
            val target = ForceStopMatch.forceStopButton(settingsRoots, labels) ?: return
            if (!target.isEnabled) {
                // Already stopped: nothing left of the game to end.
                finish(true)
                return
            }
            pressedButton = target.click()
            return
        }
        val ok = ForceStopMatch.confirmButton(settingsRoots, labels) ?: return
        if (ok.click()) finish(true)
    }

    fun finish(ok: Boolean) {
        if (finished) return
        finished = true
        onDone(ok)
    }
}
