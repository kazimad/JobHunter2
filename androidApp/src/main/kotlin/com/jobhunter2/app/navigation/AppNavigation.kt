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
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.jobhunter2.app.JobHunterApp
import com.jobhunter2.app.OpenedNotice
import com.jobhunter2.app.R
import com.jobhunter2.app.account.SignInScreen
import com.jobhunter2.app.account.SignInViewModel
import com.jobhunter2.app.analysis.AnalysisScreen
import com.jobhunter2.app.analysis.AnalysisViewModel
import com.jobhunter2.app.applications.ApplicationsScreen
import com.jobhunter2.app.applications.ApplicationsViewModel
import com.jobhunter2.app.applications.ListRow
import com.jobhunter2.app.paste.PasteScreen
import com.jobhunter2.app.paste.PasteViewModel
import com.jobhunter2.app.profile.CriteriaScreen
import com.jobhunter2.app.profile.CriteriaViewModel
import com.jobhunter2.app.profile.CvScreen
import com.jobhunter2.app.profile.CvViewModel
import com.jobhunter2.app.profile.PrivacyScreen
import com.jobhunter2.app.profile.ProfileScreen
import com.jobhunter2.app.profile.ProfileViewModel
import com.jobhunter2.app.reminders.AskForNotifications
import com.jobhunter2.app.sending.SendingScreen
import com.jobhunter2.app.sending.SendingViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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
    val backStack = rememberNavBackStack(Applications)
    var isStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Without a sign-in the app can do nothing, so it asks for it first (spec 004, the first start).
        if (!isStarted && !app.account.isSignedIn.first()) backStack.open(SignIn)
        isStarted = true
        notices.collect { notice ->
            val id = notice.vacancyId
            // Any app can start this one with any id, and the application can be deleted already.
            if (id != null && app.applications.watch(id).first() != null) {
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
    backStack: NavBackStack<NavKey>,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    onList: (() -> Unit)? = null,
) {
    LifecycleStartEffect(app) {
        app.resume()
        onStopOrDispose { }
    }
    AskForNotifications(app.applications.hasSteps, app.stepNotification::isAllowed)
    val back = { if (backStack.size > 1) backStack.back() else onExit() }
    val signIn = { backStack.open(SignIn) }
    var owner by rememberSaveable { mutableStateOf<String?>(null) }
    val closeForAnother = { now: String? ->
        if (owner != null && owner != now && !backStack.closePersonal()) onExit()
        owner = now
    }
    // The person can change in another window of the app: "Share" has its own.
    LaunchedEffect(app) { app.account.owner.collect(closeForAnother) }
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
            entryProvider {
                entry<Applications> {
                    ApplicationsScreen(
                        viewModel = viewModel { ApplicationsViewModel(app.applications, app.outbox) },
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
                        viewModel =
                            viewModel {
                                val vacancies =
                                    combine(app.applications.all, app.outbox.unsent) { saved, unsent ->
                                        saved.size + unsent.size
                                    }
                                ProfileViewModel(app.api, app.account, vacancies, app.deletion::deleteEverything)
                            },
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
                        viewModel = viewModel { CriteriaViewModel(app.api, app.applications::criteriaSaved) },
                        onBack = back,
                        onSignIn = signIn,
                        onList = onList,
                    )
                }
                entry<EditCv> {
                    CvScreen(
                        viewModel = viewModel { CvViewModel(app.api, app.applications::cvSaved) },
                        onBack = back,
                        onSignIn = signIn,
                    )
                }
                entry<Paste> { screen ->
                    PasteScreen(
                        viewModel = viewModel { PasteViewModel(screen.key, screen.problem, app.outbox) },
                        onBack = back,
                        onSaved = { backStack.replaceWith(Sending(it)) },
                    )
                }
                entry<Sending> { screen ->
                    SendingScreen(
                        viewModel = viewModel { SendingViewModel(screen.key, app.outbox) },
                        onBack = back,
                        onSignIn = signIn,
                        onEdit = { backStack.replaceWith(Paste(screen.key)) },
                        onSent = { backStack.replaceWith(Analysis(it)) },
                    )
                }
                entry<Analysis> { screen ->
                    AnalysisScreen(
                        viewModel =
                            viewModel {
                                AnalysisViewModel(
                                    screen.vacancyId,
                                    app.api,
                                    app.applications,
                                    app::isOnline,
                                )
                            },
                        canRemind = app.stepNotification::isAllowed,
                        onBack = back,
                        onSignIn = signIn,
                        onCriteria = { backStack.open(EditCriteria) },
                        onCv = { backStack.open(EditCv) },
                    )
                }
                entry<SignIn> {
                    SignInScreen(
                        viewModel = viewModel { SignInViewModel(app.account) },
                        onBack = back,
                        onEntered = { entered ->
                            // First the screens of the old person, so that the form of the new one stays.
                            closeForAnother(app.account.owner.first())
                            if (entered.needsCriteria) backStack.replaceWith(EditCriteria) else back()
                        },
                    )
                }
            },
    )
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
