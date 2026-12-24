package app.thyme108.compose.ui.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.thyme108.compose.bridge.CameraState

/**
 * Phase 3 top bar: exactly three equal-width standard icon buttons (flash / metering / menu).
 * Whole strip follows the four-way preview rotation with the slow expressive spatial spring.
 */
@Composable
fun CameraTopBar(
    state: CameraState,
    onFlash: () -> Unit,
    onMeter: () -> Unit,
    onMenu: () -> Unit,
    unit: Dp,
    modifier: Modifier = Modifier,
) {
    val animatedDeg = rememberShortestRotation(state.rotation)
    Row(modifier = modifier.fillMaxWidth()) {
        TopIconButton("闪光灯 · ${flashLabel(state.flashMode)}", onFlash, Modifier.weight(1f).fillMaxHeight(), animatedDeg) { FlashGlyph(state.flashMode) }
        TopIconButton("测光 · ${meterLabel(state.metering)}", onMeter, Modifier.weight(1f).fillMaxHeight(), animatedDeg) { MeterGlyph(state.metering) }
        TopIconButton("展开二级菜单", onMenu, Modifier.weight(1f).fillMaxHeight(), animatedDeg) { MenuGlyph() }
    }
}

@Composable
private fun TopIconButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    animatedDeg: Float = 0f,
    glyph: @Composable () -> Unit,
) {
    // No default Material ripple on the full third-width hit target: clipping that rectangle to
    // CircleShape produced a large translucent black capsule behind the glyph while held.
    // Keep the 48u-tall third-width hit target intact, only remove the visual indication.
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .graphicsLayer { rotationZ = animatedDeg }
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { glyph() }
}

@Composable
private fun FlashGlyph(mode: Int) {
    // v0.5.6: four distinct official Material glyphs, one per numeric flashMode:
    // 0=off (muted), 1=auto (flash+auto), 2=single (filled bolt), 3=torch (filled torch).
    val icon = when (mode and 3) {
        0 -> Icons.Outlined.FlashOff
        1 -> Icons.Outlined.FlashAuto
        2 -> Icons.Filled.FlashOn
        else -> Icons.Filled.FlashlightOn
    }
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = if ((mode and 3) == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
private fun MeterGlyph(mode: Int) {
    val c = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        val w = size.width; val h = size.height
        val r = w * if (mode == 0) .32f else if (mode == 1) .26f else .13f
        drawCircle(c, r, center = androidx.compose.ui.geometry.Offset(w / 2, h / 2), style = Stroke(2.dp.toPx()))
        if (mode == 1) drawCircle(c, r * .45f)
        if (mode == 2) drawCircle(c)
        if (mode == 0) drawCircle(c, r * .28f)
    }
}

@Composable
private fun MenuGlyph() {
    val c = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.size(24.dp)) {
        val w = size.width; val h = size.height
        listOf(.30f, .50f, .70f).forEach { y -> drawLine(c, androidx.compose.ui.geometry.Offset(w * .18f, h * y), androidx.compose.ui.geometry.Offset(w * .82f, h * y), 2.2.dp.toPx(), StrokeCap.Round) }
    }
}
