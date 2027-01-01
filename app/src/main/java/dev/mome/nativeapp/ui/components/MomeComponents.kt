package dev.mome.nativeapp.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.mome.nativeapp.R

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(
        if (down) 0.965f else 1f,
        animationSpec = if (down) tween(90, easing = MomeMotion.FastOutCubic) else MomeMotion.Snappy,
        label = "Press",
    )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

internal fun Modifier.pressAction(
    enabled: Boolean = true,
    tiltDeg: Float = 5.5f,
    lampStrength: Float = 0.14f,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val haptics = rememberMomeHaptics()
    val useLamp = enabled && (tiltDeg > 0f || lampStrength > 0f)
    this
        .let {
            if (useLamp) it.press3DTouchLamp(maxTilt = tiltDeg, pressedScale = 0.97f, lampStrength = lampStrength, enabled = true)
            else it
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = {
                haptics.play(MomeHapticCue.TAP)
                onClick()
            },
        )
}

@Composable
internal fun AirAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    overlay: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val haptics = rememberMomeHaptics()
    val selectedBg = MomeOnSurface
    val selectedTint = if (isMomeLightMode) Color.White else Color.Black
    val defaultTint = if (overlay) Color.White else MomeOnSurface
    val fill = when {
        selected -> selectedBg
        overlay -> MomeChromeTokens.DarkChromeTint.copy(alpha = 0.74f)
        isMomeLightMode -> Color.White.copy(alpha = 0.90f)
        else -> MomeChromeTokens.DarkChromeTint.copy(alpha = 0.78f)
    }
    Box(
        modifier
            .size(44.dp)
            .press3DTouchLamp(maxTilt = 6f, pressedScale = 0.93f, lampStrength = 0.22f, enabled = enabled)
            .clip(CircleShape)
            .background(fill)
            .frostGrainOverlay(if (selected) 0f else MomeChromeTokens.FrostGrainAlpha)
            .chromeHairline(cornerRadiusDp = -1f)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = {
                    haptics.play(MomeHapticCue.TAP)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            label,
            Modifier.size(19.dp),
            tint = if (selected) selectedTint else defaultTint.copy(if (enabled) 1f else .36f),
        )
    }
}

@Composable
internal fun PageHeader(title: String, back: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = if (back == null) 20.dp else 12.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (back != null) AirAction(R.drawable.provider_back, "Back", back)
        Text(
            title,
            Modifier.weight(1f),
            style = MaterialTheme.typography.headlineMedium,
            color = MomeOnSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        action?.invoke()
    }
}

@Composable
internal fun LibraryEmptyState(
    @DrawableRes icon: Int,
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(60.dp)
                    .clip(MomeCardShape)
                    .background(if (isMomeLightMode) MomeSurface else MomeChromeTokens.DarkChromeTint.copy(alpha = 0.85f))
                    .frostGrainOverlay()
                    .chromeHairline(18f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), null, Modifier.size(25.dp), tint = MomeMuted)
            }
            Text(
                title,
                Modifier.padding(top = 18.dp),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                color = MomeOnSurface,
            )
            Text(
                hint,
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MomeMuted,
            )
            if (action != null) {
                Spacer(Modifier.height(16.dp))
                action()
            }
        }
    }
}
