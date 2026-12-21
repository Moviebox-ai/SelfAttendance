package com.aaryo.selfattendance.ui.dashboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.aaryo.selfattendance.R
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

private const val PLAY_STORE_BASE_URL =
    "https://play.google.com/store/apps/details?id=com.aaryo.selfattendance"

private val PosterGold = Color(0xFFFFD54F)
private val PosterGoldDeep = Color(0xFFF59E0B)
private val PosterFooterTop = Color(0xFF141B3D)
private val PosterFooterBottom = Color(0xFF0B1026)
private val PosterWhatsApp = Color(0xFF25D366)

/**
 * Builds the user's personalized referral Play Store URL.
 */
fun buildReferralLink(referralCode: String): String {
    val cleanCode = referralCode.trim().uppercase()
    return if (cleanCode.isNotBlank()) {
        "$PLAY_STORE_BASE_URL&referrer=ref%3D$cleanCode"
    } else {
        PLAY_STORE_BASE_URL
    }
}

/**
 * Builds the share message containing the New Year offer, referral code, and referral link.
 */
fun buildReferralShareMessage(referralCode: String): String {
    val cleanCode = referralCode.trim().uppercase()
    val link = buildReferralLink(cleanCode)
    return if (cleanCode.isNotBlank()) {
        """
🎉 *Happy New Year 2027 Special Offer!* 🎁
*Self Attendance Pro — Track • Manage • Earn More*

Is New Year par apne friends ko refer karein aur jeetein *₹50 se ₹200 tak ka Gift* + *450 AX Coins*! 🪙✨

🔑 *Mera Referral Code:* $cleanCode

📲 *Abhi Download Karein (Refer Link):*
$link
        """.trimIndent()
    } else {
        """
🎉 *Happy New Year 2027 Special Offer!* 🎁
*Self Attendance Pro — Track • Manage • Earn More*

Apni daily attendance mark karein, accurate salary & overtime calculate karein, aur instant Salary Slip (PDF) banayein!

📲 *Abhi Download Karein:*
$link
        """.trimIndent()
    }
}

/**
 * Copies the user's poster image from `res/drawable-nodpi/poster_new_year_refer.jpg`
 * into the app's cache folder and returns a shareable `FileProvider` URI.
 */
private fun getPosterShareUri(context: Context): Uri? {
    return try {
        val shareDir = File(context.cacheDir, "shared_posters").apply {
            if (!exists()) mkdirs()
        }
        val posterFile = File(shareDir, "self_attendance_pro_offer_2027.jpg")
        if (!posterFile.exists() || posterFile.length() == 0L) {
            context.resources.openRawResource(R.drawable.poster_new_year_refer).use { input ->
                FileOutputStream(posterFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
        FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            posterFile
        )
    } catch (e: Exception) {
        Log.e("ReferPoster", "Failed to prepare poster share URI", e)
        null
    }
}

private fun sharePosterAndLink(
    context: Context,
    referralCode: String,
    whatsappOnly: Boolean,
    onFeedback: (String) -> Unit
) {
    val message = buildReferralShareMessage(referralCode)
    val imageUri = getPosterShareUri(context)

    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        if (imageUri != null) {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri("Offer Poster", imageUri)
        } else {
            type = "text/plain"
        }
        putExtra(Intent.EXTRA_TEXT, message)
        if (whatsappOnly) {
            setPackage("com.whatsapp")
        }
    }

    try {
        if (whatsappOnly) {
            context.startActivity(shareIntent)
        } else {
            context.startActivity(Intent.createChooser(shareIntent, "Share Poster & Refer Link"))
        }
    } catch (_: Exception) {
        // Fallback: if WhatsApp isn't installed or chooser rejected image extra, share general chooser
        try {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                if (imageUri != null) {
                    type = "image/jpeg"
                    putExtra(Intent.EXTRA_STREAM, imageUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    clipData = ClipData.newRawUri("Offer Poster", imageUri)
                } else {
                    type = "text/plain"
                }
                putExtra(Intent.EXTRA_TEXT, message)
            }
            context.startActivity(Intent.createChooser(fallback, "Share Poster & Refer Link"))
        } catch (_: Exception) {
            onFeedback("Share karne ke liye koi app uplabdh nahi hai.")
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

/**
 * Full-width Dashboard popup dialog displaying the user's New Year 2027 referral
 * poster along with their personal referral code, link, copy action, and direct
 * WhatsApp / All-Apps share buttons (sharing poster + link together).
 */
@Composable
fun NewYearReferPosterDialog(
    referralCode: String,
    onDismiss: () -> Unit,
    onOpenReferScreen: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val context = LocalContext.current
    val cleanCode = remember(referralCode) { referralCode.trim().uppercase() }
    val referLink = remember(cleanCode) { buildReferralLink(cleanCode) }

    val scale = remember { Animatable(0.88f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            alpha.animateTo(1f, animationSpec = tween(220))
        }
        launch {
            scale.animateTo(
                1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                        this.alpha = alpha.value
                    }
                    .border(
                        width = 1.75.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(
                                PosterGold,
                                Color(0xFFFFF59D),
                                PosterGoldDeep,
                                PosterGold
                            )
                        ),
                        shape = RoundedCornerShape(24.dp)
                    )
                    .testTag("refer_poster_dialog"),
                shape = RoundedCornerShape(24.dp),
                color = PosterFooterBottom,
                tonalElevation = 8.dp,
                shadowElevation = 18.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    // Poster Image with Floating Close Button
                    Box(
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.poster_new_year_refer),
                            contentDescription = "Happy New Year 2027 Special Offer Refer Poster",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                                .clickable {
                                    sharePosterAndLink(
                                        context = context,
                                        referralCode = cleanCode,
                                        whatsappOnly = false,
                                        onFeedback = onFeedback
                                    )
                                }
                                .testTag("refer_poster_image")
                        )

                        // Floating Close Button (48.dp touch target)
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                                .testTag("refer_poster_close_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                                    .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Close poster",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Bottom Action & Refer Link Panel
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(PosterFooterTop, PosterFooterBottom)
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Referral Code & Link Copy Row
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, PosterGold.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (cleanCode.isNotBlank()) "Referral Code: $cleanCode" else "App Referral Link",
                                        color = PosterGold,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = referLink,
                                        color = Color.White.copy(alpha = 0.78f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        copyToClipboard(context, "Referral Link", buildReferralShareMessage(cleanCode))
                                        onFeedback("Refer link & code copy ho gaya!")
                                    },
                                    modifier = Modifier.testTag("refer_poster_copy_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ContentCopy,
                                        contentDescription = "Copy referral link",
                                        tint = PosterGold,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }

                        // WhatsApp + Share Poster & Link Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    sharePosterAndLink(
                                        context = context,
                                        referralCode = cleanCode,
                                        whatsappOnly = true,
                                        onFeedback = onFeedback
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PosterWhatsApp,
                                    contentColor = Color.White
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("refer_poster_whatsapp_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "WhatsApp",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }

                            Button(
                                onClick = {
                                    sharePosterAndLink(
                                        context = context,
                                        referralCode = cleanCode,
                                        whatsappOnly = false,
                                        onFeedback = onFeedback
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = PosterGold,
                                    contentColor = Color(0xFF111827)
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("refer_poster_share_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Share,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Refer Now",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 13.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        // Open full Refer & Earn screen
                        TextButton(
                            onClick = {
                                onDismiss()
                                onOpenReferScreen()
                            },
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .heightIn(min = 48.dp)
                                .testTag("refer_poster_open_details_button")
                        ) {
                            Text(
                                text = "View Refer & Earn Rewards",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = PosterGold,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact Dashboard banner card so users can reopen the New Year 2027 referral
 * poster anytime even after dismissing the daily popup.
 */
@Composable
fun ReferPosterBannerCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PosterFooterTop),
        border = BorderStroke(1.25.dp, PosterGold.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("dashboard_refer_poster_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(Color(0xFF1A237E), Color(0xFF4A148C))
                    )
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.poster_new_year_refer),
                contentDescription = "New Year Offer Poster",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, PosterGold.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "New Year 2027 Offer 🎉",
                    color = PosterGold,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Friends ko refer karein & ₹50–₹200 Gift jeetein",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = PosterGold
            ) {
                Text(
                    text = "Refer",
                    color = Color(0xFF111827),
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
        }
    }
}
