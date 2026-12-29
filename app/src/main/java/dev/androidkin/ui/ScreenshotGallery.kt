package dev.androidkin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import kotlinx.coroutines.launch

@Composable
internal fun ScreenshotGallery(images: List<String>) {
    var opened by rememberSaveable { mutableIntStateOf(-1) }
    Text("Screenshots", color = paper, style = MaterialTheme.typography.titleLarge)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(images, key = { _, image -> image }) { index, image ->
            Screenshot(
                image,
                Modifier.width(130.dp)
                    .aspectRatio(16f / 9)
                    .semantics { contentDescription = "Open screenshot ${index + 1}" }
                    .consoleControl { opened = index },
                ContentScale.Crop,
            )
        }
    }
    if (opened in images.indices) {
        ScreenshotViewer(images, opened) { opened = -1 }
    }
}

@Composable
private fun ScreenshotViewer(images: List<String>, initial: Int, close: () -> Unit) {
    val page = rememberPagerState(initialPage = initial, pageCount = { images.size })
    val scope = rememberCoroutineScope()
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val first = remember { FocusRequester() }
        val mode = LocalInputModeManager.current
        Column(
            Modifier.fillMaxSize()
                .padding(20.dp)
                .background(ink, edge)
                .border(1.dp, line, edge)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HorizontalPager(page, Modifier.weight(1f).fillMaxWidth()) { index ->
                Screenshot(
                    images[index],
                    Modifier.fillMaxSize().semantics {
                        contentDescription = "Screenshot ${index + 1}"
                    },
                    ContentScale.Fit,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Meta("${page.currentPage + 1} / ${images.size}", Modifier.weight(1f))
                if (images.size > 1) {
                    KinButton(
                        "Previous",
                        {
                            scope.launch {
                                page.animateScrollToPage(
                                    (page.currentPage - 1 + images.size) % images.size
                                )
                            }
                        },
                    )
                    KinButton(
                        "Next",
                        {
                            scope.launch {
                                page.animateScrollToPage((page.currentPage + 1) % images.size)
                            }
                        },
                        Modifier.focusRequester(first),
                    )
                }
                KinButton(
                    "Close",
                    close,
                    if (images.size == 1) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
        LaunchedEffect(Unit) { if (mode.inputMode == InputMode.Keyboard) first.requestFocus() }
    }
}

@Composable
private fun Screenshot(image: String, modifier: Modifier, scale: ContentScale) {
    var failed by remember(image) { mutableStateOf(false) }
    Box(
        modifier.background(panel, edge).border(1.dp, line, edge),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = image,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = scale,
            onState = { failed = it is AsyncImagePainter.State.Error },
        )
        if (failed) Meta("Image unavailable")
    }
}
