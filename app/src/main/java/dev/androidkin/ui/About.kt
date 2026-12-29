package dev.androidkin.ui

import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.androidkin.R
import dev.androidkin.update.GitHubRelease
import dev.androidkin.update.ReleaseCatalog
import dev.androidkin.update.ReleaseState
import dev.androidkin.update.UpdateDownload
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun AboutScreen(
    installedVersion: String,
    state: ReleaseState,
    check: () -> Unit,
    download: () -> Unit,
    install: () -> Unit,
    openLink: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val content = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)
        if (maxWidth >= 500.dp) {
            Row(content, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppInfo(installedVersion, openLink, Modifier.weight(.85f))
                ReleaseInfo(
                    installedVersion,
                    state,
                    check,
                    download,
                    install,
                    openLink,
                    Modifier.weight(1.15f),
                )
            }
        } else {
            Column(content, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AppInfo(installedVersion, openLink, Modifier.fillMaxWidth())
                ReleaseInfo(
                    installedVersion,
                    state,
                    check,
                    download,
                    install,
                    openLink,
                    Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun AppInfo(installedVersion: String, openLink: (String) -> Unit, modifier: Modifier) {
    Surface(modifier, shape = edge, color = panel) {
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
            HorizontalDivider(Modifier.padding(top = 4.dp), color = line)
            Text("Developer", style = MaterialTheme.typography.labelLarge)
            KinButton("Necr0 on GitHub", { openLink(ReleaseCatalog.DEVELOPER_URL) })
            KinButton("Source code", { openLink(ReleaseCatalog.PROJECT_URL) })
        }
    }
}

@Composable
private fun ReleaseInfo(
    installedVersion: String,
    state: ReleaseState,
    check: () -> Unit,
    download: () -> Unit,
    install: () -> Unit,
    openLink: (String) -> Unit,
    modifier: Modifier,
) {
    Surface(modifier, shape = edge, color = panel) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Updates", style = MaterialTheme.typography.headlineSmall)
            KinButton(
                if (state.checking) "Checking for updates…" else "Check for updates",
                check,
                enabled = !state.checking && state.download !is UpdateDownload.Downloading,
            )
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
                    UpdateControls(state.download, state.checking, download, install)
                } else if (!newer && !state.failed) {
                    Text("No update available", color = mint)
                }
                HorizontalDivider(Modifier.padding(top = 4.dp), color = line)
                Text("What's new", style = MaterialTheme.typography.titleMedium)
                Text(
                    latest.notes.ifBlank { "This release has no notes." },
                    style = MaterialTheme.typography.bodyMedium,
                )
                KinButton("View release on GitHub", { openLink(latest.pageUrl) })
            }
        }
    }
}

@Composable
private fun UpdateControls(
    state: UpdateDownload,
    checking: Boolean,
    download: () -> Unit,
    install: () -> Unit,
) {
    when (state) {
        UpdateDownload.Idle ->
            KinButton("Download update", download, primary = true, enabled = !checking)
        is UpdateDownload.Downloading -> {
            val context = LocalContext.current
            Text("Downloading update…", style = MaterialTheme.typography.labelLarge)
            if (state.total != null) {
                LinearProgressIndicator(
                    progress = { (state.bytes.toFloat() / state.total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Meta(
                    "${Formatter.formatShortFileSize(context, state.bytes)} / " +
                        Formatter.formatShortFileSize(context, state.total)
                )
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Meta(Formatter.formatShortFileSize(context, state.bytes))
            }
        }
        is UpdateDownload.Ready -> {
            Text("Update ready to install", color = mint)
            KinButton("Install update", install, primary = true, enabled = !checking)
        }
        is UpdateDownload.Failed -> {
            Text(state.message, color = muted)
            KinButton("Retry download", download, primary = true, enabled = !checking)
        }
    }
}

@Composable
internal fun UpdatePrompt(release: GitHubRelease, dismiss: () -> Unit, accept: () -> Unit) {
    ConsoleDialog("Update available", dismiss) {
        Text(
            "AndroidKin v${release.version} is available on GitHub." +
                if (release.apkUrl != null)
                    " Download it here, then confirm installation in Android."
                else ""
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KinButton(
                if (release.apkUrl == null) "View release" else "Download update",
                accept,
                primary = true,
            )
            KinButton("Later", dismiss)
        }
    }
}
