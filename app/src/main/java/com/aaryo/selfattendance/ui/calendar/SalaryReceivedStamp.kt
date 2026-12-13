package com.aaryo.selfattendance.ui.calendar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aaryo.selfattendance.R
import kotlinx.coroutines.launch

private val StampNeonGreen = Color(0xFF00E676)
private val StampEmeraldMid = Color(0xFF00C853)
private val StampEmeraldDeep = Color(0xFF1B8A3D)
private val StampGlowColor = Color(0xFF00E676)

/**
 * Premium diagonal "✓ Received" stamp designed to overlay the center of
 * the Monthly Summary card after the user explicitly confirms salary receipt.
 *
 * Features:
 * - Diagonal -20° stamp rotation
 * - Green gradient surface with subtle top gloss highlight
 * - Crisp thin white border + layered emerald neon glow
 * - Circular white checkmark badge + bold white typography
 * - One-shot spring stamp-in entrance (fade + scale + slight rotation settle)
 *   with zero distracting continuous animations
 */
@Composable
fun SalaryReceivedStamp(
    animateKey: String,
    modifier: Modifier = Modifier
) {
    val scale = remember(animateKey) { Animatable(1.32f) }
    val alpha = remember(animateKey) { Animatable(0f) }
    val rotation = remember(animateKey) { Animatable(-27f) }
    val glowAlpha = remember(animateKey) { Animatable(0f) }

    LaunchedEffect(animateKey) {
        launch {
            alpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 240)
            )
        }
        launch {
            scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            rotation.animateTo(
                targetValue = -20f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            glowAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 320)
            )
        }
    }

    val stampShape = RoundedCornerShape(14.dp)
    val stampLabel = stringResource(R.string.salary_received_stamp_label)

    Box(
        modifier = modifier
            .testTag("salary_received_stamp")
            .semantics { contentDescription = "Salary $stampLabel" }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
                rotationZ = rotation.value
            }
            // Layered emerald neon glow behind the stamp without clipping card content
            .drawBehind {
                val gAlpha = glowAlpha.value
                if (gAlpha > 0f) {
                    val layers = listOf(
                        12.dp.toPx() to 0.14f * gAlpha,
                        7.dp.toPx() to 0.24f * gAlpha,
                        3.dp.toPx() to 0.34f * gAlpha
                    )
                    layers.forEach { (spread, layerAlpha) ->
                        drawRoundRect(
                            color = StampGlowColor.copy(alpha = layerAlpha),
                            topLeft = Offset(-spread, -spread),
                            size = Size(size.width + spread * 2f, size.height + spread * 2f),
                            cornerRadius = CornerRadius(
                                14.dp.toPx() + spread * 0.6f,
                                14.dp.toPx() + spread * 0.6f
                            )
                        )
                    }
                }
            }
            .shadow(
                elevation = 10.dp,
                shape = stampShape,
                ambientColor = StampEmeraldMid,
                spotColor = StampNeonGreen
            )
            .clip(stampShape)
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        StampNeonGreen.copy(alpha = 0.94f),
                        StampEmeraldMid.copy(alpha = 0.94f),
                        StampEmeraldDeep.copy(alpha = 0.95f)
                    )
                )
            )
            // Subtle glossy top sheen
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.26f),
                        Color.White.copy(alpha = 0.04f),
                        Color.Transparent
                    )
                )
            )
            .border(
                width = 1.75.dp,
                color = Color.White.copy(alpha = 0.92f),
                shape = stampShape
            )
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .background(Color.White.copy(alpha = 0.20f), CircleShape)
                    .border(1.75.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }

            Text(
                text = stampLabel,
                style = TextStyle(
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.6.sp,
                    shadow = Shadow(
                        color = Color(0x55003314),
                        offset = Offset(0f, 2f),
                        blurRadius = 4f
                    )
                )
            )
        }
    }
}
