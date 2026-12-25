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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.R
import com.jobhunter2.app.analysis.AnalysisScreen
import com.jobhunter2.app.analysis.AnalysisViewModel
import com.jobhunter2.app.applications.ApplicationsScreen
import com.jobhunter2.app.connection.ConnectionScreen
import com.jobhunter2.app.connection.ConnectionViewModel
import com.jobhunter2.app.paste.PasteScreen
import com.jobhunter2.app.paste.PasteViewModel
import com.jobhunter2.app.profile.ProfileScreen
import com.jobhunter2.app.profile.ProfileViewModel
import kotlinx.coroutines.flow.first

private enum class Tab(
    val screen: Screen,
    @StringRes val label: Int,
    @DrawableRes val icon: Int,
) {
    APPLICATIONS(Applications, R.string.applications_title, R.drawable.ic_list),
    PROFILE(Profile, R.string.profile_title, R.drawable.ic_person),
}

@Composable
fun AppNavigation(app: JobHunterApp) {
    val backStack = rememberNavBackStack(Applications)
    var isStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Without a token the app can do nothing, so it asks for it first (spec 004, the first start).
        if (!isStarted && app.tokens.token.first() == null) backStack.open(Connection)
        isStarted = true
    }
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
                    entry<Profile> {
                        ProfileScreen(
                            viewModel = viewModel { ProfileViewModel(app.tokens) },
                            onConnection = { backStack.open(Connection) },
                        )
                    }
                    entry<Paste> {
                        PasteScreen(
                            viewModel = viewModel { PasteViewModel(app.api) },
                            onBack = { backStack.back() },
                            onConnect = { backStack.open(Connection) },
                            onSent = { backStack.replaceWith(Analysis(it)) },
                        )
                    }
                    entry<Analysis> { screen ->
                        AnalysisScreen(
                            viewModel = viewModel { AnalysisViewModel(screen.vacancyId, app.api) },
                            onBack = { backStack.back() },
                            onConnect = { backStack.open(Connection) },
                        )
                    }
                    entry<Connection> {
                        ConnectionScreen(
                            viewModel = viewModel { ConnectionViewModel(app.api, app.tokens) },
                            onBack = { backStack.back() },
                        )
                    }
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
