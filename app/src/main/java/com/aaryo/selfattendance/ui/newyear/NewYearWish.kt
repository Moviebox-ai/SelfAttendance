package com.aaryo.selfattendance.ui.newyear

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aaryo.selfattendance.R
import com.aaryo.selfattendance.data.local.PreferencesManager
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val NavyTop = Color(0xFF0B1229)
private val NavyMid = Color(0xFF16254F)
private val NavyBottom = Color(0xFF090F21)
private val GoldLight = Color(0xFFFDE68A)
private val GoldMid = Color(0xFFF59E0B)
private val GoldDeep = Color(0xFFB45309)

/**
 * Date gate and sharing helper for the annual 1 January New Year wish.
 * Strictly inactive on every day except 1 January (auto-updates year every year).
 */
object NewYearWishHelper {
    private const val PLAY_STORE_URL =
        "https://play.google.com/store/apps/details?id=com.aaryo.selfattendance"

    fun isNewYearDay(date: LocalDate = LocalDate.now()): Boolean =
        date.monthValue == 1 && date.dayOfMonth == 1

    fun currentYear(date: LocalDate = LocalDate.now()): Int = date.year

    fun shouldShowPopup(
        prefs: PreferencesManager,
        today: LocalDate = LocalDate.now()
    ): Boolean = isNewYearDay(today) && prefs.lastNewYearWishShownYear != today.year

    fun markPopupShown(prefs: PreferencesManager, year: Int = LocalDate.now().year) {
        prefs.lastNewYearWishShownYear = year
    }

    fun shareNewYearWish(
        context: Context,
        referralCode: String,
        year: Int = LocalDate.now().year
    ) {
        val message = if (referralCode.isNotBlank()) {
            context.getString(R.string.new_year_share_message_with_code, year, referralCode, PLAY_STORE_URL)
        } else {
            context.getString(R.string.new_year_share_message, year, PLAY_STORE_URL)
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, message)
        }
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.settings_share_via))
        )
    }
}

/**
 * Sleek midnight-navy & gold festive pill displayed on Dashboard throughout 1 January.
 */
@Composable
fun HappyNewYearBadge(
    year: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .shadow(3.dp, RoundedCornerShape(50))
            .clip(RoundedCornerShape(50))
            .background(Brush.horizontalGradient(listOf(NavyTop, NavyMid)))
            .border(
                width = 1.dp,
                brush = Brush.horizontalGradient(listOf(GoldLight, GoldMid, GoldLight)),
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(text = "🎉", fontSize = 11.sp)
        Text(
            text = stringResource(R.string.new_year_badge, year),
            color = GoldLight,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.2.sp
        )
    }
}

private data class ConfettiBit(
    val xFrac: Float,
    val yOffset: Float,
    val speed: Float,
    val swayAmp: Float,
    val swayFreq: Float,
    val radiusDp: Float,
    val color: Color,
    val phase: Float
)

/**
 * Luxury midnight-navy & gold celebration dialog shown once on 1 January.
 */
@Composable
fun NewYearWishDialog(
    userName: String,
    year: Int,
    onDismiss: () -> Unit,
    onShare: () -> Unit
) {
    var revealed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (revealed) 1f else 0.86f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 320f),
        label = "newYearDialogScale"
    )
    LaunchedEffect(Unit) { revealed = true }

    val displayName = userName.trim().takeIf { it.isNotBlank() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .scale(scale)
                .shadow(20.dp, RoundedCornerShape(28.dp), ambientColor = GoldMid, spotColor = GoldMid)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.verticalGradient(listOf(NavyTop, NavyMid, NavyBottom)))
                .border(
                    width = 1.6.dp,
                    brush = Brush.linearGradient(listOf(GoldLight, GoldMid, GoldDeep, GoldLight)),
                    shape = RoundedCornerShape(28.dp)
                )
        ) {
            // Animated fireworks bursts + floating golden confetti background
            NewYearFireworksCanvas(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(28.dp))
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            Brush.linearGradient(listOf(GoldLight.copy(alpha = 0.24f), GoldMid.copy(alpha = 0.14f)))
                        )
                        .border(1.dp, GoldLight.copy(alpha = 0.65f), RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text = "🎆", fontSize = 30.sp)
                }

                Spacer(Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.new_year_dialog_eyebrow),
                    color = GoldLight.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.4.sp
                )

                Spacer(Modifier.height(6.dp))

                Text(
                    text = stringResource(R.string.new_year_dialog_title),
                    style = TextStyle(
                        brush = Brush.horizontalGradient(listOf(GoldLight, Color.White, GoldMid)),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    textAlign = TextAlign.Center
                )

                Text(
                    text = year.toString(),
                    style = TextStyle(
                        brush = Brush.verticalGradient(listOf(GoldLight, GoldMid)),
                        fontSize = 46.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 2.sp
                    ),
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(10.dp))

                if (displayName != null) {
                    Text(
                        text = stringResource(R.string.new_year_dialog_greeting_named, displayName),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                }

                Text(
                    text = stringResource(R.string.new_year_dialog_message),
                    color = Color.White.copy(alpha = 0.84f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(22.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("new_year_celebrate_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.Transparent,
                        contentColor = NavyTop
                    ),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 50.dp)
                            .background(
                                Brush.horizontalGradient(listOf(GoldLight, GoldMid)),
                                RoundedCornerShape(14.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Celebration,
                                contentDescription = null,
                                tint = NavyTop,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.new_year_dialog_celebrate_btn),
                                color = NavyTop,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("new_year_share_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, GoldLight.copy(alpha = 0.6f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = null,
                        tint = GoldLight,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.new_year_dialog_share_btn),
                        color = GoldLight,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun NewYearFireworksCanvas(modifier: Modifier = Modifier) {
    val confetti = remember {
        val rng = Random(20270101)
        val palette = listOf(GoldLight, GoldMid, Color(0xFFFB7185), Color(0xFF38BDF8), Color.White)
        List(22) {
            ConfettiBit(
                xFrac = rng.nextFloat(),
                yOffset = rng.nextFloat(),
                speed = 0.08f + rng.nextFloat() * 0.1f,
                swayAmp = 0.015f + rng.nextFloat() * 0.02f,
                swayFreq = 1.4f + rng.nextFloat() * 1.6f,
                radiusDp = 1.6f + rng.nextFloat() * 2.2f,
                color = palette[it % palette.size],
                phase = rng.nextFloat() * (2f * PI.toFloat())
            )
        }
    }

    var elapsed by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var startNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0L) startNanos = frameNanos
                elapsed = (frameNanos - startNanos) / 1_000_000_000f
            }
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Two alternating subtle radial fireworks bursts in the upper corners
        val bursts = listOf(
            Triple(Offset(w * 0.18f, h * 0.18f), 0f, GoldLight),
            Triple(Offset(w * 0.83f, h * 0.22f), 1.35f, Color(0xFFFB7185)),
            Triple(Offset(w * 0.50f, h * 0.10f), 2.2f, Color(0xFF38BDF8))
        )
        for ((center, offsetSec, color) in bursts) {
            val cycle = ((elapsed + offsetSec) % 2.8f) / 2.8f
            val radius = (10f + cycle * 64f) * density
            val alpha = (1f - cycle).coerceIn(0f, 1f) * 0.65f
            val rays = 12
            for (r in 0 until rays) {
                val angle = (r.toFloat() / rays) * 2f * PI.toFloat()
                val px = center.x + cos(angle) * radius
                val py = center.y + sin(angle) * radius
                drawCircle(
                    color = color.copy(alpha = alpha),
                    radius = (2.1f * (1f - cycle * 0.5f)).dp.toPx(),
                    center = Offset(px, py)
                )
            }
        }

        // Gentle falling golden confetti sparks
        for (bit in confetti) {
            val yFrac = (bit.yOffset + elapsed * bit.speed) % 1.08f - 0.04f
            val sway = sin(elapsed * bit.swayFreq + bit.phase) * bit.swayAmp
            val x = (bit.xFrac + sway).coerceIn(0.02f, 0.98f) * w
            val y = yFrac * h
            drawCircle(
                color = bit.color.copy(alpha = 0.55f),
                radius = bit.radiusDp.dp.toPx(),
                center = Offset(x, y)
            )
        }
    }
}
