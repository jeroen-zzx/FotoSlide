package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import io.github.jeroenzzx.fotoslide.R

/** The FOLD SYSTEM, version 2: smoked frosted glass, muted champagne bronze and flat matte black. */
object Fold {
    val Obsidian = Color(0xFF0A0A0C)
    val Charcoal = Color(0xFF16171B)
    val Glass = Color(0xFF1E2025)

    /** The metal, for at most a tenth of a screen. [Champagne] is where it catches light, [Espresso] where it does not. */
    val Bronze = Color(0xFFA87D4B)
    val Champagne = Color(0xFFC9A87C)
    val Espresso = Color(0xFF5E462E)
    val Sand = Color(0xFFE2DFD9)
    val Smoke = Color(0xFF4A4C52)
    val Rim = Color(0x21F4E6D8)
    val Lit = Color(0x14F4E6D8)

    /** Smoke is too dark to read on glass, so text that matters less is thinned sand. */
    val Quiet = Color(0xFFA9A7A3)

    /** Sand is just too dark on the light end of the bronze plate. */
    val OnPlate = Color(0xFFF6F1E9)
    val Radius = 5.dp
    val Corner = RoundedCornerShape(Radius)
}

private val Colours = darkColorScheme(
    primary = Fold.Champagne, onPrimary = Fold.Obsidian,
    primaryContainer = Fold.Espresso, onPrimaryContainer = Fold.Sand,
    secondary = Fold.Champagne, onSecondary = Fold.Obsidian,
    secondaryContainer = Fold.Glass, onSecondaryContainer = Fold.Sand,
    background = Fold.Obsidian, onBackground = Fold.Sand,
    surface = Fold.Obsidian, onSurface = Fold.Sand,
    surfaceVariant = Fold.Charcoal, onSurfaceVariant = Fold.Quiet,
    surfaceContainerLowest = Fold.Obsidian, surfaceContainerLow = Fold.Charcoal,
    surfaceContainer = Fold.Glass, surfaceContainerHigh = Fold.Glass, surfaceContainerHighest = Fold.Glass,
    inverseSurface = Fold.Glass, inverseOnSurface = Fold.Sand, inversePrimary = Fold.Champagne,
    outline = Fold.Smoke, outlineVariant = Fold.Rim,
    error = Color(0xFFE58A7B), onError = Fold.Obsidian,
)

/** Outfit, a free face close to the Satoshi of the design, whose licence does not allow a public repository. */
@OptIn(ExperimentalTextApi::class)
private val Face = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium).map {
        Font(R.font.outfit, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

private fun type(size: Int, medium: Boolean = false) = TextStyle(
    fontFamily = Face, fontFeatureSettings = "tnum",
    fontSize = size.sp, lineHeight = (size * 1.35f).sp,
    fontWeight = if (medium) FontWeight.Medium else FontWeight.Normal,
)

private val Type = Typography(
    headlineSmall = type(20, true), headlineMedium = type(24, true), titleLarge = type(19, true),
    titleMedium = type(16, true), bodyLarge = type(16), bodyMedium = type(14), bodySmall = type(13),
    labelLarge = type(15, true), labelMedium = type(13), labelSmall = type(12),
)

@Composable
fun FoldTheme(content: @Composable () -> Unit) = MaterialTheme(
    Colours, Shapes(Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner), Type,
) {
    CompositionLocalProvider(LocalLight provides rememberLight()) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = Fold.Rim)

/** Level 1, the one thing to do: at most one on a screen. A plate that runs from espresso to bronze. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Box(
    modifier.heightIn(min = 52.dp).then(if (enabled) Modifier.plate() else Modifier.slot(Fold.Radius))
        .clip(Fold.Corner).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
    Alignment.Center,
) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
        color = if (enabled) Fold.OnPlate else Fold.Quiet,
    )
}

/** Level 2: dark glass with a thin lit rim, bronze only when it has the focus. The rim is red when it takes something away. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val red = MaterialTheme.colorScheme.error
    val touch = remember { MutableInteractionSource() }
    val focused by touch.collectIsFocusedAsState()
    val rim = if (focused) Fold.Bronze else if (danger) red.copy(alpha = if (enabled) 0.6f else 0.2f) else null
    Box(
        modifier.heightIn(min = 48.dp).glass().background(Fold.Lit, Fold.Corner)
            .then(if (rim != null) Modifier.border(1.dp, rim, Fold.Corner) else Modifier).clip(Fold.Corner)
            .clickable(touch, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        Alignment.Center,
    ) {
        Text(
            text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
            color = if (!enabled) Fold.Quiet else if (danger) red else Fold.Sand,
        )
    }
}

/** Level 3: nothing but the words. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) = TextButton(
    onClick, modifier.heightIn(min = 48.dp), enabled, shape = Fold.Corner, contentPadding = PaddingValues(horizontal = 12.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = if (danger) MaterialTheme.colorScheme.error else Fold.Sand),
) { Text(text, textAlign = TextAlign.Center) }

/** A slot in the glass with a turned pin. Switched on, the pin slides over and leaves bronze behind it. */
@Composable
fun Toggle(on: Boolean) {
    val shift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 500f), label = "toggle")
    Box(Modifier.size(54.dp, 28.dp).slot(14.dp) { shift.coerceIn(0f, 1f) }) {
        Box(
            Modifier.offset { IntOffset((2.dp + 26.dp * shift).roundToPx(), 2.dp.roundToPx()) }.size(24.dp)
                .turned { shift.coerceIn(0f, 1f) },
        )
    }
}

@Composable
fun ToggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(16.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f))
    Toggle(on)
}

/** One of a loose group: dark glass, with a bronze rim when [chosen]. */
@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 48.dp).glass(bronzeRim = chosen).background(Fold.Lit, Fold.Corner).clip(Fold.Corner)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 18.dp),
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (chosen) Fold.Champagne else Fold.Sand) }

/** A thin groove filled with bronze as far as [part], from 0 to 1. */
@Composable
fun Gauge(part: Float, modifier: Modifier = Modifier, height: Dp = 6.dp) = Box(modifier.fillMaxWidth().height(height).slot(height / 2)) {
    if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceAtMost(1f)).height(height).bronze(corner = height / 2))
}

/** The dot that marks what is chosen. */
@Composable
fun Dot(on: Boolean) = Box(Modifier.size(6.dp).background(if (on) Fold.Champagne else Color.Transparent, CircleShape))

/** One of the app's main places. [spoken] says more than the title where that helps, such as how much is waiting. */
class Tab(val title: Int, val icon: Int, val spoken: String, val badge: Int = 0)

class Nav(val tabs: List<Tab>, val chosen: Int, val onTab: (Int) -> Unit)

/** [wide] as on an unfolded phone. [room] is what a screen keeps free at the bottom for the dock and the system's own bar. */
class Place(val wide: Boolean, val room: Dp)

val LocalPlace = compositionLocalOf { Place(false, 0.dp) }

/** Real frosting: what scrolls past below shows through, blurred. */
private val DockGlass = HazeBlurStyle {
    blurRadius(28.dp)
    noiseFactor(0.08f)
    backgroundColor(Fold.Obsidian)
}

@Composable
private fun Dock(nav: Nav, behind: HazeState, modifier: Modifier) = Row(
    modifier.clip(Fold.Corner).hazeBlur(HazeInput.Sources(behind), DockGlass).glass(clear = 0.8f, bronzeRim = true)
        .padding(horizontal = 6.dp),
) {
    nav.tabs.forEachIndexed { index, tab ->
        val chosen = index == nav.chosen
        Column(
            Modifier.selectable(chosen, role = Role.Tab) { nav.onTab(index) }.size(56.dp, 54.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            TabIcon(tab, chosen, tab.spoken)
            Box(Modifier.padding(top = 6.dp).size(22.dp, 2.dp).background(if (chosen) Fold.Champagne else Color.Transparent))
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, chosen: Boolean, spoken: String?) = BadgedBox({
    if (tab.badge > 0) Badge(Modifier.offset(7.dp, (-3).dp), containerColor = Fold.Champagne, contentColor = Fold.Obsidian) { Text("${tab.badge}") }
}) { Icon(painterResource(tab.icon), spoken, Modifier.size(22.dp), if (chosen) Fold.Champagne else Fold.Sand) }

@Composable
private fun ColumnScope.Menu(nav: Nav) {
    Text(stringResource(R.string.app_name), Modifier.padding(20.dp, 24.dp), style = MaterialTheme.typography.headlineMedium)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        nav.tabs.forEachIndexed { index, tab ->
            val chosen = index == nav.chosen
            Row(
                Modifier.fillMaxWidth().clip(Fold.Corner).background(if (chosen) Fold.Lit else Color.Transparent)
                    .selectable(chosen, role = Role.Tab) { nav.onTab(index) }.heightIn(min = 50.dp).padding(horizontal = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Dot(chosen)
                TabIcon(tab, chosen, null)
                Text(stringResource(tab.title), color = if (chosen) Fold.Champagne else Fold.Sand)
            }
        }
    }
}

/** The upright bar that holds everything, fixed with a screw at both ends. */
@Composable
private fun Anchor() = Box(Modifier.width(14.dp).fillMaxHeight().bronze(upright = true)) {
    listOf(Alignment.TopCenter, Alignment.BottomCenter).forEach { end ->
        Box(
            Modifier.align(end).padding(vertical = 10.dp).size(10.dp).turned().drawBehind {
                rotate(38f) {
                    drawLine(Color(0xCC1E150C), Offset(size.width * 0.2f, center.y), Offset(size.width * 0.8f, center.y), 1.6.dp.toPx())
                }
            },
        )
    }
}

/**
 * Bronze anchor, navigation and [content]. Unfolded there is a column on the left, with [side] or else the menu, and
 * the dock under it. On the cover screen there is one column. The dock floats over that, except on a screen that has a
 * [side]: such a screen fills all there is, so it ends above the dock. Without [nav] only the anchor stays.
 */
@Composable
fun Shell(nav: Nav?, side: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Fold.Obsidian)) {
        val behind = rememberHazeState()
        val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                Anchor()
                Row(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                    if (nav != null) {
                        Column(Modifier.width(264.dp).fillMaxHeight().glass(0.dp)) {
                            if (side != null) side() else Menu(nav)
                            Dock(nav, behind, Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(vertical = 12.dp))
                        }
                    }
                    Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalPlace provides Place(true, system), content) }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                Box(Modifier.fillMaxWidth().height(8.dp).bronze())
                val floating = nav != null && side == null
                Box(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxSize().then(if (floating) Modifier.hazeSource(behind) else Modifier)) {
                        CompositionLocalProvider(LocalPlace provides Place(false, if (floating) system + 74.dp else if (nav == null) system else 0.dp), content)
                    }
                    if (floating) Dock(nav, behind, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp))
                }
                if (nav != null && !floating) {
                    Dock(nav, behind, Modifier.align(Alignment.CenterHorizontally).navigationBarsPadding().padding(vertical = 8.dp))
                }
            }
        }
    }

/** The top of a screen: on the cover screen a strip of glass under the bronze, unfolded just the row. */
@Composable
fun Strip(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (LocalPlace.current.wide) Modifier else Modifier.glass(0.dp)).heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, content = content,
)
