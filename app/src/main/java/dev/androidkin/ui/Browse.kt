package dev.androidkin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.androidkin.catalog.*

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
    open: (Game) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text("Search games") },
                modifier = Modifier.weight(1f),
                shape = MaterialTheme.shapes.large,
            )
            OutlinedButton(onClick = onConsole) { Text(console, maxLines = 1) }
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
        if (error != null) Message(error, retry, browser)
        else if (page != null && page.games.isEmpty() && !loading)
            Text("No games found.", Modifier.padding(18.dp))
        else if (page != null) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(116.dp),
                state = grid,
                contentPadding = PaddingValues(vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(page.games, key = { it.url }) { game ->
                    Surface(
                        onClick = { open(game) },
                        shape = MaterialTheme.shapes.medium,
                        color = panel,
                    ) {
                        Column {
                            Box {
                                AsyncImage(
                                    model = game.cover,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxWidth().aspectRatio(.84f),
                                    contentScale = ContentScale.Crop,
                                )
                                game.size?.let { size ->
                                    Surface(
                                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                                        shape = MaterialTheme.shapes.small,
                                        color = MaterialTheme.colorScheme.surface,
                                    ) {
                                        Text(
                                            size,
                                            Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                            Text(
                                game.title,
                                Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                maxLines = 2,
                                minLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        TextButton(enabled = pageNumber > 1, onClick = { onPage(pageNumber - 1) }) {
                            Text("Previous")
                        }
                        Text("Page $pageNumber")
                        TextButton(enabled = page.hasNext, onClick = { onPage(pageNumber + 1) }) {
                            Text("Next")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Detail(info: GameDetails, back: () -> Unit, download: () -> Unit) {
    Row(
        Modifier.fillMaxSize().padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        AsyncImage(
            model = info.game.cover,
            contentDescription = info.game.title,
            modifier = Modifier.fillMaxHeight().weight(.34f),
            contentScale = ContentScale.Fit,
        )
        Column(Modifier.weight(.66f).verticalScroll(rememberScrollState())) {
            TextButton(onClick = back) { Text("‹  Browse") }
            Text(
                info.game.consoles.joinToString { it.name },
                color = mint,
                style = MaterialTheme.typography.labelLarge,
            )
            Text(info.game.title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(10.dp))
            Button(onClick = download, enabled = info.releases.isNotEmpty()) {
                Text(if (info.releases.isEmpty()) "No base-game links" else "Download")
            }
            Spacer(Modifier.height(12.dp))
            Text(info.description.ifBlank { "No description available." }, color = muted)
        }
    }
}
