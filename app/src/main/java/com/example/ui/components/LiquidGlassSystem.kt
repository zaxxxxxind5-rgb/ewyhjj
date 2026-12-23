package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.ChipColors
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalNyvoraGlassPalette
import com.example.ui.theme.LocalNyvoraReducedMotion
import com.example.ui.theme.NyvoraGlassPalette

/**
 * Material tiers governing transparency, depth, specular sheen, shadow elevation,
 * and edge refraction across the entire NYVORA Liquid Glass interface.
 *
 * Importantly, glass surfaces NEVER blur the underlying female character layer globally;
 * clarity and legibility take equal priority alongside tactile glass depth.
 */
enum class GlassMaterial {
    PRIMARY_NAV,
    CARD,
    SECONDARY,
    FLOATING,
    DIALOG,
    PILL
}

fun NyvoraGlassPalette.surfaceFor(material: GlassMaterial): Color = when (material) {
    GlassMaterial.PRIMARY_NAV -> surfaceNav
    GlassMaterial.CARD -> surfaceCard
    GlassMaterial.SECONDARY -> surfaceSecondary
    GlassMaterial.FLOATING -> surfaceFloating
    GlassMaterial.DIALOG -> surfaceDialog
    GlassMaterial.PILL -> surfacePill
}

fun NyvoraGlassPalette.shadowElevationFor(material: GlassMaterial): Dp = when (material) {
    GlassMaterial.PRIMARY_NAV -> if (isDark) 10.dp else 12.dp
    GlassMaterial.FLOATING -> if (isDark) 8.dp else 10.dp
    GlassMaterial.DIALOG -> if (isDark) 16.dp else 18.dp
    GlassMaterial.CARD -> if (isDark) 2.dp else 4.dp
    GlassMaterial.SECONDARY -> 0.dp
    GlassMaterial.PILL -> if (isDark) 2.dp else 3.dp
}

/**
 * Reusable GPU-accelerated Liquid Glass chrome modifier featuring:
 * - Soft tactile elevation shadow (for floating/dock/dialog tiers)
 * - Layered translucent depth gradient preserving background character visibility
 * - Diagonal light-refraction specular sheen
 * - Razor-fine top-edge specular hairline catchlight
 * - Dual-tone prismatic rim border (white/cyan top-left fading into subtle violet/edge bottom-right)
 */
@Composable
fun Modifier.liquidGlassChrome(
    shape: Shape,
    material: GlassMaterial = GlassMaterial.CARD,
    tintOverride: Color? = null,
    borderOverride: Color? = null,
    borderWidth: Dp = 1.dp,
    shadowElevationOverride: Dp? = null
): Modifier {
    val palette = LocalNyvoraGlassPalette.current
    val baseTint = tintOverride ?: palette.surfaceFor(material)
    val shadowElev = shadowElevationOverride ?: palette.shadowElevationFor(material)

    val topTintAlpha = when (material) {
        GlassMaterial.DIALOG -> (baseTint.alpha + 0.06f).coerceIn(0.80f, 0.96f)
        GlassMaterial.PRIMARY_NAV -> (baseTint.alpha + 0.08f).coerceIn(0.46f, 0.92f)
        GlassMaterial.FLOATING -> (baseTint.alpha + 0.10f).coerceIn(0.38f, 0.92f)
        GlassMaterial.SECONDARY -> (baseTint.alpha + 0.06f).coerceIn(0.20f, 0.85f)
        GlassMaterial.PILL -> (baseTint.alpha + 0.08f).coerceIn(0.32f, 0.92f)
        GlassMaterial.CARD -> (baseTint.alpha + 0.10f).coerceIn(0.28f, 0.92f)
    }

    val sheenStrength = when (material) {
        GlassMaterial.PRIMARY_NAV -> if (palette.isDark) 0.24f else 0.72f
        GlassMaterial.FLOATING -> if (palette.isDark) 0.28f else 0.78f
        GlassMaterial.DIALOG -> if (palette.isDark) 0.20f else 0.65f
        GlassMaterial.PILL -> if (palette.isDark) 0.24f else 0.68f
        GlassMaterial.CARD -> if (palette.isDark) 0.20f else 0.62f
        GlassMaterial.SECONDARY -> if (palette.isDark) 0.14f else 0.45f
    }

    val rimBrush = if (borderOverride != null) {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = (borderOverride.alpha * 1.15f).coerceIn(0.40f, 0.96f)),
            0.40f to borderOverride,
            0.78f to palette.rimViolet.copy(alpha = (borderOverride.alpha * 0.55f).coerceIn(0.18f, 0.55f)),
            1.0f to borderOverride.copy(alpha = (borderOverride.alpha * 0.72f).coerceIn(0.26f, 0.82f))
        )
    } else if (palette.isDark) {
        Brush.linearGradient(
            0.0f to palette.borderBright,
            0.32f to palette.rimCyan.copy(alpha = 0.76f),
            0.72f to palette.rimViolet.copy(alpha = 0.45f),
            1.0f to palette.border.copy(alpha = 0.42f)
        )
    } else {
        Brush.linearGradient(
            0.0f to palette.borderBright,
            0.38f to palette.rimCyan.copy(alpha = 0.62f),
            0.78f to palette.rimViolet.copy(alpha = 0.36f),
            1.0f to palette.border
        )
    }

    val specularLineColor = if (palette.isDark) {
        Color.White.copy(alpha = when (material) {
            GlassMaterial.PRIMARY_NAV, GlassMaterial.FLOATING -> 0.50f
            GlassMaterial.DIALOG -> 0.38f
            else -> 0.28f
        })
    } else {
        Color.White.copy(alpha = 0.92f)
    }

    val depthBase = if (shadowElev > 0.dp) {
        this.shadow(
            elevation = shadowElev,
            shape = shape,
            ambientColor = palette.outerShadow,
            spotColor = palette.outerShadow,
            clip = false
        )
    } else {
        this
    }

    return depthBase
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                0.0f to baseTint.copy(alpha = topTintAlpha),
                0.55f to baseTint,
                1.0f to palette.innerShadow.copy(
                    alpha = (baseTint.alpha * if (palette.isDark) 0.72f else 0.14f).coerceIn(0.06f, 0.52f)
                )
            ),
            shape = shape
        )
        .background(
            brush = Brush.linearGradient(
                0.0f to palette.highlightTop.copy(alpha = sheenStrength),
                0.30f to palette.highlightSoft.copy(alpha = sheenStrength * 0.45f),
                0.62f to Color.Transparent,
                1.0f to palette.rimCyan.copy(alpha = if (palette.isDark) 0.10f else 0.14f)
            ),
            shape = shape
        )
        .border(BorderStroke(borderWidth, rimBrush), shape)
        .drawWithContent {
            drawContent()
            // Top-edge curved liquid specular catchlight hairline (never crosses body text)
            if (size.width > 24f && size.height > 20f) {
                val insetX = (size.height * 0.28f).coerceIn(10f, 36f)
                val lineEnd = (size.width - insetX).coerceAtLeast(insetX + 4f)
                drawLine(
                    brush = Brush.horizontalGradient(
                        0.0f to Color.Transparent,
                        0.20f to specularLineColor.copy(alpha = specularLineColor.alpha * 0.85f),
                        0.50f to specularLineColor,
                        0.80f to specularLineColor.copy(alpha = specularLineColor.alpha * 0.75f),
                        1.0f to Color.Transparent
                    ),
                    start = Offset(insetX, 1.5f),
                    end = Offset(lineEnd, 1.5f),
                    strokeWidth = 1.4f
                )
            }
        }
}

data class LiquidGlassNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector
)

/**
 * Floating iOS-inspired Liquid Glass capsule bottom navigation dock featuring:
 * - Animated sliding glass active capsule indicator (spring physics)
 * - Soft outer shadow + luminous top specular hairline
 * - Theme-adaptive Dark Glass & Light Glass high-contrast labels/icons
 * - Full safe-area inset compliance via navigationBarsPadding()
 * - Preserved `bottom_nav_<route>` testTags and 48dp+ touch targets
 */
@Composable
fun LiquidGlassDock(
    items: List<LiquidGlassNavItem>,
    currentRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNyvoraGlassPalette.current
    val reducedMotion = LocalNyvoraReducedMotion.current
    val selectedIndex = items.indexOfFirst { it.route == currentRoute }.coerceAtLeast(0)
    val dockShape = RoundedCornerShape(32.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = if (items.size > 5) 8.dp else 14.dp, vertical = 8.dp)
            .liquidGlassChrome(
                shape = dockShape,
                material = GlassMaterial.PRIMARY_NAV,
                borderWidth = 1.15.dp
            )
            .padding(horizontal = if (items.size > 5) 4.dp else 6.dp, vertical = 5.dp)
            .testTag("liquid_glass_dock")
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
        ) {
            val count = items.size.coerceAtLeast(1)
            val compactMode = count > 5
            val minSlotWidth = if (compactMode) 48.dp else 64.dp
            val naturalSlotWidth = maxWidth / count
            val needsScroll = naturalSlotWidth < minSlotWidth
            val slotWidth = if (needsScroll) minSlotWidth else naturalSlotWidth
            val trackWidth = slotWidth * count
            val indicatorOffset by animateDpAsState(
                targetValue = slotWidth * selectedIndex,
                animationSpec = if (reducedMotion) {
                    tween(durationMillis = 0)
                } else {
                    spring(
                        dampingRatio = 0.78f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                },
                label = "dockIndicatorOffset"
            )
            val scrollState = rememberScrollState()
            val trackModifier = if (needsScroll) {
                Modifier
                    .horizontalScroll(scrollState)
                    .width(trackWidth)
                    .fillMaxHeight()
            } else {
                Modifier.fillMaxSize()
            }

            Box(modifier = trackModifier) {
                // Sliding translucent active glass pill
                Box(
                    modifier = Modifier
                        .offset(x = indicatorOffset)
                        .width(slotWidth)
                        .fillMaxHeight()
                        .padding(horizontal = if (compactMode) 1.dp else 2.dp, vertical = 2.dp)
                        .liquidGlassChrome(
                            shape = RoundedCornerShape(24.dp),
                            material = GlassMaterial.PILL,
                            tintOverride = if (palette.isDark) {
                                palette.tintPrimary.copy(alpha = 0.56f)
                            } else {
                                palette.tintPrimary.copy(alpha = 0.16f)
                            },
                            borderOverride = if (palette.isDark) {
                                palette.rimCyan.copy(alpha = 0.85f)
                            } else {
                                palette.accent.copy(alpha = 0.52f)
                            },
                            shadowElevationOverride = 0.dp
                        )
                )

                Row(
                    modifier = if (needsScroll) Modifier.width(trackWidth).fillMaxHeight() else Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { item ->
                        val isSelected = currentRoute == item.route
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val scale by animateFloatAsState(
                            targetValue = if (pressed) 0.93f else 1f,
                            animationSpec = if (reducedMotion) tween(0) else spring(stiffness = 750f),
                            label = "dockItemScale_${item.route}"
                        )
                        val iconTint by animateColorAsState(
                            targetValue = when {
                                isSelected && palette.isDark -> Color.White
                                isSelected -> palette.accent
                                else -> palette.textSecondary.copy(alpha = if (palette.isDark) 0.86f else 0.78f)
                            },
                            animationSpec = tween(if (reducedMotion) 0 else 180),
                            label = "dockIconTint_${item.route}"
                        )
                        val labelColor by animateColorAsState(
                            targetValue = when {
                                isSelected && palette.isDark -> Color.White
                                isSelected -> palette.accent
                                else -> palette.textSecondary.copy(alpha = if (palette.isDark) 0.88f else 0.80f)
                            },
                            animationSpec = tween(if (reducedMotion) 0 else 180),
                            label = "dockLabelColor_${item.route}"
                        )

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .width(slotWidth)
                                .fillMaxHeight()
                                .scale(scale)
                                .clip(RoundedCornerShape(24.dp))
                                .semantics { selected = isSelected }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelect(item.route) }
                                )
                                .testTag("bottom_nav_${item.route}")
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = iconTint,
                                modifier = Modifier.size(if (compactMode) 20.dp else 22.dp)
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = if (compactMode) 9.5.sp else 11.sp,
                                    lineHeight = if (compactMode) 11.sp else 13.sp,
                                    letterSpacing = if (compactMode) 0.sp else 0.2.sp
                                ),
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = labelColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Shared Liquid Glass dialog styling helpers so all 14+ dialogs share one unified look. */
@Composable
fun nyvoraGlassDialogContainerColor(): Color = LocalNyvoraGlassPalette.current.surfaceDialog

@Composable
fun nyvoraGlassDialogTitleColor(): Color = LocalNyvoraGlassPalette.current.textPrimary

@Composable
fun nyvoraGlassDialogTextColor(): Color = LocalNyvoraGlassPalette.current.textSecondary

@Composable
fun nyvoraGlassDialogShape(): Shape = RoundedCornerShape(28.dp)

@Composable
fun nyvoraGlassChipColors(): SelectableChipColors {
    val palette = LocalNyvoraGlassPalette.current
    return FilterChipDefaults.filterChipColors(
        containerColor = palette.surfaceSecondary,
        labelColor = palette.textPrimary,
        iconColor = palette.textSecondary,
        selectedContainerColor = if (palette.isDark) palette.tintPrimary.copy(alpha = 0.68f) else palette.accent.copy(alpha = 0.16f),
        selectedLabelColor = if (palette.isDark) Color.White else palette.accent,
        selectedLeadingIconColor = if (palette.isDark) Color.White else palette.accent
    )
}

@Composable
fun nyvoraGlassSwitchColors(): SwitchColors {
    val palette = LocalNyvoraGlassPalette.current
    return SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = if (palette.isDark) palette.tintPrimary else palette.accent,
        checkedBorderColor = palette.rimCyan,
        uncheckedThumbColor = if (palette.isDark) Color(0xFFE2E8F0) else Color.White,
        uncheckedTrackColor = palette.surfaceSecondary,
        uncheckedBorderColor = palette.border
    )
}

@Composable
fun nyvoraGlassSliderColors(): SliderColors {
    val palette = LocalNyvoraGlassPalette.current
    return SliderDefaults.colors(
        thumbColor = if (palette.isDark) Color.White else palette.accent,
        activeTrackColor = if (palette.isDark) palette.sky else palette.accent,
        inactiveTrackColor = palette.surfaceSecondary
    )
}
