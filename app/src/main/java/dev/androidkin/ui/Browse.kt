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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.androidkin.R
import dev.androidkin.catalog.*

@Composable
private fun SearchGames(query: String, onQuery: (String) -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val keyboard = LocalSoftwareKeyboardController.current
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        singleLine = true,
        interactionSource = source,
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .clip(edge)
                .background(panel)
                .border(if (focused) 3.dp else 1.dp, if (focused) paper else line, edge)
                .semantics { contentDescription = "Search games" },
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = paper),
        cursorBrush = SolidColor(mint),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        decorationBox = { input ->
            Row(
                Modifier.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Canvas(Modifier.size(16.dp)) {
                    drawCircle(
                        muted,
                        size.width * .31f,
                        Offset(size.width * .40f, size.height * .40f),
                        style = Stroke(1.7.dp.toPx()),
                    )
                    drawLine(
                        muted,
                        Offset(size.width * .64f, size.height * .64f),
                        Offset(size.width * .94f, size.height * .94f),
                        1.7.dp.toPx(),
                    )
                }
                Box {
                    if (query.isEmpty())
                        Text(
                            "Search games",
                            color = muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    input()
                }
            }
        },
    )
}

@Composable
private fun Cover(game: Game, modifier: Modifier) {
    // The cartridge doubles as an offline cover while the real artwork loads.
    val fallback = painterResource(R.drawable.ic_cartridge)
    AsyncImage(
        model = game.cover,
        contentDescription = null,
        modifier = modifier.background(panel),
        contentScale = ContentScale.Fit,
        placeholder = fallback,
        error = fallback,
        fallback = fallback,
    )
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
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ScreenTitle("Catalog")
            Spacer(Modifier.weight(.35f))
            SearchGames(query, onQuery, Modifier.weight(1f))
            KinButton(console, onConsole, Modifier.widthIn(max = 170.dp))
        }
        HorizontalDivider(color = line)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        when {
            error != null -> Message(error, retry, browser)
            page == null -> Unit
            page.games.isEmpty() ->
                EmptyPanel(
                    "No games found.",
                    "Try another title or console.",
                    Modifier.padding(top = 12.dp),
                )
            else -> {
                val mode = LocalInputModeManager.current
                val returnFocus = remember { FocusRequester() }
                LaunchedEffect(restoreUrl, page) {
                    if (restoreUrl != null && page.games.none { it.url == restoreUrl }) onRestored()
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(108.dp),
                    state = grid,
                    contentPadding = PaddingValues(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(page.games, key = { it.url }) { game ->
                        val restore = restoreUrl == game.url
                        Column(
                            Modifier.then(
                                    if (restore) Modifier.focusRequester(returnFocus) else Modifier
                                )
                                .consoleControl { open(game) }
                                .background(panel)
                                .border(1.dp, line, edge)
                        ) {
                            Cover(game, Modifier.fillMaxWidth().aspectRatio(.84f))
                            HorizontalDivider(color = line)
                            Column(Modifier.padding(horizontal = 9.dp, vertical = 7.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Meta(
                                        game.consoles.joinToString(" / ") {
                                            it.slug.uppercase(java.util.Locale.ROOT)
                                        },
                                        Modifier.weight(1f),
                                    )
                                    game.size?.let { Meta(it) }
                                }
                                Text(
                                    game.title,
                                    Modifier.padding(top = 3.dp),
                                    color = paper,
                                    maxLines = 2,
                                    minLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        if (restore)
                            LaunchedEffect(game.url) {
                                if (mode.inputMode == InputMode.Keyboard) returnFocus.requestFocus()
                                onRestored()
                            }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            KinButton(
                                "Previous",
                                { onPage(pageNumber - 1) },
                                enabled = pageNumber > 1,
                            )
                            Meta("Page $pageNumber")
                            KinButton("Next", { onPage(pageNumber + 1) }, enabled = page.hasNext)
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun Detail(info: GameDetails, back: () -> Unit, download: (DownloadKind) -> Unit) {
    val action = remember { FocusRequester() }
    val mode = LocalInputModeManager.current
    val kinds = DownloadKind.entries.filter { kind -> info.releases.any { it.kind == kind } }
    Row(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Cover(info.game, Modifier.weight(.34f).fillMaxHeight().clip(edge).border(1.dp, line, edge))
        Column(
            Modifier.weight(.66f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Meta(
                listOfNotNull(
                        info.game.consoles.joinToString { it.name }.ifBlank { null },
                        info.game.size,
                    )
                    .joinToString("   /   ")
            )
            ScreenTitle(info.game.title)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for ((index, kind) in kinds.withIndex()) {
                    val label =
                        when (kind) {
                            DownloadKind.BASE -> "Download"
                            DownloadKind.UPDATE -> "Updates"
                            DownloadKind.DLC -> "DLC"
                        }
                    KinButton(
                        label,
                        { download(kind) },
                        if (index == 0) Modifier.focusRequester(action) else Modifier,
                        primary = index == 0,
                    )
                }
                KinButton(
                    "‹  Browse",
                    back,
                    if (kinds.isEmpty()) Modifier.focusRequester(action) else Modifier,
                )
            }
            if (kinds.isEmpty()) Meta("No download links")
            if (info.screenshots.isNotEmpty()) {
                HorizontalDivider(color = line)
                ScreenshotGallery(info.screenshots)
            }
            HorizontalDivider(color = line)
            Text(
                info.description.ifBlank { "No description available." },
                color = muted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    LaunchedEffect(info.game.url) {
        if (mode.inputMode == InputMode.Keyboard) action.requestFocus()
    }
}
