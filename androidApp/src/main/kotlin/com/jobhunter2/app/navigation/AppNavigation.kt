package com.jobhunter2.app.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.jobhunter2.app.R
import com.jobhunter2.app.applications.ApplicationsScreen
import com.jobhunter2.app.paste.PasteScreen
import com.jobhunter2.app.profile.ProfileScreen

private enum class Tab(
    val screen: Screen,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
) {
    APPLICATIONS(Applications, R.string.applications_title, R.drawable.ic_list),
    PROFILE(Profile, R.string.profile_title, R.drawable.ic_person),
}

@Composable
fun AppNavigation() {
    val backStack = rememberNavBackStack(Applications)
    Scaffold(
        bottomBar = {
            if (Tab.entries.any { it.screen == backStack.last() }) {
                TabBar(current = backStack.last(), onOpen = backStack::openTab)
            }
        },
        // Every screen has its own Scaffold, which keeps its content away from the system bars and the keyboard.
        contentWindowInsets = WindowInsets(),
    ) { padding ->
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            onBack = { backStack.back() },
            // A ViewModel lives as long as its screen is in the stack.
            entryDecorators =
                listOf(
                    rememberSaveableStateHolderNavEntryDecorator(),
                    rememberViewModelStoreNavEntryDecorator(),
                ),
            entryProvider =
                entryProvider {
                    entry<Applications> { ApplicationsScreen(onPaste = { backStack.open(Paste) }) }
                    entry<Profile> { ProfileScreen() }
                    entry<Paste> { PasteScreen(onBack = { backStack.back() }) }
                },
        )
    }
}

@Composable
private fun TabBar(current: NavKey, onOpen: (Screen) -> Unit) {
    NavigationBar {
        Tab.entries.forEach { tab ->
            NavigationBarItem(
                selected = tab.screen == current,
                onClick = { onOpen(tab.screen) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
