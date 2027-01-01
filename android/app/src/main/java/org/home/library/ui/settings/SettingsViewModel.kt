package org.home.library.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.home.library.data.LibrarySettings
import org.home.library.data.Location
import org.home.library.data.SettingsRepository

class SettingsViewModel(private val settings: SettingsRepository) : ViewModel() {
    val state: StateFlow<LibrarySettings?> = settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun setDefaultLocation(location: Location, detail: String?, subLocation: String?) {
        viewModelScope.launch { settings.setDefaultLocation(location, detail, subLocation) }
    }

    fun setGoogleBooksKey(key: String) {
        viewModelScope.launch { settings.setGoogleBooksApiKey(key) }
    }
}
