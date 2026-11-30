package dev.androidkin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

val ink = Color(0xff0f151c)
val panel = Color(0xff1a232e)
val mint = Color(0xff89e4ba)
val muted = Color(0xffb0becb)

@Composable
fun Choices(title: String, options: List<String>, dismiss: () -> Unit, pick: (Int) -> Unit) {
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = MaterialTheme.shapes.large, color = panel) {
            Column(Modifier.padding(18.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    items(options.indices.toList()) { i ->
                        TextButton(onClick = { pick(i) }, modifier = Modifier.fillMaxWidth()) {
                            Text(options[i])
                        }
                    }
                }
                TextButton(onClick = dismiss) { Text("Close") }
            }
        }
    }
}

@Composable
fun Message(text: String, retry: () -> Unit, browser: (() -> Unit)? = null) {
    Column(Modifier.padding(16.dp)) {
        Text(text)
        Row {
            TextButton(onClick = retry) { Text("Retry") }
            if (browser != null) TextButton(onClick = browser) { Text("Open catalog session") }
        }
    }
}
