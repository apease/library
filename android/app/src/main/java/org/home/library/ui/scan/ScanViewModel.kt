package org.home.library.ui.scan

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.home.library.data.BookDraft
import org.home.library.data.Isbn
import org.home.library.data.PendingLookups
import org.home.library.data.SettingsRepository
import org.home.library.lookup.Barcode
import org.home.library.lookup.BarcodeResult
import org.home.library.lookup.LookupService
import org.home.library.lookup.ProviderException
import org.home.library.lookup.Symbology

sealed interface ScanState {
    /** Waiting for a barcode. [hint] explains why the last code was ignored. [upc] is a UPC already scanned for this book. */
    data class Scanning(val hint: String? = null, val upc: String? = null) : ScanState
    data class LookingUp(val isbn13: String) : ScanState

    /** A UPC was read; the user should now scan or type the ISBN. */
    data class UpcOnly(val upc: String) : ScanState
    data class NotFound(val isbn13: String, val upc: String?) : ScanState
    data class Failed(val isbn13: String, val upc: String?, val message: String, val saved: Boolean = false) : ScanState
    data class Found(val draft: BookDraft) : ScanState
}

class ScanViewModel(
    private val settings: SettingsRepository,
    private val pending: PendingLookups,
    private val lookup: suspend () -> LookupService,
) : ViewModel() {
    private val _state = MutableStateFlow<ScanState>(ScanState.Scanning())
    val state: StateFlow<ScanState> = _state.asStateFlow()

    private val scannedUpc: String?
        get() = when (val s = _state.value) {
            is ScanState.UpcOnly -> s.upc
            is ScanState.Scanning -> s.upc
            is ScanState.NotFound -> s.upc
            is ScanState.Failed -> s.upc
            else -> null
        }

    /** Handles a decoded barcode; ignored unless the scanner is waiting for one. */
    fun onBarcode(symbology: Symbology, raw: String) {
        val upc = scannedUpc
        val waiting = _state.value is ScanState.Scanning || _state.value is ScanState.UpcOnly
        if (!waiting) return
        when (val result = Barcode.classify(symbology, raw)) {
            is BarcodeResult.IsbnCode -> lookUp(result.isbn13, upc)
            is BarcodeResult.UpcCode -> if (result.upc != upc) _state.value = ScanState.UpcOnly(result.upc)
            BarcodeResult.Invalid -> _state.value = ScanState.Scanning("Couldn't read that barcode cleanly - hold steady", upc)
            BarcodeResult.NotABook -> _state.value = ScanState.Scanning("That isn't a book barcode", upc)
        }
    }

    /** Looks up a typed ISBN. Returns false when it is not a valid ISBN. */
    fun onTypedIsbn(text: String): Boolean {
        val number = Isbn.normalize(text) ?: return false
        lookUp(number.isbn13, scannedUpc)
        return true
    }

    fun saveForLater() {
        val s = _state.value as? ScanState.Failed ?: return
        viewModelScope.launch {
            pending.add(s.isbn13)
            _state.value = s.copy(saved = true)
        }
    }

    /** Continue to the edit screen with just the identifiers filled in. */
    fun enterManually() {
        val isbn = when (val s = _state.value) {
            is ScanState.NotFound -> s.isbn13
            is ScanState.Failed -> s.isbn13
            else -> null
        }
        val upc = scannedUpc
        viewModelScope.launch {
            val defaults = settings.settings.first()
            val number = isbn?.let(Isbn::normalize)
            _state.value = ScanState.Found(
                BookDraft(
                    title = "",
                    isbn13 = number?.isbn13,
                    isbn10 = number?.isbn10,
                    upc = upc,
                    location = defaults.defaultLocation,
                    locationDetail = defaults.defaultLocationDetail,
                    subLocation = defaults.defaultSubLocation,
                ),
            )
        }
    }

    fun scanAgain() {
        _state.value = ScanState.Scanning()
    }

    private fun lookUp(isbn13: String, upc: String?) {
        _state.value = ScanState.LookingUp(isbn13)
        viewModelScope.launch {
            val defaults = settings.settings.first()
            _state.value = try {
                val found = lookup().byIsbn(isbn13)
                if (found == null) ScanState.NotFound(isbn13, upc)
                else ScanState.Found(found.toDraft(defaults.defaultLocation, defaults.defaultLocationDetail, upc, defaults.defaultSubLocation))
            } catch (e: ProviderException) {
                ScanState.Failed(isbn13, upc, e.message ?: "Lookup failed")
            }
        }
    }
}
