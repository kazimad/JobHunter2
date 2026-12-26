package com.jobhunter2.app.navigation

import androidx.navigation3.runtime.NavKey

/** The first screen stays at the bottom, so "Back" from another tab returns to it and only then leaves the app. */
fun MutableList<NavKey>.openTab(tab: Screen) {
    while (size > 1) removeAt(lastIndex)
    open(tab)
}

/** A quick second tap must not open the same screen twice. */
fun MutableList<NavKey>.open(screen: Screen) {
    if (last() != screen) add(screen)
}

/** "Back" from [screen] must not return to the current one. The same screen can already be under it. */
fun MutableList<NavKey>.replaceWith(screen: Screen) {
    if (size > 1 && this[lastIndex - 1] == screen) removeAt(lastIndex) else this[lastIndex] = screen
}

/** The stack is never empty: NavDisplay fails without a screen. */
fun MutableList<NavKey>.back() {
    if (size > 1) removeAt(lastIndex)
}

/** Another person has come. False when there is nothing but screens about the old one: the stack stays, and its window must close. */
fun MutableList<NavKey>.closePersonal(): Boolean {
    fun isPersonal(screen: NavKey) = screen !is Screen || screen.isPersonal
    if (all(::isPersonal)) return false
    removeAll(::isPersonal)
    return true
}
