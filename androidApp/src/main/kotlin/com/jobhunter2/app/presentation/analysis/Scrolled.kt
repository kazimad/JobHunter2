package com.jobhunter2.app.presentation.analysis

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/** Around everything that scrolls. */
private val edge = 16.dp

@Composable
internal fun Scrolled(padding: PaddingValues, scroll: ScrollState, content: @Composable () -> Unit) =
    Column(
        modifier =
            Modifier
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .fillMaxSize()
                .verticalScroll(scroll)
                .padding(edge),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) { content() }

/**
 * Where the user is in a result. It lives longer than the result on the screen: the user can read the text of the vacancy, and come
 * back to the same place, although something has changed.
 */
internal class ReadingPlace(
    val scroll: ScrollState,
) {
    private val parts = mutableMapOf<String, LastPart>()

    fun part(name: String): LastPart = parts.getOrPut(name) { LastPart() }

    /** Not a state: nothing is drawn from it. */
    class LastPart {
        var height: Int? = null
        var content: Any? = null
    }
}

/**
 * For a part of a column that shows [content]. The start of the part is out of sight, above the screen, and the content changes by
 * itself: the text under the part, which the user reads, stays where it is. What the user opens grows down, as always.
 */
@Composable
internal fun Modifier.keepsPlaceBelow(place: ReadingPlace, name: String, content: Any?): Modifier {
    val last = place.part(name)
    val scroll = place.scroll
    val top = with(LocalDensity.current) { edge.roundToPx() }
    return onPlaced {
        val height = it.size.height
        val change = height - (last.height ?: height)
        val isNew = last.content != content
        last.height = height
        last.content = content
        // A part above this one can have changed too. Then it has already moved the scroll by its own change.
        if (isNew && change != 0 && top + it.positionInParent().y < scroll.value) {
            scroll.dispatchRawDelta(change.toFloat())
        }
    }
}
