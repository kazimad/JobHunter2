package com.jobhunter2.app.presentation.navigation

/** The first screen stays at the bottom, so "Back" from another tab returns to it and only then leaves the app. */
fun MutableList<Screen>.openTab(tab: Screen) {
    while (size > 1) removeAt(lastIndex)
    open(tab)
}

/** A quick second tap must not open the same screen twice. */
fun MutableList<Screen>.open(screen: Screen) {
    if (last() != screen) add(screen)
}

/** "Back" from [screen] must not return to the current one. The same screen can already be under it. */
fun MutableList<Screen>.replaceWith(screen: Screen) {
    if (size > 1 && this[lastIndex - 1] == screen) removeAt(lastIndex) else this[lastIndex] = screen
}

/** The stack is never empty: an app without a screen fails. */
fun MutableList<Screen>.back() {
    if (size > 1) removeAt(lastIndex)
}

/** Another person has come. False when there is nothing but screens about the old one: the stack stays, and its window must close. */
fun MutableList<Screen>.closePersonal(): Boolean {
    if (all { it.isPersonal }) return false
    removeAll { it.isPersonal }
    return true
}
