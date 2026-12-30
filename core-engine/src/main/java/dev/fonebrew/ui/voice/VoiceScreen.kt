package dev.fonebrew.ui.voice

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.asystemofcells.hyle.cells.HyleGlyph
import com.asystemofcells.hyle.cells.HyleGlyphButton
import com.asystemofcells.hyle.cells.HylePill
import com.asystemofcells.hyle.cells.LocalHyleReducedMotion
import com.asystemofcells.hyle.theme.LocalHyleColors
import com.asystemofcells.hyle.theme.LocalHyleRoles
import dev.fonebrew.domain.Role as TurnRole
import dev.fonebrew.domain.voice.VoiceChat
import dev.fonebrew.domain.voice.VoicePhase
import dev.fonebrew.domain.voice.VoiceProblem
import dev.fonebrew.domain.voice.VoiceSession
import dev.fonebrew.domain.voice.VoiceState
import dev.fonebrew.service.PhoneEars
import dev.fonebrew.service.PhoneMouth
import dev.fonebrew.domain.tree.CutShort
import dev.fonebrew.ui.ChatViewModel
import dev.fonebrew.ui.GenPhase
import dev.fonebrew.ui.theme.ModelMark
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The line under the cell: what is happening, and what a tap would do about it. */
fun voiceLine(phase: VoicePhase, loading: Boolean): String = when {
    phase == VoicePhase.THINKING && loading -> "Getting the model ready. The first time takes longest"
    phase == VoicePhase.LISTENING -> "Listening"
    phase == VoicePhase.THINKING -> "Thinking"
    phase == VoicePhase.SPEAKING -> "Tap to interrupt"
    phase == VoicePhase.MUTED -> "Muted. Tap to talk"
    phase == VoicePhase.PAUSED -> "Tap to talk"
    else -> "Tap to try again"
}

/** Why it can't go on, in words that say what to do about it. */
internal fun problemText(problem: VoiceProblem, canFetchLanguage: Boolean): String = when (problem) {
    VoiceProblem.NO_EARS -> "This phone can't turn speech into text by itself. Fonebrew won't send your voice anywhere, so voice mode needs an app like Speech Services by Google, with its offline language installed."
    VoiceProblem.LANGUAGE_MISSING ->
        if (canFetchLanguage) "This phone hasn't got its offline language for speech yet. Get it once and voice mode works without a connection."
        else "This phone hasn't got its offline language for speech yet. Add it in the phone's settings, under voice input."
    VoiceProblem.NO_MICROPHONE -> "Fonebrew needs the microphone for this. It listens only while this screen is open."
    VoiceProblem.HEARING -> "It couldn't hear you just then."
    VoiceProblem.REPLY -> "The model didn't answer."
}

/**
 * A spoken conversation with the model the chat uses. What is said lands in the chat like any other
 * turn. The microphone is open only while this says "Listening", on the phone's own recognizer, and
 * closes when the app leaves the screen.
 */
@Composable
fun VoiceScreen(viewModel: ChatViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chat by viewModel.uiState.collectAsState()
    var state by remember { mutableStateOf(VoiceState()) }
    var muted by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var hasVoice by remember { mutableStateOf(true) }
    var fetching by remember { mutableStateOf(false) }

    // The reply being waited for: the id of the last answer before it, so an old one is never read.
    val wait = remember { object { var on = false; var before: String? = null } }
    val ears = remember { PhoneEars(context) { level = it } }
    val mouth = remember { PhoneMouth(context) { hasVoice = it } }
    val session = remember {
        lateinit var made: VoiceSession
        made = VoiceSession(ears, mouth, object : VoiceChat {
            override fun send(text: String) {
                scope.launch {
                    // An interrupted reply takes a moment to wind down before the next can start.
                    withTimeoutOrNull(8_000) { viewModel.uiState.first { it.genPhase == GenPhase.IDLE } }
                    wait.before = viewModel.uiState.value.steps.lastOrNull { it.node.role == TurnRole.ASSISTANT }?.node?.id
                    viewModel.clearError()
                    wait.on = viewModel.sendSpoken(text)
                    if (!wait.on) made.replyFailed()
                }
            }

            override fun stopReply() { wait.on = false; viewModel.stopGeneration() }
        }) { state = it; muted = made.muted }
        made
    }

    LaunchedEffect(Unit) {
        viewModel.uiState.collect { s ->
            if (!wait.on) return@collect
            val last = s.steps.lastOrNull()?.node
            when {
                s.error != null -> { wait.on = false; session.replyFailed() }
                s.isGenerating -> session.reply(s.streamingText.orEmpty(), finished = false)
                s.genPhase == GenPhase.IDLE && last?.role == TurnRole.ASSISTANT && last.id != wait.before -> {
                    wait.on = false
                    // The part that came is in the chat. That the rest isn't coming has to be said here.
                    if (last.metadata[CutShort.WHY_KEY] != null) session.replyFailed() else session.reply(last.content, finished = true)
                }
            }
        }
    }

    var refused by remember { mutableStateOf(false) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) { refused = false; session.begin() } else refused = true }
    fun allowed() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    LaunchedEffect(Unit) { if (allowed()) session.begin() else microphone.launch(Manifest.permission.RECORD_AUDIO) }

    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) session.leave() }
        owner.lifecycle.addObserver(watch)
        view.keepScreenOn = true
        onDispose {
            view.keepScreenOn = false
            owner.lifecycle.removeObserver(watch)
            session.end()
            ears.destroy()
            mouth.destroy()
        }
    }

    val from = dev.fonebrew.ui.chat.modelLine(chat)
    val problem = if (refused) VoiceProblem.NO_MICROPHONE else state.problem
    val phase = if (refused) VoicePhase.PROBLEM else state.phase
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        VoiceFace(
            model = from.text, cloud = from.cloud == true || chat.answeringInCloud == true, phase = phase,
            words = problem?.let {
                // Why it didn't answer is said in the chat, and the chat is behind this screen.
                val why = if (it != VoiceProblem.REPLY) null else chat.error ?: chat.steps.lastOrNull()?.node?.metadata?.let(CutShort::line)
                why ?: problemText(it, PhoneEars.canFetchLanguage)
            } ?: state.words,
            line = if (fetching) "Android is getting it. Tap to talk when it is done" else voiceLine(phase, chat.genPhase == GenPhase.LOADING),
            level = level, silent = !hasVoice,
            action = when (problem) {
                VoiceProblem.LANGUAGE_MISSING -> if (PhoneEars.canFetchLanguage && !fetching) "Get the language" else null
                VoiceProblem.NO_MICROPHONE -> "Allow the microphone"
                else -> null
            },
            onAction = {
                if (problem == VoiceProblem.LANGUAGE_MISSING) { fetching = true; PhoneEars.fetchLanguage(context) }
                else if (refused && (context as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == false) {
                    // Android stops asking after two refusals; from then on only its settings can change it.
                    runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
                } else microphone.launch(Manifest.permission.RECORD_AUDIO)
            },
            muted = muted,
            onTap = { fetching = false; if (refused && allowed()) { refused = false; session.begin() } else if (refused) microphone.launch(Manifest.permission.RECORD_AUDIO) else session.tap() },
            onMute = { session.mute(it); muted = session.muted },
            onEnd = onClose,
        )
    }
}

/** The screen itself, with nothing behind it, so it can be drawn and photographed on its own. */
@Composable
fun VoiceFace(
    model: String,
    cloud: Boolean,
    phase: VoicePhase,
    words: String,
    line: String,
    level: Float,
    silent: Boolean,
    muted: Boolean,
    action: String?,
    onAction: () -> Unit,
    onTap: () -> Unit,
    onMute: (Boolean) -> Unit,
    onEnd: () -> Unit,
) {
    val c = LocalHyleColors.current
    Column(
        Modifier.fillMaxSize().background(c.ink).systemBarsPadding().padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.padding(top = 28.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModelMark(cloud = cloud)
            Text(model, style = MaterialTheme.typography.bodyMedium, color = c.textMid)
        }
        // Your voice never leaves either way, but the words do when the model is in the cloud.
        if (cloud) Text("Your words go to it as text. Your voice stays here", style = MaterialTheme.typography.bodySmall, color = c.textMid, modifier = Modifier.padding(top = 4.dp))
        Column(
            Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            VoiceCell(phase, level, cloud, voiceLine(phase, false), onTap)
            Spacer(Modifier.height(40.dp))
            Text(line, style = MaterialTheme.typography.bodyLarge, color = c.textMid, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Spacer(Modifier.height(14.dp))
            Text(
                words, style = if (phase == VoicePhase.PROBLEM) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.headlineSmall,
                color = c.textHigh, textAlign = TextAlign.Center,
                modifier = Modifier.heightIn(min = 88.dp, max = 220.dp).verticalScroll(rememberScrollState()),
            )
            if (action != null) HylePill(action, onAction, modifier = Modifier.padding(top = 16.dp))
            if (silent) Text("No offline voice on this phone, so replies stay on screen", style = MaterialTheme.typography.bodySmall, color = c.textMid, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
        }
        Row(Modifier.padding(bottom = 36.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            HyleGlyphButton(
                if (muted) HyleGlyph.MIC_OFF else HyleGlyph.MIC, if (muted) "Unmute" else "Mute", { onMute(!muted) },
                size = 64.dp, fill = c.inset, tint = if (muted) c.textMid else c.textHigh,
            )
            HyleGlyphButton(HyleGlyph.CLOSE, "End", onEnd, size = 64.dp, fill = c.textHigh, tint = c.ink)
        }
    }
}

/**
 * A living cell. Its nucleus swells with your voice while it listens, circles while it thinks and beats
 * while it speaks; shut, it holds still. The words underneath always say the same thing.
 */
@Composable
private fun VoiceCell(phase: VoicePhase, level: Float, cloud: Boolean, says: String, onTap: () -> Unit) {
    val c = LocalHyleColors.current
    val roles = LocalHyleRoles.current
    val still = remember { runCatching { android.animation.ValueAnimator.areAnimatorsEnabled().not() }.getOrDefault(false) } || LocalHyleReducedMotion.current
    val alive = phase == VoicePhase.LISTENING || phase == VoicePhase.THINKING || phase == VoicePhase.SPEAKING
    val turning = rememberInfiniteTransition(label = "cell")
    val drift by turning.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(9_000, easing = LinearEasing)), label = "drift")
    val beat by turning.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(if (phase == VoicePhase.THINKING) 1_600 else 700, easing = LinearEasing)), label = "beat")
    val heard by animateFloatAsState(level, tween(120, easing = FastOutSlowInEasing), label = "heard")
    val core = if (alive) (if (cloud) roles.cloudText else roles.nativeText) else c.textMid
    Canvas(
        Modifier.size(236.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onTap).semantics { contentDescription = says },
    ) {
        val t = if (still || !alive) 0.6f else drift
        val middle = center
        val r = size.minDimension / 2f
        val swell = when {
            still || !alive -> 0f
            phase == VoicePhase.LISTENING -> heard
            phase == VoicePhase.SPEAKING -> 0.35f + 0.25f * sin(beat)
            else -> 0.1f
        }
        drawPath(blob(middle, r * 0.94f, t, 0.035f), c.inset)
        drawPath(blob(middle, r * (0.60f + 0.18f * swell), -t + 1f, 0.05f), core.copy(alpha = 0.22f))
        val orbit = if (phase == VoicePhase.THINKING && !still) Offset(cos(beat), sin(beat)) * (r * 0.10f) else Offset.Zero
        drawPath(blob(middle + orbit, r * (0.28f + 0.10f * swell), t + 2f, 0.06f), core)
    }
}

/** A closed curve that is nearly a circle: three slow waves run round its edge. */
private fun blob(middle: Offset, radius: Float, t: Float, unevenness: Float): Path {
    val path = Path()
    val steps = 72
    for (i in 0..steps) {
        val a = i * 2 * PI / steps
        val edge = radius * (1 + unevenness * (sin(3 * a + t) + 0.6 * sin(2 * a - 2 * t) + 0.4 * sin(5 * a + t))).toFloat()
        val x = middle.x + edge * cos(a).toFloat()
        val y = middle.y + edge * sin(a).toFloat()
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
