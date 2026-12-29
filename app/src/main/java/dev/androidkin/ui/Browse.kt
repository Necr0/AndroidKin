package dev.androidkin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.androidkin.R
import dev.androidkin.catalog.*

@Composable
private fun SearchGames(query: String, onQuery: (String) -> Unit, dismiss: () -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    fun close() {
        keyboard?.hide()
        dismiss()
    }
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        interactionSource = source,
        modifier = modifier.focusRequester(focus)
            .heightIn(min = 48.dp)
            .clip(edge)
            .background(panel)
            .border(if (focused) 3.dp else 1.dp, if (focused) mint else line, edge)
            .semantics { contentDescription = "Search games" },
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = paper),
        cursorBrush = SolidColor(mint),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { close() }),
        decorationBox = { input ->
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Canvas(Modifier.size(16.dp)) {
                    drawCircle(muted, size.width * .31f, Offset(size.width * .40f, size.height * .40f), style = Stroke(1.7.dp.toPx()))
                    drawLine(muted, Offset(size.width * .64f, size.height * .64f), Offset(size.width * .94f, size.height * .94f), 1.7.dp.toPx())
                }
                Box {
                    if (query.isEmpty()) Text("Search games", color = muted, style = MaterialTheme.typography.bodyMedium)
                    input()
                }
            }
        },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun Cover(game: Game, modifier: Modifier) {
    val fallback = painterResource(R.drawable.ic_cartridge)
    AsyncImage(
        model = game.cover,
        contentDescription = null,
        modifier = modifier.clip(edge).background(panel),
        contentScale = ContentScale.Fit,
        placeholder = fallback,
        error = fallback,
        fallback = fallback,
    )
}

@Composable
private fun CoverTile(game: Game, artHeight: androidx.compose.ui.unit.Dp, focus: FocusRequester?, compact: Boolean, open: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    Column(
        Modifier.fillMaxWidth()
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .clickable(interactionSource = source, indication = null, onClick = open),
    ) {
        // Keep the ring within the tile's bounds, with a constant dark gap.
        Box(Modifier.fillMaxWidth().height(artHeight + 16.dp).padding(1.dp)
            .border(3.dp, if (focused) mint else ink, edge).padding(7.dp)) {
            Cover(game, Modifier.fillMaxSize())
        }
        Text(
            game.title,
            Modifier.padding(start = 2.dp, end = 2.dp, top = 4.dp),
            color = if (focused) mint else paper,
            fontSize = if (compact) 16.sp else 18.sp,
            lineHeight = if (compact) 19.sp else 22.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val console = game.consoles.joinToString(" / ") { it.slug.uppercase(java.util.Locale.ROOT) }
            Text(console, Modifier.weight(1f), color = muted, fontSize = if (compact) 12.sp else 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            game.size?.let { Text(it, color = muted, fontSize = if (compact) 12.sp else 14.sp, maxLines = 1) }
        }
    }
}

@Composable
fun Browse(
    query: String,
    onQuery: (String) -> Unit,
    console: String,
    onConsole: () -> Unit,
    page: CatalogPage?,
    pageNumber: Int,
    onPage: (Int) -> Unit,
    loading: Boolean,
    error: String?,
    retry: () -> Unit,
    browser: () -> Unit,
    grid: LazyGridState,
    restoreUrl: String?,
    onRestored: () -> Unit,
    open: (Game) -> Unit,
    searchOpen: Boolean = false,
    dismissSearch: () -> Unit = {},
    navigationFocused: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth.value
        val short = maxHeight < 540.dp
        val fontScale = LocalDensity.current.fontScale
        val gutter = coverWallGutter(width).dp
        val columns = coverWallColumns(width, fontScale)
        val gap = if (width >= 960) 16.dp else 12.dp
        val tileWidth = (maxWidth - gutter * 2 - gap * (columns - 1)) / columns
        val availableArt = (maxHeight - (if (short) 96.dp else 148.dp) - (if (short) 60.dp else 68.dp) * fontScale - 24.dp).coerceAtLeast(48.dp)
        val artHeight = minOf((tileWidth - 16.dp) * 1.5f, availableArt)
        val mode = LocalInputModeManager.current
        val keyboard = LocalSoftwareKeyboardController.current
        val consoleFocus = remember { FocusRequester() }
        var filterFocused by remember { mutableStateOf(false) }
        LaunchedEffect(restoreUrl, page, error, searchOpen) {
            if (restoreUrl != null && !searchOpen && (error != null || page?.games?.isEmpty() == true)) {
                if (mode.inputMode == InputMode.Keyboard) consoleFocus.requestFocus()
                onRestored()
            }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = gutter)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (short) 48.dp else 84.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (searchOpen) {
                    SearchGames(query, onQuery, dismissSearch, Modifier.weight(1f))
                    KinButton("Clear", { onQuery("") }, enabled = query.isNotEmpty())
                    KinButton("Close", {
                        keyboard?.hide()
                        dismissSearch()
                    })
                } else {
                    ScreenTitle("Catalog")
                    if (query.isNotBlank()) {
                        Text("Search: $query", Modifier.weight(1f), color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Spacer(Modifier.weight(1f))
                }
                KinButton(
                    console,
                    onConsole,
                    Modifier.focusRequester(consoleFocus)
                        .onFocusChanged { filterFocused = it.isFocused }
                        .widthIn(max = if (searchOpen) 150.dp else 220.dp),
                )
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = mint)
            when {
                error != null -> Message(error, retry, browser)
                page == null -> Unit
                page.games.isEmpty() -> EmptyPanel("No games found.", "Try another title or console.", Modifier.padding(top = 12.dp))
                else -> {
                    val returnFocus = remember { FocusRequester() }
                    val index = coverWallRestoreIndex(page.games.map { it.url }, restoreUrl)
                    val targetIndex = index ?: 0
                    var ready by remember(restoreUrl) { mutableStateOf(false) }
                    var initialPending by remember { mutableStateOf(grid.firstVisibleItemIndex == 0) }
                    val firstFocus = remember { FocusRequester() }
                    LaunchedEffect(restoreUrl, page, searchOpen) {
                        if (restoreUrl != null && !searchOpen) {
                            if (mode.inputMode == InputMode.Keyboard) {
                                grid.scrollToItem(targetIndex)
                                ready = true
                            } else {
                                onRestored()
                            }
                        }
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = grid,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(page.games, key = { _, game -> game.url.ifBlank { game.title } }) { itemIndex, game ->
                            val restore = ready && itemIndex == targetIndex
                            CoverTile(game, artHeight, if (restore) returnFocus else if (itemIndex == 0) firstFocus else null, short) { open(game) }
                            if (itemIndex == 0 && initialPending && !searchOpen) LaunchedEffect(Unit) {
                                initialPending = false
                                if (!navigationFocused && !filterFocused && restoreUrl == null && mode.inputMode == InputMode.Keyboard) {
                                    firstFocus.requestFocus()
                                }
                            }
                            if (restore) LaunchedEffect(game.url) {
                                returnFocus.requestFocus()
                                ready = false
                                onRestored()
                            }
                        }
                    }
                    HorizontalDivider(color = line)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = if (short) 48.dp else 64.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KinButton("Previous", { onPage(pageNumber - 1) }, enabled = coverWallCanPrevious(pageNumber, page.games.size))
                        Meta("Page $pageNumber")
                        KinButton("Next", { onPage(pageNumber + 1) }, enabled = coverWallCanNext(page.hasNext, page.games.size))
                        Spacer(Modifier.weight(1f))
                        if (width >= 800 * fontScale && mode.inputMode == InputMode.Keyboard && !searchOpen) {
                            ControllerHint("D-pad", "Move")
                            ControllerHint("A", "Details")
                            ControllerHint("B", "Back")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControllerHint(key: String, action: String) {
    Spacer(Modifier.width(8.dp))
    Text(
        key,
        Modifier.background(paper, edge).padding(horizontal = 8.dp, vertical = 2.dp),
        color = ink,
        style = MaterialTheme.typography.labelLarge,
    )
    Text(action, color = paper, style = MaterialTheme.typography.labelLarge)
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun Detail(info: GameDetails, back: () -> Unit, download: (DownloadKind) -> Unit) {
    val action = remember { FocusRequester() }
    val mode = LocalInputModeManager.current
    val kinds = DownloadKind.entries.filter { kind -> info.releases.any { it.kind == kind } }
    Row(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Cover(info.game, Modifier.weight(.34f).fillMaxHeight())
        Column(
            Modifier.weight(.66f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Meta(listOfNotNull(info.game.consoles.joinToString { it.name }.ifBlank { null }, info.game.size).joinToString("   /   "))
            ScreenTitle(info.game.title)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((index, kind) in kinds.withIndex()) {
                    val label = when (kind) {
                        DownloadKind.BASE -> "Download"
                        DownloadKind.UPDATE -> "Updates"
                        DownloadKind.DLC -> "DLC"
                    }
                    KinButton(label, { download(kind) }, if (index == 0) Modifier.focusRequester(action) else Modifier, primary = index == 0)
                }
                KinButton("‹  Browse", back, if (kinds.isEmpty()) Modifier.focusRequester(action) else Modifier)
            }
            if (kinds.isEmpty()) Meta("No download links")
            if (info.screenshots.isNotEmpty()) {
                HorizontalDivider(color = line)
                ScreenshotGallery(info.screenshots)
            }
            HorizontalDivider(color = line)
            Text(info.description.ifBlank { "No description available." }, color = muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
    LaunchedEffect(info.game.url) {
        if (mode.inputMode == InputMode.Keyboard) action.requestFocus()
    }
}
