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

private val StampEmeraldLight = Color(0xFF10B981)   // Luminous Emerald
private val StampRoyalJade = Color(0xFF059669)      // Royal Jade
private val StampDeepForest = Color(0xFF047857)     // Deep Luxury Emerald
private val StampVelvetShadow = Color(0xFF064E3B)   // Velvet Pine Depth
private val StampGlowMint = Color(0xFF34D399)       // Soft Emerald-Mint Aura
private val StampChampagneEdge = Color(0xFFFFF7D6)  // Subtle Metallic Pearl-Gold Edge

/**
 * Premium diagonal "✓ Received" stamp designed to overlay the center of
 * the Monthly Summary card after the user explicitly confirms salary receipt.
 *
 * Features:
 * - Diagonal -20° stamp rotation
 * - Luxury multi-stop emerald-jade gradient with diagonal glass specular sheen
 * - Metallic pearl-champagne gradient border + embossed inner seal hairline
 * - Soft layered emerald-mint ambient glow & rich elevation shadow
 * - Circular illuminated checkmark badge + crisp bold white typography
 * - One-shot spring stamp-in entrance (fade + scale + slight rotation settle)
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
    val innerShape = RoundedCornerShape(11.dp)
    val stampLabel = stringResource(R.string.salary_received_stamp_label)

    val borderBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.96f),
            StampChampagneEdge.copy(alpha = 0.92f),
            Color(0xFFA7F3D0).copy(alpha = 0.85f),
            Color.White.copy(alpha = 0.96f)
        )
    )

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
            // Refined emerald-mint ambient glow behind the stamp
            .drawBehind {
                val gAlpha = glowAlpha.value
                if (gAlpha > 0f) {
                    val layers = listOf(
                        13.dp.toPx() to 0.12f * gAlpha,
                        8.dp.toPx() to 0.22f * gAlpha,
                        3.5.dp.toPx() to 0.34f * gAlpha
                    )
                    layers.forEach { (spread, layerAlpha) ->
                        drawRoundRect(
                            color = StampGlowMint.copy(alpha = layerAlpha),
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
                elevation = 12.dp,
                shape = stampShape,
                ambientColor = StampDeepForest,
                spotColor = StampEmeraldLight
            )
            .clip(stampShape)
            // Rich luxury emerald-jade gradient
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        StampEmeraldLight.copy(alpha = 0.96f),
                        StampRoyalJade.copy(alpha = 0.96f),
                        StampDeepForest.copy(alpha = 0.97f),
                        StampVelvetShadow.copy(alpha = 0.97f)
                    )
                )
            )
            // Subtle diagonal glass specular sheen
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.28f),
                        Color.White.copy(alpha = 0.06f),
                        Color.Transparent,
                        StampChampagneEdge.copy(alpha = 0.08f)
                    )
                )
            )
            .border(
                width = 1.75.dp,
                brush = borderBrush,
                shape = stampShape
            )
            .padding(3.dp)
            // Subtle inner seal hairline for embossed luxury look
            .border(
                width = 0.75.dp,
                color = Color.White.copy(alpha = 0.32f),
                shape = innerShape
            )
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(23.dp)
                    .background(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.28f),
                                StampChampagneEdge.copy(alpha = 0.14f)
                            )
                        ),
                        shape = CircleShape
                    )
                    .border(1.5.dp, StampChampagneEdge.copy(alpha = 0.95f), CircleShape),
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
                    letterSpacing = 0.8.sp,
                    shadow = Shadow(
                        color = Color(0x66022C22),
                        offset = Offset(0f, 2f),
                        blurRadius = 5f
                    )
                )
            )
        }
    }
}
