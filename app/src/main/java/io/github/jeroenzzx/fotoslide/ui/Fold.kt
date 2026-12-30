package io.github.jeroenzzx.fotoslide.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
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

/** The FOLD SYSTEM, version 3.3: bronze that catches the light, frosted glass that lets it through, and flat black. */
object Fold {
    val Obsidian = Color(0xFF0A0A0C)
    val Charcoal = Color(0xFF16171B)
    val Glass = Color(0xFF1E2025)

    /** Flat stand-ins for the metal, for what is too small to be lit. The metal itself is drawn in Materials.kt. */
    val Bronze = Color(0xFFB5805F)
    val Champagne = Color(0xFFE3AE8E)
    val Espresso = Color(0xFF4F3226)
    val Sand = Color(0xFFE2DFD9)
    val Smoke = Color(0xFF4B4C52)
    val Rim = Color(0x17E2DFD9)

    /** Smoke is too dark to read on glass, so text that matters less is thinned sand. */
    val Quiet = Color(0xFFA9A7A3)

    val Radius = 5.dp
    val Corner = RoundedCornerShape(Radius)
}

/** Material writes and draws icons in its primary colour, so that is sand: bronze is never for words. */
private val Colours = darkColorScheme(
    primary = Fold.Sand, onPrimary = Fold.Obsidian,
    primaryContainer = Fold.Espresso, onPrimaryContainer = Fold.Sand,
    secondary = Fold.Sand, onSecondary = Fold.Obsidian,
    secondaryContainer = Fold.Glass, onSecondaryContainer = Fold.Sand,
    background = Fold.Obsidian, onBackground = Fold.Sand,
    surface = Fold.Obsidian, onSurface = Fold.Sand,
    surfaceVariant = Fold.Charcoal, onSurfaceVariant = Fold.Quiet,
    surfaceContainerLowest = Fold.Obsidian, surfaceContainerLow = Fold.Charcoal,
    surfaceContainer = Fold.Glass, surfaceContainerHigh = Fold.Glass, surfaceContainerHighest = Fold.Glass,
    inverseSurface = Fold.Glass, inverseOnSurface = Fold.Sand, inversePrimary = Fold.Sand,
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
    headlineSmall = type(24, true), headlineMedium = type(24, true), titleLarge = type(24, true),
    titleMedium = type(16, true), bodyLarge = type(16), bodyMedium = type(14), bodySmall = type(13),
    labelLarge = type(16, true), labelMedium = type(13), labelSmall = type(13),
)

@Composable
fun FoldTheme(content: @Composable () -> Unit) = MaterialTheme(
    Colours, Shapes(Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner, Fold.Corner), Type,
) {
    val looks = rememberLooks()
    CompositionLocalProvider(LocalLooks provides looks, LocalLight provides rememberLight(looks)) {
        Surface(Modifier.fillMaxSize(), content = content)
    }
}

/** Says why the light keeps still, if it does. */
@Composable
fun LightNote(modifier: Modifier = Modifier) {
    val why = LocalLight.current.because ?: return
    val text = when (why) {
        Still.SAVING_POWER -> R.string.light_power
        Still.ANIMATIONS_OFF -> R.string.light_animations
        Still.NO_SENSOR -> R.string.light_sensor
    }
    Text(stringResource(text), modifier, style = MaterialTheme.typography.bodySmall, color = Fold.Quiet)
}

@Composable
fun Hairline() = HorizontalDivider(thickness = 1.dp, color = Fold.Rim)

/** Shows where a keyboard is: a thin line [gap] outside of what has the focus, or inside it when that is negative. */
fun Modifier.focusLine(gap: Dp = 3.dp): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    onFocusChanged { focused = it.isFocused }.drawWithContent {
        drawContent()
        if (focused) {
            val line = 1.5.dp.toPx()
            val out = gap.toPx() + if (gap > 0.dp) line / 2 else 0f
            drawRoundRect(
                Fold.Champagne, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                CornerRadius((Fold.Radius.toPx() + out).coerceAtLeast(0f)), Stroke(line),
            )
        }
    }
}

/** The focus line for what reaches the edge of its panel. */
val INSIDE = (-3).dp

/** Lets the phone tick when something is switched. */
@Composable
fun ticking(onChange: (Boolean) -> Unit): (Boolean) -> Unit {
    val haptics = LocalHapticFeedback.current
    return {
        haptics.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
        onChange(it)
    }
}

/** A text field lights up in the colour of the focus line. */
@Composable
fun fieldColours() = OutlinedTextFieldDefaults.colors(focusedBorderColor = Fold.Champagne)

/** An icon to tap, with the focus line. */
@Composable
fun IconButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) =
    androidx.compose.material3.IconButton(onClick, Modifier.focusLine(INSIDE).size(48.dp), enabled, content = content)

/** Level 1, the one thing to do: at most one on a screen. Dark bronze that catches light along its upper edge. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) = Box(
    modifier.focusLine().heightIn(min = 52.dp).then(if (enabled) Modifier.plate() else Modifier.slot(Fold.Radius))
        .clip(Fold.Corner).clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp),
    Alignment.Center,
) {
    Text(
        text, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
        color = if (enabled) Fold.Sand else Fold.Quiet,
    )
}

/** Level 2: a small sheet of glass, so never on a panel. The rim is red when it takes something away. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val red = MaterialTheme.colorScheme.error
    Box(
        modifier.focusLine().heightIn(min = 48.dp).glass()
            .then(if (danger) Modifier.border(1.dp, red.copy(alpha = if (enabled) 0.6f else 0.2f), Fold.Corner) else Modifier).clip(Fold.Corner)
            .clickable(enabled, role = Role.Button, onClick = onClick)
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
    onClick, modifier.focusLine(INSIDE).heightIn(min = 48.dp), enabled, shape = Fold.Corner, contentPadding = PaddingValues(horizontal = 12.dp),
    colors = ButtonDefaults.textButtonColors(contentColor = if (danger) MaterialTheme.colorScheme.error else Fold.Sand),
) { Text(text, textAlign = TextAlign.Center) }

/** A slot in the glass with a satin pin. Switched on, the pin slides over and turns from graphite to bronze. */
@Composable
fun Toggle(on: Boolean) {
    val shift by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = 0.75f, stiffness = 500f), label = "toggle")
    Box(Modifier.size(54.dp, 28.dp).slot(14.dp) { shift.coerceIn(0f, 1f) }) {
        Box(
            Modifier.offset { IntOffset((2.dp + 26.dp * shift).roundToPx(), 2.dp.roundToPx()) }.size(24.dp)
                .pin(12.dp) { shift.coerceIn(0f, 1f) },
        )
    }
}

@Composable
fun ToggleRow(title: String, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().focusLine(INSIDE).toggleable(on, role = Role.Switch, onValueChange = ticking(onChange)).padding(16.dp),
    Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
) {
    Text(title, Modifier.weight(1f))
    Toggle(on)
}

/** One of a loose group: dark glass, with a bronze rim when [chosen]. */
@Composable
fun Chip(text: String, chosen: Boolean, onClick: () -> Unit) = Box(
    Modifier.focusLine().heightIn(min = 48.dp).glass(bronzeRim = chosen).clip(Fold.Corner)
        .selectable(chosen, role = Role.RadioButton, onClick = onClick).padding(horizontal = 18.dp),
    Alignment.Center,
) { Text(text, style = MaterialTheme.typography.labelLarge, color = if (chosen) Fold.Sand else Fold.Quiet) }

/** A thin grey rail, bronze as far as [part], from 0 to 1. */
@Composable
fun Gauge(part: Float, modifier: Modifier = Modifier, height: Dp = 6.dp) = Box(modifier.fillMaxWidth().height(height).background(Fold.Smoke, RoundedCornerShape(height / 2))) {
    if (part > 0f) Box(Modifier.fillMaxWidth(part.coerceAtMost(1f)).height(height).bronze(corner = height / 2))
}

/** One of the app's main places. [spoken] says more than the title where that helps, such as how much is waiting. */
/** The menu beside a page on the unfolded screen, the same in all apps: five keys of 48 dp fit under it. */
private val SIDE = 264.dp

class Tab(val title: Int, val icon: Int, val spoken: String, val badge: Int = 0)

class Nav(val tabs: List<Tab>, val chosen: Int, val onTab: (Int) -> Unit)

/** [wide] as on an unfolded phone. [room] is what a screen keeps free at the bottom for the dock and the system's own bar. */
class Place(val wide: Boolean, val room: Dp)

val LocalPlace = compositionLocalOf { Place(false, 0.dp) }

private val WIDE = 600.dp

/** What [Place.wide] will be, for what is decided outside of the [Shell]. */
@Composable
fun isWide(): Boolean = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() } >= WIDE

/** Real frosting: what scrolls past below shows through, blurred. */
private val DockGlass = HazeBlurStyle {
    blurRadius(28.dp)
    noiseFactor(0.08f)
    backgroundColor(Fold.Obsidian)
}

@Composable
private fun Dock(nav: Nav, behind: HazeState, modifier: Modifier) = Row(
    modifier.clip(Fold.Corner).hazeBlur(HazeInput.Sources(behind), DockGlass).glass(clear = 0.8f)
        .padding(horizontal = 5.dp),
    Arrangement.SpaceBetween,
) {
    nav.tabs.forEachIndexed { index, tab ->
        val chosen = index == nav.chosen
        Column(
            Modifier.focusLine(INSIDE).selectable(chosen, role = Role.Tab) { nav.onTab(index) }.size(if (nav.tabs.size > 4) 48.dp else 56.dp, 54.dp),
            Arrangement.Center, Alignment.CenterHorizontally,
        ) {
            TabIcon(tab, chosen, tab.spoken)
            Box(Modifier.padding(top = 8.dp).size(20.dp, 2.dp).then(if (chosen) Modifier.bronze(corner = 1.dp) else Modifier))
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, chosen: Boolean, spoken: String?) = BadgedBox({
    if (tab.badge > 0) Badge(Modifier.offset(7.dp, (-3).dp), containerColor = Fold.Sand, contentColor = Fold.Obsidian) { Text("${tab.badge}") }
}) { Icon(painterResource(tab.icon), spoken, tint = if (chosen) Fold.Sand else Fold.Quiet) }

/** Marks the row of a list that is chosen. */
@Composable
fun Check(on: Boolean) = Box(Modifier.size(20.dp)) { if (on) Icon(painterResource(R.drawable.ic_check), null, tint = Fold.Sand) }

/** The bronze line next to what is chosen. */
@Composable
private fun Mark(on: Boolean) = Box(Modifier.size(2.dp, 20.dp).then(if (on) Modifier.bronze(upright = true, corner = 1.dp) else Modifier))

@Composable
private fun ColumnScope.Menu(nav: Nav) {
    Text(stringResource(R.string.app_name), Modifier.padding(20.dp, 24.dp), style = MaterialTheme.typography.headlineMedium)
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        nav.tabs.forEachIndexed { index, tab ->
            val chosen = index == nav.chosen
            Row(
                Modifier.fillMaxWidth().clip(Fold.Corner).focusLine(INSIDE)
                    .selectable(chosen, role = Role.Tab) { nav.onTab(index) }.heightIn(min = 50.dp).padding(horizontal = 8.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Mark(chosen)
                TabIcon(tab, chosen, null)
                Text(stringResource(tab.title), color = if (chosen) Fold.Sand else Fold.Quiet)
            }
        }
    }
}

/**
 * Navigation and [content], over the bronze line. The dock always holds the pages of the app. [side] goes deeper into the
 * page that is open, such as the albums to sort into. Unfolded, a page with a [side] shows it on the left with the dock
 * under it; on a page without one the pages are written out there and the dock would say the same, so it stays away. On
 * the cover screen there is one column. The dock floats over that, except on a screen that has a [side]: such a screen
 * fills all there is, so it ends above the dock. Without [nav] there is only [content].
 */
@Composable
fun Shell(nav: Nav?, side: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable () -> Unit) =
    BoxWithConstraints(Modifier.fillMaxSize().background(Fold.Obsidian)) {
        // Kept as a picture of its own: else it would be worked out again for every step of a photo moving above it.
        Box(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.backdrop())
        val behind = rememberHazeState()
        val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
        val system = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        if (maxWidth >= WIDE) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
                if (nav != null) {
                    Column(
                        Modifier.width(SIDE).fillMaxHeight().navigationBarsPadding().padding(start = 14.dp, top = 14.dp, bottom = 14.dp),
                        Arrangement.spacedBy(12.dp),
                    ) {
                        // Two sheets of glass beside each other, never one on the other.
                        Column(Modifier.weight(1f).fillMaxWidth().glass()) { if (side != null) side() else Menu(nav) }
                        if (side != null) Dock(nav, behind, Modifier.fillMaxWidth())
                    }
                }
                Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalPlace provides Place(true, system), content) }
            }
        } else {
            Column(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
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

/** The top of a screen: on the cover screen a strip of glass, unfolded just the row. */
@Composable
fun Strip(content: @Composable RowScope.() -> Unit) = Row(
    Modifier.fillMaxWidth().then(if (LocalPlace.current.wide) Modifier else Modifier.glass(0.dp)).heightIn(min = 60.dp).padding(horizontal = 4.dp, vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically, content = content,
)
