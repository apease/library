package org.home.library.ui.exchange

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.home.library.data.BookRepository
import org.home.library.data.Exchange
import org.home.library.data.ExchangeFileException
import org.home.library.data.ImportReport
import org.home.library.data.RejectReason
import org.home.library.data.SettingsRepository
import org.home.library.ui.edit.message
import java.io.IOException

data class ExchangeUi(val busy: Boolean = false, val result: String? = null)

/** Export to and import from files the user picks; [read] and [write] wrap the content resolver. */
class ExchangeViewModel(
    private val books: BookRepository,
    private val settings: SettingsRepository,
    private val read: suspend (String) -> String,
    private val write: suspend (String, String) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _ui = MutableStateFlow(ExchangeUi())
    val ui: StateFlow<ExchangeUi> = _ui.asStateFlow()

    /** Writes every book to [target] as `csv` or `json`. */
    fun export(target: String, kind: String) = run {
        val all = books.observe().first()
        write(target, if (kind == "csv") Exchange.exportCsv(all) else Exchange.exportJson(all, clock()))
        "Exported ${all.size} book${if (all.size == 1) "" else "s"}."
    }

    /** Imports [source]; a file whose text starts with `{` is read as a JSON backup, anything else as CSV. */
    fun import(source: String) = run {
        val text = read(source)
        val report = try {
            if (text.trimStart().startsWith("{")) {
                Exchange.importJson(books, text)
            } else {
                val s = settings.settings.first()
                Exchange.importCsv(books, text, s.defaultLocation, s.defaultLocationDetail, s.defaultSubLocation)
            }
        } catch (e: ExchangeFileException) {
            return@run FILE_ERRORS[e.code] ?: e.code
        }
        describe(report)
    }

    fun resultShown() {
        _ui.value = _ui.value.copy(result = null)
    }

    private fun run(work: suspend () -> String) {
        _ui.value = ExchangeUi(busy = true)
        viewModelScope.launch {
            val message = try {
                work()
            } catch (e: IOException) {
                "Couldn't use that file: ${e.message ?: "read or write failed"}"
            }
            _ui.value = ExchangeUi(busy = false, result = message)
        }
    }

    companion object {
        val FILE_ERRORS = mapOf(
            "malformed_csv" to "The CSV file is damaged: a quoted cell is never closed.",
            "missing_title_column" to "The CSV file needs a column named title.",
            "not_a_library_export" to "That file isn't a Home Library JSON export.",
            "unsupported_version" to "That export comes from a newer version of Home Library.",
        )
        private val ROW_REASONS = RejectReason.entries.associate { it.code to it.message() } + mapOf(
            "invalid_number" to "Year and pages must be whole numbers",
            "invalid_location" to "Location must be home, work, ranch, loaned or other",
            "duplicate_id" to "Same id as an earlier row",
        )

        fun describe(report: ImportReport): String = buildList {
            add(report.summary + ".")
            report.errors.take(12).forEach { e ->
                val where = e.row?.let { "Row $it" } ?: "Record ${(e.index ?: 0) + 1}"
                add("$where: ${ROW_REASONS[e.reason] ?: e.reason}")
            }
            if (report.errors.size > 12) add("...and ${report.errors.size - 12} more.")
        }.joinToString("\n")
    }
}
