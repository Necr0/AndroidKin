package dev.androidkin.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class ReleaseState(
    val latest: GitHubRelease? = null,
    val checking: Boolean = false,
    val failed: Boolean = false,
    val prompt: GitHubRelease? = null,
    val download: UpdateDownload = UpdateDownload.Idle,
)

internal sealed interface UpdateDownload {
    data object Idle : UpdateDownload

    data class Downloading(val bytes: Long, val total: Long?) : UpdateDownload

    data class Ready(val apk: File) : UpdateDownload

    data class Failed(val message: String) : UpdateDownload
}

internal class UpdateViewModel(
    private val catalog: ReleaseCatalog,
    private val installer: UpdateInstaller,
    private val installed: String,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ReleaseState())
    val state = mutableState.asStateFlow()

    init {
        check()
    }

    fun check() {
        val current = mutableState.value
        if (current.checking || current.download is UpdateDownload.Downloading) return
        mutableState.update { it.copy(checking = true, failed = false) }
        viewModelScope.launch {
            try {
                val latest = catalog.latest()
                mutableState.update { state ->
                    val download =
                        state.download.takeIf { latest == state.latest } ?: UpdateDownload.Idle
                    ReleaseState(
                        latest = latest,
                        prompt =
                            latest.takeIf {
                                it.isNewerThan(installed) && download !is UpdateDownload.Ready
                            },
                        download = download,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.update { it.copy(checking = false, failed = true) }
            }
        }
    }

    fun dismissPrompt() {
        mutableState.update { it.copy(prompt = null) }
    }

    fun download() {
        val current = mutableState.value
        val release = current.latest ?: return
        if (
            current.checking ||
                current.download is UpdateDownload.Downloading ||
                current.download is UpdateDownload.Ready ||
                !release.isNewerThan(installed) ||
                release.apkUrl == null
        )
            return

        setDownload(UpdateDownload.Downloading(0, release.apkSize))
        viewModelScope.launch {
            try {
                val apk =
                    installer.download(release) { bytes, total ->
                        setDownload(UpdateDownload.Downloading(bytes, total))
                    }
                setDownload(UpdateDownload.Ready(apk))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setDownload(
                    UpdateDownload.Failed(e.message ?: "Couldn’t download the update. Try again.")
                )
            }
        }
    }

    fun downloadedFileMissing() {
        setDownload(UpdateDownload.Failed("The downloaded APK is missing. Download it again."))
    }

    private fun setDownload(download: UpdateDownload) {
        mutableState.update { it.copy(prompt = null, download = download) }
    }
}
