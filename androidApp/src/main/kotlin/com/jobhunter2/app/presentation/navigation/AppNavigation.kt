package com.jobhunter2.app.presentation.navigation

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
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.OpenedNotice
import com.jobhunter2.app.R
import com.jobhunter2.app.presentation.account.SignInScreen
import com.jobhunter2.app.presentation.analysis.AnalysisScreen
import com.jobhunter2.app.presentation.applications.ApplicationsScreen
import com.jobhunter2.app.presentation.applications.ListRow
import com.jobhunter2.app.presentation.navigation.Analysis
import com.jobhunter2.app.presentation.navigation.Applications
import com.jobhunter2.app.presentation.navigation.EditCriteria
import com.jobhunter2.app.presentation.navigation.EditCv
import com.jobhunter2.app.presentation.navigation.Paste
import com.jobhunter2.app.presentation.navigation.Privacy
import com.jobhunter2.app.presentation.navigation.Profile
import com.jobhunter2.app.presentation.navigation.Screen
import com.jobhunter2.app.presentation.navigation.Sending
import com.jobhunter2.app.presentation.navigation.SignIn
import com.jobhunter2.app.presentation.navigation.back
import com.jobhunter2.app.presentation.navigation.closePersonal
import com.jobhunter2.app.presentation.navigation.open
import com.jobhunter2.app.presentation.navigation.openTab
import com.jobhunter2.app.presentation.navigation.replaceWith
import com.jobhunter2.app.presentation.paste.PasteScreen
import com.jobhunter2.app.presentation.profile.CriteriaScreen
import com.jobhunter2.app.presentation.profile.CvField
import com.jobhunter2.app.presentation.profile.CvScreen
import com.jobhunter2.app.presentation.profile.PrivacyScreen
import com.jobhunter2.app.presentation.profile.ProfileScreen
import com.jobhunter2.app.presentation.reminders.AskForNotifications
import com.jobhunter2.app.presentation.sending.SendingScreen
import kotlinx.coroutines.flow.Flow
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
fun AppNavigation(app: JobHunterApp, notices: Flow<OpenedNotice>) {
    val backStack = rememberBackStack(Applications)
    var isStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Without a sign-in the app can do nothing, so it asks for it first (spec 004, the first start).
        if (!isStarted &&
            !app.graph.client.account.isSignedIn
                .first()
        ) {
            backStack.open(SignIn)
        }
        isStarted = true
        notices.collect { notice ->
            val id = notice.vacancyId
            // Any app can start this one with any id, and the application can be deleted already.
            if (id != null &&
                app.graph.client.applications
                    .watch(id)
                    .first() != null
            ) {
                backStack.open(Analysis(id))
            } else {
                backStack.openTab(Applications)
            }
        }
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
        AppScreens(
            app = app,
            backStack = backStack,
            onExit = {},
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
            onList = { backStack.openTab(Applications) },
        )
    }
}

/**
 * All screens. "Back" on the first one is [onExit]: after "Share" it returns to the other app. There is no list then, and [onList] is
 * null.
 */
@Composable
fun AppScreens(
    app: JobHunterApp,
    backStack: SnapshotStateList<Screen>,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    onList: (() -> Unit)? = null,
) {
    val client = app.graph.client
    LifecycleStartEffect(client) {
        client.appResume.resume()
        onStopOrDispose { }
    }
    AskForNotifications(client.applications.hasSteps, app.graph.stepNotification::isAllowed)
    val back = { if (backStack.size > 1) backStack.back() else onExit() }
    val signIn = { backStack.open(SignIn) }
    var owner by rememberSaveable { mutableStateOf<String?>(null) }
    val closeForAnother = { now: String? ->
        if (owner != null && owner != now && !backStack.closePersonal()) onExit()
        owner = now
    }
    // The person can change in another window of the app: "Share" has its own.
    LaunchedEffect(client) { client.account.owner.collect(closeForAnother) }
    NavDisplay(
        backStack = backStack,
        modifier = modifier,
        onBack = back,
        // A ViewModel lives as long as its screen is in the stack.
        entryDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider =
            entryProvider<Screen> {
                entry<Applications> {
                    ApplicationsScreen(
                        viewModel = viewModel { client.applicationsViewModel() },
                        onPaste = { backStack.open(Paste()) },
                        onSignIn = signIn,
                        onOpen = {
                            backStack.open(
                                when (it) {
                                    is ListRow.Unsent -> Sending(it.key)
                                    is ListRow.Saved -> Analysis(it.key)
                                },
                            )
                        },
                    )
                }
                entry<Profile> {
                    ProfileScreen(
                        viewModel = viewModel { client.profileViewModel() },
                        onOpen = backStack::open,
                        onSignedOut = {
                            backStack.openTab(Applications)
                            backStack.open(SignIn)
                        },
                    )
                }
                entry<Privacy> { PrivacyScreen(onBack = back) }
                entry<EditCriteria> {
                    CriteriaScreen(
                        viewModel = viewModel { client.criteriaViewModel() },
                        onBack = back,
                        onSignIn = signIn,
                        onList = onList,
                    )
                }
                entry<EditCv> {
                    val cv = viewModel { client.cvViewModel() }
                    CvScreen(
                        viewModel = cv,
                        field = viewModel { CvField(cv.state) },
                        onBack = back,
                        onSignIn = signIn,
                    )
                }
                entry<Paste> { screen ->
                    PasteScreen(
                        viewModel = viewModel { client.pasteViewModel(screen) },
                        onBack = back,
                        onSaved = { backStack.replaceWith(Sending(it)) },
                    )
                }
                entry<Sending> { screen ->
                    SendingScreen(
                        viewModel = viewModel { client.sendingViewModel(screen) },
                        onBack = back,
                        onSignIn = signIn,
                        onEdit = { backStack.replaceWith(Paste(screen.key)) },
                        onSent = { backStack.replaceWith(Analysis(it)) },
                    )
                }
                entry<Analysis> { screen ->
                    AnalysisScreen(
                        viewModel = viewModel { client.analysisViewModel(screen) },
                        canRemind = app.graph.stepNotification::isAllowed,
                        onBack = back,
                        onSignIn = signIn,
                        onCriteria = { backStack.open(EditCriteria) },
                        onCv = { backStack.open(EditCv) },
                    )
                }
                entry<SignIn> {
                    SignInScreen(
                        viewModel = viewModel { client.signInViewModel() },
                        onBack = back,
                        onEntered = { entered ->
                            // First the screens of the old person, so that the form of the new one stays.
                            closeForAnother(client.account.owner.first())
                            if (entered.needsCriteria) backStack.replaceWith(EditCriteria) else back()
                        },
                    )
                }
            },
    )
}

@Composable
private fun TabBar(current: Screen, onOpen: (Screen) -> Unit) {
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
