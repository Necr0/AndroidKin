package dev.androidkin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.androidkin.R
import dev.androidkin.update.GitHubRelease
import dev.androidkin.update.ReleaseCatalog
import dev.androidkin.update.ReleaseState
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AboutScreen(
    installedVersion: String,
    state: ReleaseState,
    check: () -> Unit,
    openLink: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val content = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)
        if (maxWidth >= 500.dp) {
            Row(content, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppInfo(installedVersion, openLink, Modifier.weight(.85f))
                ReleaseInfo(installedVersion, state, check, openLink, Modifier.weight(1.15f))
            }
        } else {
            Column(content, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppInfo(installedVersion, openLink, Modifier.fillMaxWidth())
                ReleaseInfo(installedVersion, state, check, openLink, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun AppInfo(installedVersion: String, openLink: (String) -> Unit, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = panel) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painterResource(R.drawable.ic_cartridge),
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                )
                Column {
                    Text("AndroidKin", style = MaterialTheme.typography.titleLarge)
                    Text("Installed v$installedVersion", color = mint)
                }
            }
            Text(
                "Browse AxeKin and save games to the folders your emulators scan.",
                color = muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            HorizontalDivider(Modifier.padding(top = 4.dp))
            Text("Developer", style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { openLink(ReleaseCatalog.DEVELOPER_URL) }) {
                Text("Necr0 on GitHub")
            }
            TextButton(onClick = { openLink(ReleaseCatalog.PROJECT_URL) }) { Text("Source code") }
        }
    }
}

@Composable
private fun ReleaseInfo(
    installedVersion: String,
    state: ReleaseState,
    check: () -> Unit,
    openLink: (String) -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = panel) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Updates", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = check, enabled = !state.checking) {
                Text(if (state.checking) "Checking for updates…" else "Check for updates")
            }
            if (state.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.failed) Text("Couldn’t check GitHub. Try again.", color = muted)
            state.latest?.let { latest ->
                val newer = latest.isNewerThan(installedVersion)
                Text(
                    "Latest release v${latest.version}",
                    style = MaterialTheme.typography.titleMedium,
                )
                latest.publishedOn?.let {
                    Text(
                        it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
                        color = muted,
                    )
                }
                if (newer && latest.apkUrl != null) {
                    Button(onClick = { openLink(latest.apkUrl) }) { Text("Download update") }
                } else if (!newer && !state.failed) {
                    Text("No update available", color = mint)
                }
                HorizontalDivider(Modifier.padding(top = 4.dp))
                Text("What's new", style = MaterialTheme.typography.titleMedium)
                Text(
                    latest.notes.ifBlank { "This release has no notes." },
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { openLink(latest.pageUrl) }) {
                    Text("View release on GitHub")
                }
            }
        }
    }
}

@Composable
internal fun UpdatePrompt(release: GitHubRelease, dismiss: () -> Unit, openLink: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Update available") },
        text = {
            Text(
                "AndroidKin v${release.version} is available on GitHub." +
                    if (release.apkUrl != null)
                        " Download the APK, then open it to install the update."
                    else ""
            )
        },
        confirmButton = {
            TextButton(onClick = { openLink(release.apkUrl ?: release.pageUrl) }) {
                Text(if (release.apkUrl == null) "View release" else "Download update")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Later") } },
    )
}
