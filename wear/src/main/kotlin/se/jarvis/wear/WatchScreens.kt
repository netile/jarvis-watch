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
) {
    when (state) {
        AskState.Listening -> ListeningScreen(level)
        is AskState.Thinking -> ThinkingScreen(state.question)
        AskState.Idle -> HomeScreen(onAsk, onShowReminders, wakeWordOn, onWakeWordChange)
        is AskState.Answered -> AnswerScreen(state, onAsk, onShowReminders)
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

/** "Ja sir?" over a blue voice waveform that moves with the microphone level. */
@Composable
private fun ListeningScreen(level: Float) {
    val smooth by animateFloatAsState(level.coerceIn(0f, 1f), animationSpec = tween(120), label = "level")
    val time = rememberInfiniteTransition(label = "wave")
    val phase by time.animateFloat(0f, (2 * PI).toFloat(), infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase")
    Column(
        modifier = Modifier.fillMaxSize().background(Color.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            "Ja sir?",
            color = Color.White,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            style = TextStyle(letterSpacing = 1.sp, shadow = glow(radius = 20f)),
        )
        Canvas(modifier = Modifier.padding(top = 14.dp).size(width = 170.dp, height = 80.dp)) {
            val bars = 23
            val gap = size.width / bars
            val barWidth = gap * 0.5f
            val mid = size.height / 2
            val loud = 0.25f + 0.75f * smooth
            for (i in 0 until bars) {
                // Tallest in the middle, tapering to the edges, like a voice memo.
                val center = 1f - abs(i - bars / 2f) / (bars / 2f)
                val wave = 0.35f + 0.65f * abs(sin(phase + i * 0.55f) * sin(phase * 0.7f + i * 0.21f))
                val h = (size.height * 0.92f * loud * wave * (0.3f + 0.7f * center)).coerceAtLeast(4f)
                val x = i * gap + (gap - barWidth) / 2
                val brush = Brush.verticalGradient(listOf(Hud.cyan, Hud.blue, Hud.cyan), startY = mid - h / 2, endY = mid + h / 2)
                // Soft glow behind each bar, then the bar.
                drawRoundRect(Hud.blue.copy(alpha = 0.25f), Offset(x - barWidth * 0.6f, mid - h / 2 - 3), Size(barWidth * 2.2f, h + 6), CornerRadius(barWidth))
                drawRoundRect(brush, Offset(x, mid - h / 2), Size(barWidth, h), CornerRadius(barWidth / 2))
            }
        }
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
