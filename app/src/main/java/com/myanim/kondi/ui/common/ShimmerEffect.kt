package com.myanim.kondi.ui.common

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class ShimmerConfig(
    val colors: List<Color> = defaultShimmerColors,
    val duration: Int = 1200,
    val delay: Int = 0,
    val easing: Easing = LinearEasing,
    val direction: ShimmerDirection = ShimmerDirection.LeftToRight,
    val intensity: Float = 1f,
    val width: Float = 0.3f,
    val blur: Dp = 0.dp
) {
    companion object {
        val defaultShimmerColors = listOf(
            Color(0xFF161824),
            Color(0xFF2A2D40),
            Color(0xFF161824)
        )
        val goldShimmerColors = defaultShimmerColors
        val silverShimmerColors = defaultShimmerColors
        val rainbowShimmerColors = defaultShimmerColors
        val neonShimmerColors = defaultShimmerColors
        val fireShimmerColors = defaultShimmerColors
        val iceShimmerColors = defaultShimmerColors
        val metallicShimmerColors = defaultShimmerColors
    }
}

enum class ShimmerDirection { LeftToRight, RightToLeft, TopToBottom, BottomToTop, DiagonalTopLeftToBottomRight, DiagonalTopRightToBottomLeft, DiagonalBottomLeftToTopRight, DiagonalBottomRightToTopLeft }
enum class ShimmerType { Linear, Radial, Sweep, Wave, Pulse, Rainbow, Breathing, Ripple, Sparkle, Aurora, Holographic, Metallic }

@Composable
fun shimmerBrush(
    showShimmer: Boolean = true,
    targetValue: Float = 1400f,
    config: ShimmerConfig = ShimmerConfig()
): Brush {
    if (!showShimmer) {
        return Brush.linearGradient(colors = listOf(Color.Transparent, Color.Transparent))
    }

    val transition = rememberInfiniteTransition(label = "ShimmerTransition")
    val translateAnim by transition.animateFloat(
        initialValue = 0f,
        targetValue = targetValue,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = config.duration.coerceAtLeast(1000), easing = config.easing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ShimmerTranslate"
    )

    val colors = if (config.colors.size >= 3) config.colors else ShimmerConfig.defaultShimmerColors

    return Brush.linearGradient(
        colors = colors,
        start = Offset(translateAnim - 400f, translateAnim - 400f),
        end = Offset(translateAnim, translateAnim)
    )
}

@Composable
fun enhancedShimmerBrush(showShimmer: Boolean = true, type: ShimmerType = ShimmerType.Linear, config: ShimmerConfig = ShimmerConfig()): Brush {
    return shimmerBrush(showShimmer, 1400f, config)
}

fun Modifier.shimmerBackground(
    showShimmer: Boolean = true,
    shape: Shape = RoundedCornerShape(8.dp),
    config: ShimmerConfig = ShimmerConfig()
): Modifier = composed {
    this
        .clip(shape)
        .background(shimmerBrush(showShimmer, config = config))
}

@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    Box(
        modifier = modifier
            .clip(shape)
            .background(shimmerBrush())
    )
}

@Composable
fun ShimmerHeroBanner(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(shimmerBrush())
            .padding(16.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        ShimmerBox(modifier = Modifier.width(180.dp).height(24.dp), shape = RoundedCornerShape(4.dp))
        Spacer(modifier = Modifier.height(8.dp))
        ShimmerBox(modifier = Modifier.width(120.dp).height(16.dp), shape = RoundedCornerShape(4.dp))
        Spacer(modifier = Modifier.height(12.dp))
        ShimmerBox(modifier = Modifier.width(100.dp).height(32.dp), shape = RoundedCornerShape(16.dp))
    }
}

@Composable
fun ShimmerPosterCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(120.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp),
            shape = RoundedCornerShape(12.dp)
        )
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .height(14.dp),
            shape = RoundedCornerShape(4.dp)
        )
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .height(12.dp),
            shape = RoundedCornerShape(4.dp)
        )
    }
}

@Composable
fun ShimmerContinueWatchingCard(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(220.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF13141F))
    ) {
        ShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp),
            shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
        )
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            ShimmerBox(modifier = Modifier.fillMaxWidth(0.8f).height(14.dp), shape = RoundedCornerShape(4.dp))
            ShimmerBox(modifier = Modifier.fillMaxWidth(0.4f).height(10.dp), shape = RoundedCornerShape(4.dp))
        }
    }
}

fun Modifier.animatedGradientBackground(colors: List<Color>, duration: Int = 3000, easing: Easing = LinearEasing): Modifier = composed {
    this.background(colors.firstOrNull() ?: Color.Transparent)
}

fun Modifier.pulsingGlow(color: Color, duration: Int = 2000, minAlpha: Float = 0.3f, maxAlpha: Float = 0.8f): Modifier = composed {
    this.background(color.copy(alpha = minAlpha))
}

fun Modifier.rotatingGradient(colors: List<Color>, duration: Int = 3000): Modifier = composed { this }
fun Modifier.waveBackground(colors: List<Color>, duration: Int = 2000, amplitude: Float = 100f): Modifier = composed { this }
fun Modifier.pixelatedShimmer(colors: List<Color>, pixelSize: Dp = 10.dp, duration: Int = 1500): Modifier = composed { this }
fun Modifier.shimmerBorder(width: Dp = 2.dp, colors: List<Color>, duration: Int = 2000, shape: Shape = RectangleShape): Modifier = composed { this }

object ShimmerPresets {
    val gold = ShimmerConfig()
    val silver = ShimmerConfig()
    val rainbow = ShimmerConfig()
    val neon = ShimmerConfig()
    val fire = ShimmerConfig()
    val ice = ShimmerConfig()
    val metallic = ShimmerConfig()
    val fast = ShimmerConfig()
    val slow = ShimmerConfig()
    val subtle = ShimmerConfig()
    val intense = ShimmerConfig()
}

@Composable
fun multiLayerShimmerBrush(layers: List<Pair<ShimmerType, ShimmerConfig>>, blendMode: BlendMode = BlendMode.Plus): Brush {
    return shimmerBrush(true)
}

fun Modifier.animatedShimmerBorder(width: Dp = 2.dp, type: ShimmerType = ShimmerType.Linear, config: ShimmerConfig = ShimmerConfig(), shape: Shape = RectangleShape): Modifier = composed { this }

@Composable
fun textShimmerBrush(colors: List<Color> = ShimmerConfig.defaultShimmerColors, duration: Int = 1500): Brush {
    return shimmerBrush(true)
}

fun Modifier.combinedShimmer(vararg effects: Pair<ShimmerType, ShimmerConfig>): Modifier = composed { this }
