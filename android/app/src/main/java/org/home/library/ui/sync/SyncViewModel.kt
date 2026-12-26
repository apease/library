package org.home.library.ui.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.home.library.data.SettingsRepository
import org.home.library.data.SyncState
import org.home.library.sync.PairingInfo
import org.home.library.sync.SyncClient
import org.home.library.sync.SyncEngine
import org.home.library.sync.SyncOutcome
import java.io.IOException

data class SyncUi(
    val state: SyncState = SyncState(),
    val pending: Int = 0,
    val busy: Boolean = false,
    /** Set when the computer's library was replaced and the user must confirm starting over. */
    val confirmReset: String? = null,
    val message: String? = null,
    val pairError: String? = null,
    val paired: Boolean = false,
)

/** Pairing, manual syncs and the sync status shown in Settings. */
class SyncViewModel(
    private val settings: SettingsRepository,
    private val engine: SyncEngine,
    private val client: SyncClient,
    pendingCount: kotlinx.coroutines.flow.Flow<Int>,
) : ViewModel() {
    private val local = MutableStateFlow(SyncUi())

    val ui: StateFlow<SyncUi> = combine(settings.sync, pendingCount, local) { state, pending, l ->
        l.copy(state = state, pending = pending)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, SyncUi())

    /** Checks a scanned or typed pairing code with the computer, saves it and syncs. */
    fun pair(code: String) {
        viewModelScope.launch { completePairing(code) }
    }

    /**
     * Does the work of [pair]. Reports `paired` only after the first sync has finished,
     * because leaving the pairing screen cancels the scope this runs in.
     */
    suspend fun completePairing(code: String) {
        val info = PairingInfo.parse(code)
        if (info == null) {
            local.update { it.copy(pairError = "That isn't a Home Library pairing code") }
            return
        }
        local.update { it.copy(busy = true, pairError = null) }
        val hello = try {
            client.hello(info.baseUrl)
        } catch (e: IOException) {
            local.update {
                it.copy(busy = false, pairError = "Couldn't reach the computer at ${info.host}:${info.port}. Is it on the same network with syncing turned on?")
            }
            return
        }
        if (hello.serverId != info.serverId) {
            local.update { it.copy(busy = false, pairError = "That code belongs to a different library") }
            return
        }
        settings.pair(info.baseUrl, info.token, info.serverId, hello.serverName)
        report(engine.sync())
        local.update { it.copy(paired = true) }
    }

    fun syncNow() {
        local.update { it.copy(busy = true, message = null) }
        viewModelScope.launch { report(engine.sync()) }
    }

    fun confirmReset() {
        val id = local.value.confirmReset ?: return
        local.update { it.copy(confirmReset = null, busy = true) }
        viewModelScope.launch {
            engine.resetFor(id)
            report(engine.sync())
        }
    }

    fun dismissReset() = local.update { it.copy(confirmReset = null) }

    fun unpair() {
        viewModelScope.launch { settings.unpair() }
    }

    fun messageShown() = local.update { it.copy(message = null) }

    private fun report(outcome: SyncOutcome) {
        local.update {
            when (outcome) {
                is SyncOutcome.Done -> it.copy(
                    busy = false,
                    // The counts are shown from settings (see SyncSection), so they survive leaving the screen.
                    message = outcome.rejected.takeIf { r -> r.isNotEmpty() }?.let { r ->
                        "${r.size} change${if (r.size == 1) " was" else "s were"} not accepted by the computer - check ${if (r.size == 1) "it" else "them"}"
                    },
                )
                is SyncOutcome.ServerChanged -> it.copy(
                    busy = false,
                    confirmReset = outcome.newServerId,
                    message = if (outcome.newServerId == null) "The computer's library was replaced. Try again when it can be reached." else null,
                )
                SyncOutcome.Unauthorized -> it.copy(busy = false, message = "The computer no longer recognises this phone. Pair it again.")
                SyncOutcome.NotPaired -> it.copy(busy = false)
                is SyncOutcome.Failed -> it.copy(busy = false, message = outcome.message)
            }
        }
    }
}
