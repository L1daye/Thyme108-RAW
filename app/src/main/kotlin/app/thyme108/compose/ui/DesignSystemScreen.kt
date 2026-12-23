package app.thyme108.compose.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.thyme108.compose.ui.theme.ThymePalette
import app.thyme108.compose.ui.theme.ThymePalettes
import app.thyme108.compose.ui.theme.ThymeTheme
import app.thyme108.compose.ui.theme.tabularNums

/**
 * Thyme108 Compose — Phase 1 Material 3 Expressive design-system validation screen.
 *
 * It exists to prove that the theme layer and the Material 3 Expressive APIs compile and run:
 * Thyme108 serif title, six palette switcher cards, a SingleChoiceSegmentedButtonRow, a Switch,
 * LoadingIndicator / ContainedLoadingIndicator, and the centred tabular-numeral footer.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesignSystemScreen() {
    var paletteIndex by rememberSaveable { mutableIntStateOf(ThymePalettes.lastIndex) }
    var densityIndex by rememberSaveable { mutableIntStateOf(1) }
    var motionSwitch by rememberSaveable { mutableStateOf(true) }

    ThymeTheme(palette = ThymePalettes[paletteIndex]) {
        Surface(
            modifier = Modifier.fillMaxSize().lockViewport(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
            ) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "THYME108 · DESIGN SYSTEM",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 2.sp,
                )
                Text(
                    text = "Thyme108",
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Jetpack Compose · Material 3 Expressive 设计系统验证屏",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(18.dp))
                SectionLabel("配色 / PALETTE — ${ThymePalettes[paletteIndex].label}")
                Spacer(Modifier.height(8.dp))
                ThymePalettes.chunked(3).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { palette ->
                            PaletteCard(
                                palette = palette,
                                selected = palette.id == ThymePalettes[paletteIndex].id,
                                onClick = { paletteIndex = ThymePalettes.indexOf(palette) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                SectionLabel("EXPRESSIVE 控件 / CONTROLS")
                Spacer(Modifier.height(8.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val labels = listOf("快", "标准", "慢")
                    labels.forEachIndexed { index, label ->
                        SegmentedButton(
                            selected = densityIndex == index,
                            onClick = { densityIndex = index },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = labels.size),
                            label = { Text(label) },
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("MotionScheme.expressive()", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "slow spatial / effects spring tokens · 开屏动画独立不套用",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = motionSwitch, onCheckedChange = { motionSwitch = it })
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(modifier = Modifier.size(32.dp))
                    ContainedLoadingIndicator(modifier = Modifier.size(40.dp))
                    Text(
                        "LoadingIndicator / ContainedLoadingIndicator",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(Modifier.weight(1f))

                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "Thyme108 · @L1daye",
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "v0.1.0-compose",
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        letterSpacing = 1.5.sp,
    )
}

@Composable
private fun PaletteCard(
    palette: ThymePalette,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(56.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(palette.seed),
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(palette.label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(palette.id, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Disables pinch zoom and outer scrolling for the root: multi-pointer changes are consumed
 * and any parent scroll request is absorbed. The screen has no scrollable containers.
 */
private fun Modifier.lockViewport(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.count { it.pressed } > 1) {
                    event.changes.forEach { it.consume() }
                }
            }
        }
    }
    .nestedScroll(object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset = available
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    })

@Preview(showBackground = true, name = "Thyme108 Design System — light preview")
@Composable
private fun DesignSystemScreenPreview() {
    DesignSystemScreen()
}
