package eu.kanade.presentation.track

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import eu.kanade.tachiyomi.data.track.TrackerManager
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import tachiyomi.domain.track.interactor.GetTrackerLibrary
import tachiyomi.domain.track.interactor.GetTrackerLibrary.TrackerLibraryEntry
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class TrackerLibraryScreenModel(
    private val getTrackerLibrary: GetTrackerLibrary = Injekt.get(),
    private val trackerManager: TrackerManager = Injekt.get(),
) : StateScreenModel<TrackerLibraryScreenModel.State>(State()) {

    init {
        screenModelScope.launchIO {
            flow {
                emit(State(isLoading = true))
                try {
                    val entries = getTrackerLibrary.await()
                    emit(State(
                        isLoading = false,
                        entries = entries,
                    ))
                } catch (e: Exception) {
                    emit(State(
                        isLoading = false,
                        error = e.message ?: "Unknown error",
                    ))
                }
            }
                .onEach { state ->
                    mutableState.update { state }
                }
                .launchIn(screenModelScope)
        }
    }

    fun refresh() {
        mutableState.update { it.copy(isLoading = true, error = null) }
        screenModelScope.launchIO {
            try {
                val entries = getTrackerLibrary.await()
                mutableState.update { state ->
                    state.copy(isLoading = false, entries = entries)
                }
            } catch (e: Exception) {
                mutableState.update { state ->
                    state.copy(isLoading = false, error = e.message ?: "Unknown error")
                }
            }
        }
    }

    fun loggedInTrackerCount(): Int {
        return trackerManager.loggedInTrackers().size
    }

    data class State(
        val isLoading: Boolean = true,
        val entries: List<TrackerLibraryEntry> = emptyList(),
        val error: String? = null,
    )
}
