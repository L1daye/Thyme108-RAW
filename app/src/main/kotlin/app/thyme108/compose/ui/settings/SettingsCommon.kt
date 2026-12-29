package app.thyme108.compose.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.ui.theme.ThymeMotionTokens
import app.thyme108.compose.ui.theme.ThymeSlowEffectsSpring
import app.thyme108.compose.ui.theme.ThymeSlowSpatialSpring
import app.thyme108.compose.ui.theme.tabularNums

/**
 * M3E Expressive settings building blocks, ported from the v0.9.33/v0.9.36 web settings.
 * All copy is set in FontFamily.Serif; tabular numerals are used for every changing number.
 *
 * Phase 4.5: ThymeSwitch / ThymeSegment / ThymeChip / ProStatePill all use the slow
 * spatial/effects spring tokens (color via animateColorAsState, slide/scale via
 * animateFloatAsState) so no state change is a hard cut.
 */

@Composable
fun SettingsKicker(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.primary,
        fontFamily = FontFamily.Serif,
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.35.sp,
    )
}

/** One M3E Expressive rounded group container: kicker + 24sp heading on top of a 26dp-radius tray. */
@Composable
fun SettingsGroup(kicker: String, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 0.dp)) {
        Column(Modifier.padding(start = 10.dp, end = 10.dp, bottom = 7.dp)) {
            SettingsKicker(kicker)
            Text(title, fontSize = 24.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        }
        Column(
            Modifier.fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.86f), RoundedCornerShape(26.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.18f), RoundedCornerShape(26.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
            content = content,
        )
    }
}

/** Surface-filled 20dp-radius setting card used by every row of the camera settings page. */
@Composable
fun SettingCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    var m = modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer)
        .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f), shape)
    if (onClick != null) m = m.clickable { onClick() }
    Row(
        m.defaultMinSize(minHeight = 74.dp).padding(start = 12.dp, top = 13.dp, bottom = 13.dp, end = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
fun SettingIcon(icon: ImageVector, modifier: Modifier = Modifier) {
    Box(
        modifier.size(42.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(21.dp))
    }
}

@Composable
fun RowScope.SettingCopy(title: String, desc: String? = null, value: String? = null) {
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.08).sp)
        if (value != null) Text(value, color = MaterialTheme.colorScheme.primary, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        if (desc != null) Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.8.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
fun SettingChevron() {
    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(23.dp))
}

/** Read-only linked row: title + current value, taps open the one shared ModalBottomSheet. */
@Composable
fun SettingLinkRow(title: String, value: String, icon: ImageVector, onClick: () -> Unit) {
    SettingCard(onClick = onClick) {
        SettingIcon(icon)
        SettingCopy(title = title, value = value)
        SettingChevron()
    }
}

@Composable
fun SettingSwitchRow(
    title: String, desc: String? = null, icon: ImageVector, checked: Boolean,
    enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit,
) {
    SettingCard {
        SettingIcon(icon)
        SettingCopy(title = title, desc = desc)
        ThymeSwitch(checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
    }
}

/**
 * Phase 4.5 custom slow-spring switch: the thumb slides on ThymeSlowSpatialSpring and
 * the track/border/thumb colors animate on ThymeSlowEffectsSpring (no hard cut).
 */
@Composable
fun ThymeSwitch(checked: Boolean, enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    val slide by animateFloatAsState(if (checked) 1f else 0f, animationSpec = ThymeSlowSpatialSpring, label = "thymeSwitchSlide")
    val track by animateColorAsState(if (!enabled) MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .45f) else if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "thymeSwitchTrack")
    val border by animateColorAsState(if (!enabled) MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f) else if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "thymeSwitchBorder")
    val thumb by animateColorAsState(if (!enabled) MaterialTheme.colorScheme.onSurface.copy(alpha = .35f) else if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.outline, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "thymeSwitchThumb")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .94f else 1f, animationSpec = ThymeSlowSpatialSpring, label = "thymeSwitchPress")
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.width(52.dp).height(32.dp).graphicsLayer { scaleX = if (enabled) press else 1f; scaleY = if (enabled) press else 1f }
            .clip(shape).background(track).border(1.dp, border, shape)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.offset(x = (4f + 20f * slide).dp).size(24.dp).clip(CircleShape).background(thumb),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
        }
    }
}

data class SegmentOption(val value: String, val label: String)

/**
 * Full-width pill segmented control (same geometry as the v0.9.33 m3e-segmented-button):
 * 44dp height, 5dp inner padding, selected segment gets a primary container + check mark.
 * Phase 4.5: every selected seg color animates through ThymeSlowEffectsSpring.
 */
@Composable
fun ThymeSegment(
    options: List<SegmentOption>, selected: String,
    modifier: Modifier = Modifier, height: Dp = 44.dp,
    enabled: Boolean = true,
    onSelect: (String) -> Unit,
) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.fillMaxWidth().height(height).clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f), shape)
            .padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { o ->
            val on = o.value == selected
            val bg by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "segmentBg")
            val fg by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "segmentFg")
            val checkAlpha by animateFloatAsState(if (on) 1f else 0f, animationSpec = ThymeSlowEffectsSpring, label = "segmentCheckAlpha")
            val checkScale by animateFloatAsState(if (on) 1f else .5f, animationSpec = ThymeSlowSpatialSpring, label = "segmentCheckScale")
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val press by animateFloatAsState(if (pressed) .96f else 1f, animationSpec = ThymeSlowSpatialSpring, label = "segmentPress")
            Box(
                Modifier.weight(1f).fillMaxWidth().height(height - 10.dp).graphicsLayer { scaleX = press; scaleY = press }
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable(enabled = enabled, interactionSource = interaction, indication = null) { onSelect(o.value) },
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Phase 4.5 hotfix: the 14dp check + 3dp spacer must exist only for the
                    // selected segment; an always-present invisible icon pushed every
                    // unselected label off-centre.
                    if (on) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp).graphicsLayer { alpha = checkAlpha; scaleX = checkScale; scaleY = checkScale })
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(
                        o.label,
                        color = if (enabled) fg else MaterialTheme.colorScheme.onSurface.copy(alpha = .38f),
                        fontSize = 13.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Secondary-container chip (the PRO capsule family) — reads secondaryContainer / onSecondaryContainer. */
@Composable
fun ThymeChip(label: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "thymeChipBg")
    val fg by animateColorAsState(if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "thymeChipFg")
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) .94f else 1f, animationSpec = ThymeSlowSpatialSpring, label = "thymeChipPress")
    Box(
        modifier.graphicsLayer { scaleX = press; scaleY = press }.defaultMinSize(minHeight = 30.dp).clip(RoundedCornerShape(15.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null) { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = fg,
            fontSize = 11.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1,
        )
    }
}

/** Small state pill at the top-right of pro cards (secondaryContainer family). */
@Composable
fun ProStatePill(text: String) {
    val pillColor by animateColorAsState(MaterialTheme.colorScheme.secondaryContainer, animationSpec = ThymeMotionTokens.slowEffectsSpring<Color>(), label = "proStatePillColor")
    Text(
        text, color = MaterialTheme.colorScheme.onSecondaryContainer,
        fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.animateContentSize(animationSpec = ThymeMotionTokens.noBounceSpatialSpring<IntSize>()).clip(RoundedCornerShape(999.dp)).background(pillColor).padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** Small readout line at the bottom of a pro card. */
@Composable
fun ProReadout(text: String, serifNum: Boolean = false) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 10.5.sp, lineHeight = 15.sp,
        style = if (serifNum) TextStyle().tabularNums() else TextStyle(),
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 7.dp),
    )
}
