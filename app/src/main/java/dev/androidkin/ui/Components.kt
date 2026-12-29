package dev.androidkin.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

internal val ink = Color(0xff101317)
internal val panel = Color(0xff1b2026)
internal val line = Color(0xff30363e)
internal val mint = Color(0xff85efcc)
internal val paper = Color(0xfff4f7fa)
internal val muted = Color(0xffb5bec9)
internal val edge = RoundedCornerShape(8.dp)
internal val destinations = listOf("Browse", "Queue", "Folders", "About")
internal val catalogType =
    Typography(
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 28.sp,
                lineHeight = 32.sp,
                letterSpacing = (-1).sp,
            ),
        titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 28.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 20.sp),
        labelLarge =
            TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
        labelSmall =
            TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 16.sp),
    )

internal fun Modifier.consoleControl(enabled: Boolean = true, onClick: () -> Unit): Modifier =
    composed {
        val source = remember { MutableInteractionSource() }
        val focused by source.collectIsFocusedAsState()
        val pressed by source.collectIsPressedAsState()
        val scale = animateFloatAsState(if (pressed) .98f else 1f, tween(90), label = "Press")
        this.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(edge)
            .consoleFocusRing(focused)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
    }

private fun Modifier.consoleFocusRing(focused: Boolean): Modifier =
    if (!focused) this else drawWithContent {
        drawContent()
        val inset = 1.5.dp.toPx()
        val radius = CornerRadius(8.dp.toPx() - inset)
        val bounds = androidx.compose.ui.geometry.Size(size.width - 2 * inset, size.height - 2 * inset)
        drawRoundRect(ink, Offset(inset, inset), bounds, radius, style = Stroke(7.dp.toPx()))
        drawRoundRect(mint, Offset(inset, inset), bounds, radius, style = Stroke(3.dp.toPx()))
    }

@Composable
internal fun KinButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    Box(
        modifier
            .semantics { text = AnnotatedString(label) }
            .consoleControl(enabled, onClick)
            .background(if (primary && enabled) mint else panel)
            .border(1.dp, if (primary && enabled) mint else line, edge)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            modifier = Modifier.clearAndSetSemantics {},
            color =
                when {
                    !enabled -> muted.copy(alpha = .55f)
                    primary -> ink
                    else -> paper
                },
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Keep the catalog proportions of the 1280-wide design on landscape handhelds.
 * Narrow windows use the compact layout and the system text scale always applies.
 */
@Composable
internal fun StorefrontColumn(browsing: Boolean, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val scale = if (browsing && maxWidth >= 960.dp && maxHeight >= 540.dp) {
            maxWidth.value / 1280f
        } else 1f
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            Column(Modifier.fillMaxSize(), content = content)
        }
    }
}

@Composable
internal fun ConsoleNavigation(
    active: String,
    onSearch: (() -> Unit)? = null,
    onFocusChange: (Boolean) -> Unit = {},
    navigate: (String) -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(ink).onFocusChanged { onFocusChange(it.hasFocus) }.focusGroup()
    ) {
        val fontScale = LocalDensity.current.fontScale
        val wide = maxWidth >= 960.dp && maxHeight >= 540.dp
        val showName = maxWidth >= 780.dp * fontScale
        val showSearchLabel = maxWidth >= 760.dp * fontScale
        val height = if (wide) (maxWidth * (81f / 1280)).coerceAtMost(81.dp) else 48.dp
        val tabSpacing = if (wide) 16.dp else 8.dp
        val tabSize = if (wide) 20.sp else 16.sp
        Row(
            Modifier.fillMaxWidth().heightIn(min = height)
                .padding(horizontal = wallMargin(maxWidth.value)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showName) {
                val wordmark = TextStyle(
                    fontSize = if (wide) 26.sp else 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.4).sp,
                )
                Text("Android", color = paper, style = wordmark)
                Text("Kin", color = mint, style = wordmark)
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val availableWidth = maxWidth
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).widthIn(min = availableWidth),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShoulderLabel("L1", wide)
                    for (tab in destinations) {
                        val current = tab == active
                        Box(
                            Modifier.semantics { selected = current }
                                .consoleControl { navigate(tab) }
                                .padding(horizontal = tabSpacing)
                                .heightIn(min = height)
                                .drawWithContent {
                                    drawContent()
                                    if (current) {
                                        val stroke = 3.dp.toPx()
                                        drawRect(mint, Offset(0f, size.height - stroke),
                                            androidx.compose.ui.geometry.Size(size.width, stroke))
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                tab,
                                color = if (current) mint else navMuted,
                                style = TextStyle(
                                    fontSize = tabSize,
                                    fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                ),
                                maxLines = 1,
                            )
                        }
                    }
                    ShoulderLabel("R1", wide)
                }
            }
            if (onSearch != null) {
                Row(
                    Modifier.semantics { contentDescription = "Search" }
                        .consoleControl(onClick = onSearch)
                        .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Canvas(Modifier.size(23.dp)) {
                        val u = size.width / 24f
                        drawCircle(paper, 7f * u, Offset(10f * u, 10f * u), style = Stroke(2f * u))
                        drawLine(paper, Offset(15f * u, 15f * u), Offset(22f * u, 22f * u), 2f * u)
                    }
                    if (showSearchLabel) {
                        Spacer(Modifier.width(10.dp))
                        Text("Search", color = paper, style = TextStyle(fontSize = 18.sp))
                    }
                }
            }
        }
    }
    HorizontalDivider(color = Color(0xff292e34))
}

internal val navMuted = Color(0xffaeb5c0)

internal fun wallMargin(width: Float) =
    if (width >= 960f) (width * (42f / 1280)).dp else coverWallGutter(width).dp

@Composable
private fun ShoulderLabel(text: String, wide: Boolean) {
    Text(
        text,
        modifier = Modifier.padding(horizontal = if (wide) 16.dp else 4.dp)
            .border(1.dp, Color(0xff9ca4ad), RoundedCornerShape(6.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        color = paper,
        style = TextStyle(fontSize = if (wide) 15.sp else 12.sp, fontWeight = FontWeight.SemiBold),
    )
}

@Composable
internal fun ScreenTitle(title: String, modifier: Modifier = Modifier) {
    Text(title, modifier, style = MaterialTheme.typography.headlineSmall, color = paper)
}

@Composable
internal fun Meta(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        color = muted,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun EmptyPanel(title: String, detail: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(panel, edge).padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.size(3.dp, 38.dp).background(mint))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, color = muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun ConsoleDialog(
    title: String,
    dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = dismiss) {
        Column(
            Modifier.fillMaxWidth()
                .clip(edge)
                .background(panel)
                .border(1.dp, line, edge)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            HorizontalDivider(color = line)
            content()
        }
    }
}

@Composable
internal fun FolderNameField(name: String, update: (String) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Text("Folder name", style = MaterialTheme.typography.labelLarge)
    BasicTextField(
        name,
        update,
        Modifier.fillMaxWidth()
            .semantics { contentDescription = "Folder name" }
            .background(ink, edge)
            .border(1.dp, line, edge)
            .consoleFocusRing(focused)
            .padding(12.dp),
        interactionSource = source,
        singleLine = true,
        cursorBrush = SolidColor(mint),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = paper),
    )
}

@Composable
fun Choices(title: String, options: List<String>, dismiss: () -> Unit, pick: (Int) -> Unit) {
    ConsoleDialog(title, dismiss) {
        val first = remember { FocusRequester() }
        val mode = LocalInputModeManager.current
        var initialFocusPending by remember { mutableStateOf(true) }
        LazyColumn(
            Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(options) { index, text ->
                KinButton(
                    text,
                    { pick(index) },
                    Modifier.fillMaxWidth()
                        .then(if (index == 0) Modifier.focusRequester(first) else Modifier),
                )
                if (index == 0 && initialFocusPending)
                    LaunchedEffect(Unit) {
                        initialFocusPending = false
                        if (mode.inputMode == InputMode.Keyboard) first.requestFocus()
                    }
            }
        }
        KinButton("Close", dismiss)
    }
}

@Composable
fun Message(text: String, retry: () -> Unit, browser: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        EmptyPanel("Catalog unavailable", text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KinButton("Retry", retry, primary = true)
            if (browser != null) KinButton("Open catalog session", browser)
        }
    }
}
