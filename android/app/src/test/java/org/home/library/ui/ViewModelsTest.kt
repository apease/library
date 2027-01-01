package org.home.library.ui

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.home.library.data.Location
import org.home.library.lookup.OcrLine
import org.home.library.lookup.ProviderException
import org.home.library.lookup.Symbology
import org.home.library.ui.TestDeps.Companion.OL_EDITIONS
import org.home.library.ui.TestDeps.Companion.OL_ISBN
import org.home.library.ui.TestDeps.Companion.OL_SEARCH
import org.home.library.ui.TestDeps.Companion.fixture
import org.home.library.ui.cover.CoverState
import org.home.library.ui.cover.CoverViewModel
import org.home.library.ui.edit.EditBookViewModel
import org.home.library.ui.list.BookListViewModel
import org.home.library.ui.scan.ScanState
import org.home.library.ui.scan.ScanViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ViewModelsTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val tmp = TemporaryFolder()

    private val empty = JsonObject(emptyMap())

    @Test
    fun scannedIsbnIsLookedUpWithTheDefaultLocation() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.settings.setDefaultLocation(Location.RANCH, null)
        d.net.routes[OL_ISBN] = fixture("openlibrary/books-9780262033848.json")
        val vm = ScanViewModel(d.settings, d.pending, d.lookup)
        vm.onBarcode(Symbology.EAN_13, "9780262033848")
        val found = vm.state.first { it is ScanState.Found } as ScanState.Found
        assertEquals("Introduction to Algorithms", found.draft.title)
        assertEquals(Location.RANCH, found.draft.location)
        vm.onBarcode(Symbology.EAN_13, "9780140449136")
        assertEquals(1, d.net.requests.size)
    }

    @Test
    fun upcThenIsbnKeepsTheUpc() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.net.routes[OL_ISBN] = fixture("openlibrary/books-9780140449136.json")
        val vm = ScanViewModel(d.settings, d.pending, d.lookup)
        vm.onBarcode(Symbology.UPC_A, "070999602004")
        assertEquals(ScanState.UpcOnly("070999602004"), vm.state.value)
        vm.onBarcode(Symbology.EAN_13, "9780140449136")
        val found = vm.state.first { it is ScanState.Found } as ScanState.Found
        assertEquals("070999602004", found.draft.upc)
    }

    @Test
    fun badAndForeignBarcodesGiveHints() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val vm = ScanViewModel(d.settings, d.pending, d.lookup)
        vm.onBarcode(Symbology.EAN_13, "9780262033847")
        assertTrue((vm.state.value as ScanState.Scanning).hint!!.contains("Couldn't read"))
        vm.onBarcode(Symbology.EAN_13, "5901234123457")
        assertTrue((vm.state.value as ScanState.Scanning).hint!!.contains("isn't a book"))
        assertTrue(!vm.onTypedIsbn("12345"))
    }

    @Test
    fun failedLookupCanBeSavedAndRetriedFromTheList() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.net.routes[OL_ISBN] = ProviderException("offline")
        val scan = ScanViewModel(d.settings, d.pending, d.lookup)
        assertTrue(scan.onTypedIsbn("978-0-262-03384-8"))
        scan.state.first { it is ScanState.Failed }
        scan.saveForLater()
        scan.state.first { it is ScanState.Failed && it.saved }
        assertEquals(setOf("9780262033848"), d.pending.isbns.first())

        val list = BookListViewModel(d.books, d.settings, d.pending, d.lookup)
        list.retryPending()
        assertEquals(setOf("9780262033848"), d.pending.isbns.first())

        d.net.routes[OL_ISBN] = fixture("openlibrary/books-9780262033848.json")
        list.retryPending()
        assertTrue(d.pending.isbns.first().isEmpty())
        assertEquals(listOf("Introduction to Algorithms"), d.books.observe().first().map { it.title })
    }

    @Test
    fun notFoundLeadsToManualEntryWithTheIsbn() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.net.routes[OL_ISBN] = empty
        val vm = ScanViewModel(d.settings, d.pending, d.lookup)
        vm.onTypedIsbn("9781937873998")
        vm.state.first { it is ScanState.NotFound }
        vm.enterManually()
        val draft = (vm.state.first { it is ScanState.Found } as ScanState.Found).draft
        assertEquals("9781937873998", draft.isbn13)
        assertEquals("", draft.title)
    }

    @Test
    fun coverFlowFromOcrToEdition() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.net.routes[OL_SEARCH] = fixture("openlibrary/search-introduction-to-algorithms-cormen.json")
        d.net.routes[OL_EDITIONS] = fixture("openlibrary/editions-OL4781294W.json")
        val vm = CoverViewModel(d.settings, d.lookup)
        vm.onOcr(listOf(OcrLine("THOMAS H. CORMEN", 95f), OcrLine("INTRODUCTION TO", 40f), OcrLine("ALGORITHMS", 90f)))
        val query = vm.state.value as CoverState.Query
        assertEquals(CoverState.Query("THOMAS H. CORMEN ALGORITHMS", listOf("THOMAS H. CORMEN", "INTRODUCTION TO", "ALGORITHMS")), query)
        vm.search(query.text)
        val results = vm.state.first { it is CoverState.Results } as CoverState.Results
        vm.choose(results.candidates.first())
        val editions = vm.state.first { it is CoverState.Editions } as CoverState.Editions
        vm.choose(editions.editions[1])
        val draft = (vm.state.first { it is CoverState.Found } as CoverState.Found).draft
        assertEquals("9780262046305", draft.isbn13)
        assertEquals(4, draft.authors.size)
    }

    @Test
    fun editedCoverSearchKeepsOcrEvidenceAndWorkCanBeUsedDirectly() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.net.routes[OL_SEARCH] = fixture("openlibrary/search-introduction-to-algorithms-cormen.json")
        val vm = CoverViewModel(d.settings, d.lookup)
        vm.onOcr(listOf(OcrLine("WKAZZ rE", 99f), OcrLine("THOMAS H. CORMEN", 40f)))
        vm.search("introduction algorithms")
        val results = vm.state.first { it is CoverState.Results } as CoverState.Results
        assertEquals(1, d.net.requests.size)
        assertEquals(listOf("WKAZZ rE", "THOMAS H. CORMEN", "introduction algorithms"), results.query.evidence)
        vm.useWork(results.candidates.first())
        val draft = (vm.state.first { it is CoverState.Found } as CoverState.Found).draft
        assertEquals("Introduction to Algorithms", draft.title)
        assertNull(draft.isbn13)
    }

    @Test
    fun coverBackNavigatesThroughSteps() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val vm = CoverViewModel(d.settings, d.lookup)
        vm.onOcr(emptyList())
        assertEquals(CoverState.Query("", noText = true), vm.state.value)
        assertTrue(vm.back())
        assertEquals(CoverState.Camera, vm.state.value)
        assertTrue(!vm.back())
    }

    @Test
    fun newBookStartsAtDefaultLocationAndValidates() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        d.settings.setDefaultLocation(Location.OTHER, "Storage")
        val vm = EditBookViewModel(d.books, d.settings, bookId = null, draft = null)
        val initial = vm.state.first { !it.loading }
        assertEquals(Location.OTHER, initial.form.location)
        assertEquals("Storage", initial.form.locationDetail)
        vm.save()
        assertTrue(vm.state.value.showErrors)
        vm.update { it.copy(title = "Notebook") }
        vm.save()
        vm.state.first { it.done }
        assertEquals("Storage", d.books.observe().first().single().locationDetail)
    }

    @Test
    fun duplicateIsbnAsksBeforeAddingACopy() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val first = EditBookViewModel(d.books, d.settings, null, null)
        first.state.first { !it.loading }
        first.update { it.copy(title = "Emma", isbn = "9780141439587") }
        first.save()
        first.state.first { it.done }

        val second = EditBookViewModel(d.books, d.settings, null, null)
        second.state.first { !it.loading }
        second.update { it.copy(title = "Emma", isbn = "9780141439587") }
        second.save()
        assertEquals(1, second.state.first { it.duplicates.isNotEmpty() }.duplicates.size)
        second.save(confirmDuplicate = true)
        second.state.first { it.done }
        assertEquals(2, d.books.observe().first().size)
    }

    @Test
    fun editingExistingBookChangesLocationAndDeleteHidesIt() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val add = EditBookViewModel(d.books, d.settings, null, null)
        add.state.first { !it.loading }
        add.update { it.copy(title = "Dune") }
        add.save()
        add.state.first { it.done }
        val id = d.books.observe().first().single().id

        val edit = EditBookViewModel(d.books, d.settings, id, null)
        assertTrue(!edit.state.first { !it.loading }.isNew)
        edit.update { it.copy(location = Location.LOANED, locationDetail = "Alice") }
        edit.save()
        edit.state.first { it.done }
        assertEquals("Alice", d.books.get(id)!!.locationDetail)

        val del = EditBookViewModel(d.books, d.settings, id, null)
        del.state.first { !it.loading }
        del.delete()
        del.state.first { it.done }
        assertNull(d.books.get(id))
    }

    @Test
    fun savedLocationAndRoomBecomeTheNextDefault() = runTest(main.dispatcher) {
        val d = TestDeps(this, tmp.root)
        val add = EditBookViewModel(d.books, d.settings, null, null)
        add.state.first { !it.loading }
        add.update { it.copy(title = "Dune", location = Location.HOME, subLocation = "dining_room") }
        add.save()
        add.state.first { it.done }
        assertEquals("dining_room", d.settings.settings.first().defaultSubLocation)

        val next = EditBookViewModel(d.books, d.settings, null, null)
        val form = next.state.first { !it.loading }.form
        assertEquals(Location.HOME, form.location)
        assertEquals("dining_room", form.subLocation)

        val id = d.books.observe().first().single().id
        d.settings.setDefaultLocation(Location.RANCH, null)
        val retitle = EditBookViewModel(d.books, d.settings, id, null)
        retitle.state.first { !it.loading }
        retitle.update { it.copy(title = "Dune Messiah") }
        retitle.save()
        retitle.state.first { it.done }
        assertEquals(Location.RANCH, d.settings.settings.first().defaultLocation)

        val move = EditBookViewModel(d.books, d.settings, id, null)
        move.state.first { !it.loading }
        move.update { it.copy(location = Location.LOANED, locationDetail = "Alice", subLocation = null) }
        move.save()
        move.state.first { it.done }
        val settings = d.settings.settings.first()
        assertEquals(Location.LOANED, settings.defaultLocation)
        assertEquals("Alice", settings.defaultLocationDetail)
        assertNull(settings.defaultSubLocation)
    }
}
