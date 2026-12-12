package com.aaryo.selfattendance.ui.auth

import android.content.Intent
import android.net.Uri
import android.util.Log
import android.util.Patterns
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BusinessCenter
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.aaryo.selfattendance.R
import com.aaryo.selfattendance.billing.BillingManager
import com.aaryo.selfattendance.data.local.PreferencesManager
import com.airbnb.lottie.compose.*
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.launch

// ── Premium Jewel-Tone Palette ────────────────────────────────────────────────
// Personal Mode: Royal Amethyst & Silver Lilac
private val PersonalDeepObsidian = Color(0xFF190A2E)
private val PersonalAmethystDark = Color(0xFF4C1D95)
private val PersonalAmethyst     = Color(0xFF6D28D9)
private val PersonalIrisBright   = Color(0xFF8B5CF6)
private val PersonalLilacGlow    = Color(0xFFDDD6FE)
private val PersonalBadgeBg      = Color(0xFFEDE9FE)
private val PersonalBadgeText    = Color(0xFF4C1D95)

// Business Mode: Midnight Sapphire & Champagne Gold
private val BusinessObsidianNavy = Color(0xFF0B1120)
private val BusinessSapphireDark = Color(0xFF1E3A8A)
private val BusinessRoyalBlue    = Color(0xFF1D4ED8)
private val BusinessElectricBlue = Color(0xFF3B82F6)
private val BusinessGoldLight    = Color(0xFFFBBF24)
private val BusinessGoldRich     = Color(0xFFD97706)
private val BusinessGoldBg       = Color(0xFFFEF3C7)
private val BusinessGoldText     = Color(0xFF78350F)

@Composable
fun AuthScreen(
    navController: NavController
) {
    val context = LocalContext.current
    val viewModel: AuthViewModel = viewModel()
    val prefs = remember { PreferencesManager(context) }
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isLogin by remember { mutableStateOf(true) }
    var passwordVisible by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf(prefs.appMode) }
    // Visible error below button — cleared when user starts typing
    var visibleError by remember { mutableStateOf<String?>(null) }

    val isBusinessMode = selectedMode == PreferencesManager.MODE_EMPLOYER

    val bgTopColor by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessObsidianNavy else PersonalDeepObsidian,
        animationSpec = tween(320),
        label = "bg_top"
    )
    val bgMidColor by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessSapphireDark else PersonalAmethystDark,
        animationSpec = tween(320),
        label = "bg_mid"
    )
    val bgBottomColor by animateColorAsState(
        targetValue = when {
            isDark && isBusinessMode -> Color(0xFF090E1A)
            isDark -> Color(0xFF10071D)
            isBusinessMode -> Color(0xFFF1F5F9)
            else -> Color(0xFFF5F3FF)
        },
        animationSpec = tween(320),
        label = "bg_bottom"
    )
    val orbPrimaryColor by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessElectricBlue.copy(alpha = 0.28f) else PersonalIrisBright.copy(alpha = 0.28f),
        animationSpec = tween(320),
        label = "orb_primary"
    )
    val orbSecondaryColor by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessGoldLight.copy(alpha = 0.22f) else PersonalLilacGlow.copy(alpha = 0.22f),
        animationSpec = tween(320),
        label = "orb_secondary"
    )
    val activeAccent by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessRoyalBlue else PersonalAmethyst,
        animationSpec = tween(260),
        label = "active_mode_accent"
    )
    val activeAccentDark by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessSapphireDark else PersonalAmethystDark,
        animationSpec = tween(260),
        label = "active_mode_accent_dark"
    )
    val activeAccentHighlight by animateColorAsState(
        targetValue = if (isBusinessMode) BusinessGoldLight else PersonalLilacGlow,
        animationSpec = tween(260),
        label = "active_mode_highlight"
    )

    val error by viewModel.errorMessage.collectAsState()
    val loading by viewModel.loading.collectAsState()

    val composition by rememberLottieComposition(
        LottieCompositionSpec.RawRes(R.raw.login_animation)
    )
    val progress by animateLottieCompositionAsState(
        composition,
        iterations = LottieConstants.IterateForever
    )

    val billingManager = remember { BillingManager.getInstance(context) }
    val monthlyPrice by billingManager.businessMonthlyPrice.collectAsState()
    val sixMonthPrice by billingManager.business6MonthPrice.collectAsState()
    val yearlyPrice by billingManager.businessYearlyPrice.collectAsState()

    var showBusinessTrialDialog by remember { mutableStateOf(false) }
    var pendingAuthAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val credentialManager = remember { CredentialManager.create(context) }
    val webClientId = remember { context.getString(R.string.default_web_client_id) }

    if (showBusinessTrialDialog) {
        BusinessFeaturesDialog(
            isRegistration = !isLogin,
            monthlyPrice = monthlyPrice,
            sixMonthPrice = sixMonthPrice,
            yearlyPrice = yearlyPrice,
            onConfirm = {
                showBusinessTrialDialog = false
                pendingAuthAction?.invoke()
                pendingAuthAction = null
            },
            onDismiss = {
                showBusinessTrialDialog = false
                pendingAuthAction = null
            }
        )
    }

    // Map raw Firebase error → friendly message (preserving exact RateLimiter wait times)
    fun friendlyError(raw: String?): String? = when {
        raw == null -> null
        raw.contains("Please wait", ignoreCase = true) -> raw
        raw.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ||
        raw.contains("auth/invalid-credential",   ignoreCase = true) ||
        raw.contains("no user record",             ignoreCase = true) ||
        raw.contains("INVALID_PASSWORD",           ignoreCase = true)
            -> "Email ya password galat hai. Dobara check karein."
        raw.contains("EMAIL_EXISTS",               ignoreCase = true) ||
        raw.contains("email address is already",   ignoreCase = true)
            -> "Yeh email pehle se registered hai. Login karein."
        raw.contains("WEAK_PASSWORD",              ignoreCase = true) ||
        raw.contains("weak-password",              ignoreCase = true)
            -> "Password weak hai. Kam se kam 6 characters use karein."
        raw.contains("INVALID_EMAIL",              ignoreCase = true) ||
        raw.contains("invalid email",              ignoreCase = true)
            -> "Email ka format sahi nahi hai."
        raw.contains("network",                    ignoreCase = true) ||
        raw.contains("NETWORK_ERROR",              ignoreCase = true) ||
        raw.contains("Unable to resolve host",     ignoreCase = true)
            -> "Internet connection check karein aur dobara try karein."
        raw.contains("TOO_MANY_REQUESTS",          ignoreCase = true) ||
        raw.contains("too many",                   ignoreCase = true)
            -> "Bahut zyada attempts. Kuch der baad try karein."
        raw.contains("CONFIGURATION_NOT_FOUND",    ignoreCase = true) ||
        raw.contains("operation-not-allowed",      ignoreCase = true)
            -> "Firebase mein Email/Password sign-in enable nahi hai. Developer se contact karein."
        raw.contains("EMAIL_NOT_FOUND",            ignoreCase = true)
            -> "Is email ka account nahi mila. Pehle Sign Up karein."
        else -> raw
    }

    // Sync ViewModel error → visible text + Snackbar
    LaunchedEffect(error) {
        val msg = friendlyError(error)
        visibleError = msg
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing
    ) { paddingValues ->

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to bgTopColor,
                            0.42f to bgMidColor,
                            1.0f to bgBottomColor
                        )
                    )
                )
                .drawBehind {
                    // Subtle luminous atmospheric orbs for executive depth
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbPrimaryColor, Color.Transparent),
                            center = Offset(size.width * 0.15f, size.height * 0.12f),
                            radius = size.minDimension * 0.65f
                        ),
                        radius = size.minDimension * 0.65f,
                        center = Offset(size.width * 0.15f, size.height * 0.12f)
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(orbSecondaryColor, Color.Transparent),
                            center = Offset(size.width * 0.88f, size.height * 0.24f),
                            radius = size.minDimension * 0.55f
                        ),
                        radius = size.minDimension * 0.55f,
                        center = Offset(size.width * 0.88f, size.height * 0.24f)
                    )
                }
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues),
            contentAlignment = Alignment.Center
        ) {

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 14.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                activeAccentHighlight.copy(alpha = 0.55f),
                                activeAccent.copy(alpha = 0.25f),
                                activeAccentHighlight.copy(alpha = 0.20f)
                            )
                        )
                    ),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                ) {

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {

                        LottieAnimation(
                            composition = composition,
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(92.dp)
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // ── Step 1: Premium Account Type Selector ──────────────────
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = activeAccent.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.28f))
                        ) {
                            Text(
                                text = "SELECT LOGIN TYPE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 1.3.sp,
                                color = if (isDark) activeAccentHighlight else activeAccentDark,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        Text(
                            text = "Apna account mode chunein (Personal ya Business)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            LoginModeHighlightCard(
                                title = "Personal",
                                subtitle = "Self Attendance\n& Salary",
                                badgeText = "FREE",
                                icon = Icons.Filled.Person,
                                selected = !isBusinessMode,
                                primaryColor = PersonalAmethyst,
                                secondaryColor = PersonalIrisBright,
                                borderStartColor = PersonalIrisBright,
                                borderEndColor = PersonalLilacGlow,
                                badgeGradient = Brush.horizontalGradient(
                                    listOf(PersonalAmethystDark, PersonalIrisBright)
                                ),
                                unselectedBadgeBg = PersonalBadgeBg,
                                unselectedBadgeText = PersonalBadgeText,
                                selectedBadgeTextColor = Color.White,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .testTag("mode_personal_card"),
                                onClick = {
                                    selectedMode = PreferencesManager.MODE_SELF
                                    prefs.appMode = PreferencesManager.MODE_SELF
                                }
                            )

                            LoginModeHighlightCard(
                                title = "Business",
                                subtitle = "Staff Attendance\n& Payroll",
                                badgeText = "7-DAY TRIAL",
                                icon = Icons.Filled.BusinessCenter,
                                selected = isBusinessMode,
                                primaryColor = BusinessRoyalBlue,
                                secondaryColor = BusinessSapphireDark,
                                borderStartColor = BusinessElectricBlue,
                                borderEndColor = BusinessGoldLight,
                                badgeGradient = Brush.horizontalGradient(
                                    listOf(BusinessGoldLight, BusinessGoldRich)
                                ),
                                unselectedBadgeBg = BusinessGoldBg,
                                unselectedBadgeText = BusinessGoldText,
                                selectedBadgeTextColor = Color(0xFF1E1B4B),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .testTag("mode_business_card"),
                                onClick = {
                                    selectedMode = PreferencesManager.MODE_EMPLOYER
                                    prefs.appMode = PreferencesManager.MODE_EMPLOYER
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Active mode clarity banner with subtle luxury gradient tint
                        AnimatedContent(
                            targetState = isBusinessMode,
                            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                            label = "active_mode_banner"
                        ) { business ->
                            val bannerBrush = if (business) {
                                Brush.horizontalGradient(
                                    listOf(
                                        BusinessRoyalBlue.copy(alpha = 0.14f),
                                        BusinessGoldLight.copy(alpha = 0.12f)
                                    )
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(
                                        PersonalAmethyst.copy(alpha = 0.14f),
                                        PersonalIrisBright.copy(alpha = 0.12f)
                                    )
                                )
                            }
                            val bannerBorder = if (business) {
                                Brush.horizontalGradient(
                                    listOf(
                                        BusinessRoyalBlue.copy(alpha = 0.45f),
                                        BusinessGoldRich.copy(alpha = 0.45f)
                                    )
                                )
                            } else {
                                Brush.horizontalGradient(
                                    listOf(
                                        PersonalAmethyst.copy(alpha = 0.45f),
                                        PersonalIrisBright.copy(alpha = 0.45f)
                                    )
                                )
                            }
                            val iconTint = if (business) {
                                if (isDark) BusinessGoldLight else BusinessRoyalBlue
                            } else {
                                if (isDark) PersonalLilacGlow else PersonalAmethyst
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(bannerBrush)
                                    .border(1.dp, bannerBorder, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (business) Icons.Filled.BusinessCenter else Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = iconTint,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = if (business) {
                                            "Business Mode selected: Staff attendance, advance khata & salary slips manage karein."
                                        } else {
                                            "Personal Mode selected: Apni daily attendance, overtime aur salary track karein."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = if (isLogin) {
                                if (isBusinessMode) "Business Login" else "Personal Login"
                            } else {
                                if (isBusinessMode) "Create Business Account" else "Create Personal Account"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isDark) activeAccentHighlight else activeAccentDark
                        )

                        Spacer(modifier = Modifier.height(14.dp))

                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it; visibleError = null },
                            label = { Text(stringResource(R.string.auth_email)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = activeAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedLabelColor = if (isDark) activeAccentHighlight else activeAccent,
                                focusedContainerColor = activeAccent.copy(alpha = 0.04f),
                                cursorColor = activeAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_email_input")
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it; visibleError = null },
                            label = { Text(stringResource(R.string.auth_password)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            visualTransformation =
                                if (passwordVisible) VisualTransformation.None
                                else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector =
                                            if (passwordVisible) Icons.Filled.Visibility
                                            else Icons.Filled.VisibilityOff,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                    )
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = activeAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                focusedLabelColor = if (isDark) activeAccentHighlight else activeAccent,
                                focusedContainerColor = activeAccent.copy(alpha = 0.04f),
                                cursorColor = activeAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_password_input")
                        )

                        Spacer(modifier = Modifier.height(18.dp))

                        // Premium multi-stop gradient CTA button
                        val ctaGradient = if (isBusinessMode) {
                            Brush.horizontalGradient(
                                listOf(BusinessSapphireDark, BusinessRoyalBlue, BusinessElectricBlue)
                            )
                        } else {
                            Brush.horizontalGradient(
                                listOf(PersonalAmethystDark, PersonalAmethyst, PersonalIrisBright)
                            )
                        }
                        val ctaBorderBrush = if (isBusinessMode) {
                            Brush.horizontalGradient(
                                listOf(
                                    BusinessGoldLight.copy(alpha = 0.65f),
                                    BusinessElectricBlue.copy(alpha = 0.4f),
                                    BusinessGoldLight.copy(alpha = 0.65f)
                                )
                            )
                        } else {
                            Brush.horizontalGradient(
                                listOf(
                                    PersonalLilacGlow.copy(alpha = 0.65f),
                                    PersonalIrisBright.copy(alpha = 0.40f),
                                    PersonalLilacGlow.copy(alpha = 0.65f)
                                )
                            )
                        }

                        Button(
                            onClick = {
                                visibleError = null
                                if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
                                    visibleError = "Email ka format sahi nahi hai."
                                    return@Button
                                }
                                if (password.length < 6) {
                                    visibleError = "Password kam se kam 6 characters ka hona chahiye."
                                    return@Button
                                }

                                val performEmailAuth = {
                                    if (isLogin) viewModel.login(email, password, navController, prefs)
                                    else viewModel.register(email, password, navController, prefs)
                                }

                                if (isBusinessMode) {
                                    pendingAuthAction = performEmailAuth
                                    showBusinessTrialDialog = true
                                } else {
                                    performEmailAuth()
                                }
                            },
                            enabled = !loading,
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(0.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                contentColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .shadow(
                                    elevation = if (loading) 0.dp else 8.dp,
                                    shape = RoundedCornerShape(14.dp),
                                    ambientColor = activeAccent,
                                    spotColor = activeAccent
                                )
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (loading) Brush.horizontalGradient(
                                        listOf(activeAccent.copy(alpha = 0.5f), activeAccent.copy(alpha = 0.5f))
                                    ) else ctaGradient
                                )
                                .border(1.dp, ctaBorderBrush, RoundedCornerShape(14.dp))
                                .testTag("auth_primary_button")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = if (isBusinessMode) Icons.Filled.BusinessCenter else Icons.Filled.Person,
                                    contentDescription = null,
                                    tint = if (isBusinessMode) BusinessGoldLight else PersonalLilacGlow,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        isLogin && isBusinessMode -> "Login to Business"
                                        isLogin -> "Login to Personal"
                                        isBusinessMode -> "Create Business Account"
                                        else -> "Create Personal Account"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = Color.White
                                )
                            }
                        }

                        // Visible error message below button
                        if (visibleError != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = visibleError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                            Text(
                                "  OR  ",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                            HorizontalDivider(
                                modifier = Modifier.weight(1f),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Google Sign In with mode-accented badge pill
                        OutlinedButton(
                            onClick = {
                                val performGoogleAuth: () -> Unit = {
                                    scope.launch {
                                        try {
                                            val googleIdOption = GetGoogleIdOption.Builder()
                                                .setFilterByAuthorizedAccounts(false) // show all accounts
                                                .setServerClientId(webClientId)
                                                .setAutoSelectEnabled(false) // always show picker
                                                .build()

                                            val request = GetCredentialRequest.Builder()
                                                .addCredentialOption(googleIdOption)
                                                .build()

                                            val result = credentialManager.getCredential(
                                                request = request,
                                                context = context
                                            )

                                            val googleIdTokenCredential = GoogleIdTokenCredential
                                                .createFrom(result.credential.data)
                                            val idToken = googleIdTokenCredential.idToken

                                            viewModel.signInWithGoogle(idToken, navController, prefs)

                                        } catch (e: GetCredentialCancellationException) {
                                            // User cancelled picker — no error message needed
                                            Log.d("GoogleSignIn", "User cancelled credential picker")
                                        } catch (e: androidx.credentials.exceptions.NoCredentialException) {
                                            Log.w("GoogleSignIn", "No Google account on device: ${e.message}")
                                            snackbarHostState.showSnackbar(
                                                "Device par Google Account nahi mila. Email & Password se Sign In karein."
                                            )
                                        } catch (e: GetCredentialException) {
                                            if (e.type.contains("TYPE_NO_CREDENTIAL", ignoreCase = true) || e.message?.contains("No credentials", ignoreCase = true) == true) {
                                                Log.w("GoogleSignIn", "No Google account on device: ${e.message}")
                                                snackbarHostState.showSnackbar(
                                                    "Device par Google Account nahi mila. Email & Password se Sign In karein."
                                                )
                                            } else {
                                                Log.w("GoogleSignIn", "CredentialManager notice (${e.type}): ${e.message}")
                                                snackbarHostState.showSnackbar(
                                                    "Google sign-in error: ${e.message}"
                                                )
                                            }
                                        } catch (e: Exception) {
                                            Log.e("GoogleSignIn", "Unexpected sign-in error", e)
                                            snackbarHostState.showSnackbar("Error: ${e.message}")
                                        }
                                    }
                                }

                                if (isBusinessMode) {
                                    pendingAuthAction = performGoogleAuth
                                    showBusinessTrialDialog = true
                                } else {
                                    performGoogleAuth()
                                }
                            },
                            enabled = !loading,
                            border = BorderStroke(
                                width = 1.2.dp,
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        activeAccent.copy(alpha = 0.55f),
                                        activeAccentHighlight.copy(alpha = 0.55f)
                                    )
                                )
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = activeAccent.copy(alpha = 0.04f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("auth_google_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "G",
                                    color = Color(0xFF4285F4),
                                    fontWeight = FontWeight.ExtraBold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = stringResource(R.string.auth_google),
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = if (isBusinessMode) BusinessGoldBg else PersonalBadgeBg
                                ) {
                                    Text(
                                        text = if (isBusinessMode) "Business" else "Personal",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isBusinessMode) BusinessGoldText else PersonalBadgeText,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        if (loading) {
                            Spacer(modifier = Modifier.height(12.dp))
                            CircularProgressIndicator(
                                color = activeAccent,
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        TextButton(
                            onClick = { isLogin = !isLogin },
                            modifier = Modifier.testTag("auth_switch_mode_button")
                        ) {
                            Text(
                                text = if (isLogin) stringResource(R.string.auth_switch_register)
                                else stringResource(R.string.auth_switch_login),
                                color = if (isDark) activeAccentHighlight else activeAccentDark,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://sites.google.com/view/self-attendance-privacy-policy/home")
                                            )
                                        )
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Browser open nahi ho saka.")
                                        }
                                    }
                                }
                            ) { Text(stringResource(R.string.settings_privacy)) }

                            Text("|", color = MaterialTheme.colorScheme.onSurfaceVariant)

                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("https://sites.google.com/view/self-terms-and-conditions/home")
                                            )
                                        )
                                    } catch (_: Exception) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Browser open nahi ho saka.")
                                        }
                                    }
                                }
                            ) { Text(stringResource(R.string.settings_terms)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoginModeHighlightCard(
    title: String,
    subtitle: String,
    badgeText: String,
    icon: ImageVector,
    selected: Boolean,
    primaryColor: Color,
    secondaryColor: Color,
    borderStartColor: Color,
    borderEndColor: Color,
    badgeGradient: Brush,
    unselectedBadgeBg: Color,
    unselectedBadgeText: Color,
    selectedBadgeTextColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val borderWidth by animateDpAsState(
        targetValue = if (selected) 2.2.dp else 1.dp,
        animationSpec = spring(),
        label = "mode_card_border_width"
    )
    val elevation by animateDpAsState(
        targetValue = if (selected) 8.dp else 0.dp,
        animationSpec = spring(),
        label = "mode_card_elevation"
    )

    val cardBgBrush = if (selected) {
        Brush.linearGradient(
            listOf(
                primaryColor.copy(alpha = if (isDark) 0.24f else 0.14f),
                borderEndColor.copy(alpha = if (isDark) 0.14f else 0.08f)
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
            )
        )
    }

    val borderBrush = if (selected) {
        Brush.linearGradient(listOf(borderStartColor, borderEndColor))
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )
        )
    }

    val iconBgBrush = if (selected) {
        Brush.linearGradient(listOf(primaryColor, secondaryColor))
    } else {
        Brush.linearGradient(
            listOf(primaryColor.copy(alpha = 0.16f), secondaryColor.copy(alpha = 0.10f))
        )
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = elevation,
                shape = RoundedCornerShape(18.dp),
                ambientColor = primaryColor,
                spotColor = primaryColor
            )
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .background(cardBgBrush)
            .border(BorderStroke(borderWidth, borderBrush), RoundedCornerShape(18.dp))
            .semantics(mergeDescendants = true) {
                this.selected = selected
            }
            .clickable(
                role = Role.RadioButton,
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(13.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top row: Jewel-gradient icon medallion + Selection indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(iconBgBrush)
                        .then(
                            if (selected) {
                                Modifier.border(
                                    1.2.dp,
                                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.65f), borderEndColor)),
                                    CircleShape
                                )
                            } else Modifier
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = "$title login mode",
                        tint = if (selected) Color.White else primaryColor,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Icon(
                    imageVector = if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = if (selected) "$title selected" else "$title not selected",
                    tint = if (selected) {
                        if (isDark) borderEndColor else primaryColor
                    } else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (selected) {
                        if (isDark) Color.White else primaryColor
                    } else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Luxury gradient pill badge (FREE / 7-DAY TRIAL)
            Box(
                modifier = Modifier
                    .align(Alignment.Start)
                    .clip(RoundedCornerShape(50))
                    .then(
                        if (selected) Modifier.background(badgeGradient)
                        else Modifier.background(unselectedBadgeBg)
                    )
                    .padding(horizontal = 9.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (selected) "✓ $badgeText" else badgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    color = if (selected) selectedBadgeTextColor else unselectedBadgeText
                )
            }
        }
    }
}




