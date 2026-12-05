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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.androidkin.R

internal val ink = Color(0xff101617)
internal val panel = Color(0xff1a2324)
internal val line = Color(0xff394647)
internal val mint = Color(0xff99e4be)
internal val paper = Color(0xffeff2e9)
internal val muted = Color(0xffb0bfba)
internal val edge = RoundedCornerShape(5.dp)
internal val destinations = listOf("Browse", "Queue", "Folders", "About")
internal val catalogType =
    Typography(
        headlineSmall =
            TextStyle(
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Black,
                fontSize = 29.sp,
                lineHeight = 32.sp,
                letterSpacing = (-1).sp,
            ),
        titleLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 25.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 20.sp),
        labelLarge =
            TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 18.sp),
        labelSmall =
            TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 14.sp),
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
            .then(if (focused) Modifier.border(3.dp, paper, edge) else Modifier)
            .clickable(
                interactionSource = source,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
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

@Composable
internal fun ConsoleNavigation(active: String, navigate: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(panel).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(R.drawable.ic_cartridge), null, Modifier.size(45.dp))
        Text("AndroidKin", color = paper, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.weight(1f))
        val controller = LocalInputModeManager.current.inputMode == InputMode.Keyboard
        if (controller) ShoulderLabel("L1")
        Row(Modifier.widthIn(max = 350.dp).horizontalScroll(rememberScrollState())) {
            for (tab in destinations) {
                val current = tab == active
                Box(
                    Modifier.semantics { selected = current }
                        .consoleControl { navigate(tab) }
                        .height(48.dp)
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        tab,
                        color = if (current) mint else muted,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (current)
                        Spacer(
                            Modifier.align(Alignment.BottomCenter)
                                .size(width = 25.dp, height = 3.dp)
                                .background(mint)
                        )
                }
            }
        }
        if (controller) ShoulderLabel("R1")
    }
    HorizontalDivider(color = line)
}

@Composable
private fun ShoulderLabel(text: String) {
    Meta(text, Modifier.border(1.dp, line, edge).padding(horizontal = 4.dp, vertical = 2.dp))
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
        modifier.fillMaxWidth().background(panel, edge).padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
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
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
            .border(if (focused) 3.dp else 1.dp, if (focused) paper else line, edge)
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
