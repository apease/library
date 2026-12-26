package org.home.library.ui

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.home.library.LibraryApp
import org.home.library.data.BookDraft
import org.home.library.ui.cover.CoverScreen
import org.home.library.ui.cover.CoverViewModel
import org.home.library.ui.edit.EditBookScreen
import org.home.library.ui.edit.EditBookViewModel
import org.home.library.ui.list.AddMethod
import org.home.library.ui.list.BookListScreen
import org.home.library.ui.list.BookListViewModel
import org.home.library.ui.scan.ScanScreen
import org.home.library.ui.scan.ScanViewModel
import org.home.library.ui.settings.SettingsScreen
import org.home.library.ui.settings.SettingsViewModel
import org.home.library.ui.exchange.ExchangeViewModel
import org.home.library.sync.SyncClient
import org.home.library.ui.sync.PairScreen
import org.home.library.ui.sync.SyncViewModel

/** Carries a looked-up draft from a scan screen to the edit screen. Activity-scoped. */
class DraftHandoff : ViewModel() {
    private var draft: BookDraft? = null

    fun put(value: BookDraft) {
        draft = value
    }

    fun take(): BookDraft? = draft.also { draft = null }
}

private fun syncViewModel(app: LibraryApp) =
    SyncViewModel(app.settings, app.syncEngine, SyncClient(), app.database.bookDao().observeDirtyCount())

private object Routes {
    const val BOOKS = "books"
    const val BOOK = "book/{id}"
    const val NEW = "new"
    const val SCAN = "scan"
    const val COVER = "cover"
    const val SETTINGS = "settings"
    const val PAIR = "pair"
}

@Composable
fun LibraryNavHost(app: LibraryApp, nav: NavHostController = rememberNavController()) {
    // Created outside NavHost, so it is scoped to the activity rather than a back-stack entry.
    val handoff: DraftHandoff = viewModel()
    val toEdit = { draft: BookDraft ->
        handoff.put(draft)
        nav.navigate(Routes.NEW) { popUpTo(Routes.BOOKS) }
    }

    NavHost(nav, startDestination = Routes.BOOKS) {
        composable(Routes.BOOKS) {
            BookListScreen(
                viewModel = viewModel { BookListViewModel(app.books, app.settings, app.pendingLookups, app::lookupService) },
                onOpen = { nav.navigate("book/${it.id}") },
                onAdd = { method ->
                    nav.navigate(
                        when (method) {
                            AddMethod.BARCODE -> Routes.SCAN
                            AddMethod.COVER -> Routes.COVER
                            AddMethod.MANUAL -> Routes.NEW
                        },
                    )
                },
                onSettings = { nav.navigate(Routes.SETTINGS) },
            )
        }
        composable(Routes.BOOK) { entry ->
            val id = entry.arguments?.getString("id")
            EditBookScreen(
                viewModel = viewModel { EditBookViewModel(app.books, app.settings, bookId = id, draft = null) },
                onDone = { nav.popBackStack(Routes.BOOKS, inclusive = false) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.NEW) {
            EditBookScreen(
                viewModel = viewModel { EditBookViewModel(app.books, app.settings, bookId = null, draft = handoff.take()) },
                onDone = { nav.popBackStack(Routes.BOOKS, inclusive = false) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.SCAN) {
            ScanScreen(
                viewModel = viewModel { ScanViewModel(app.settings, app.pendingLookups, app::lookupService) },
                onFound = toEdit,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.COVER) {
            CoverScreen(
                viewModel = viewModel { CoverViewModel(app.settings, app::lookupService) },
                onFound = toEdit,
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                viewModel = viewModel { SettingsViewModel(app.settings) },
                sync = viewModel { syncViewModel(app) },
                exchange = viewModel { ExchangeViewModel(app.books, app.settings, app::readText, app::writeText) },
                onPair = { nav.navigate(Routes.PAIR) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PAIR) {
            PairScreen(viewModel = viewModel { syncViewModel(app) }, onDone = { nav.popBackStack() }, onBack = { nav.popBackStack() })
        }
    }
}
