package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.NyvoraBackground
import com.example.ui.theme.NyvoraBlueBorder
import com.example.ui.theme.NyvoraError
import com.example.ui.theme.NyvoraErrorSoft
import com.example.ui.theme.NyvoraGlassAccent
import com.example.ui.theme.NyvoraGlassBorder
import com.example.ui.theme.NyvoraGlassHighlight
import com.example.ui.theme.NyvoraGlassHighlightSoft
import com.example.ui.theme.NyvoraGlassSurface
import com.example.ui.theme.NyvoraGlassSurfaceDense
import com.example.ui.theme.NyvoraGlassSurfaceSoft
import com.example.ui.theme.NyvoraGlassTintBlue
import com.example.ui.theme.NyvoraSky
import com.example.ui.theme.NyvoraSuccess
import com.example.ui.theme.NyvoraSuccessSoft
import com.example.ui.theme.NyvoraTextPrimary
import com.example.ui.theme.NyvoraTextSecondary
import com.example.ui.theme.NyvoraWarning
import com.example.ui.theme.NyvoraWarningSoft
import com.example.voice.AvatarExpression
import com.example.voice.AvatarGestureCue
import com.example.voice.AvatarVisualState
import com.example.voice.VisemeShape
import androidx.compose.ui.graphics.drawscope.clipPath
import com.example.ui.theme.LocalNyvoraDarkTheme
import com.example.ui.theme.LocalNyvoraGlassPalette
import com.example.ui.theme.LocalNyvoraReducedMotion
import com.example.ui.theme.NyvoraGlassInnerShadow
import com.example.ui.theme.NyvoraGlassRimCyan
import com.example.ui.theme.NyvoraGlassRimViolet
import com.example.ui.theme.NyvoraGlassTintCyan
import com.example.ui.theme.NyvoraLightGlassBorder
import com.example.ui.theme.NyvoraLightGlassHighlight
import com.example.ui.theme.NyvoraLightGlassInnerShadow
import com.example.ui.theme.NyvoraLightGlassRimBlue
import com.example.ui.theme.NyvoraLightGlassSurface
import com.example.ui.theme.NyvoraLightGlassSurfaceDense
import com.example.ui.theme.NyvoraLightGlassSurfaceSoft
import com.example.ui.theme.NyvoraLightTextPrimary
import com.example.ui.theme.NyvoraLightTextSecondary
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

val LocalNyvoraBackgroundProvided = staticCompositionLocalOf { false }
val LocalNyvoraAvatarState = staticCompositionLocalOf { AvatarVisualState() }
val LocalNyvoraAnimationIntensity = staticCompositionLocalOf { 0.8f }
val LocalNyvoraLandmarkConfig = staticCompositionLocalOf { AvatarLandmarkConfig.DEFAULT }
val LocalNyvoraShowLandmarkOverlay = staticCompositionLocalOf { false }

fun expressionAuraColor(expression: AvatarExpression): Color = when (expression) {
    AvatarExpression.LISTENING -> NyvoraSky
    AvatarExpression.SPEAKING -> NyvoraGlassAccent
    AvatarExpression.THINKING, AvatarExpression.THOUGHTFUL -> Color(0xFF818CF8)
    AvatarExpression.HAPPY, AvatarExpression.EXCITED, AvatarExpression.CONFIDENT -> NyvoraSuccess
    AvatarExpression.LAUGHING -> Color(0xFFFBBF24)
    AvatarExpression.PLAYFUL -> Color(0xFFF472B6)
    AvatarExpression.SURPRISED, AvatarExpression.CURIOUS -> Color(0xFF22D3EE)
    AvatarExpression.EMPATHETIC, AvatarExpression.COMPASSIONATE -> Color(0xFFA78BFA)
    AvatarExpression.CONFUSED -> Color(0xFFF59E0B)
    AvatarExpression.SERIOUS -> NyvoraGlassAccent
    AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED -> Color(0xFFFB7185)
    AvatarExpression.SAD -> Color(0xFF94A3B8)
    AvatarExpression.CONCERNED -> NyvoraWarning
    AvatarExpression.ERROR -> NyvoraError
    AvatarExpression.CALM -> Color(0xFF5EEAD4)
    AvatarExpression.IDLE -> NyvoraGlassBorder
}

fun AvatarExpression.displayLabel(): String = when (this) {
    AvatarExpression.IDLE -> "Ready"
    AvatarExpression.LISTENING -> "Listening..."
    AvatarExpression.THINKING -> "Thinking..."
    AvatarExpression.SPEAKING -> "Speaking"
    AvatarExpression.HAPPY -> "Happy"
    AvatarExpression.LAUGHING -> "Laughing"
    AvatarExpression.EXCITED -> "Excited"
    AvatarExpression.SAD -> "Supportive"
    AvatarExpression.SURPRISED -> "Surprised"
    AvatarExpression.CURIOUS -> "Curious"
    AvatarExpression.SERIOUS -> "Serious"
    AvatarExpression.ANGRY -> "Firm Focus"
    AvatarExpression.FRUSTRATED -> "Steadying"
    AvatarExpression.ERROR -> "Error Notice"
    AvatarExpression.PLAYFUL -> "Playful"
    AvatarExpression.EMPATHETIC -> "Empathetic"
    AvatarExpression.COMPASSIONATE -> "Compassionate"
    AvatarExpression.CONCERNED -> "Concerned"
    AvatarExpression.CONFUSED -> "Confused"
    AvatarExpression.CALM -> "Calm"
    AvatarExpression.CONFIDENT -> "Confident"
    AvatarExpression.THOUGHTFUL -> "Thoughtful"
}

/**
 * Natural organic blinking & subtle saccade eye-gaze driver shared across both the
 * full-screen character backdrop and the avatar medallion.
 */
@Composable
private fun rememberFacialVitality(): Pair<Float, Pair<Float, Float>> {
    var targetBlink by remember { mutableFloatStateOf(0f) }
    var targetGazeX by remember { mutableFloatStateOf(0f) }
    var targetGazeY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var cycle = 0
        while (true) {
            delay(if (cycle % 4 == 3) 2600L else 3800L)
            targetBlink = 1f
            delay(135L)
            targetBlink = 0f
            // Natural occasional double blink
            if (cycle % 5 == 0) {
                delay(150L)
                targetBlink = 1f
                delay(120L)
                targetBlink = 0f
            }
            // Subtle natural eye gaze shift
            val angle = (cycle * 1.15f)
            targetGazeX = sin(angle) * 0.28f
            targetGazeY = cos(angle * 0.7f) * 0.14f
            cycle++
        }
    }

    val blink by animateFloatAsState(
        targetValue = targetBlink,
        animationSpec = tween(durationMillis = 95, easing = FastOutSlowInEasing),
        label = "eyelidBlink"
    )
    val saccadeX by animateFloatAsState(
        targetValue = targetGazeX,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "saccadeX"
    )
    val saccadeY by animateFloatAsState(
        targetValue = targetGazeY,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "saccadeY"
    )
    return blink to (saccadeX to saccadeY)
}

/**
 * Builds the exact almond-shaped eye aperture path from verified normalized landmarks,
 * shifted strictly by developer calibration offsets and eye scale.
 */
private fun buildEyeAperturePath(
    spec: EyeLandmarkSpec,
    transform: AvatarLandmarkTransform,
    cfg: AvatarLandmarkConfig
): Path {
    val cx = spec.center.u + cfg.eyeOffsetU
    val cy = spec.center.v + cfg.eyeOffsetV
    val sc = cfg.eyeScale
    fun mapShifted(p: NormalizedPoint): Offset = transform.map(
        cx + (p.u - spec.center.u) * sc,
        cy + (p.v - spec.center.v) * sc
    )
    val outer = mapShifted(spec.outerCorner)
    val inner = mapShifted(spec.innerCorner)
    val upperPeak = mapShifted(
        NormalizedPoint(spec.upperLidPeak.u, spec.upperLidPeak.v - cfg.eyelidPaddingV)
    )
    val lowerPeak = mapShifted(
        NormalizedPoint(spec.lowerLidPeak.u, spec.lowerLidPeak.v + cfg.eyelidPaddingV * 0.5f)
    )
    // Exact quadratic Bézier control point math: B(0.5) = 0.25*P0 + 0.5*CP + 0.25*P1 = peak
    // => CP = 2*peak - 0.5*(P0 + P1). Fixes previous overshoot bug that pushed eyelids toward forehead!
    val midCornerY = (outer.y + inner.y) * 0.5f
    val upperControlX = 2f * upperPeak.x - 0.5f * (outer.x + inner.x)
    val upperControlY = 2f * upperPeak.y - midCornerY
    val lowerControlX = 2f * lowerPeak.x - 0.5f * (outer.x + inner.x)
    val lowerControlY = 2f * lowerPeak.y - midCornerY
    return Path().apply {
        moveTo(outer.x, outer.y)
        quadraticTo(upperControlX, upperControlY, inner.x, inner.y)
        quadraticTo(lowerControlX, lowerControlY, outer.x, outer.y)
        close()
    }
}

/**
 * Draws pixel-aligned eyelid blinking, clipped eye-gaze catchlights, subtle mood brows,
 * upper-lip-anchored & chin-safe mouth/lip sync, and optional developer calibration overlay
 * over `img_nyvora_avatar.jpg` (1024x1024) using exact `ContentScale.Crop` + `Alignment.TopCenter`.
 */
private fun DrawScope.drawAvatarFacialAndGestureRig(
    state: AvatarVisualState,
    smoothMouth: Float,
    smoothWidth: Float,
    blinkProgress: Float,
    eyeGazeX: Float,
    eyeGazeY: Float,
    speechPhase: Float,
    auraColor: Color,
    safeIntensity: Float,
    landmarkConfig: AvatarLandmarkConfig = AvatarLandmarkConfig.DEFAULT,
    showLandmarkOverlay: Boolean = false
) {
    val transform = AvatarLandmarkTransform(
        containerSize = size,
        assetWidth = landmarkConfig.assetWidthPx.toFloat(),
        assetHeight = landmarkConfig.assetHeightPx.toFloat()
    )
    val renderedScale = transform.renderedWidth
    val effectiveIntensity = (safeIntensity * landmarkConfig.animationIntensityScale).coerceIn(0.2f, 1.3f)

    val effectiveMood = if (state.expression == AvatarExpression.SPEAKING) {
        state.baseMoodExpression
    } else {
        state.expression
    }

    // 1. Eyelid blinking (STRICTLY clipped inside each almond eye aperture — NEVER floats to forehead)
    val squintAmount = when (effectiveMood) {
        AvatarExpression.LAUGHING -> 0.38f
        AvatarExpression.HAPPY, AvatarExpression.EXCITED, AvatarExpression.CONFIDENT -> 0.16f
        AvatarExpression.SERIOUS, AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED -> 0.18f
        AvatarExpression.CONFUSED, AvatarExpression.THOUGHTFUL -> 0.08f
        else -> 0f
    }
    val lidClosure = (blinkProgress + squintAmount * (1f - blinkProgress)).coerceIn(0f, 1f)

    val eyeSpecs = listOf(landmarkConfig.leftEye, landmarkConfig.rightEye)
    eyeSpecs.forEach { spec ->
        val aperturePath = buildEyeAperturePath(spec, transform, landmarkConfig)
        val cx = spec.center.u + landmarkConfig.eyeOffsetU
        val cy = spec.center.v + landmarkConfig.eyeOffsetV
        val sc = landmarkConfig.eyeScale
        val upperY = transform.map(cx, cy + (spec.upperLidPeak.v - spec.center.v - landmarkConfig.eyelidPaddingV) * sc).y
        val lowerY = transform.map(cx, cy + (spec.lowerLidPeak.v - spec.center.v + landmarkConfig.eyelidPaddingV * 0.5f) * sc).y
        val outerPt = transform.map(cx + (spec.outerCorner.u - spec.center.u) * sc, cy + (spec.outerCorner.v - spec.center.v) * sc)
        val innerPt = transform.map(cx + (spec.innerCorner.u - spec.center.u) * sc, cy + (spec.innerCorner.v - spec.center.v) * sc)
        val irisCenter = transform.map(
            cx + (spec.irisCenter.u - spec.center.u) * sc,
            cy + (spec.irisCenter.v - spec.center.v) * sc
        )
        val apertureHeight = (lowerY - upperY).coerceAtLeast(2f)
        val eyeLeftX = minOf(outerPt.x, innerPt.x)
        val eyeRightX = maxOf(outerPt.x, innerPt.x)
        val eyeSpanW = (eyeRightX - eyeLeftX).coerceAtLeast(4f)
        val irisR = transform.scaleU(spec.irisRadiusU * sc).coerceAtLeast(3f)

        clipPath(aperturePath) {
            // Subtle eye-gaze shift (iris catchlight + micro pupil shadow) strictly inside eye socket
            val gazeDx = eyeGazeX.coerceIn(-1f, 1f) * irisR * 0.42f * effectiveIntensity
            val gazeDy = eyeGazeY.coerceIn(-1f, 1f) * apertureHeight * 0.16f * effectiveIntensity

            if (lidClosure < 0.78f) {
                if (kotlin.math.abs(gazeDx) > 0.5f || kotlin.math.abs(gazeDy) > 0.5f) {
                    // Subtle shifted iris depth cue
                    drawCircle(
                        color = Color(0x361C120C),
                        radius = irisR * 0.48f,
                        center = Offset(irisCenter.x + gazeDx, irisCenter.y + gazeDy)
                    )
                }
                // Luminous corneal catchlight gliding naturally with gaze
                drawCircle(
                    color = Color(0xD9FFFFFF),
                    radius = (irisR * 0.24f).coerceAtLeast(1.8f),
                    center = Offset(
                        irisCenter.x + gazeDx - irisR * 0.18f,
                        irisCenter.y + gazeDy - apertureHeight * 0.16f
                    )
                )
            }

            // Upper eyelid curtain sweeps strictly DOWNWARD from real upper lash line over the eye
            // Sampled eyelid skin tones from img_nyvora_avatar.jpg: shadow (169,103,77), mid (228,174,149), rim (158,100,80)
            if (lidClosure > 0.02f) {
                val lidEdgeY = upperY + apertureHeight * 1.04f * lidClosure
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color(0xF5A9674D),
                        0.45f to Color(0xF8D9A288),
                        0.88f to Color(0xFAE4AE95),
                        1.0f to Color(0xFA9E6450),
                        startY = upperY,
                        endY = lidEdgeY
                    ),
                    topLeft = Offset(eyeLeftX - 1f, upperY),
                    size = Size(eyeSpanW + 2f, (lidEdgeY - upperY).coerceAtLeast(1f))
                )
                // Crisp upper lash rim tracking the descending eyelid edge
                val midX = (eyeLeftX + eyeRightX) * 0.5f
                val lashBend = if (effectiveMood == AvatarExpression.LAUGHING) -apertureHeight * 0.22f else apertureHeight * 0.08f
                val lashPath = Path().apply {
                    moveTo(outerPt.x, (upperY + (outerPt.y - upperY) * lidClosure))
                    quadraticTo(midX, lidEdgeY + lashBend, innerPt.x, (upperY + (innerPt.y - upperY) * lidClosure))
                }
                drawPath(
                    path = lashPath,
                    color = Color(0xE0251713),
                    style = Stroke(width = (0.0044f * renderedScale).coerceAtLeast(1.8f), cap = StrokeCap.Round)
                )
            }
        }
    }

    // 2. Subtle expressive eyebrows — original painted brows stay untouched in neutral/calm/happy/listening!
    val browAdjust = when (effectiveMood) {
        AvatarExpression.CONFUSED -> floatArrayOf(-0.010f, -0.006f, 0.005f, 0.002f)
        AvatarExpression.ANGRY -> floatArrayOf(0.009f, -0.002f, 0.009f, -0.002f)
        AvatarExpression.FRUSTRATED -> floatArrayOf(0.007f, -0.001f, 0.007f, -0.001f)
        AvatarExpression.SURPRISED, AvatarExpression.CURIOUS -> floatArrayOf(-0.008f, -0.007f, -0.008f, -0.007f)
        AvatarExpression.SAD, AvatarExpression.COMPASSIONATE -> floatArrayOf(-0.006f, 0.005f, -0.006f, 0.005f)
        else -> null
    }
    if (browAdjust != null) {
        val drawMoodBrow: (BrowLandmarkSpec, Float, Float) -> Unit = { brow, innerDv, outerDv ->
            val outer = transform.map(brow.outerEnd.u + landmarkConfig.eyeOffsetU, brow.outerEnd.v + landmarkConfig.eyeOffsetV + outerDv * effectiveIntensity)
            val peak = transform.map(brow.archPeak.u + landmarkConfig.eyeOffsetU, brow.archPeak.v + landmarkConfig.eyeOffsetV + (innerDv + outerDv) * 0.5f * effectiveIntensity)
            val inner = transform.map(brow.innerEnd.u + landmarkConfig.eyeOffsetU, brow.innerEnd.v + landmarkConfig.eyeOffsetV + innerDv * effectiveIntensity)
            val path = Path().apply {
                moveTo(outer.x, outer.y)
                quadraticTo(peak.x, peak.y, inner.x, inner.y)
            }
            drawPath(
                path = path,
                color = Color(0x6E311E17),
                style = Stroke(width = (0.0046f * renderedScale).coerceAtLeast(1.6f), cap = StrokeCap.Round)
            )
        }
        drawMoodBrow(landmarkConfig.leftBrow, browAdjust[0], browAdjust[1])
        drawMoodBrow(landmarkConfig.rightBrow, browAdjust[2], browAdjust[3])
    }

    // 3. Upper-lip-anchored & chin-safe Mouth / Lip Animation
    val leftCorner = transform.map(
        landmarkConfig.mouthLeftCorner.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.mouthLeftCorner.v + landmarkConfig.mouthOffsetV
    )
    val rightCorner = transform.map(
        landmarkConfig.mouthRightCorner.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.mouthRightCorner.v + landmarkConfig.mouthOffsetV
    )
    val upperLipPt = transform.map(
        landmarkConfig.upperLipTop.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.upperLipTop.v + landmarkConfig.mouthOffsetV
    )
    val seamPt = transform.map(
        landmarkConfig.oralSeamCenter.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.oralSeamCenter.v + landmarkConfig.mouthOffsetV
    )
    val baseLowerLipY = transform.map(
        landmarkConfig.lowerLipBottom.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.lowerLipBottom.v + landmarkConfig.mouthOffsetV
    ).y
    val maxSafeBottomY = transform.map(
        landmarkConfig.lowerLipBottom.u + landmarkConfig.mouthOffsetU,
        landmarkConfig.maxSafeMouthBottomV
    ).y

    val mouthCenterX = (leftCorner.x + rightCorner.x) * 0.5f
    val baseHalfW = ((rightCorner.x - leftCorner.x) * 0.5f) * landmarkConfig.mouthScale
    val activeSpeechFactor = when {
        state.isPaused -> 0f
        state.expression == AvatarExpression.SPEAKING -> smoothMouth.coerceIn(0f, 1f)
        effectiveMood == AvatarExpression.LAUGHING -> (0.38f + 0.25f * absSin(speechPhase * 2f)).coerceIn(0f, 0.72f)
        else -> smoothMouth.coerceIn(0f, 1f)
    }

    if (activeSpeechFactor > 0.03f) {
        val visemeWidthScale = when (state.visemeShape) {
            VisemeShape.OO -> 0.62f
            VisemeShape.EE -> 1.06f
            VisemeShape.MM -> 0.86f
            VisemeShape.TH -> 0.96f
            VisemeShape.AA -> 1.00f
            VisemeShape.REST -> 0.90f
        }
        val visemeOpenScale = when (state.visemeShape) {
            VisemeShape.MM -> 0.20f
            VisemeShape.TH -> 0.48f
            VisemeShape.EE -> 0.60f
            VisemeShape.OO -> 0.88f
            VisemeShape.AA -> 1.00f
            VisemeShape.REST -> 0.25f
        }

        val halfW = (baseHalfW * (0.82f + smoothWidth * 0.20f) * visemeWidthScale).coerceAtMost(baseHalfW * 1.06f)
        // Upper lip stays anchored at exact measured lip top (0.445); corners follow smile tips (0.441 / 0.439)
        val cornerY = (leftCorner.y + rightCorner.y) * 0.5f
        val cavityTopY = upperLipPt.y + (seamPt.y - upperLipPt.y) * 0.35f
        val maxAllowedOpen = (maxSafeBottomY - seamPt.y).coerceAtLeast(4f)
        val openDrop = (maxAllowedOpen * activeSpeechFactor * visemeOpenScale * effectiveIntensity).coerceIn(0f, maxAllowedOpen)
        val cavityBottomY = (seamPt.y + openDrop * 0.80f).coerceAtMost(maxSafeBottomY - 3f)
        val lowerLipOuterY = (baseLowerLipY + openDrop * 0.42f).coerceAtMost(maxSafeBottomY)
        val upperCtrlY = 2f * cavityTopY - cornerY
        val lowerCtrlY = 2f * cavityBottomY - cornerY

        // Subtle jaw contour shadow strictly above the chin
        if (openDrop > 3f) {
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x244B2A22), Color.Transparent),
                    center = Offset(mouthCenterX, lowerLipOuterY + openDrop * 0.20f),
                    radius = halfW * 1.02f
                ),
                topLeft = Offset(mouthCenterX - halfW * 0.92f, baseLowerLipY - 2f),
                size = Size(halfW * 1.84f, (openDrop * 0.68f + 5f).coerceAtMost((maxSafeBottomY - baseLowerLipY) + 10f))
            )
        }

        // Oral cavity interior anchored cleanly to real mouth corners and teeth line (0.461)
        val cavityPath = Path().apply {
            moveTo(mouthCenterX - halfW, cornerY)
            quadraticTo(mouthCenterX, upperCtrlY, mouthCenterX + halfW, cornerY)
            quadraticTo(mouthCenterX, lowerCtrlY, mouthCenterX - halfW, cornerY)
            close()
        }
        drawPath(
            path = cavityPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xE83D1216), Color(0xF51D070A), Color(0xDE622428)),
                startY = cavityTopY,
                endY = cavityBottomY
            )
        )

        // Upper teeth gleam strictly clipped inside the oral cavity on open vowels
        if (activeSpeechFactor > 0.14f && state.visemeShape != VisemeShape.OO && state.visemeShape != VisemeShape.MM) {
            clipPath(cavityPath) {
                val teethH = ((cavityBottomY - cavityTopY) * 0.36f).coerceIn(2f, 9f)
                drawRoundRect(
                    color = Color(0xE8EFE4DC),
                    topLeft = Offset(mouthCenterX - halfW * 0.62f, cavityTopY + 1.5f),
                    size = Size(halfW * 1.24f, teethH),
                    cornerRadius = CornerRadius(teethH * 0.4f, teethH * 0.4f)
                )
            }
        }

        // Articulated lower lip matched to exact sampled portrait lip hue (201,119,105) / (226,121,115)
        val lowerLipPath = Path().apply {
            moveTo(mouthCenterX - halfW, cornerY)
            quadraticTo(mouthCenterX, lowerCtrlY, mouthCenterX + halfW, cornerY)
            quadraticTo(mouthCenterX, 2f * lowerLipOuterY - cornerY, mouthCenterX - halfW, cornerY)
            close()
        }
        drawPath(
            path = lowerLipPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xECE27973), Color(0xE8C97769)),
                startY = cavityBottomY - 1f,
                endY = lowerLipOuterY
            )
        )
        // Subtle upper lip contour anchored cleanly on her Cupid's bow
        val upperLipPath = Path().apply {
            moveTo(mouthCenterX - halfW, cornerY)
            quadraticTo(mouthCenterX, 2f * upperLipPt.y - cornerY, mouthCenterX + halfW, cornerY)
        }
        drawPath(
            path = upperLipPath,
            color = Color(0xCCB24946),
            style = Stroke(width = (0.0038f * renderedScale).coerceAtLeast(1.7f), cap = StrokeCap.Round)
        )
    } else if (state.isPaused || effectiveMood in setOf(AvatarExpression.SERIOUS, AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.SAD, AvatarExpression.COMPASSIONATE, AvatarExpression.CONFUSED)) {
        // Gentle closed-lip overlay resting strictly between real upperLipTop & lowerLipBottom
        val closedPath = Path().apply {
            moveTo(mouthCenterX - baseHalfW, seamPt.y)
            quadraticTo(mouthCenterX, upperLipPt.y + 1f, mouthCenterX + baseHalfW, seamPt.y)
            quadraticTo(mouthCenterX, (seamPt.y + baseLowerLipY) * 0.52f, mouthCenterX - baseHalfW, seamPt.y)
            close()
        }
        drawPath(
            path = closedPath,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xD8BA5953), Color(0xDCE5827C)),
                startY = upperLipPt.y,
                endY = baseLowerLipY
            )
        )
        val seamCurve = when (effectiveMood) {
            AvatarExpression.SAD, AvatarExpression.COMPASSIONATE, AvatarExpression.CONFUSED -> 0.004f * renderedScale
            AvatarExpression.ANGRY, AvatarExpression.FRUSTRATED, AvatarExpression.SERIOUS -> 0.001f * renderedScale
            else -> -0.002f * renderedScale
        }
        drawPath(
            path = Path().apply {
                moveTo(mouthCenterX - baseHalfW * 0.88f, seamPt.y)
                quadraticTo(mouthCenterX, seamPt.y + seamCurve, mouthCenterX + baseHalfW * 0.88f, seamPt.y)
            },
            color = Color(0xBD5A2626),
            style = Stroke(width = (0.0032f * renderedScale).coerceAtLeast(1.4f), cap = StrokeCap.Round)
        )
    }

    // 4. Subtle upper-body gesture aura ribbons responding to mood & speaking cadence
    if (state.gestureCue != AvatarGestureCue.NONE || activeSpeechFactor > 0.05f) {
        val wave = sin(speechPhase.toDouble()).toFloat() * effectiveIntensity
        val leftAnchor = transform.map(0.24f, 0.78f + wave * 0.015f)
        val rightAnchor = transform.map(0.76f, 0.78f - wave * 0.015f)
        val gestureAlpha = (0.12f + activeSpeechFactor * 0.18f).coerceIn(0.06f, 0.30f)
        val arcRadius = transform.scaleU(0.14f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(auraColor.copy(alpha = gestureAlpha), Color.Transparent),
                center = leftAnchor,
                radius = arcRadius
            ),
            radius = arcRadius,
            center = leftAnchor
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(auraColor.copy(alpha = gestureAlpha), Color.Transparent),
                center = rightAnchor,
                radius = arcRadius
            ),
            radius = arcRadius,
            center = rightAnchor
        )
    }

    // 5. Developer Calibration Landmark Overlay (strictly disabled in normal user view)
    if (showLandmarkOverlay) {
        val overlayStroke = Stroke(width = 2.2f)
        eyeSpecs.forEach { spec ->
            drawPath(buildEyeAperturePath(spec, transform, landmarkConfig), color = Color(0xFF22C55E), style = overlayStroke)
            val iris = transform.map(
                spec.irisCenter.u + landmarkConfig.eyeOffsetU,
                spec.irisCenter.v + landmarkConfig.eyeOffsetV
            )
            drawCircle(
                color = Color(0xFF22C55E),
                radius = transform.scaleU(spec.irisRadiusU * landmarkConfig.eyeScale),
                center = iris,
                style = overlayStroke
            )
        }
        listOf(landmarkConfig.leftBrow, landmarkConfig.rightBrow).forEach { brow ->
            val o = transform.map(brow.outerEnd.u + landmarkConfig.eyeOffsetU, brow.outerEnd.v + landmarkConfig.eyeOffsetV)
            val p = transform.map(brow.archPeak.u + landmarkConfig.eyeOffsetU, brow.archPeak.v + landmarkConfig.eyeOffsetV)
            val i = transform.map(brow.innerEnd.u + landmarkConfig.eyeOffsetU, brow.innerEnd.v + landmarkConfig.eyeOffsetV)
            drawPath(Path().apply { moveTo(o.x, o.y); quadraticTo(p.x, p.y, i.x, i.y) }, color = Color(0xFFFACC15), style = overlayStroke)
        }
        // Nose tip
        drawCircle(Color(0xFF22D3EE), radius = 6f, center = transform.map(landmarkConfig.noseTip), style = overlayStroke)
        // Mouth boundary + safe lower cap line + chin line
        val mPath = Path().apply {
            moveTo(leftCorner.x, leftCorner.y)
            lineTo(mouthCenterX, upperLipPt.y)
            lineTo(rightCorner.x, rightCorner.y)
            lineTo(mouthCenterX, baseLowerLipY)
            close()
        }
        drawPath(mPath, color = Color(0xFF22C55E), style = overlayStroke)
        drawLine(Color(0xFF22D3EE), Offset(leftCorner.x, seamPt.y), Offset(rightCorner.x, seamPt.y), strokeWidth = 2f)
        drawLine(Color(0xFFF97316), Offset(leftCorner.x, maxSafeBottomY), Offset(rightCorner.x, maxSafeBottomY), strokeWidth = 2f)
        val chin = transform.map(landmarkConfig.chinBottom.u, landmarkConfig.effectiveChinBottomV)
        drawLine(Color(0xFFF43F5E), Offset(leftCorner.x - 16f, chin.y), Offset(rightCorner.x + 16f, chin.y), strokeWidth = 2f)
        drawCircle(Color(0xFFF43F5E), radius = 6f, center = chin, style = overlayStroke)
    }
}

private fun absSin(radians: Float): Float {
    val s = sin(radians.toDouble()).toFloat()
    return if (s < 0f) -s else s
}

/**
 * Full-screen crystal-clear adult female AI character background layered strictly BEHIND all
 * interactive UI controls. Preserves sharp image details, colors, face, hair, and clothing with
 * ZERO blur, ZERO fog, and ZERO milky fading overlays while driving live blinks, gaze, 3D head
 * motion, gesture cues, and real audio-synced mouth/lip movement.
 */
@Composable
fun NyvoraAvatarBackgroundShell(
    modifier: Modifier = Modifier,
    avatarState: AvatarVisualState? = null,
    animationIntensity: Float? = null,
    avatarAlpha: Float = 1.0f,
    forceRenderBackdrop: Boolean = false,
    landmarkConfig: AvatarLandmarkConfig? = null,
    showLandmarkOverlay: Boolean? = null,
    content: @Composable () -> Unit
) {
    if (!forceRenderBackdrop && LocalNyvoraBackgroundProvided.current) {
        Box(modifier = modifier.fillMaxSize()) {
            content()
        }
        return
    }

    val effectiveState = avatarState ?: LocalNyvoraAvatarState.current
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val safeIntensity = if (reducedMotion) 0f else (animationIntensity ?: LocalNyvoraAnimationIntensity.current).coerceIn(0.15f, 1.0f)

    val breathe: Float
    val sway: Float
    val speechCycle: Float
    if (reducedMotion) {
        breathe = 0f
        sway = 0f
        speechCycle = 0f
    } else {
        val infinite = rememberInfiniteTransition(label = "bg_character_motion")
        val b by infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(3200, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bgBreathe"
        )
        val s by infinite.animateFloat(
            initialValue = -1f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(4600, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bgSway"
        )
        val sc by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(1900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "speechCycle"
        )
        breathe = b
        sway = s
        speechCycle = sc
    }

    val (blinkProgress, saccade) = if (reducedMotion) 0f to (0f to 0f) else rememberFacialVitality()
    val auraColor by animateColorAsState(
        targetValue = expressionAuraColor(effectiveState.expression),
        animationSpec = tween(if (reducedMotion) 0 else 480),
        label = "bgAuraColor"
    )
    val smoothMouth by animateFloatAsState(
        targetValue = if (effectiveState.expression == AvatarExpression.SPEAKING && !effectiveState.isPaused) {
            effectiveState.mouthOpenness
        } else 0f,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 700f),
        label = "bgMouthEnergy"
    )
    val smoothWidth by animateFloatAsState(
        targetValue = effectiveState.mouthWidth,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 520f),
        label = "bgMouthWidth"
    )

    val effectiveMood = if (effectiveState.expression == AvatarExpression.SPEAKING) {
        effectiveState.baseMoodExpression
    } else {
        effectiveState.expression
    }
    val headNodX by animateFloatAsState(
        targetValue = when {
            effectiveState.expression == AvatarExpression.SPEAKING && !effectiveState.isPaused ->
                (smoothMouth * 2.1f + sin(speechCycle * 2f) * 0.9f) * safeIntensity
            effectiveMood == AvatarExpression.LAUGHING -> (sin(speechCycle * 3f) * 2.2f) * safeIntensity
            effectiveMood == AvatarExpression.THINKING || effectiveMood == AvatarExpression.THOUGHTFUL -> 2.4f * safeIntensity
            effectiveMood == AvatarExpression.CONFUSED || effectiveMood == AvatarExpression.CURIOUS -> 1.8f * safeIntensity
            effectiveMood == AvatarExpression.SAD || effectiveMood == AvatarExpression.COMPASSIONATE -> -2.2f * safeIntensity
            else -> breathe * 0.6f * safeIntensity
        },
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 280f),
        label = "bgHeadNodX"
    )
    val headTurnY by animateFloatAsState(
        targetValue = when {
            effectiveMood == AvatarExpression.THINKING || effectiveMood == AvatarExpression.THOUGHTFUL -> -2.5f * safeIntensity
            effectiveMood == AvatarExpression.LISTENING || effectiveMood == AvatarExpression.CURIOUS -> 1.8f * safeIntensity
            effectiveState.expression == AvatarExpression.SPEAKING ->
                (cos(speechCycle) * 1.4f + effectiveState.postureLean * 0.9f) * safeIntensity
            else -> sway * 0.95f * safeIntensity
        },
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 240f),
        label = "bgHeadTurnY"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .testTag("avatar_expression_${effectiveState.expression.name.lowercase()}")
    ) {
        // Layer 1: Razor-sharp, unblurred, full-resolution female AI character (ZERO blur / ZERO opaque veil)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    cameraDistance = 16f * density
                    val scale = if (reducedMotion) 1f else 1.012f + breathe * 0.009f * safeIntensity + smoothMouth * 0.005f
                    scaleX = scale
                    scaleY = scale
                    translationY = if (reducedMotion) 0f else -breathe * 3.5f * safeIntensity +
                        if (effectiveMood == AvatarExpression.LAUGHING) absSin(speechCycle * 3f) * -5f else 0f
                    rotationX = headNodX
                    rotationY = headTurnY
                    rotationZ = (sway * 0.35f + effectiveState.postureLean * 0.75f) * safeIntensity
                }
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_nyvora_avatar),
                contentDescription = null,
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                alpha = avatarAlpha.coerceIn(0.95f, 1.0f),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("fullscreen_ai_character_background")
            )

            val activeLandmarks = landmarkConfig ?: LocalNyvoraLandmarkConfig.current
            val activeOverlay = showLandmarkOverlay ?: LocalNyvoraShowLandmarkOverlay.current
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawAvatarFacialAndGestureRig(
                    state = effectiveState,
                    smoothMouth = smoothMouth,
                    smoothWidth = smoothWidth,
                    blinkProgress = blinkProgress,
                    eyeGazeX = (effectiveState.eyeGazeX + saccade.first).coerceIn(-1f, 1f),
                    eyeGazeY = (effectiveState.eyeGazeY + saccade.second).coerceIn(-1f, 1f),
                    speechPhase = speechCycle,
                    auraColor = auraColor,
                    safeIntensity = safeIntensity.coerceAtLeast(0.25f),
                    landmarkConfig = activeLandmarks,
                    showLandmarkOverlay = activeOverlay
                )
            }
        }

        // Layer 2: Delicate edge-only atmospheric aura + bottom-edge dock tint (face, eyes & hair remain 100% untouched)
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (effectiveState.expression != AvatarExpression.IDLE) {
                drawRect(
                    brush = Brush.radialGradient(
                        0.62f to Color.Transparent,
                        1.0f to auraColor.copy(alpha = (if (palette.isDark) 0.14f else 0.10f) + smoothMouth * 0.06f),
                        center = Offset(size.width * 0.5f, size.height * 0.36f),
                        radius = size.maxDimension * 0.80f
                    )
                )
            }
            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.Transparent,
                    0.84f to Color.Transparent,
                    1.0f to palette.bottomEdgeMist
                )
            )
        }

        // Layer 3–5: Interactive Liquid Glass foreground UI strictly layered over the crystal-clear character
        CompositionLocalProvider(
            LocalNyvoraAvatarState provides effectiveState,
            LocalNyvoraAnimationIntensity provides (animationIntensity ?: LocalNyvoraAnimationIntensity.current).coerceIn(0.15f, 1.0f)
        ) {
            content()
        }
    }
}

/**
 * Animated adult female AI avatar medallion for Voice / Avatar Studio screens with real-time
 * lip-sync, blinks, eye gaze shifts, and emotional facial/head dynamics.
 */
@Composable
fun NyvoraAnimatedAvatar(
    avatarState: AvatarVisualState,
    size: Dp = 148.dp,
    animationIntensity: Float = 0.8f,
    modifier: Modifier = Modifier,
    landmarkConfig: AvatarLandmarkConfig = AvatarLandmarkConfig.DEFAULT,
    showLandmarkOverlay: Boolean = false,
    forcedBlink: Float = 0f
) {
    val safeIntensity = animationIntensity.coerceIn(0.15f, 1.0f)
    val infinite = rememberInfiniteTransition(label = "avatar_idle")
    val rawBreathe by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe"
    )
    val rawTilt by infinite.animateFloat(
        initialValue = -1.6f,
        targetValue = 1.6f,
        animationSpec = infiniteRepeatable(
            animation = tween(3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "headTilt"
    )
    val speechCycle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(1750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "avatarSpeechCycle"
    )
    val ringPulse by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.0f + 0.08f * safeIntensity,
        animationSpec = infiniteRepeatable(
            animation = tween(1250, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringPulse"
    )

    val (blinkProgress, saccade) = rememberFacialVitality()
    val smoothMouth by animateFloatAsState(
        targetValue = if (!avatarState.isPaused) avatarState.mouthOpenness else 0f,
        animationSpec = spring(stiffness = 680f),
        label = "mouthOpen"
    )
    val smoothWidth by animateFloatAsState(
        targetValue = avatarState.mouthWidth,
        animationSpec = spring(stiffness = 500f),
        label = "mouthWidth"
    )
    val ringColor by animateColorAsState(
        targetValue = expressionAuraColor(avatarState.expression),
        animationSpec = tween(420),
        label = "avatarRingColor"
    )

    val effectiveMood = if (avatarState.expression == AvatarExpression.SPEAKING) {
        avatarState.baseMoodExpression
    } else {
        avatarState.expression
    }
    val headTilt = (rawTilt + avatarState.postureLean * 1.4f) * safeIntensity
    val breatheScale = 1.0f + rawBreathe * 0.025f * safeIntensity + smoothMouth * 0.012f

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier.size(size + 26.dp)
    ) {
        Box(
            modifier = Modifier
                .size(size + 22.dp)
                .scale(if (avatarState.expression == AvatarExpression.IDLE) 1f else ringPulse)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(ringColor.copy(alpha = 0.34f), Color.Transparent)
                    )
                )
        )

        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    cameraDistance = 14f * density
                    scaleX = breatheScale
                    scaleY = breatheScale
                    translationY = -rawBreathe * 3.0f * safeIntensity +
                        if (effectiveMood == AvatarExpression.LAUGHING) absSin(speechCycle * 3f) * -4.5f else 0f
                    rotationX = if (avatarState.expression == AvatarExpression.SPEAKING) {
                        (smoothMouth * 3.0f + sin(speechCycle * 2f) * 1.1f) * safeIntensity
                    } else 0f
                    rotationY = if (avatarState.expression == AvatarExpression.SPEAKING) {
                        (cos(speechCycle) * 1.8f) * safeIntensity
                    } else 0f
                    rotationZ = when (avatarState.expression) {
                        AvatarExpression.THINKING -> headTilt * 1.3f
                        AvatarExpression.LISTENING, AvatarExpression.EMPATHETIC -> headTilt * 1.0f
                        AvatarExpression.EXCITED, AvatarExpression.PLAYFUL, AvatarExpression.LAUGHING -> headTilt * 1.25f
                        AvatarExpression.SURPRISED -> -1.5f * safeIntensity
                        else -> headTilt * 0.55f
                    }
                }
                .clip(CircleShape)
                .border(BorderStroke(2.5.dp, ringColor), CircleShape)
                .background(NyvoraGlassSurface)
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_nyvora_avatar),
                contentDescription = "NYVORA female AI assistant avatar (${avatarState.expression.name.lowercase()})",
                alignment = Alignment.TopCenter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                drawAvatarFacialAndGestureRig(
                    state = avatarState,
                    smoothMouth = smoothMouth,
                    smoothWidth = smoothWidth,
                    blinkProgress = max(blinkProgress, forcedBlink.coerceIn(0f, 1f)),
                    eyeGazeX = (avatarState.eyeGazeX + saccade.first).coerceIn(-1f, 1f),
                    eyeGazeY = (avatarState.eyeGazeY + saccade.second).coerceIn(-1f, 1f),
                    speechPhase = speechCycle,
                    auraColor = ringColor,
                    safeIntensity = safeIntensity,
                    landmarkConfig = landmarkConfig,
                    showLandmarkOverlay = showLandmarkOverlay
                )
                if (avatarState.expression == AvatarExpression.SPEAKING && smoothMouth > 0.03f) {
                    val barW = this.size.width * (0.14f + smoothWidth * 0.16f + smoothMouth * 0.09f)
                    val barH = 5f + smoothMouth * 12f
                    drawRoundRect(
                        color = ringColor.copy(alpha = 0.90f),
                        topLeft = Offset((this.size.width - barW) / 2f, this.size.height * 0.88f),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(barH / 2f, barH / 2f)
                    )
                }
            }
        }

        val palette = LocalNyvoraGlassPalette.current
        LiquidGlassSurface(
            shape = RoundedCornerShape(50),
            material = GlassMaterial.PILL,
            borderColor = ringColor.copy(alpha = 0.85f),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Text(
                text = avatarState.expression.displayLabel(),
                style = MaterialTheme.typography.labelSmall,
                color = palette.textPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }
    }
}

/**
 * Next-generation iOS-inspired Liquid Glass material container featuring:
 * - Layered translucent depth gradient
 * - Diagonal specular refraction sheen
 * - Dual-tone crisp luminous rim border (white/cyan top edge fading to soft violet/shadow bottom edge)
 * - Subtle inner depth shadow for physical tactile presence
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    tintColor: Color = NyvoraGlassSurface,
    borderColor: Color = NyvoraGlassBorder,
    borderWidth: Dp = 1.dp,
    material: GlassMaterial = GlassMaterial.CARD,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalNyvoraGlassPalette.current
    val resolvedTint = when {
        tintColor == NyvoraGlassSurface -> palette.surfaceFor(material)
        tintColor == NyvoraGlassSurfaceDense -> if (palette.isDark) NyvoraGlassSurfaceDense else NyvoraLightGlassSurfaceDense
        tintColor == NyvoraGlassSurfaceSoft -> palette.surfaceSecondary
        else -> tintColor
    }
    val resolvedBorder = if (borderColor == NyvoraGlassBorder) null else borderColor
    Box(
        modifier = modifier.liquidGlassChrome(
            shape = shape,
            material = material,
            tintOverride = resolvedTint,
            borderOverride = resolvedBorder,
            borderWidth = borderWidth
        )
    ) {
        content()
    }
}

/**
 * iOS-inspired translucent Liquid Glass capsule/rounded button with subtle press scaling,
 * specular glass catchlight, crisp adaptive typography/icons, and 48dp touch compliance.
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(50),
    isPrimary: Boolean = true,
    isDestructive: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 700f),
        label = "glassButtonScale"
    )

    val baseTint = when {
        !enabled -> palette.surfaceSecondary.copy(alpha = 0.45f)
        isDestructive -> palette.errorSoft
        isPrimary -> palette.tintPrimary
        else -> palette.surfaceFloating
    }
    val borderCol = when {
        !enabled -> palette.border.copy(alpha = 0.35f)
        isDestructive -> palette.error.copy(alpha = 0.85f)
        isPrimary -> if (palette.isDark) Color(0xC0FFFFFF) else palette.accent.copy(alpha = 0.65f)
        else -> palette.border
    }
    val textCol = when {
        !enabled -> palette.textSecondary.copy(alpha = 0.50f)
        isDestructive -> if (palette.isDark) Color(0xFFFEE2E2) else palette.error
        isPrimary -> Color.White
        else -> palette.textPrimary
    }

    LiquidGlassSurface(
        shape = shape,
        tintColor = baseTint,
        borderColor = borderCol,
        borderWidth = 1.dp,
        material = GlassMaterial.FLOATING,
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides textCol) {
            ProvideTextStyle(value = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, color = textCol)) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(contentPadding),
                    content = content
                )
            }
        }
    }
}

@Composable
fun LiquidGlassTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(50),
    tintColor: Color = NyvoraGlassSurfaceDense,
    borderColor: Color = NyvoraGlassBorder,
    contentColor: Color = Color.Unspecified,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    content: @Composable RowScope.() -> Unit
) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 700f),
        label = "glassTonalScale"
    )
    val resolvedFg = when {
        !enabled -> palette.textSecondary.copy(alpha = 0.50f)
        contentColor != Color.Unspecified -> contentColor
        else -> palette.textPrimary
    }

    LiquidGlassSurface(
        shape = shape,
        tintColor = if (enabled) tintColor else palette.surfaceSecondary.copy(alpha = 0.45f),
        borderColor = if (enabled) borderColor else palette.border.copy(alpha = 0.35f),
        borderWidth = 1.dp,
        material = GlassMaterial.SECONDARY,
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = 48.dp)
            .clip(shape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides resolvedFg) {
            ProvideTextStyle(value = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium, color = resolvedFg)) {
                Row(
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(contentPadding),
                    content = content
                )
            }
        }
    }
}

@Composable
fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tintColor: Color = NyvoraGlassSurfaceDense,
    borderColor: Color = NyvoraGlassBorder,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 700f),
        label = "glassIconScale"
    )

    LiquidGlassSurface(
        shape = CircleShape,
        tintColor = if (enabled) tintColor else palette.surfaceSecondary.copy(alpha = 0.45f),
        borderColor = if (enabled) borderColor else palette.border.copy(alpha = 0.35f),
        material = GlassMaterial.FLOATING,
        modifier = modifier
            .scale(scale)
            .size(48.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize(),
                content = content
            )
        }
    }
}

@Composable
fun LiveWaveformBar(
    levels: List<Float>,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalNyvoraGlassPalette.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
    ) {
        val count = levels.size.coerceAtLeast(1)
        val slotWidth = size.width / count
        val barWidth = (slotWidth * 0.55f).coerceAtLeast(4f)
        val centerY = size.height / 2f

        levels.forEachIndexed { index, rawLevel ->
            val level = if (isActive) rawLevel.coerceIn(0.1f, 1f) else 0.14f
            val barHeight = (size.height * 0.86f * level).coerceAtLeast(6f)
            val x = index * slotWidth + (slotWidth - barWidth) / 2f
            val top = centerY - barHeight / 2f
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = if (isActive) {
                        listOf(palette.sky, palette.accent)
                    } else {
                        listOf(palette.accent.copy(alpha = 0.40f), palette.border.copy(alpha = 0.55f))
                    }
                ),
                topLeft = Offset(x, top),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

@Composable
fun nyvoraGlassTextFieldColors(): TextFieldColors {
    val palette = LocalNyvoraGlassPalette.current
    return OutlinedTextFieldDefaults.colors(
        focusedTextColor = palette.textPrimary,
        unfocusedTextColor = palette.textPrimary,
        focusedPlaceholderColor = palette.textTertiary,
        unfocusedPlaceholderColor = palette.textSecondary.copy(alpha = 0.72f),
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.textSecondary,
        focusedBorderColor = if (palette.isDark) palette.rimCyan else palette.accent,
        unfocusedBorderColor = palette.border,
        cursorColor = palette.sky,
        focusedContainerColor = palette.inputFocusedBg,
        unfocusedContainerColor = palette.inputUnfocusedBg
    )
}

@Composable
fun NyvoraCard(
    modifier: Modifier = Modifier,
    containerColor: Color = NyvoraGlassSurface,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalNyvoraGlassPalette.current
    val resolvedContainer = when {
        containerColor == NyvoraGlassSurface -> palette.surfaceCard
        containerColor == NyvoraGlassSurfaceSoft -> palette.surfaceSecondary
        containerColor == NyvoraGlassSurfaceDense -> if (palette.isDark) NyvoraGlassSurfaceDense else NyvoraLightGlassSurfaceDense
        else -> containerColor
    }
    val cardShape = RoundedCornerShape(24.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassChrome(
                shape = cardShape,
                material = GlassMaterial.CARD,
                tintOverride = resolvedContainer
            )
    ) {
        CompositionLocalProvider(LocalContentColor provides palette.textPrimary) {
            Column(
                modifier = Modifier.padding(16.dp),
                content = content
            )
        }
    }
}

enum class PillTone { NEUTRAL, BLUE, SUCCESS, WARNING, ERROR }

@Composable
fun StatusPill(
    label: String,
    tone: PillTone = PillTone.BLUE,
    modifier: Modifier = Modifier
) {
    val palette = LocalNyvoraGlassPalette.current
    val (bg, fg, borderCol) = if (palette.isDark) {
        when (tone) {
            PillTone.BLUE -> Triple(Color(0x661E3A8A), Color(0xFFDBEAFE), Color(0xA693C5FD))
            PillTone.SUCCESS -> Triple(palette.successSoft, Color(0xFFA7F3D0), Color(0xA634D399))
            PillTone.WARNING -> Triple(palette.warningSoft, Color(0xFFFEF3C7), Color(0xA6FBBF24))
            PillTone.ERROR -> Triple(palette.errorSoft, Color(0xFFFEE2E2), Color(0xA6F87171))
            PillTone.NEUTRAL -> Triple(palette.surfacePill, palette.textSecondary, Color(0x7AFFFFFF))
        }
    } else {
        when (tone) {
            PillTone.BLUE -> Triple(Color(0xD6DBEAFE), Color(0xFF1E3A8A), Color(0xA660A5FA))
            PillTone.SUCCESS -> Triple(palette.successSoft, Color(0xFF065F46), Color(0xA610B981))
            PillTone.WARNING -> Triple(palette.warningSoft, Color(0xFF92400E), Color(0xA6F59E0B))
            PillTone.ERROR -> Triple(palette.errorSoft, Color(0xFF991B1B), Color(0xA6EF4444))
            PillTone.NEUTRAL -> Triple(palette.surfacePill, palette.textPrimary, palette.border)
        }
    }
    LiquidGlassSurface(
        tintColor = bg,
        shape = RoundedCornerShape(50),
        borderColor = borderCol,
        material = GlassMaterial.PILL,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NyvoraScreenTopBar(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {}
) {
    val palette = LocalNyvoraGlassPalette.current
    Surface(
        color = Color.Transparent,
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.surfaceNav, palette.surfaceSecondary.copy(alpha = palette.surfaceSecondary.alpha * 0.72f))
                )
            )
            .border(
                width = 0.75.dp,
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, palette.border.copy(alpha = 0.55f), Color.Transparent)
                ),
                shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp)
            )
    ) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                titleContentColor = palette.textPrimary,
                actionIconContentColor = palette.textPrimary,
                navigationIconContentColor = palette.textPrimary
            ),
            navigationIcon = {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("top_bar_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = palette.textPrimary
                        )
                    }
                }
            },
            title = {
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            },
            actions = { actions() }
        )
    }
}
