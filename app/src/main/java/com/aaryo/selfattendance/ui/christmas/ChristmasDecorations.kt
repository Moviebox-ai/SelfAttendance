package com.aaryo.selfattendance.ui.christmas

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aaryo.selfattendance.R
import com.aaryo.selfattendance.data.local.PreferencesManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Festive Christmas palette kept cohesive with Material 3 light & dark themes.
 */
object ChristmasColors {
    val Ruby = Color(0xFFDC2626)
    val RubyDeep = Color(0xFF991B1B)
    val Pine = Color(0xFF16A34A)
    val PineDeep = Color(0xFF14532D)
    val Gold = Color(0xFFF59E0B)
    val GoldBright = Color(0xFFFCD34D)
    val Snow = Color(0xFFFFFFFF)
    val IceGlow = Color(0xFFE0F2FE)
    val GarlandWire = Color(0xFF1B4332)
}

/**
 * Reactive controller for the seasonal Christmas decorations.
 * - Defaults to `"AUTO"` (ON between 1 Dec and 2 Jan, auto-OFF from 3 Jan).
 * - User toggle in Settings saves explicit `"ON"` or `"OFF"` so all screens update instantly.
 */
object ChristmasDecorationState {
    const val SETTING_AUTO = "AUTO"
    const val SETTING_ON = "ON"
    const val SETTING_OFF = "OFF"

    private val _isEnabled = MutableStateFlow(isWithinSeason())
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    @Volatile
    private var initialized = false

    fun isWithinSeason(date: LocalDate = LocalDate.now()): Boolean {
        return date.monthValue == 12 || (date.monthValue == 1 && date.dayOfMonth <= 2)
    }

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (!initialized) {
                refresh(context)
                initialized = true
            }
        }
    }

    fun refresh(context: Context) {
        val setting = PreferencesManager(context.applicationContext).christmasModeSetting
        _isEnabled.value = resolve(setting)
    }

    fun setManualEnabled(context: Context, enabled: Boolean) {
        val prefs = PreferencesManager(context.applicationContext)
        prefs.christmasModeSetting = if (enabled) SETTING_ON else SETTING_OFF
        initialized = true
        _isEnabled.value = enabled
    }

    private fun resolve(setting: String): Boolean = when (setting) {
        SETTING_ON -> true
        SETTING_OFF -> false
        else -> isWithinSeason()
    }
}

private data class SnowflakeParticle(
    val xFraction: Float,
    val yOffset: Float,
    val speed: Float,
    val radiusDp: Float,
    val swayAmp: Float,
    val swayFreq: Float,
    val phase: Float,
    val alpha: Float
)

/**
 * Lightweight, non-interactive snowfall overlay.
 * Uses pure Canvas with zero clickable/pointerInput modifiers so all touches pass straight through.
 */
@Composable
fun ChristmasSnowfallOverlay(
    modifier: Modifier = Modifier,
    isDarkTheme: Boolean = false
) {
    val flakes = remember {
        val rng = Random(20261225)
        List(26) {
            SnowflakeParticle(
                xFraction = rng.nextFloat(),
                yOffset = rng.nextFloat(),
                speed = 0.032f + rng.nextFloat() * 0.048f,
                radiusDp = 1.6f + rng.nextFloat() * 2.8f,
                swayAmp = 0.012f + rng.nextFloat() * 0.022f,
                swayFreq = 0.8f + rng.nextFloat() * 1.4f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                alpha = if (isDarkTheme) {
                    0.35f + rng.nextFloat() * 0.45f
                } else {
                    0.45f + rng.nextFloat() * 0.35f
                }
            )
        }
    }

    var elapsedSeconds by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var startNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                elapsedSeconds = (frameNanos - startNanos) / 1_000_000_000f
            }
        }
    }

    val coreColor = if (isDarkTheme) ChristmasColors.Snow else ChristmasColors.IceGlow
    val rimColor = if (isDarkTheme) Color.Transparent else Color(0xFF93C5FD).copy(alpha = 0.25f)

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        for (flake in flakes) {
            val yFrac = (flake.yOffset + elapsedSeconds * flake.speed) % 1.06f - 0.03f
            val sway = sin(elapsedSeconds * flake.swayFreq + flake.phase) * flake.swayAmp
            val x = ((flake.xFraction + sway) * w).coerceIn(-12f, w + 12f)
            val y = yFrac * h
            val r = flake.radiusDp.dp.toPx()

            if (!isDarkTheme) {
                drawCircle(
                    color = rimColor,
                    radius = r * 1.45f,
                    center = Offset(x, y)
                )
            }
            drawCircle(
                color = coreColor.copy(alpha = flake.alpha),
                radius = r,
                center = Offset(x, y)
            )
        }
    }
}

/**
 * Delicate twinkling fairy-light garland rendered along the top edge of MainScreen.
 * Non-interactive so taps and scroll gestures pass straight through.
 */
@Composable
fun ChristmasFairyLightsGarland(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "fairyLights")
    val twinklePhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "twinklePhase"
    )

    val bulbColors = remember {
        listOf(
            ChristmasColors.Ruby,
            ChristmasColors.GoldBright,
            ChristmasColors.Pine,
            ChristmasColors.Gold
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(22.dp)
    ) {
        val w = size.width
        val h = size.height
        if (w <= 0f) return@Canvas

        val bulbCount = 11
        val segWidth = w / bulbCount

        val wirePath = Path().apply {
            moveTo(0f, 3.dp.toPx())
            var i = 0
            while (i < bulbCount) {
                val x0 = i * segWidth
                val xMid = x0 + segWidth * 0.5f
                val x1 = x0 + segWidth
                quadraticTo(xMid, 11.dp.toPx(), x1, 3.dp.toPx())
                i++
            }
        }

        drawPath(
            path = wirePath,
            color = ChristmasColors.GarlandWire.copy(alpha = 0.65f),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        )

        for (i in 0 until bulbCount) {
            val x = (i + 0.5f) * segWidth
            val wireY = 7.dp.toPx()
            val bulbY = 10.5.dp.toPx().coerceAtMost(h - 4.dp.toPx())

            val wave = ((sin(twinklePhase + i * 1.15f) + 1f) * 0.5f)
            val alpha = 0.45f + wave * 0.55f
            val baseColor = bulbColors[i % bulbColors.size]

            // Tiny socket cap
            drawLine(
                color = ChristmasColors.GarlandWire.copy(alpha = 0.8f),
                start = Offset(x, wireY - 1.dp.toPx()),
                end = Offset(x, bulbY - 2.dp.toPx()),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Soft warm halo
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        baseColor.copy(alpha = alpha * 0.42f),
                        Color.Transparent
                    ),
                    center = Offset(x, bulbY),
                    radius = 9.dp.toPx()
                ),
                radius = 9.dp.toPx(),
                center = Offset(x, bulbY)
            )

            // Bulb core
            drawCircle(
                color = baseColor.copy(alpha = alpha),
                radius = 3.dp.toPx(),
                center = Offset(x, bulbY)
            )

            // Crisp specular sparkle
            drawCircle(
                color = Color.White.copy(alpha = alpha * 0.75f),
                radius = 1.1.dp.toPx(),
                center = Offset(x - 0.8.dp.toPx(), bulbY - 0.8.dp.toPx())
            )
        }
    }
}

/**
 * Compact festive badge placed beside the Dashboard greeting when Christmas Mode is active.
 */
@Composable
fun MerryChristmasBadge(modifier: Modifier = Modifier) {
    val label = stringResource(R.string.christmas_merry_badge)
    Row(
        modifier = modifier
            .shadow(2.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(
                Brush.horizontalGradient(
                    colors = listOf(ChristmasColors.RubyDeep, ChristmasColors.PineDeep)
                )
            )
            .border(
                width = 0.85.dp,
                color = ChristmasColors.GoldBright.copy(alpha = 0.85f),
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(text = "🎄", fontSize = 11.sp)
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        )
    }
}

/**
 * Small decorative festive crest pinned to the top-end corner of the Dashboard avatar circle.
 */
@Composable
fun ChristmasAvatarBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(20.dp)
            .shadow(2.dp, CircleShape)
            .clip(CircleShape)
            .background(ChristmasColors.RubyDeep)
            .border(1.dp, ChristmasColors.GoldBright, CircleShape)
            .semantics { contentDescription = "Christmas badge" },
        contentAlignment = Alignment.Center
    ) {
        Text(text = "🎅", fontSize = 10.sp)
    }
}
