package dev.androidkin.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
)

internal class UpdateViewModel(private val catalog: ReleaseCatalog, private val installed: String) :
    ViewModel() {
    private val mutableState = MutableStateFlow(ReleaseState())
    val state = mutableState.asStateFlow()

    init {
        check()
    }

    fun check() {
        if (mutableState.value.checking) return
        mutableState.update { it.copy(checking = true, failed = false) }
        viewModelScope.launch {
            try {
                val latest = catalog.latest()
                mutableState.value =
                    ReleaseState(
                        latest = latest,
                        prompt = latest.takeIf { it.isNewerThan(installed) },
                    )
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
}
