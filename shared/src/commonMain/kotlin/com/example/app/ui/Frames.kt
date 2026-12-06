package com.example.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.example.app.data.Session
import com.example.app.host.AgentizHost
import cx.m42.superizer.app.AppChrome
import cx.m42.superizer.app.AppInstance
import cx.m42.superizer.app.AppLayout
import cx.m42.superizer.app.AppWidth
import cx.m42.superizer.kit.Crumb
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.PageHeader
import cx.m42.superizer.kit.palette
import cx.m42.superizer.runtime.InstanceRuntime
import cx.m42.superizer.runtime.require
import cx.m42.superizer.ui.platform.SystemBackHandler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * One screen standing on an app's first one: a task, a run, a project's task list.
 *
 * Deliberately data and nothing else — a [kind] and string [args] — so the stack of an app
 * serialises into its snapshot without a registry of classes, and so a screen another module draws
 * (`task` and `run` live in `:screens`) can be opened by an app that has never seen its code.
 * [title] is what the bar and the crumbs say; a screen that learns a better one once its data
 * arrives calls [FrameNav.retitle].
 */
@Serializable
data class Frame(
    val kind: String,
    val args: Map<String, String> = emptyMap(),
    val title: String? = null,
) {
    fun arg(name: String): String? = args[name]?.takeIf { it.isNotEmpty() }
}

/** The frames more than one app opens, and the one spelling of their arguments. */
object Frames {
    const val TASK: String = "task"
    const val RUN: String = "run"

    const val PROJECT_ID: String = "projectId"
    const val PROJECT_NAME: String = "projectName"
    const val TASK_ID: String = "taskId"
    const val RUN_ID: String = "runId"
    const val RUN_NUMBER: String = "runNumber"

    /** A task's page. The project is carried only for the crumbs and may be unknown (a notification). */
    fun task(projectId: String?, projectName: String?, taskId: String, title: String? = null): Frame =
        Frame(TASK, args(PROJECT_ID to projectId, PROJECT_NAME to projectName, TASK_ID to taskId), title)

    /** A run's page. [runNumber] is only along for the title; the run is looked up by [runId]. */
    fun run(
        projectId: String?,
        projectName: String?,
        taskId: String,
        runId: String,
        runNumber: Int? = null,
        title: String? = null,
    ): Frame = Frame(
        RUN,
        args(
            PROJECT_ID to projectId,
            PROJECT_NAME to projectName,
            TASK_ID to taskId,
            RUN_ID to runId,
            RUN_NUMBER to runNumber?.toString(),
        ),
        title,
    )

    fun args(vararg pairs: Pair<String, String?>): Map<String, String> =
        pairs.mapNotNull { (k, v) -> v?.takeIf { it.isNotEmpty() }?.let { k to it } }.toMap()
}

/** What a screen may ask of the stack it stands in. */
interface FrameNav {
    /** The frames above the app's first screen, bottom to top. Empty: the first screen is showing. */
    val frames: StateFlow<List<Frame>>

    /** Pushes [frame] on top; back returns to where this was called from. */
    fun open(frame: Frame)

    /** One step back. False when already on the first screen — then back is the host's business. */
    fun back(): Boolean

    /** Back to the frame at [index] of [frames]; −1 is the app's first screen. */
    fun backTo(index: Int)

    /** The first frame from the top that is a [kind], if the reader has been there already. */
    fun find(kind: String, match: (Frame) -> Boolean = { true }): Int =
        frames.value.indexOfLast { it.kind == kind && match(it) }

    /** Names [frame] once its data is known: the bar and the crumbs follow. */
    fun retitle(frame: Frame, title: String)
}

/** The stack of the app this composable is drawn in. */
val LocalFrameNav = staticCompositionLocalOf<FrameNav> { error("No FrameNav: not inside a StackInstance") }

/** The host's service, for composables too deep to be handed it. */
val LocalAgentizHost = staticCompositionLocalOf<AgentizHost> { error("No AgentizHost: not inside a StackInstance") }

/**
 * False while another frame covers this one. A covered screen stays composed — its scroll, its
 * filter and its draft are there when the reader comes back — but it must stop polling: gate every
 * refresh loop on this.
 */
val LocalFrameActive = staticCompositionLocalOf { true }

/** The crumbs of the screen being drawn: the app, then each frame; the last one has no click. */
val LocalCrumbs = staticCompositionLocalOf<List<Crumb>> { emptyList() }

/** What a registered frame screen is handed. */
class FrameScope(val frame: Frame, val session: Session, val nav: FrameNav, val host: AgentizHost)

/**
 * The screens a [Frame.kind] is drawn by. `:screens` registers `task` and `run` once, at host start
 * (`AgentizScreens.register()`); an app's own kinds are drawn by its [StackInstance.FrameContent].
 *
 * A registry rather than a dependency: an app that only *opens* a task does not compile against the
 * task screen, so the two can change apart.
 */
object FrameScreens {
    private val screens = mutableMapOf<String, @Composable (FrameScope) -> Unit>()

    fun register(kind: String, screen: @Composable (FrameScope) -> Unit) {
        screens[kind] = screen
    }

    fun of(kind: String): (@Composable (FrameScope) -> Unit)? = screens[kind]
}

/**
 * An app whose screens stand on one another: a first screen ([Root]) and a stack of [Frame]s over
 * it. It keeps the stack, tells the host's bar what to say and whether back is the app's, and
 * writes the stack into the snapshot so a process death or a switch to another app returns here.
 *
 * As wide as the window ([AppWidth.Adaptive]): every screen is a kit `Page`, which keeps its own
 * column readable, and on a tablet or a desktop heads itself with [ScreenHeader].
 */
abstract class StackInstance(
    protected val runtime: InstanceRuntime,
    initial: List<Frame> = emptyList(),
) : AppInstance(), FrameNav {

    val host: AgentizHost = runtime.require(AgentizHost.Key)

    private val _frames = MutableStateFlow(initial)
    final override val frames: StateFlow<List<Frame>> get() = _frames.asStateFlow()

    private val _chrome = MutableStateFlow(AppChrome())
    final override val chrome: StateFlow<AppChrome> get() = _chrome.asStateFlow()

    private val _layout = MutableStateFlow(AppLayout(width = AppWidth.Adaptive))
    final override val layout: StateFlow<AppLayout> get() = _layout.asStateFlow()

    /** The app's own name in the reader's language: the first crumb, and where back leads from the first frame. */
    protected abstract fun rootTitle(): String

    /** What a frame is called before (or without) a title of its own. */
    protected open fun defaultTitle(frame: Frame): String? = null

    init {
        sync()
    }

    private fun sync() {
        val stack = _frames.value
        val top = stack.lastOrNull()
        _chrome.value = AppChrome(title = top?.let { titleOf(it) }, canGoBack = stack.isNotEmpty())
        val below = if (stack.size > 1) titleOf(stack[stack.size - 2]) else rootTitle()
        _layout.value = AppLayout(width = AppWidth.Adaptive, upTitle = if (stack.isEmpty()) null else below)
    }

    fun titleOf(frame: Frame): String = frame.title ?: defaultTitle(frame) ?: rootTitle()

    /** Called when the language changes under an open app, so the bar is not left in the old one. */
    fun retitleAll() = sync()

    final override fun open(frame: Frame) {
        _frames.value = _frames.value + frame
        sync()
    }

    final override fun back(): Boolean {
        if (_frames.value.isEmpty()) return false
        _frames.value = _frames.value.dropLast(1)
        sync()
        return true
    }

    final override fun backTo(index: Int) {
        _frames.value = _frames.value.take((index + 1).coerceAtLeast(0))
        sync()
    }

    final override fun retitle(frame: Frame, title: String) {
        if (title.isBlank()) return
        val stack = _frames.value
        // By identity of content: the same frame may be on the stack once only at a given depth.
        val index = stack.indexOfLast { it.kind == frame.kind && it.args == frame.args }
        if (index < 0 || stack[index].title == title) return
        _frames.value = stack.toMutableList().also { it[index] = it[index].copy(title = title) }
        sync()
    }

    /** Replaces the whole stack — a deep link or a notification names where to stand. */
    protected fun reset(stack: List<Frame>) {
        _frames.value = stack
        sync()
    }

    // ------------------------------------------------------------------ the snapshot

    /** More for the snapshot than the stack: the selected tab, a filter. */
    protected open fun saveExtra(): JsonObject? = null

    protected open fun restoreExtra(state: JsonObject) {}

    final override fun saveState(): JsonObject = buildJsonObject {
        put(KEY_FRAMES, StackJson.encodeToJsonElement(ListSerializer(Frame.serializer()), _frames.value))
        saveExtra()?.let { put(KEY_EXTRA, it) }
    }

    final override fun restore(state: JsonObject) {
        // An older build's shape, or none: the first screen, which is always a right answer.
        state[KEY_FRAMES]?.let { raw ->
            runCatching { StackJson.decodeFromJsonElement(ListSerializer(Frame.serializer()), raw) }
                .getOrNull()?.let { reset(it) }
        }
        (state[KEY_EXTRA] as? JsonObject)?.let { runCatching { restoreExtra(it) } }
    }

    // ------------------------------------------------------------------ the screens

    /** The app's first screen. */
    @Composable
    protected abstract fun Root()

    /** A frame of the app's own [Frame.kind]; return false for one it does not know. */
    @Composable
    protected open fun FrameContent(scope: FrameScope): Boolean = false

    @Composable
    final override fun Content() {
        val stack by frames.collectAsState()
        val session by host.session.collectAsState()
        val rootCrumb = Crumb(rootTitle()) { backTo(-1) }
        CompositionLocalProvider(LocalFrameNav provides this, LocalAgentizHost provides host) {
            Box(Modifier.fillMaxSize()) {
                Layer(covered = stack.isNotEmpty(), enter = false) {
                    CompositionLocalProvider(LocalCrumbs provides emptyList()) { Root() }
                }
                stack.forEachIndexed { index, frame ->
                    // Keyed by position and place, not by title: a retitle must not rebuild the screen.
                    key(index, frame.kind, frame.args) {
                        val crumbs = remember(stack, index) {
                            listOf(rootCrumb) + stack.take(index + 1).mapIndexed { i, f ->
                                Crumb(titleOf(f), if (i == index) null else ({ backTo(i) }))
                            }
                        }
                        Layer(covered = index != stack.lastIndex, enter = true) {
                            CompositionLocalProvider(LocalCrumbs provides crumbs) {
                                val scope = FrameScope(frame, session, this@StackInstance, host)
                                if (!FrameContent(scope)) {
                                    val screen = FrameScreens.of(frame.kind)
                                    if (screen != null) screen(scope) else CenterMessage(frame.kind)
                                }
                            }
                        }
                    }
                }
            }
            // One way back for the whole stack: the shell's arrow, the system gesture and the crumbs
            // all end here. Disabled on the first screen, where back is the host's.
            SystemBackHandler(enabled = stack.isNotEmpty()) { back() }
        }
    }

    private companion object {
        const val KEY_FRAMES = "frames"
        const val KEY_EXTRA = "extra"
        val StackJson = Json { ignoreUnknownKeys = true }
    }
}

/**
 * One screen of the stack. A covered one keeps its place in the composition — and so its state —
 * but is neither drawn nor read out, takes no taps, and is told to stop polling.
 */
@Composable
private fun Layer(covered: Boolean, enter: Boolean, content: @Composable () -> Unit) {
    val shift = remember { Animatable(if (enter) 1f else 0f) }
    LaunchedEffect(Unit) { if (enter) shift.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) }
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = shift.value * size.width * 0.25f
                alpha = 1f - shift.value
            }
            .background(Kit.palette.canvas)
            .then(if (covered) Modifier.drawWithContent { }.clearAndSetSemantics { } else Modifier)
            // A screen under another one must not receive what falls through its gaps.
            .pointerInput(Unit) { }
            .testTag(if (covered) "frame:covered" else "frame:top"),
    ) {
        CompositionLocalProvider(LocalFrameActive provides !covered, content = content)
    }
}

/**
 * The top of a screen: the kit's `PageHeader` with the crumbs of the stack. Every screen of every
 * app starts with it — the title is the name of the destination or of the record, never an id.
 * Crumbs show wherever the window is wider than a phone (there the host draws no bar over an app);
 * on a phone the host's arrow is the way back.
 */
@Composable
fun ScreenHeader(
    title: String,
    description: String? = null,
    leading: (@Composable () -> Unit)? = null,
    badge: (@Composable () -> Unit)? = null,
    meta: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
) {
    PageHeader(
        title = title,
        description = description,
        crumbs = LocalCrumbs.current,
        leading = leading,
        badge = badge,
        meta = meta,
        actions = actions,
    )
}
