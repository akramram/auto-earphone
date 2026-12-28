package com.kurulabs.autoearphone

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.innerShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

/**
 * A lump of matte clay lit from above: soft drop shadow, a lighter top edge and a shaded bottom edge.
 * [depth] is how far it stands off the surface; a pressed or latched object has less.
 */
@Composable
fun Modifier.clay(color: Color, shape: Shape, depth: Dp = 4.dp): Modifier {
    val dark = isSystemInDarkTheme()
    val cast = if (dark) Color.Black.copy(alpha = 0.45f) else Color(0xFF4A3B6B).copy(alpha = 0.22f)
    // A strong highlight turns dark clay into glossy plastic.
    val deep = color.luminance() < 0.25f
    return dropShadow(shape, Shadow(radius = depth * 2.5f, color = cast, offset = DpOffset(0.dp, depth)))
        .background(Brush.verticalGradient(listOf(lerp(color, Color.White, if (dark || deep) 0.04f else 0.14f), color)), shape)
        .innerShadow(
            shape,
            Shadow(radius = 6.dp, color = Color.White.copy(alpha = if (dark) 0.12f else if (deep) 0.3f else 0.8f), offset = DpOffset(0.dp, 3.dp)),
        )
        .innerShadow(
            shape,
            Shadow(radius = 8.dp, color = Color.Black.copy(alpha = if (dark) 0.25f else 0.09f), offset = DpOffset(0.dp, (-4).dp)),
        )
}

/** A clay button that sinks while held. */
@Composable
fun ClayButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val depth by animateDpAsState(if (pressed) 1.dp else 4.dp, label = "depth")
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "scale")
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clay(color, shape, depth)
            .clip(shape)
            .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(MaterialTheme.typography.titleMedium) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
            }
        }
    }
}

/** A glyph pressed into a small coloured piece of clay. */
@Composable
fun ClayChip(icon: Int, color: Color, glyph: Color, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    Box(modifier.size(size).clay(color, RoundedCornerShape(size / 3), 2.dp), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.size(size * 0.6f), tint = glyph)
    }
}
