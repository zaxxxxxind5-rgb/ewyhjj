package com.example.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.max

/**
 * Normalized (0..1) facial landmark geometry measured directly from the actual
 * 1024x1024 portrait asset `res/drawable/img_nyvora_avatar.jpg`.
 *
 * Every coordinate is relative to the original 1024x1024 image space — NEVER arbitrary
 * screen pixels — so landmarks stay locked onto the exact facial features across every
 * phone/tablet aspect ratio, crop, resize, and circular medallion frame.
 *
 * Pixel-measured coordinates from `img_nyvora_avatar.jpg` (pixels / 1024):
 * - Left eye (viewer left):   outer (0.388, 0.335), inner (0.454, 0.335), upper lash (0.429, 0.309), lower rim (0.429, 0.346), iris (0.429, 0.330)
 * - Right eye (viewer right): inner (0.556, 0.335), outer (0.620, 0.335), upper lash (0.576, 0.309), lower rim (0.576, 0.346), iris (0.572, 0.330)
 * - Eyebrows:                 L outer (0.345, 0.289) -> arch (0.405, 0.264) -> inner (0.463, 0.278)
 *                             R inner (0.538, 0.278) -> arch (0.596, 0.264) -> outer (0.648, 0.289)
 * - Nose tip:                 (0.500, 0.422)
 * - Mouth / lips:             corners (0.435, 0.441) .. (0.566, 0.439)
 *                             upper lip top (0.500, 0.445), oral seam / teeth center (0.500, 0.461), lower lip bottom (0.500, 0.484)
 * - Jaw / chin:               jaw L (0.367, 0.452), jaw R (0.633, 0.452), chin bottom (0.500, 0.547)
 */
data class NormalizedPoint(val u: Float, val v: Float)

data class EyeLandmarkSpec(
    val outerCorner: NormalizedPoint,
    val innerCorner: NormalizedPoint,
    val upperLidPeak: NormalizedPoint,
    val lowerLidPeak: NormalizedPoint,
    val irisCenter: NormalizedPoint,
    val irisRadiusU: Float,
    val isViewerLeft: Boolean
) {
    val center: NormalizedPoint
        get() = NormalizedPoint(
            u = (outerCorner.u + innerCorner.u) * 0.5f,
            v = (upperLidPeak.v + lowerLidPeak.v) * 0.5f
        )

    val halfWidthU: Float
        get() = kotlin.math.abs(innerCorner.u - outerCorner.u) * 0.5f

    val halfHeightV: Float
        get() = kotlin.math.abs(lowerLidPeak.v - upperLidPeak.v) * 0.5f
}

data class BrowLandmarkSpec(
    val outerEnd: NormalizedPoint,
    val archPeak: NormalizedPoint,
    val innerEnd: NormalizedPoint
)

data class AvatarLandmarkConfig(
    val assetWidthPx: Int = 1024,
    val assetHeightPx: Int = 1024,
    val leftEye: EyeLandmarkSpec = VERIFIED_LEFT_EYE,
    val rightEye: EyeLandmarkSpec = VERIFIED_RIGHT_EYE,
    val leftBrow: BrowLandmarkSpec = VERIFIED_LEFT_BROW,
    val rightBrow: BrowLandmarkSpec = VERIFIED_RIGHT_BROW,
    val noseTip: NormalizedPoint = NormalizedPoint(0.500f, 0.422f),
    val mouthLeftCorner: NormalizedPoint = NormalizedPoint(0.435f, 0.441f),
    val mouthRightCorner: NormalizedPoint = NormalizedPoint(0.566f, 0.439f),
    val upperLipTop: NormalizedPoint = NormalizedPoint(0.500f, 0.445f),
    val oralSeamCenter: NormalizedPoint = NormalizedPoint(0.500f, 0.461f),
    val lowerLipBottom: NormalizedPoint = NormalizedPoint(0.500f, 0.484f),
    val jawLeft: NormalizedPoint = NormalizedPoint(0.367f, 0.452f),
    val jawRight: NormalizedPoint = NormalizedPoint(0.633f, 0.452f),
    val chinBottom: NormalizedPoint = NormalizedPoint(0.500f, 0.547f),
    // Developer calibration fine-tuning offsets (normalized image units)
    val eyeOffsetU: Float = 0f,
    val eyeOffsetV: Float = 0f,
    val eyeScale: Float = 1.0f,
    val eyelidPaddingV: Float = 0.001f,
    val mouthOffsetU: Float = 0f,
    val mouthOffsetV: Float = 0f,
    val mouthScale: Float = 1.0f,
    val jawMaxDropV: Float = 0.015f, // Strictly capped so lower lip NEVER approaches chin (0.547)
    val animationIntensityScale: Float = 1.0f,
    val chinBoundaryOffsetV: Float = 0f
) {
    val effectiveChinBottomV: Float
        get() = (chinBottom.v + chinBoundaryOffsetV).coerceIn(0.515f, 0.575f)

    /** Exact maximum bottom V allowed for open mouth animation (keeps >= 0.038 cushion above chin). */
    val maxSafeMouthBottomV: Float
        get() = (lowerLipBottom.v + mouthOffsetV + jawMaxDropV).coerceAtMost(effectiveChinBottomV - 0.038f)

    fun serializeCompact(): String = listOf(
        eyeOffsetU, eyeOffsetV, eyeScale, eyelidPaddingV,
        mouthOffsetU, mouthOffsetV, mouthScale, jawMaxDropV, animationIntensityScale,
        chinBoundaryOffsetV
    ).joinToString(",")

    companion object {
        val VERIFIED_LEFT_EYE = EyeLandmarkSpec(
            outerCorner = NormalizedPoint(0.388f, 0.335f),
            innerCorner = NormalizedPoint(0.454f, 0.335f),
            upperLidPeak = NormalizedPoint(0.429f, 0.309f),
            lowerLidPeak = NormalizedPoint(0.429f, 0.346f),
            irisCenter = NormalizedPoint(0.429f, 0.330f),
            irisRadiusU = 0.019f,
            isViewerLeft = true
        )

        val VERIFIED_RIGHT_EYE = EyeLandmarkSpec(
            outerCorner = NormalizedPoint(0.620f, 0.335f),
            innerCorner = NormalizedPoint(0.556f, 0.335f),
            upperLidPeak = NormalizedPoint(0.576f, 0.309f),
            lowerLidPeak = NormalizedPoint(0.576f, 0.346f),
            irisCenter = NormalizedPoint(0.572f, 0.330f),
            irisRadiusU = 0.019f,
            isViewerLeft = false
        )

        val VERIFIED_LEFT_BROW = BrowLandmarkSpec(
            outerEnd = NormalizedPoint(0.345f, 0.289f),
            archPeak = NormalizedPoint(0.405f, 0.264f),
            innerEnd = NormalizedPoint(0.463f, 0.278f)
        )

        val VERIFIED_RIGHT_BROW = BrowLandmarkSpec(
            outerEnd = NormalizedPoint(0.648f, 0.289f),
            archPeak = NormalizedPoint(0.596f, 0.264f),
            innerEnd = NormalizedPoint(0.538f, 0.278f)
        )

        val DEFAULT = AvatarLandmarkConfig()

        fun deserializeCompact(raw: String): AvatarLandmarkConfig {
            val parts = raw.split(",").mapNotNull { it.trim().toFloatOrNull() }
            if (parts.size < 9) return DEFAULT
            return DEFAULT.copy(
                eyeOffsetU = parts[0].coerceIn(-0.04f, 0.04f),
                eyeOffsetV = parts[1].coerceIn(-0.04f, 0.04f),
                eyeScale = parts[2].coerceIn(0.8f, 1.25f),
                eyelidPaddingV = parts[3].coerceIn(0f, 0.01f),
                mouthOffsetU = parts[4].coerceIn(-0.04f, 0.04f),
                mouthOffsetV = parts[5].coerceIn(-0.04f, 0.04f),
                mouthScale = parts[6].coerceIn(0.8f, 1.25f),
                jawMaxDropV = parts[7].coerceIn(0.004f, 0.024f),
                animationIntensityScale = parts[8].coerceIn(0.4f, 1.3f),
                chinBoundaryOffsetV = parts.getOrNull(9)?.coerceIn(-0.025f, 0.025f) ?: 0f
            )
        }
    }
}

/**
 * Exact coordinate mapper matching Jetpack Compose `ContentScale.Crop` + `Alignment.TopCenter`
 * for any asset aspect ratio inside any container size.
 */
data class AvatarLandmarkTransform(
    val containerSize: Size,
    val assetWidth: Float,
    val assetHeight: Float
) {
    val scale: Float = max(
        containerSize.width / assetWidth.coerceAtLeast(1f),
        containerSize.height / assetHeight.coerceAtLeast(1f)
    )
    val renderedWidth: Float = assetWidth * scale
    val renderedHeight: Float = assetHeight * scale
    // Alignment.TopCenter horizontally centers and pins top edge to y = 0
    val offsetX: Float = (containerSize.width - renderedWidth) * 0.5f
    val offsetY: Float = 0f

    fun map(u: Float, v: Float): Offset = Offset(
        x = offsetX + u * renderedWidth,
        y = offsetY + v * renderedHeight
    )

    fun map(pt: NormalizedPoint): Offset = map(pt.u, pt.v)

    fun scaleU(du: Float): Float = du * renderedWidth
    fun scaleV(dv: Float): Float = dv * renderedHeight
}
