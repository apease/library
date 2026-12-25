package org.home.library.lookup

import org.home.library.data.Isbn

/** Classification of a decoded barcode (docs/lookup.md section 2). */
sealed interface BarcodeResult {
    data class IsbnCode(val isbn13: String) : BarcodeResult
    data class UpcCode(val upc: String) : BarcodeResult
    data object Invalid : BarcodeResult
    data object NotABook : BarcodeResult
}

/** Symbologies the app distinguishes; scanners' own constants are mapped onto these. */
enum class Symbology { EAN_13, UPC_A, OTHER }

object Barcode {
    fun classify(symbology: Symbology, raw: String): BarcodeResult = when (symbology) {
        Symbology.EAN_13 -> when {
            !Isbn.isValidEan13(raw) -> BarcodeResult.Invalid
            raw.startsWith("978") || raw.startsWith("979") -> BarcodeResult.IsbnCode(raw)
            raw.startsWith("0") -> BarcodeResult.UpcCode(raw.substring(1))
            else -> BarcodeResult.NotABook
        }
        Symbology.UPC_A -> if (Isbn.isValidUpcA(raw)) BarcodeResult.UpcCode(raw) else BarcodeResult.Invalid
        Symbology.OTHER -> BarcodeResult.NotABook
    }
}
