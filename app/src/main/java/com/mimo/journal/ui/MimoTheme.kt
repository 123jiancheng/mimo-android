package com.mimo.journal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mimo.journal.R
import com.mimo.journal.domain.Mood
import com.mimo.journal.widget.mascotBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.delay

internal val Night: Color @Composable get() = MaterialTheme.colorScheme.background
internal val Panel: Color @Composable get() = MaterialTheme.colorScheme.surface
internal val SurfaceTone: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
internal val Ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val Muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val Brand: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val Mint: Color @Composable get() = MaterialTheme.colorScheme.secondary
internal val Border: Color @Composable get() = MaterialTheme.colorScheme.outline
internal val CardShape = RoundedCornerShape(24.dp)

private val DarkScheme = darkColorScheme(
    background = Color(0xFF10131E), surface = Color(0xFF1A1E2D),
    surfaceVariant = Color(0xFF242A3D), onSurface = Color(0xFFF5F2FA),
    onSurfaceVariant = Color(0xFFC5CCE0), primary = Color(0xFFC5B4EE),
    onPrimary = Color(0xFF10131E), secondary = Color(0xFFA9DDCA),
    outline = Color(0xFF858BA3), onBackground = Color(0xFFF5F2FA),
    error = Color(0xFFFFB6BA), surfaceContainer = Color(0xFF242A3D),
    surfaceContainerHigh = Color(0xFF292F43), primaryContainer = Color(0xFF413768),
    onPrimaryContainer = Color(0xFFF4ECFF)
)

private val LightScheme = DarkScheme.copy(
    onSurface = Color(0xFFFFF8FF),
    onSurfaceVariant = Color(0xFFD0D6E5),
    onBackground = Color(0xFFFFF8FF)
)

@Composable
internal fun MimoTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}

@Composable
internal fun MimoMark() {
    Icon(painterResource(R.drawable.mimo_mark), contentDescription = null,
        modifier = Modifier.size(24.dp), tint = Brand)
}

@Composable
internal fun Titled(title: String, note: String? = null) {
    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
    if (note != null) Text(note, color = Muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun Glass(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Panel, CardShape).border(2.dp, Border, CardShape).padding(17.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content
    )
}

@Composable
internal fun Action(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: String? = null, onClick: () -> Unit
) {
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled) { ActionLabel(label, icon) }
}

@Composable
internal fun QuietAction(
    label: String, modifier: Modifier = Modifier, enabled: Boolean = true,
    icon: String? = null, destructive: Boolean = false, onClick: () -> Unit
) {
    val color = if (destructive) MaterialTheme.colorScheme.error else Brand
    OutlinedButton(onClick, modifier.heightIn(min = 48.dp), enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        border = androidx.compose.foundation.BorderStroke(2.dp, if (destructive) color else Border)) {
        ActionLabel(label, icon)
    }
}

@Composable
internal fun RowScope.ActionLabel(label: String, icon: String?) {
    if (icon != null) {
        MimoIcon(icon, LocalContentColor.current, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
    }
    Text(label)
}

@Composable
internal fun MimoIcon(name: String, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(24.dp)) {
        val stroke = size.width * 3.2f / 24
        fun point(x: Float, y: Float) = Offset(size.width * x / 24, size.height * y / 24)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, point(x1, y1), point(x2, y2), stroke, StrokeCap.Round)
        val stylus = Stroke(stroke, cap = StrokeCap.Round)
        fun frame(left: Float, top: Float, right: Float, bottom: Float) {
            line(left, top, right, top)
            line(right, top, right, bottom)
            line(right, bottom, left, bottom)
            line(left, bottom, left, top)
        }
        when (name) {
            "record" -> {
                line(5f, 19f, 9f, 18f)
                line(9f, 18f, 20f, 7f)
                line(20f, 7f, 17f, 4f)
                line(17f, 4f, 6f, 15f)
                line(6f, 15f, 5f, 19f)
                line(13f, 20f, 20f, 20f)
            }
            "edit" -> {
                line(4f, 20f, 8f, 19f)
                line(8f, 19f, 20f, 7f)
                line(20f, 7f, 17f, 4f)
                line(17f, 4f, 5f, 16f)
                line(5f, 16f, 4f, 20f)
            }
            "add" -> { line(5f, 12f, 19f, 12f); line(12f, 5f, 12f, 19f) }
            "export" -> {
                line(4f, 14f, 4f, 20f); line(4f, 20f, 20f, 20f); line(20f, 20f, 20f, 14f)
                line(12f, 15f, 12f, 4f); line(8f, 8f, 12f, 4f); line(12f, 4f, 16f, 8f)
            }
            "delete" -> {
                line(4f, 6f, 20f, 6f); line(9f, 3f, 15f, 3f)
                line(6f, 7f, 7f, 20f); line(7f, 20f, 17f, 20f); line(17f, 20f, 18f, 7f)
            }
            "mail" -> {
                frame(3f, 5f, 21f, 19f)
                line(3f, 6f, 12f, 13f); line(12f, 13f, 21f, 6f)
            }
            "send" -> {
                line(4f, 12f, 20f, 12f); line(14f, 6f, 20f, 12f); line(20f, 12f, 14f, 18f)
            }
            "flip" -> {
                line(5f, 8f, 19f, 8f); line(15f, 4f, 19f, 8f)
                line(19f, 16f, 5f, 16f); line(5f, 16f, 9f, 20f)
            }
            "back" -> {
                line(15f, 5f, 8f, 12f)
                line(8f, 12f, 15f, 19f)
            }
            "settings" -> {
                drawCircle(color, size.width * .30f, style = stylus)
                drawCircle(color, size.width * .08f)
                for (index in 0..7) {
                    val angle = index * Math.PI / 4
                    val x = kotlin.math.cos(angle).toFloat()
                    val y = kotlin.math.sin(angle).toFloat()
                    line(12 + 7*x, 12 + 7*y, 12 + 10*x, 12 + 10*y)
                }
            }
            "journal" -> {
                line(12f, 6f, 12f, 20f)
                line(12f, 6f, 4f, 4f)
                line(4f, 4f, 4f, 18f)
                line(4f, 18f, 12f, 20f)
                line(12f, 6f, 20f, 4f)
                line(20f, 4f, 20f, 18f)
                line(20f, 18f, 12f, 20f)
            }
            "check" -> { line(5f, 12f, 10f, 17f); line(10f, 17f, 19f, 7f) }
            "chat" -> {
                drawOval(color, point(3f, 4f), Size(size.width * .75f, size.height * .59f), style = stylus)
                line(8f, 17f, 6f, 21f)
                line(6f, 21f, 12f, 18f)
            }
            else -> drawPath(Path().apply {
                fun at(x: Float, y: Float) = point(x, y)
                val top = at(12f, 2f)
                moveTo(top.x, top.y)
                listOf(15f to 9f, 22f to 12f, 15f to 15f, 12f to 22f,
                    9f to 15f, 2f to 12f, 9f to 9f).forEach { (x, y) ->
                    val offset = at(x, y)
                    lineTo(offset.x, offset.y)
                }
                close()
            }, color, style = stylus)
        }
    }
}

@Composable
internal fun MoodOrb(mood: Mood, modifier: Modifier = Modifier, diameter: androidx.compose.ui.unit.Dp = 48.dp) {
    val tint = Color(mood.color)
    val color = if (isSystemInDarkTheme()) tint else lerp(tint, Ink, .57f)
    Box(modifier.size(diameter).background(tint.copy(alpha = .17f), CircleShape)
        .border(3.dp, color, CircleShape), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(diameter * .61f)) {
            val unit = size.width / 32f
            fun at(x: Float, y: Float) = Offset(x * unit, y * unit)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(color, at(x1, y1), at(x2, y2), 2.7f * unit, StrokeCap.Round)
            fun dot(x: Float, y: Float) = drawCircle(color, 1.8f * unit, at(x, y))
            fun arc(x: Float, y: Float, w: Float, h: Float, start: Float, sweep: Float) =
                drawArc(color, start, sweep, false, at(x, y), Size(w * unit, h * unit),
                    style = Stroke(2.7f * unit, cap = StrokeCap.Round))
            when (mood) {
                Mood.TIRED -> {
                    arc(5f, 9f, 8f, 7f, 15f, 150f)
                    arc(19f, 9f, 8f, 7f, 15f, 150f)
                    line(13f, 23f, 19f, 23f)
                    line(7f, 19f, 10f, 19f)
                    line(22f, 19f, 25f, 19f)
                }
                Mood.ANNOYED -> {
                    line(5f, 9f, 12f, 13f)
                    line(27f, 9f, 20f, 13f)
                    dot(10f, 17f)
                    dot(22f, 17f)
                    arc(10f, 21f, 12f, 8f, 201f, 138f)
                }
                Mood.EMPTY -> {
                    dot(8f, 13f)
                    dot(24f, 13f)
                    drawOval(color, at(12f, 17f), Size(8f * unit, 10f * unit), style = Stroke(2.5f * unit))
                }
                Mood.OKAY -> {
                    arc(5f, 11f, 8f, 7f, 195f, 150f)
                    arc(19f, 11f, 8f, 7f, 195f, 150f)
                    arc(9f, 15f, 14f, 11f, 12f, 156f)
                }
                Mood.UNCLEAR -> {
                    dot(9f, 13f)
                    dot(23f, 13f)
                    line(20f, 7f, 26f, 5f)
                    line(10f, 23f, 14f, 20f)
                    line(14f, 20f, 18f, 23f)
                    line(18f, 23f, 22f, 21f)
                }
            }
        }
    }
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFace(
    mood: Mood, color: Color, at: Offset, radius: Float, width: Float
) {
    fun point(x: Float, y: Float) = at + Offset(x * radius, y * radius)
    fun line(a: Offset, b: Offset) = drawLine(color, a, b, width, StrokeCap.Round)
    for (direction in listOf(-1, 1)) {
        val x = direction * .85f
        if (mood == Mood.TIRED || mood == Mood.ANNOYED) {
            line(point(x - .27f, if (mood == Mood.TIRED) -.2f else -.35f + direction * .16f),
                point(x + .27f, if (mood == Mood.TIRED) -.2f else -.35f - direction * .16f))
        } else {
            drawCircle(color, width * .55f, point(x, -.35f))
        }
    }
    when (mood) {
        Mood.OKAY -> drawArc(color, 15f, 150f, false, point(-.47f, .10f),
            Size(.94f * radius, .75f * radius), style = Stroke(width, cap = StrokeCap.Round))
        Mood.UNCLEAR -> {
            line(point(-.42f, .64f), point(0f, .39f))
            line(point(0f, .39f), point(.42f, .64f))
        }
        Mood.EMPTY -> drawOval(color, point(-.22f, .38f), Size(radius * .44f, radius * .55f),
            style = Stroke(width * .7f))
        else -> line(point(-.36f, .58f), point(.36f, .58f))
    }
}

@Composable
internal fun Doll(mood: Mood?, modifier: Modifier = Modifier, animated: Boolean = false, greeting: Int = 0) {
    val context = LocalContext.current
    val motion = animated && android.provider.Settings.Global.getFloat(
        context.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f
    ) > 0f
    var tilt by remember { mutableFloatStateOf(0f) }
    var wave by remember { mutableIntStateOf(0) }
    var greetingOn by remember { mutableStateOf(false) }
    LaunchedEffect(greeting, wave) {
        if (greeting != 0 || wave != 0) {
            greetingOn = true
            delay(570)
            greetingOn = false
        }
    }
    val float = if (motion) {
        val transition = rememberInfiniteTransition(label = "float")
        transition.animateFloat(-4f, 4f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "height").value
    } else 0f
    val moodTilt = when (mood) {
        Mood.TIRED -> -7f
        Mood.ANNOYED -> 6f
        Mood.EMPTY -> -4f
        Mood.OKAY -> 4f
        Mood.UNCLEAR -> 9f
        null -> 0f
    }
    val rotation by animateFloatAsState(moodTilt + tilt + if (greetingOn && motion) 13f else 0f,
        animationSpec = tween(if (motion) 220 else 0), label = "tilt")
    val portrait = remember(context, mood) { mascotBitmap(context, mood).asImageBitmap() }
    val interactive = if (animated) {
        Modifier.semantics { contentDescription = "晴天娃娃，打招呼" }
            .clickable(role = Role.Button) { wave++ }
            .pointerInput(motion) {
                detectHorizontalDragGestures(onDragEnd = { tilt = 0f }, onDragCancel = { tilt = 0f }) { change, delta ->
                    change.consume()
                    if (motion) tilt = (tilt + delta * .15f).coerceIn(-18f, 18f)
                }
            }
    } else Modifier
    Box(modifier.then(interactive), contentAlignment = Alignment.Center) {
        if (animated) {
            val light = mood?.let { Color(it.color) } ?: Brand
            Box(Modifier.fillMaxSize().background(Brush.radialGradient(
                listOf(light.copy(alpha = if (greetingOn) .36f else .25f), Color.Transparent)
            )))
        }
        Box(Modifier.fillMaxHeight().aspectRatio(1f).graphicsLayer {
            rotationZ = rotation
            translationY = float.dp.toPx()
        }) {
            Image(portrait, contentDescription = null, modifier = Modifier.fillMaxSize())
        }
    }
}
