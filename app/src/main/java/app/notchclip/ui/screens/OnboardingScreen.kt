package app.notchclip.ui.screens

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.VisibleForTesting
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.core.CaptureState
import app.notchclip.core.isBusy
import app.notchclip.model.ModelCatalog
import app.notchclip.model.ModelDownloadService
import app.notchclip.model.ModelState
import app.notchclip.overlay.CapsuleView
import app.notchclip.ui.SystemAccess
import app.notchclip.ui.components.AsciiArt
import app.notchclip.ui.components.ListRow
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.Panel
import app.notchclip.ui.components.PrimaryButton
import app.notchclip.ui.components.LiveRecordButton
import app.notchclip.ui.components.RecordButtonState
import app.notchclip.ui.components.SwitchRow
import app.notchclip.ui.components.TextAction
import app.notchclip.ui.components.ValueText
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin
import kotlin.random.Random

private const val STEPS = 5

/** @param initialStep only for render tests; the app always starts at the first step. */
@Composable
fun OnboardingScreen(onDone: () -> Unit, @VisibleForTesting initialStep: Int = 0) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(initialStep) }
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val active by graph.models.active.collectAsStateWithLifecycle()
    val states by graph.models.states.collectAsStateWithLifecycle()
    val hasMic = remember(tick) { SystemAccess.hasMic(ctx) }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }

    fun finish() {
        graph.appScope.launch { graph.settings.update { it.copy(onboardingDone = true) } }
        onDone()
    }

    androidx.activity.compose.BackHandler(enabled = step > 0) { step-- }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        // Progress dots
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.page, vertical = Space.m), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(STEPS) { i ->
                    Box(Modifier.height(4.dp).width(if (i == step) 22.dp else 8.dp).clip(CircleShape)
                        .background(if (i <= step) Nc.colors.ink else Nc.colors.surfaceSunken))
                }
            }
            if (step in 1..3 && active != null) TextAction("Skip", { step = STEPS - 1 }, color = Nc.colors.inkSecondary)
        }

        AnimatedContent(
            step, Modifier.weight(1f),
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(stiffness = 600f, dampingRatio = 0.9f)) { it / 5 * dir } + fadeIn(tween(200))) togetherWith fadeOut(tween(120))
            },
            label = "step",
        ) { st ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.page)) {
                when (st) {
                    0 -> Welcome()
                    1 -> StepModel(states, active?.id)
                    2 -> StepPermissions(hasMic, onAsk = {
                        val p = buildList {
                            add(Manifest.permission.RECORD_AUDIO)
                            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        permissions.launch(p.toTypedArray())
                    }, tick)
                    3 -> StepShortcuts(tick)
                    else -> StepTry()
                }
                // The space left above the button holds a quiet picture of the step. Each step is new
                // content here, so its picture decodes in again when the step changes.
                StepArt(st, Modifier.weight(1f))
            }
        }

        Column(Modifier.padding(Space.page)) {
            val (label, enabled) = when (step) {
                0 -> "Get started" to true
                1 -> (if (active != null) "Continue" else "Continue while it downloads") to true
                2 -> (if (hasMic) "Continue" else "Allow microphone") to true
                3 -> "Continue" to true
                else -> "Done" to true
            }
            PrimaryButton(label, {
                when {
                    step == 2 && !hasMic -> permissions.launch(buildList {
                        add(Manifest.permission.RECORD_AUDIO)
                        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                    }.toTypedArray())
                    step < STEPS - 1 -> step++
                    else -> finish()
                }
            }, Modifier.fillMaxWidth(), enabled = enabled)
        }
    }
}

@Composable
private fun Title(text: String, body: String) {
    Spacer(Modifier.height(Space.xxl))
    Text(text, style = Nc.type.display, color = Nc.colors.ink, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(Space.m))
    Text(body, style = Nc.type.body, color = Nc.colors.inkSecondary)
    Spacer(Modifier.height(Space.xxl))
}

@Composable
private fun Welcome() {
    Spacer(Modifier.height(Space.xxl))
    CapsuleDemo()
    Title("Say it.\nIt's on your clipboard.", "Watching a video and want the words? Shake your phone, talk or let the video play, then tap the capsule. NotchClip writes it down on your phone and copies it. You never open the app.")
}

/** The real overlay capsule, drawn under a fake camera dot and looping through its states. */
@Composable
fun CapsuleDemo(modifier: Modifier = Modifier) {
    val c = Nc.colors
    var view by remember { mutableStateOf<CapsuleView?>(null) }
    Box(
        modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(28.dp)).background(c.surfaceSunken),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(Modifier.padding(top = 18.dp).size(10.dp).clip(CircleShape).background(Color(0xFF0B0B0C)))
        AndroidView(
            factory = { context ->
                CapsuleView(context).also { v ->
                    v.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ -> v.setCenterX((r - l) / 2f) }
                    view = v
                }
            },
            modifier = Modifier.fillMaxWidth().height(64.dp).padding(top = 10.dp),
        )
    }
    val v = view ?: return
    LaunchedEffect(v) {
        while (isActive) {
            delay(500)
            v.showRecording(SystemClock.elapsedRealtime())
            val start = SystemClock.uptimeMillis()
            while (SystemClock.uptimeMillis() - start < 3200) {
                val t = (SystemClock.uptimeMillis() - start) / 1000f
                val speech = (0.5f + 0.35f * sin(t * 7.3f) * sin(t * 2.1f) + Random.nextFloat() * 0.25f).coerceIn(0f, 1f)
                v.pushLevel(speech)
                delay(50)
            }
            v.showProcessing(); delay(1300)
            v.showSuccess(); delay(1600)
            v.hide(); delay(900)
        }
    }
}

@Composable
private fun StepModel(states: Map<String, ModelState>, activeId: String?) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val spec = ModelCatalog.BASE_EN
    Title("Download the speech model", "NotchClip turns speech into text on your phone, with no internet needed afterwards. The English model is a one-time download. Wi-Fi is best.")
    ModelCard(
        spec, states[spec.id] ?: ModelState.NotInstalled, activeId == spec.id,
        onDownload = { ModelDownloadService.start(ctx, spec) },
        onPause = { graph.models.pause(spec) },
        onUse = { graph.appScope.launch { graph.models.select(spec.id) } },
        onDelete = { graph.appScope.launch { graph.models.delete(spec) } },
    )
    Spacer(Modifier.height(Space.m))
    Text("Other sizes and importing from a file are in Settings › Speech model.", style = Nc.type.caption, color = Nc.colors.inkTertiary)
}

@Composable
private fun StepPermissions(hasMic: Boolean, onAsk: () -> Unit, tick: Int) {
    val ctx = LocalContext.current
    val notif = remember(tick) { SystemAccess.notificationsOn(ctx) }
    Title("Microphone and notifications", "NotchClip listens only while you record. While Ready mode is on, Android shows a notification. You can stop it there at any time.")
    Panel {
        ListRow("Microphone", subtitle = "To hear you and the video you're watching.", icon = NcIcons.Mic, onClick = if (hasMic) null else onAsk) {
            ValueText(if (hasMic) "Allowed" else "Not yet")
        }
        ListRow("Notifications", subtitle = "Record and Stop buttons, and status.", icon = NcIcons.Info, onClick = if (notif) null else onAsk) {
            ValueText(if (notif) "Allowed" else "Not yet")
        }
    }
    if (!hasMic) {
        Spacer(Modifier.height(Space.m))
        TextAction("Denied before? Open app settings", { SystemAccess.appDetails(ctx) }, color = Nc.colors.inkSecondary)
    }
}

@Composable
private fun StepShortcuts(tick: Int) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val overlay = remember(tick) { SystemAccess.canDrawOverlays(ctx) }
    Title("Start from anywhere", "Pick how you start recording while another app is open. You can change this later.")
    Panel {
        SwitchRow("Shake to record", s.shakeEnabled, { v -> graph.appScope.launch { graph.settings.update { it.copy(shakeEnabled = v) } } },
            subtitle = "Two quick shakes start. Shake again to stop.", icon = NcIcons.Shake)
        ListRow("Show capsule over apps", subtitle = "So you can see it's recording and tap to stop.", icon = NcIcons.Notch,
            onClick = if (overlay) null else ({ SystemAccess.openOverlaySettings(ctx) })) { ValueText(if (overlay) "Allowed" else "Allow") }
        ListRow("Quick Settings tile", subtitle = "One tap from the notification shade.", icon = NcIcons.Tile,
            onClick = { SystemAccess.requestTile(ctx) { } }) { ValueText(if (SystemAccess.canRequestTile) "Add" else "Add manually") }
    }
}

@Composable
private fun StepTry() {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val state by graph.controller.state.collectAsStateWithLifecycle()
    val active by graph.models.active.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val running by graph.controller.serviceRunning.collectAsStateWithLifecycle()
    Title("Try it", if (active == null) "The model is still downloading. You can finish setup now and try it once it's ready." else "Tap the button and say a sentence, then tap again. The text lands on your clipboard.")
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LiveRecordButton(
            when {
                active == null || !SystemAccess.hasMic(ctx) -> RecordButtonState.Disabled
                state is CaptureState.Recording -> RecordButtonState.Recording
                state.isBusy -> RecordButtonState.Working
                else -> RecordButtonState.Idle
            },
            { HomeActions.record(ctx, graph) }, size = 88.dp,
        )
    }
    Spacer(Modifier.height(Space.l))
    val copied = state as? CaptureState.Copied
    if (copied != null) Text("“${copied.preview}”", style = Nc.type.reading, color = Nc.colors.ink)
    if (state is CaptureState.NoSpeech) Text("No speech detected. Try a little louder.", style = Nc.type.body, color = Nc.colors.inkSecondary)
    Spacer(Modifier.height(Space.xl))
    Panel {
        SwitchRow("Ready mode", settings.readyMode && running, { v -> HomeActions.setReady(ctx, graph, v) },
            subtitle = "Keep NotchClip ready so shortcuts work in any app.", enabled = active != null && SystemAccess.hasMic(ctx))
    }
}

/*
 * ASCII pictures for the empty space under each step. Plain ASCII only, at most 34 columns so they
 * fit a 360 dp wide phone. They stay in the tertiary ink; the accent marks only the record dot.
 */
/** Your voice (a record dot and sound bars) becoming lines of text on a clipboard. */
private val ClipboardArt = listOf(
    "                     .--[==]--.",
    "      |   |          |        |",
    "    | | | | |        | ------ |",
    " o  | | | | | | |  > | ---- - |",
    "    | | | | |        | -----  |",
    "      |   |          | ---    |",
    "                     '--------'",
)

private val ModelArt = listOf(
    "     | | | | | |     ",
    "   .-------------.   ",
    " --|      |      |-- ",
    " --|    \\ | /    |-- ",
    " --|     \\|/     |-- ",
    " --|      '      |-- ",
    "   '-------------'   ",
    "     | | | | | |     ",
)

private val MicArt = listOf(
    "         .---.         ",
    "        /:::::\\        ",
    "   (    |:::::|    )   ",
    "  ((    |:::::|    ))  ",
    "   (    \\:::::/    )   ",
    "      \\  '---'  /      ",
    "       '-.___.-'       ",
    "           |           ",
    "        ---'---        ",
)

private val ShakeArt = listOf(
    "         .---------.         ",
    "    (    |    o    |    )    ",
    "   ((    |         |    ))   ",
    "  (((    |         |    )))  ",
    "   ((    |         |    ))   ",
    "    (    |         |    )    ",
    "         |   ---   |         ",
    "         '---------'         ",
)

private val AnyAppArt = listOf(
    ".------------------------------.",
    "|     ( @  :|||:|:  0:03 )     |",
    "|                              |",
    "|            |`.               |",
    "|            |  >              |",
    "|            |.'               |",
    "|                              |",
)

/** Draws [step]'s picture centred in the space it is given, smaller on short screens, or not at all. */
@Composable
private fun StepArt(step: Int, modifier: Modifier = Modifier) {
    val art = when (step) {
        0 -> ClipboardArt
        1 -> ModelArt
        2 -> MicArt
        3 -> ShakeArt
        else -> AnyAppArt
    }
    BoxWithConstraints(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val rows = art.size
        val (font, line) = when {
            maxHeight >= 16.dp * rows + Space.xxl * 3 -> 13.5.sp to 16.dp
            maxHeight >= 13.dp * rows + Space.xxl * 2 -> 11.sp to 13.dp
            maxHeight >= 10.dp * rows + Space.m * 2 -> 8.5.sp to 10.dp
            else -> return@BoxWithConstraints
        }
        AsciiArt(art, fontSize = font, lineHeight = line, accent = setOf('@', 'o'))
    }
}
