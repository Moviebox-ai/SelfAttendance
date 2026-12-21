package com.aaryo.selfattendance.ui.christmas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class DroppingGiftSpec(
    val triggerProgress: Float, // 0..1 along sleigh horizontal path
    val driftSpeed: Float,
    val fallDistanceDp: Float,
    val swayAmpDp: Float,
    val swayFreq: Float,
    val spinSpeedDeg: Float,
    val boxColor: Color,
    val ribbonColor: Color,
    val sizeDp: Float
)

private val GIFT_SPECS = listOf(
    DroppingGiftSpec(0.14f, 1.00f, 190f, 12f, 2.2f, 38f, Color(0xFFDC2626), Color(0xFFFCD34D), 15f),
    DroppingGiftSpec(0.26f, 0.92f, 240f, 15f, 1.9f, -34f, Color(0xFF15803D), Color(0xFFFDE68A), 13f),
    DroppingGiftSpec(0.38f, 1.06f, 210f, 10f, 2.5f, 42f, Color(0xFFF59E0B), Color(0xFFB91C1C), 16f),
    DroppingGiftSpec(0.50f, 0.96f, 255f, 14f, 2.1f, -45f, Color(0xFF2563EB), Color(0xFFFCD34D), 14f),
    DroppingGiftSpec(0.62f, 1.04f, 200f, 13f, 2.4f, 36f, Color(0xFFE11D48), Color(0xFFFFFFFF), 15f),
    DroppingGiftSpec(0.74f, 0.95f, 230f, 11f, 2.0f, -32f, Color(0xFF059669), Color(0xFFF97316), 13f),
    DroppingGiftSpec(0.86f, 1.02f, 185f, 14f, 2.3f, 40f, Color(0xFF7C3AED), Color(0xFFFCD34D), 14f)
)

/**
 * Lightweight, non-interactive animated Santa Claus sleigh + 2 galloping reindeer
 * gliding across the upper screen and dropping colorful wrapped gift boxes.
 *
 * - First fly-by starts 1.5s after launch so the user sees it right away.
 * - Repeats cleanly every 18s (each fly-by lasts ~6.4s, gifts finish fading ~9.6s).
 * - Zero touch handlers — taps, scrolling, ads, and attendance actions pass straight through.
 */
@Composable
fun SantaSleighOverlay(
    modifier: Modifier = Modifier,
    topOffsetDp: Float = 26f,
    isDarkTheme: Boolean = false
) {
    // Elapsed seconds inside the active fly-by cycle (0f..TOTAL_ACTIVE_SECONDS).
    var cycleTime by remember { mutableFloatStateOf(-1f) }
    var isFlying by remember { mutableStateOf(false) }

    val flightDurationSec = 6.4f
    val totalActiveSec = 9.8f
    val initialDelayMs = 1_500L
    val cooldownMs = 18_000L

    LaunchedEffect(Unit) {
        delay(initialDelayMs)
        while (true) {
            isFlying = true
            var startNanos = -1L
            var elapsed = 0f
            while (elapsed < totalActiveSec) {
                withFrameNanos { frameNanos ->
                    if (startNanos < 0L) startNanos = frameNanos
                    elapsed = (frameNanos - startNanos) / 1_000_000_000f
                    cycleTime = elapsed
                }
            }
            isFlying = false
            cycleTime = -1f
            delay(cooldownMs)
        }
    }

    if (!isFlying || cycleTime < 0f) return

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        if (w <= 0f) return@Canvas

        val dp = density
        val sleighSpanPx = 195f * dp
        val startX = -sleighSpanPx - 24f * dp
        val endX = w + 36f * dp
        val travelDist = endX - startX

        val flightProgress = (cycleTime / flightDurationSec).coerceIn(0f, 1f)
        val baseY = (topOffsetDp + 34f) * dp
        val waveAmp = 10f * dp

        fun sleighXAt(progress: Float): Float = startX + travelDist * progress
        fun sleighYAt(progress: Float): Float =
            baseY + sin(progress * 2f * PI.toFloat() * 1.35f) * waveAmp

        val sleighX = sleighXAt(flightProgress)
        val sleighY = sleighYAt(flightProgress)

        // 1. Draw gently falling gift boxes dropped along Santa's flight path
        for (gift in GIFT_SPECS) {
            val dropStartSec = gift.triggerProgress * flightDurationSec
            val age = cycleTime - dropStartSec
            if (age <= 0f || age > 3.4f) continue

            val t = (age / 3.2f).coerceIn(0f, 1f)
            // Soft cubic ease-out fall so presents float gently like magic
            val easedFall = 1f - (1f - t) * (1f - t)
            val spawnX = sleighXAt(gift.triggerProgress) + 28f * dp
            val spawnY = sleighYAt(gift.triggerProgress) + 12f * dp

            val swayX = sin(age * gift.swayFreq * PI.toFloat()) * gift.swayAmpDp * dp * t
            val driftBackX = -18f * dp * t * gift.driftSpeed
            val gx = spawnX + swayX + driftBackX
            val gy = spawnY + easedFall * gift.fallDistanceDp * dp

            val alpha = when {
                t < 0.12f -> t / 0.12f
                t > 0.68f -> ((1f - t) / 0.32f).coerceIn(0f, 1f)
                else -> 1f
            }
            val scale = 0.72f + 0.28f * (t.coerceAtMost(0.25f) / 0.25f)
            val rotDeg = sin(age * 2.4f) * 14f + t * gift.spinSpeedDeg

            // Subtle golden sparkle burst right when the gift leaves the sleigh
            if (t < 0.28f) {
                val burstAlpha = (1f - t / 0.28f) * 0.85f
                val burstR = (6f + t * 44f) * dp
                drawCircle(
                    color = ChristmasColors.GoldBright.copy(alpha = burstAlpha * 0.35f),
                    radius = burstR * 0.6f,
                    center = Offset(spawnX, spawnY)
                )
                drawStarSparkle(
                    center = Offset(spawnX - 6f * dp, spawnY - 4f * dp),
                    radius = 4f * dp,
                    color = ChristmasColors.GoldBright.copy(alpha = burstAlpha)
                )
            }

            drawGiftBox(
                center = Offset(gx, gy),
                boxSize = gift.sizeDp * dp * scale,
                boxColor = gift.boxColor,
                ribbonColor = gift.ribbonColor,
                alpha = alpha,
                rotationDeg = rotDeg
            )
        }

        // 2. Draw Santa sleigh + reindeer + golden stardust trail while inside active flight
        if (cycleTime <= flightDurationSec) {
            // Soft golden stardust trail behind the sleigh
            drawStardustTrail(
                sleighRearX = sleighX + 12f * dp,
                sleighRearY = sleighY + 14f * dp,
                cycleTime = cycleTime,
                dp = dp,
                isDarkTheme = isDarkTheme
            )

            // Gentle pitch tilt following the flight wave slope
            val tiltDeg = cos(flightProgress * 2f * PI.toFloat() * 1.35f) * -4.5f
            val gallopPhase = cycleTime * 9.5f

            translate(left = sleighX, top = sleighY) {
                rotate(degrees = tiltDeg, pivot = Offset(90f * dp, 8f * dp)) {
                    // Subtle soft drop shadow glow under the flying team for readability on light themes
                    val haloAlpha = if (isDarkTheme) 0.20f else 0.16f
                    drawOval(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                ChristmasColors.GoldBright.copy(alpha = haloAlpha),
                                Color.Transparent
                            ),
                            center = Offset(96f * dp, 12f * dp),
                            radius = 96f * dp
                        ),
                        topLeft = Offset(0f, -18f * dp),
                        size = Size(192f * dp, 56f * dp)
                    )

                    // Golden reins from Santa's hand to both reindeer
                    drawReins(dp = dp, gallopPhase = gallopPhase)

                    // Back reindeer (slightly higher & offset)
                    translate(left = 104f * dp, top = (-5f + sin(gallopPhase + 1.2f) * 2.2f) * dp) {
                        drawReindeer(
                            dp = dp,
                            gallopPhase = gallopPhase + 1.2f,
                            isRudolph = false
                        )
                    }

                    // Lead reindeer — Rudolph with glowing red nose!
                    translate(left = 148f * dp, top = (0f + sin(gallopPhase) * 2.5f) * dp) {
                        drawReindeer(
                            dp = dp,
                            gallopPhase = gallopPhase,
                            isRudolph = true,
                            glowPulse = (sin(cycleTime * 7f) + 1f) * 0.5f
                        )
                    }

                    // Sleigh + overflowing presents + waving Santa Claus
                    drawSantaAndSleigh(
                        dp = dp,
                        waveAngleDeg = sin(cycleTime * 7.5f) * 18f,
                        pomBounce = sin(cycleTime * 11f) * 1.8f * dp
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawStardustTrail(
    sleighRearX: Float,
    sleighRearY: Float,
    cycleTime: Float,
    dp: Float,
    isDarkTheme: Boolean
) {
    val count = 14
    for (i in 0 until count) {
        val frac = i.toFloat() / count
        val tx = sleighRearX - (i * 9.5f + 4f) * dp
        val ty = sleighRearY + sin(cycleTime * 5f + i * 0.85f) * (6f + frac * 10f) * dp
        val twinkle = ((sin(cycleTime * 8f + i * 1.7f) + 1f) * 0.5f)
        val alpha = (1f - frac * 0.9f) * (0.45f + twinkle * 0.55f)
        val color = if (i % 3 == 0) {
            if (isDarkTheme) Color.White else ChristmasColors.Ruby.copy(alpha = alpha * 0.8f)
        } else {
            ChristmasColors.GoldBright
        }

        if (i % 3 == 1) {
            drawStarSparkle(
                center = Offset(tx, ty),
                radius = (3.6f - frac * 2.2f) * dp,
                color = color.copy(alpha = alpha)
            )
        } else {
            drawCircle(
                color = color.copy(alpha = alpha),
                radius = (2.6f - frac * 1.7f).coerceAtLeast(0.7f) * dp,
                center = Offset(tx, ty)
            )
        }
    }
}

private fun DrawScope.drawStarSparkle(
    center: Offset,
    radius: Float,
    color: Color
) {
    val inner = radius * 0.34f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path = path, color = color)
}

private fun DrawScope.drawReins(dp: Float, gallopPhase: Float) {
    val r1Y = 1f * dp + sin(gallopPhase + 1.2f) * 2.2f * dp
    val r2Y = 6f * dp + sin(gallopPhase) * 2.5f * dp

    val reinPath1 = Path().apply {
        moveTo(58f * dp, 2f * dp)
        quadraticTo(88f * dp, 12f * dp, 128f * dp, r1Y)
    }
    val reinPath2 = Path().apply {
        moveTo(58f * dp, 4f * dp)
        quadraticTo(106f * dp, 18f * dp, 171f * dp, r2Y)
    }
    drawPath(
        path = reinPath1,
        color = ChristmasColors.GoldBright.copy(alpha = 0.9f),
        style = Stroke(width = 1.2.dp.toPx(), cap = StrokeCap.Round)
    )
    drawPath(
        path = reinPath2,
        color = ChristmasColors.Gold.copy(alpha = 0.85f),
        style = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawReindeer(
    dp: Float,
    gallopPhase: Float,
    isRudolph: Boolean,
    glowPulse: Float = 0.5f
) {
    val coat = Color(0xFF8D5524)
    val coatDark = Color(0xFF6B3E16)
    val belly = Color(0xFFC68642)
    val antlerColor = Color(0xFF4A2511)

    val frontStride = sin(gallopPhase) * 8f * dp
    val backStride = sin(gallopPhase + PI.toFloat()) * 8f * dp

    // Back legs
    drawLine(
        color = coatDark,
        start = Offset(9f * dp, 12f * dp),
        end = Offset(1f * dp + backStride * 0.6f, 22f * dp),
        strokeWidth = 2.4f * dp,
        cap = StrokeCap.Round
    )
    drawLine(
        color = coat,
        start = Offset(11f * dp, 12f * dp),
        end = Offset(4f * dp + frontStride * 0.5f, 24f * dp),
        strokeWidth = 2.6f * dp,
        cap = StrokeCap.Round
    )

    // Front legs
    drawLine(
        color = coatDark,
        start = Offset(24f * dp, 11f * dp),
        end = Offset(30f * dp - backStride * 0.6f, 22f * dp),
        strokeWidth = 2.4f * dp,
        cap = StrokeCap.Round
    )
    drawLine(
        color = coat,
        start = Offset(26f * dp, 10f * dp),
        end = Offset(33f * dp + frontStride * 0.55f, 20f * dp),
        strokeWidth = 2.6f * dp,
        cap = StrokeCap.Round
    )

    // Fluffy tail
    drawCircle(
        color = Color(0xFFF5E6D3),
        radius = 2.6f * dp,
        center = Offset(5f * dp, 7f * dp)
    )

    // Torso
    drawOval(
        color = coat,
        topLeft = Offset(5f * dp, 4f * dp),
        size = Size(24f * dp, 11.5f * dp)
    )
    drawOval(
        color = belly.copy(alpha = 0.7f),
        topLeft = Offset(9f * dp, 10f * dp),
        size = Size(16f * dp, 4.5f * dp)
    )

    // Arched neck
    val neckPath = Path().apply {
        moveTo(22f * dp, 7f * dp)
        lineTo(28f * dp, -2f * dp)
        lineTo(33f * dp, 0f * dp)
        lineTo(27f * dp, 11f * dp)
        close()
    }
    drawPath(path = neckPath, color = coat)

    // Red festive collar + tiny gold bell
    drawLine(
        color = ChristmasColors.Ruby,
        start = Offset(24f * dp, 5.5f * dp),
        end = Offset(30.5f * dp, 3.8f * dp),
        strokeWidth = 2.4f * dp,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = ChristmasColors.GoldBright,
        radius = 1.9f * dp,
        center = Offset(29.8f * dp, 6.2f * dp)
    )

    // Head
    drawOval(
        color = coat,
        topLeft = Offset(26f * dp, -5.5f * dp),
        size = Size(11f * dp, 7.2f * dp)
    )
    // Ear
    drawOval(
        color = coatDark,
        topLeft = Offset(24.8f * dp, -7.8f * dp),
        size = Size(4.2f * dp, 2.8f * dp)
    )
    // Eye
    drawCircle(
        color = Color(0xFF1A1A1A),
        radius = 1.15f * dp,
        center = Offset(31.8f * dp, -2.5f * dp)
    )

    // Antlers
    val antlerMain = Path().apply {
        moveTo(28f * dp, -5f * dp)
        lineTo(25f * dp, -13f * dp)
        moveTo(26.5f * dp, -9f * dp)
        lineTo(22f * dp, -11.5f * dp)
        moveTo(29.8f * dp, -5f * dp)
        lineTo(30.5f * dp, -12.8f * dp)
        moveTo(30.1f * dp, -9.2f * dp)
        lineTo(33.5f * dp, -11.5f * dp)
    }
    drawPath(
        path = antlerMain,
        color = antlerColor,
        style = Stroke(width = 1.5f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    // Nose (glowing red for Rudolph!)
    val noseCenter = Offset(37f * dp, -1.6f * dp)
    if (isRudolph) {
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    ChristmasColors.Ruby.copy(alpha = 0.65f + glowPulse * 0.3f),
                    Color.Transparent
                ),
                center = noseCenter,
                radius = 7f * dp
            ),
            radius = 7f * dp,
            center = noseCenter
        )
        drawCircle(
            color = Color(0xFFFF2D2D),
            radius = 2.3f * dp,
            center = noseCenter
        )
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = 0.8f * dp,
            center = Offset(noseCenter.x - 0.6f * dp, noseCenter.y - 0.7f * dp)
        )
    } else {
        drawCircle(
            color = Color(0xFF2B1B17),
            radius = 1.6f * dp,
            center = noseCenter
        )
    }
}

private fun DrawScope.drawSantaAndSleigh(
    dp: Float,
    waveAngleDeg: Float,
    pomBounce: Float
) {
    // 1. Gift sack & presents stacked behind Santa
    drawRoundRect(
        color = Color(0xFF7F1D1D),
        topLeft = Offset(10f * dp, -9f * dp),
        size = Size(20f * dp, 18f * dp),
        cornerRadius = CornerRadius(7f * dp, 7f * dp)
    )
    drawGiftBox(
        center = Offset(18f * dp, -10f * dp),
        boxSize = 9.5f * dp,
        boxColor = Color(0xFF15803D),
        ribbonColor = ChristmasColors.GoldBright,
        alpha = 1f,
        rotationDeg = -14f
    )
    drawGiftBox(
        center = Offset(26f * dp, -12f * dp),
        boxSize = 8.5f * dp,
        boxColor = ChristmasColors.Gold,
        ribbonColor = ChristmasColors.Ruby,
        alpha = 1f,
        rotationDeg = 12f
    )

    // 2. Cute Jolly Santa Claus
    // Red coat torso
    drawRoundRect(
        color = ChristmasColors.Ruby,
        topLeft = Offset(31f * dp, -11f * dp),
        size = Size(19f * dp, 18f * dp),
        cornerRadius = CornerRadius(6f * dp, 6f * dp)
    )
    // Fur collar trim
    drawLine(
        color = Color.White,
        start = Offset(33f * dp, -10f * dp),
        end = Offset(48f * dp, -10f * dp),
        strokeWidth = 3.2f * dp,
        cap = StrokeCap.Round
    )
    // Waving right arm
    rotate(degrees = waveAngleDeg, pivot = Offset(44f * dp, -5f * dp)) {
        drawLine(
            color = ChristmasColors.Ruby,
            start = Offset(44f * dp, -5f * dp),
            end = Offset(52f * dp, -15f * dp),
            strokeWidth = 5f * dp,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = Color.White,
            radius = 2.6f * dp,
            center = Offset(51f * dp, -13.5f * dp)
        )
        drawCircle(
            color = Color.White,
            radius = 2.7f * dp,
            center = Offset(53.2f * dp, -16.8f * dp)
        )
    }
    // Reins-holding front arm
    drawLine(
        color = ChristmasColors.RubyDeep,
        start = Offset(47f * dp, -1f * dp),
        end = Offset(58f * dp, 2.5f * dp),
        strokeWidth = 4.2f * dp,
        cap = StrokeCap.Round
    )
    drawCircle(
        color = Color.White,
        radius = 2.4f * dp,
        center = Offset(58f * dp, 2.5f * dp)
    )

    // Rosy head
    drawCircle(
        color = Color(0xFFFFD1B3),
        radius = 6.2f * dp,
        center = Offset(40.5f * dp, -16f * dp)
    )
    // Rosy cheek + eye
    drawCircle(
        color = Color(0xFFF48FB1).copy(alpha = 0.65f),
        radius = 1.6f * dp,
        center = Offset(43f * dp, -14.8f * dp)
    )
    drawCircle(
        color = Color(0xFF1F1616),
        radius = 1f * dp,
        center = Offset(42.8f * dp, -17.2f * dp)
    )
    // Fluffy white beard
    val beardPath = Path().apply {
        moveTo(36f * dp, -14f * dp)
        quadraticTo(41.5f * dp, -6.5f * dp, 46.8f * dp, -13.5f * dp)
        quadraticTo(41.5f * dp, -11.5f * dp, 36f * dp, -14f * dp)
        close()
    }
    drawPath(path = beardPath, color = Color.White)

    // Santa hat
    val hatPath = Path().apply {
        moveTo(34f * dp, -19.5f * dp)
        quadraticTo(35f * dp, -29.5f * dp, 27.5f * dp, -26.5f * dp + pomBounce)
        quadraticTo(38f * dp, -25f * dp, 46.5f * dp, -19.5f * dp)
        close()
    }
    drawPath(path = hatPath, color = ChristmasColors.Ruby)
    // Hat fur brim
    drawLine(
        color = Color.White,
        start = Offset(33.5f * dp, -19.5f * dp),
        end = Offset(47f * dp, -19.5f * dp),
        strokeWidth = 3.4f * dp,
        cap = StrokeCap.Round
    )
    // Hat pom-pom
    drawCircle(
        color = Color.White,
        radius = 2.6f * dp,
        center = Offset(27f * dp, -26f * dp + pomBounce)
    )

    // 3. Ornate golden sleigh runners
    val runnerPath = Path().apply {
        moveTo(4f * dp, 18f * dp)
        lineTo(66f * dp, 18f * dp)
        quadraticTo(78f * dp, 17.5f * dp, 76f * dp, 7f * dp)
        quadraticTo(74.5f * dp, 3f * dp, 70f * dp, 5.5f * dp)
    }
    drawPath(
        path = runnerPath,
        color = ChristmasColors.GoldBright,
        style = Stroke(width = 2.6f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    // Runner struts
    drawLine(
        color = ChristmasColors.Gold,
        start = Offset(19f * dp, 11f * dp),
        end = Offset(19f * dp, 18f * dp),
        strokeWidth = 2.2f * dp
    )
    drawLine(
        color = ChristmasColors.Gold,
        start = Offset(52f * dp, 11f * dp),
        end = Offset(52f * dp, 18f * dp),
        strokeWidth = 2.2f * dp
    )

    // 4. Classic Ruby-Red Sleigh Body
    val bodyPath = Path().apply {
        moveTo(5f * dp, -2f * dp)
        quadraticTo(3f * dp, 14f * dp, 18f * dp, 14f * dp)
        lineTo(54f * dp, 14f * dp)
        quadraticTo(68f * dp, 14f * dp, 67f * dp, 1f * dp)
        quadraticTo(60f * dp, -2f * dp, 55f * dp, 3f * dp)
        lineTo(27f * dp, 3f * dp)
        quadraticTo(17f * dp, 3f * dp, 10f * dp, -4f * dp)
        close()
    }
    drawPath(
        path = bodyPath,
        brush = Brush.verticalGradient(
            colors = listOf(Color(0xFFDC2626), Color(0xFF991B1B)),
            startY = -4f * dp,
            endY = 14f * dp
        )
    )
    // Gold sleigh rim & scroll trim
    val rimPath = Path().apply {
        moveTo(5f * dp, -2f * dp)
        lineTo(10f * dp, -4f * dp)
        quadraticTo(17f * dp, 3f * dp, 27f * dp, 3f * dp)
        lineTo(55f * dp, 3f * dp)
        quadraticTo(60f * dp, -2f * dp, 67f * dp, 1f * dp)
    }
    drawPath(
        path = rimPath,
        color = ChristmasColors.GoldBright,
        style = Stroke(width = 2f * dp, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawLine(
        color = ChristmasColors.GoldBright.copy(alpha = 0.7f),
        start = Offset(18f * dp, 9f * dp),
        end = Offset(55f * dp, 9f * dp),
        strokeWidth = 1.4f * dp,
        cap = StrokeCap.Round
    )
}

private fun DrawScope.drawGiftBox(
    center: Offset,
    boxSize: Float,
    boxColor: Color,
    ribbonColor: Color,
    alpha: Float,
    rotationDeg: Float
) {
    val half = boxSize / 2f
    rotate(degrees = rotationDeg, pivot = center) {
        // Soft drop shadow
        drawRoundRect(
            color = Color.Black.copy(alpha = alpha * 0.16f),
            topLeft = Offset(center.x - half + 1.5f, center.y - half + 2f),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(boxSize * 0.14f, boxSize * 0.14f)
        )
        // Gift body
        drawRoundRect(
            color = boxColor.copy(alpha = alpha),
            topLeft = Offset(center.x - half, center.y - half),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(boxSize * 0.14f, boxSize * 0.14f)
        )
        // Vertical ribbon
        val ribW = boxSize * 0.22f
        drawRect(
            color = ribbonColor.copy(alpha = alpha),
            topLeft = Offset(center.x - ribW / 2f, center.y - half),
            size = Size(ribW, boxSize)
        )
        // Horizontal ribbon
        drawRect(
            color = ribbonColor.copy(alpha = alpha),
            topLeft = Offset(center.x - half, center.y - ribW / 2f),
            size = Size(boxSize, ribW)
        )
        // Cute bow loops on top
        val bowR = boxSize * 0.16f
        drawCircle(
            color = ribbonColor.copy(alpha = alpha),
            radius = bowR,
            center = Offset(center.x - bowR * 0.85f, center.y - half - bowR * 0.35f)
        )
        drawCircle(
            color = ribbonColor.copy(alpha = alpha),
            radius = bowR,
            center = Offset(center.x + bowR * 0.85f, center.y - half - bowR * 0.35f)
        )
    }
}
