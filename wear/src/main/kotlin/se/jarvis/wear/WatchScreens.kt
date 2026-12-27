package se.jarvis.wear

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import kotlin.math.cos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.OutlinedButton
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.Text
import se.jarvis.core.EmailDraft
import se.jarvis.core.Reminder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val reminderTime = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.forLanguageTag("sv-SE"))

/** Sci-fi palette: black, with glowing cyan and electric blue. */
object Hud {
    val cyan = Color(0xFF00E5FF)
    val blue = Color(0xFF2979FF)
    val deep = Color(0xFF0A2A3A)
    val dim = Color(0xFF5FA8B8)
    val red = Color(0xFFFF5370)
}

private val hudColors = ColorScheme().copy(
    primary = Hud.cyan,
    primaryDim = Hud.dim,
    primaryContainer = Hud.deep,
    onPrimary = Color.Black,
    onPrimaryContainer = Hud.cyan,
    secondary = Hud.blue,
    secondaryContainer = Hud.deep,
    onSecondaryContainer = Hud.cyan,
    surfaceContainerLow = Color(0xFF020B10),
    surfaceContainer = Color(0xFF04141C),
    surfaceContainerHigh = Hud.deep,
    onSurface = Color.White,
    onSurfaceVariant = Hud.dim,
    outline = Hud.cyan,
    outlineVariant = Hud.deep,
    background = Color.Black,
    onBackground = Color.White,
    error = Hud.red,
)

private fun glow(color: Color = Hud.cyan, radius: Float = 18f) = Shadow(color = color.copy(alpha = 0.9f), offset = Offset.Zero, blurRadius = radius)

@Composable
fun WatchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = hudColors) {
        AppScaffold(modifier = Modifier.background(Color.Black)) { content() }
    }
}

@Composable
private fun HudButton(text: String, onClick: () -> Unit, primary: Boolean = false) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = Hud.cyan),
        border = BorderStroke(if (primary) 2.dp else 1.dp, if (primary) Hud.cyan else Hud.cyan.copy(alpha = 0.5f)),
    ) {
        Text(
            text.uppercase(),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Bold,
            style = TextStyle(letterSpacing = 2.sp, shadow = if (primary) glow(radius = 10f) else null),
        )
    }
}

/** The big glowing name that fills the first screen. */
@Composable
private fun Logo(height: androidx.compose.ui.unit.Dp) {
    Box(modifier = Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Text(
            "J.A.R.V.I.S",
            color = Color.White,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            style = TextStyle(letterSpacing = 3.sp, shadow = glow(radius = 28f)),
        )
        // A small hint that there is more below.
        Text(
            "︾",
            color = Hud.cyan.copy(alpha = 0.6f),
            fontSize = 14.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
        )
    }
}

@Composable
fun AskScreen(
    state: AskState,
    onAsk: () -> Unit,
    onShowReminders: () -> Unit,
    wakeWordOn: Boolean = false,
    onWakeWordChange: (Boolean) -> Unit = {},
    level: Float = 0f,
    onAnswerDraft: (EmailDraft, send: Boolean) -> Unit = { _, _ -> },
) {
    when (state) {
        AskState.Listening -> ListeningScreen(level)
        is AskState.Thinking -> ThinkingScreen(state.question)
        AskState.Idle -> HomeScreen(onAsk, onShowReminders, wakeWordOn, onWakeWordChange)
        is AskState.Answered ->
            if (state.draft != null) {
                DraftScreen(state.draft, onSend = { onAnswerDraft(state.draft, true) }, onCancel = { onAnswerDraft(state.draft, false) }, onChange = onAsk)
            } else {
                AnswerScreen(state, onAsk, onShowReminders)
            }
    }
}

@Composable
private fun HomeScreen(
    onAsk: () -> Unit,
    onShowReminders: () -> Unit,
    wakeWordOn: Boolean,
    onWakeWordChange: (Boolean) -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val screen = LocalConfiguration.current.screenHeightDp.dp
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            // The first screen is only the name on black; the options are below it.
            item { Logo(height = screen - contentPadding.calculateTopPadding() - 4.dp) }
            item { HudButton("Fråga", onAsk, primary = true) }
            item {
                SwitchButton(
                    checked = wakeWordOn,
                    onCheckedChange = onWakeWordChange,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SwitchButtonDefaults.switchButtonColors(
                        checkedContainerColor = Hud.deep,
                        checkedContentColor = Hud.cyan,
                        checkedSecondaryContentColor = Hud.dim,
                        uncheckedContainerColor = Color(0xFF04141C),
                    ),
                    label = { Text("\"Okay Jarvis\"", fontWeight = FontWeight.Bold) },
                    secondaryLabel = { Text(if (wakeWordOn) "Lyssnar" else "Av") },
                )
            }
            item { HudButton("Påminnelser", onShowReminders) }
        }
    }
}

/**
 * "Yes, sir?" in the middle of a HUD: a ring of light bars that pulse with your voice, rotating
 * tick rings, and a twin waveform through the centre.
 */
@Composable
private fun ListeningScreen(level: Float) {
    val smooth by animateFloatAsState(level.coerceIn(0f, 1f), animationSpec = tween(90), label = "level")
    // Seconds since the screen opened (an infinite transition, so tests can still wait for idle).
    val t by rememberInfiniteTransition(label = "hud").animateFloat(
        0f, 600f, infiniteRepeatable(tween(600_000, easing = LinearEasing)), label = "time",
    )
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) { drawVoiceHud(t, 0.2f + 0.8f * smooth) }
        Text(
            "Yes, sir?",
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(letterSpacing = 1.sp, shadow = glow(radius = 16f)),
            modifier = Modifier.padding(bottom = 54.dp),
        )
    }
}

private fun DrawScope.drawVoiceHud(t: Float, loud: Float) {
    val c = center
    val r = size.minDimension / 2

    // Soft blue light from the centre that swells when you speak.
    drawCircle(
        Brush.radialGradient(listOf(Hud.blue.copy(alpha = 0.10f + 0.25f * loud), Color.Transparent), center = c, radius = r * 0.8f),
        radius = r * 0.8f,
    )

    // Outer tick ring, slowly turning. Every fifth tick is longer.
    rotate(t * 8f) {
        for (i in 0 until 120) {
            val a = i * 3f * (PI / 180).toFloat()
            val long = i % 5 == 0
            val r1 = r * 0.96f
            val r2 = r * (if (long) 0.90f else 0.93f)
            drawLine(
                Hud.cyan.copy(alpha = if (long) 0.7f else 0.3f),
                Offset(c.x + r1 * cos(a), c.y + r1 * sin(a)),
                Offset(c.x + r2 * cos(a), c.y + r2 * sin(a)),
                strokeWidth = if (long) 2f else 1.2f,
            )
        }
    }

    // Three broken arcs turning the other way.
    rotate(-t * 25f) {
        val inset = r * 0.15f
        for (k in 0 until 3) {
            drawArc(
                Hud.blue.copy(alpha = 0.8f), startAngle = k * 120f, sweepAngle = 70f, useCenter = false,
                topLeft = Offset(inset, inset), size = Size(size.width - 2 * inset, size.height - 2 * inset),
                style = Stroke(3f, cap = StrokeCap.Round),
            )
        }
    }

    // A ring of bars around the centre, like a radial spectrum of your voice.
    val bars = 72
    val inner = r * 0.46f
    for (i in 0 until bars) {
        val a = (i.toFloat() / bars) * 2 * PI.toFloat() - PI.toFloat() / 2
        val n = 0.5f + 0.5f * sin(t * 7.1f + i * 0.9f) * sin(t * 3.3f + i * 0.37f) +
            0.25f * sin(t * 11f + i * 2.3f)
        val len = r * (0.03f + 0.26f * loud * n.coerceIn(0.05f, 1f))
        val start = Offset(c.x + inner * cos(a), c.y + inner * sin(a))
        val end = Offset(c.x + (inner + len) * cos(a), c.y + (inner + len) * sin(a))
        val color = lerp(Hud.blue, Hud.cyan, n.coerceIn(0f, 1f))
        drawLine(color.copy(alpha = 0.25f), start, end, strokeWidth = 7f, cap = StrokeCap.Round)
        drawLine(color, start, end, strokeWidth = 2.6f, cap = StrokeCap.Round)
    }
    drawCircle(Hud.cyan.copy(alpha = 0.5f), radius = inner - 4f, center = c, style = Stroke(1.5f))

    // Twin waveform through the middle, below the text.
    val width = inner * 1.6f
    val y0 = c.y + r * 0.12f
    listOf(Hud.blue to 1.3f, Hud.cyan to 1f).forEachIndexed { layer, (col, speed) ->
        val path = Path()
        val steps = 60
        for (j in 0..steps) {
            val x = c.x - width / 2 + width * j / steps
            val edge = sin(PI.toFloat() * j / steps) // Quiet at the ends, loud in the middle.
            val y = y0 + edge * r * 0.12f * loud * sin(t * 6f * speed + j * 0.35f + layer * 1.7f)
            if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, col.copy(alpha = 0.25f), style = Stroke(8f, cap = StrokeCap.Round))
        drawPath(path, col, style = Stroke(2.2f, cap = StrokeCap.Round))
    }
}

/** A rotating HUD ring while Claude thinks. */
@Composable
private fun ThinkingScreen(question: String) {
    val time = rememberInfiniteTransition(label = "ring")
    val angle by time.animateFloat(0f, 360f, infiniteRepeatable(tween(2000, easing = LinearEasing)), label = "angle")
    val pulse by time.animateFloat(0.4f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "pulse")
    Box(modifier = Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            val stroke = 3.dp.toPx()
            drawCircle(Hud.deep, radius = size.minDimension / 2 - stroke, style = Stroke(stroke))
            rotate(angle) {
                drawArc(
                    Brush.sweepGradient(listOf(Color.Transparent, Hud.blue, Hud.cyan)),
                    startAngle = 0f, sweepAngle = 300f, useCenter = false,
                    topLeft = Offset(stroke, stroke), size = Size(size.width - 2 * stroke, size.height - 2 * stroke),
                    style = Stroke(stroke),
                )
            }
            rotate(-angle * 1.5f) {
                val inset = 14.dp.toPx()
                drawArc(
                    Hud.cyan.copy(alpha = pulse * 0.6f), startAngle = 0f, sweepAngle = 90f, useCenter = false,
                    topLeft = Offset(inset, inset), size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        Text(
            question,
            color = Color.White,
            textAlign = TextAlign.Center,
            style = TextStyle(shadow = glow(radius = 8f)),
            modifier = Modifier.padding(horizontal = 40.dp),
        )
    }
}

@Composable
private fun AnswerScreen(state: AskState.Answered, onAsk: () -> Unit, onShowReminders: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item {
                Text(
                    state.question.uppercase(),
                    color = Hud.dim,
                    fontSize = 11.sp,
                    style = TextStyle(letterSpacing = 1.sp),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, start = 24.dp, end = 24.dp),
                )
            }
            item {
                Text(
                    state.answer,
                    color = if (state.error) Hud.red else Color.White,
                    fontSize = 16.sp,
                    style = TextStyle(shadow = glow(if (state.error) Hud.red else Hud.cyan, radius = 6f)),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
            item { HudButton("Fråga igen", onAsk, primary = true) }
            item { HudButton("Påminnelser", onShowReminders) }
        }
    }
}

/** An email waiting for a yes. The address is spelled out, since speech recognition often mishears it. */
@Composable
private fun DraftScreen(draft: EmailDraft, onSend: () -> Unit, onCancel: () -> Unit, onChange: () -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("MEJL TILL", color = Hud.dim, fontSize = 11.sp, style = TextStyle(letterSpacing = 2.sp))
                    if (draft.name.isNotEmpty()) {
                        Text(draft.name, color = Hud.cyan, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, style = TextStyle(shadow = glow(radius = 10f)))
                    }
                    Text(draft.to, color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }
            item {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                    if (draft.subject.isNotEmpty()) Text(draft.subject, color = Hud.cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(draft.body, color = Color.White, fontSize = 14.sp)
                }
            }
            item { HudButton("Skicka", onSend, primary = true) }
            item { HudButton("Ändra", onChange) }
            item { HudButton("Avbryt", onCancel) }
        }
    }
}

@Composable
fun RemindersScreen(reminders: List<Reminder>, zone: ZoneId = ZoneId.systemDefault()) {
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(scrollState = listState) { contentPadding ->
        TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
            item { ListHeader { Text("PÅMINNELSER", color = Hud.cyan, fontWeight = FontWeight.Bold, style = TextStyle(letterSpacing = 2.sp, shadow = glow(radius = 10f))) } }
            if (reminders.isEmpty()) {
                item { Text("Inga kommande påminnelser.", textAlign = TextAlign.Center) }
            }
            reminders.forEach { reminder ->
                item(key = reminder.id) {
                    OutlinedButton(
                        onClick = {},
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, Hud.cyan.copy(alpha = 0.5f)),
                        label = { Text(reminder.text) },
                        secondaryLabel = { Text(reminderTime.format(Instant.ofEpochMilli(reminder.dueAt).atZone(zone))) },
                    )
                }
            }
        }
    }
}
