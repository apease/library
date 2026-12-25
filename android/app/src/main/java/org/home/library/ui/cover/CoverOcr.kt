package org.home.library.ui.cover

import com.google.mlkit.vision.text.Text
import org.home.library.lookup.OcrLine

/** ML Kit text lines in reading order (top to bottom, then left to right) with height and confidence. */
fun Text.toOcrLines(): List<OcrLine> = textBlocks
    .flatMap { it.lines }
    .filter { it.boundingBox != null }
    .sortedWith(compareBy({ it.boundingBox!!.top }, { it.boundingBox!!.left }))
    .map { OcrLine(it.text, it.boundingBox!!.height().toFloat(), it.confidence * 100f) }
