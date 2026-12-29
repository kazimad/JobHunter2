# 008. Приёмка iOS-клиента

- **Дата:** 2026-12-28, симулятор iPhone 17 с iOS 27.3
- **Связано:** [план](008-ios-plan.md), задача T60; [ADR-041](../decisions.md#adr-041-the-ios-app-has-no-release-and-no-crash-reports)

Здесь все критерии спек 002–006, которые выполняет приложение, и тесты, которые проверяют их на iOS. Критерии сервера сюда не входят:
сервер один, и его тесты не менялись.

**Как читать.** `UI`: тест открывает приложение или Safari на симуляторе. `Swift`: код iOS без экрана. `client` и `iosClient`: общий код,
эти тесты идут на симуляторе iOS. Последняя колонка говорит, что проверено руками и что ждёт. **Ждёт iPhone** значит: симулятор этого не
умеет. Релиза нет, поэтому это не мешает (ADR-041).

**Итог.** В таблице 133 критерия. У 132 есть тест, один проверен только руками (003, AC-31). Где в последней
колонке есть пометка, тест проверяет не всё. Ждут:

- **iPhone:** экран блокировки, показ в 9:00, смена часового пояса, выключенный телефон, восстановление из iCloud (003, AC-28, AC-32,
  AC-45, AC-61, AC-62, AC-71);
- **повторного входа:** 005, AC-38. Нужно выйти и войти снова с настоящим аккаунтом Google.

Автор прошёл главный путь на симуляторе «JobHunter» 2026-12-28, проблем нет.

Прогон 2026-12-28: 110 тестов приложения iOS прошли, 46 `Swift` и 64 `UI`. `./gradlew build` прошёл, он запускает и тесты общего кода.

**Вид.** Тест `LooksUITests` снимает экраны на двух языках, в тёмной теме и со шрифтом AX3, это больше 200%. Снимки тёмной темы и крупного
шрифта просмотрены: текст не обрезан. Замечания проверки доступности iOS тест пишет в журнал и не падает от них: часть из них ложная.

## Спека 002: приём

[002-vacancy-intake.md](002-vacancy-intake.md)

| Критерий | Тесты | Вручную или ждёт |
|---|---|---|
| AC-6 | UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn`<br/>client: `AnalysisViewModelTest.another text starts a new analysis of the same vacancy`<br/>client: `ApplicationRepositoryTest.an analysis that starts again hides the old result` |  |
| AC-18 | client: `OutboxTest.ac20 a vacancy waits for the network and goes without the user`<br/>client: `OutboxTest.two senders make one request`<br/>Swift: `SendingTests.whatIsSentIsNotSentAgain` |  |
| AC-20 | Swift: `SendingTests.openingTheAppSendsWhatWaits`<br/>Swift: `SendingTests.theTaskInTheBackgroundSendsWhatWaits`<br/>client: `OutboxTest.ac20 a vacancy waits for the network and goes without the user`<br/>UI: `ShareUITests.testAVacancyThatWaitedGoesOnce` |  |
| AC-20, AC-37 на iOS | Swift: `SendingTests.openingTheAppSendsWhatWaits`<br/>Swift: `SendingTests.theTaskInTheBackgroundSendsWhatWaits`<br/>client: `OutboxTest.ac20 a vacancy waits for the network and goes without the user`<br/>UI: `ShareUITests.testAVacancyThatWaitedGoesOnce`<br/>UI: `PasteUITests.testAVacancyWaitsForTheServer` |  |
| AC-21 | client: `OutboxTest.ac21 the server gets the same text`<br/>UI: `ShareUITests.testAVacancyFromSafariInTwoTaps`<br/>Swift: `SharedTextTests.ac43_theLinkGoesAfterTheText`<br/>Swift: `SharedTextTests.ac21_oneTextStaysAsItIs`<br/>UI: `ShareUITests.testASelectedText` |  |
| AC-30 | UI: `ShareUITests.testAVacancyFromSafariInTwoTaps` |  |
| AC-30 на iOS | UI: `ShareUITests.testAVacancyFromSafariInTwoTaps` |  |
| AC-37 | UI: `PasteUITests.testAVacancyWaitsForTheServer`<br/>Swift: `SendingTests.openingTheAppSendsWhatWaits`<br/>Swift: `SendingTests.whatIsSentIsNotSentAgain` |  |
| AC-38 | Swift: `SharedTextTests.aFileIsNotAVacancy`<br/>Swift: `SharedTextTests.ac38_whatCannotBeAVacancyOpensTheField`<br/>client: `SharedTextTest.a huge text is not sent`<br/>client: `PasteViewModelTest.a huge text stays in the field and is not saved`<br/>UI: `ShareUITests.testMoreThanAVacancyCanHave` |  |
| AC-39 | UI: `PasteUITests.testAShortTextComesBackToTheField`<br/>client: `PasteViewModelTest.ac39 the refused text is in the field and the corrected one takes its place`<br/>client: `OutboxTest.ac39 a corrected text is another vacancy` |  |
| AC-40 | UI: `ShareUITests.testATurnAndAnotherAppDoNotSendAgain` |  |
| AC-41 | client: `OutboxTest.ac41 a deleted vacancy is not sent and does not come back` |  |
| AC-42 | iosClient: `PhoneClientTest.two processes write at the same time and nothing is lost`<br/>UI: `ShareUITests.testTheAnalysisGoesOnAfterTheWindow` |  |
| AC-43 | Swift: `SharedTextTests.ac43_theLinkGoesAfterTheText`<br/>Swift: `SharedTextTests.whatSafariGives`<br/>UI: `ShareUITests.testAVacancyFromSafariInTwoTaps` | Safari отдаёт выделение без ссылки, поэтому обе части вместе даёт только тест `Swift` |
| AC-44 | UI: `ShareUITests.testWithoutASignInTheVacancyWaits` |  |
| AC-45 | UI: `ShareUITests.testAVacancyThatWaitedGoesOnce`<br/>UI: `ShareUITests.testTheAnalysisGoesOnAfterTheWindow` |  |
| AC-46 | UI: `ShareUITests.testAVacancyFromSafariInTwoTaps`<br/>iosClient: `PhoneClientTest.ac46 the app shows what the window has saved` |  |
| AC-47 | UI: `ShareUITests.testAVacancyFromSafariInTwoTaps` | вручную 2026-12-28: план уведомления после отклика в окне есть |

## Спека 003: разбор, отклики, напоминания

[003-analysis-and-applications.md](003-analysis-and-applications.md)

| Критерий | Тесты | Вручную или ждёт |
|---|---|---|
| AC-3 | UI: `ApplicationsUITests.testTheSectionsSayWhatToDoToday`<br/>UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn` |  |
| AC-4 | UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn`<br/>UI: `AnalysisUITests.testTheAnalysisComesByItselfAndCanBeReplaced`<br/>UI: `AnalysisUITests.testWithoutCriteriaThereIsAWayToThem`<br/>UI: `AnalysisUITests.testAVacancyIsDeletedOnlyAfterAQuestion`<br/>UI: `PasteUITests.testAVacancyWaitsForTheServer`<br/>UI: `PasteUITests.testAShortTextComesBackToTheField`<br/>UI: `PasteUITests.testAVacancyWaitsForTheSignIn`<br/>client: `AnalysisViewModelTest.a status from the future asks to update the app`<br/>UI: `ResultsUITests.testWithoutANetwork`<br/>UI: `ResultsUITests.testALimitKeepsTheVacancy` |  |
| AC-5 | UI: `AnalysisUITests.testAStopShowsTheCriterionTheFactAndTheQuote`<br/>UI: `AnalysisUITests.testTheAnalysisComesByItselfAndCanBeReplaced`<br/>Swift: `WordsTests.factsAndStopsHaveWords` |  |
| AC-6 | UI: `AnalysisUITests.testTheAnalysisComesByItselfAndCanBeReplaced`<br/>UI: `ResultsUITests.testAFitWithoutTheSkills` |  |
| AC-7 | UI: `AnalysisUITests.testAStopShowsTheCriterionTheFactAndTheQuote`<br/>Swift: `WordsTests.factsAndStopsHaveWords` |  |
| AC-8 | UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn`<br/>client: `JobHunterApiTest.an answer of a newer server is read or needs an update`<br/>UI: `ResultsUITests.testEveryReasonOfAPageHasItsWords` |  |
| AC-9 | client: `AnalysisViewModelTest.a page is loaded again by its link`<br/>UI: `ResultsUITests.testEveryReasonOfAPageHasItsWords` |  |
| AC-10 | UI: `AnalysisUITests.testAStopShowsTheCriterionTheFactAndTheQuote`<br/>Swift: `WordsTests.theQuestionsAreInEnglishForTheRecruiter`<br/>UI: `AnalysisUITests.testTheQuestionsAreCopiedInEnglish` |  |
| AC-11 | client: `AnalysisViewModelTest.a hidden screen asks nothing`<br/>client: `AnalysisViewModelTest.a ready analysis is asked for once more when the screen opens again`<br/>client: `ComparisonTest.the result appears by itself while the screen is visible`<br/>UI: `AnalysisUITests.testAnAnalysisGoesOnWithoutTheApp` |  |
| AC-12 | client: `OutboxTest.after the limit the user sends the same vacancy again`<br/>client: `SendingViewModelTest.the screen follows the vacancy until the server accepts it`<br/>Swift: `WordsTests.theLimitSaysWhenItOpens`<br/>UI: `ResultsUITests.testALimitKeepsTheVacancy` |  |
| AC-13 | UI: `AnalysisUITests.testLinksAndTagsInAVacancyDoNothing` |  |
| AC-14 | UI: `ResultsUITests.testAKnownLinkShowsWhatTheUserDecided` |  |
| AC-16 | client: `AnalysisViewModelTest.a decision is made at once and can be taken back`<br/>UI: `AnalysisUITests.testADecisionADateAndANote`<br/>UI: `AnalysisUITests.testAStopCanBeSkippedAndAppliedFor` |  |
| AC-17 | client: `AnalysisViewModelTest.a decision is made at once and can be taken back`<br/>client: `ApplicationRepositoryTest.ac34 two changes without a network come to the server in their order`<br/>UI: `AnalysisUITests.testADecisionADateAndANote`<br/>UI: `AnalysisUITests.testAStopCanBeSkippedAndAppliedFor` |  |
| AC-18 | client: `NextStepTest.ac18 and ac19 the date depends on the new status`<br/>client: `AnalysisViewModelTest.a decision is made at once and can be taken back`<br/>UI: `AnalysisUITests.testADecisionADateAndANote` |  |
| AC-19 | client: `NextStepTest.ac18 and ac19 the date depends on the new status`<br/>UI: `AnalysisUITests.testADecisionADateAndANote` |  |
| AC-26 | client: `SectionsTest.ac26 every application is in one section and in the right place`<br/>UI: `ApplicationsUITests.testTheSectionsSayWhatToDoToday` |  |
| AC-27 | UI: `ApplicationsUITests.testWithoutApplicationsTheScreenExplainsWhatToDo` |  |
| AC-28 | client: `RemindersTest.ac28 the reminder comes on its day and not before nine`<br/>Swift: `ReminderTests.aDayHasOneRequestAtNine`<br/>Swift: `ReminderPlanTests.aMovedDateLeavesNothingOnTheOldDay` | вручную 2026-12-28: после перезагрузки симулятора iOS сама завела таймер на 9:00. Сам показ ждёт iPhone |
| AC-29 | client: `RemindersTest.ac29 one notification for a day and the next day has its own`<br/>Swift: `ReminderPlanTests.ofTwoStepsOneIsLeft`<br/>Swift: `ReminderTests.severalStepsAreOneNotification`<br/>UI: `ReminderUITests.testSeveralStepsOpenTheList` |  |
| AC-30 | Swift: `ReminderPlanTests.aMovedDateLeavesNothingOnTheOldDay`<br/>client: `RemindersTest.ac30 a date that was moved or removed or deleted does not remind` |  |
| AC-31 |  | вручную 2026-12-28: отказ, «Уведомления выключены», дата сохранена |
| AC-32 | Swift: `ReminderTests.whenTextsAreAlwaysVisibleThereIsNoCompany`<br/>Swift: `ReminderTests.oneStepSaysTheCompanyAndTheTitle`<br/>Swift: `ReminderPlanTests.aNotificationLosesTheStepsThatAreOver` | экран блокировки ждёт iPhone |
| AC-33 | UI: `ApplicationsUITests.testWithoutANetworkTheListAndTheOpenedAnalysisAreThere`<br/>client: `ApplicationRepositoryTest.ac33 without a network the list and the opened analyses are there`<br/>client: `AnalysisViewModelTest.without a network an analysis that was opened before is not an error` |  |
| AC-34 | client: `ApplicationRepositoryTest.ac34 two changes without a network come to the server in their order` |  |
| AC-38 | UI: `ApplicationsUITests.testAnotherLanguageOfThePhoneMeansEnglish` |  |
| AC-39 | client: `AnalysisViewModelTest.a status from the future asks to update the app`<br/>client: `JobHunterApiTest.an answer of a newer server is read or needs an update`<br/>UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn` |  |
| AC-40 | UI: `AnalysisUITests.testTheAnalysisComesByItselfAndCanBeReplaced`<br/>UI: `ResultsUITests.testEveryResultHasItsWordsAndItsWaysOn`<br/>UI: `ApplicationsUITests.testTheSectionsSayWhatToDoToday` |  |
| AC-43 | UI: `ApplicationsUITests.testTheSectionsSayWhatToDoToday` |  |
| AC-44 | client: `ApplicationsViewModelTest.without a network the list stays and its time is old`<br/>UI: `ApplicationsUITests.testWithoutANetworkTheListAndTheOpenedAnalysisAreThere` |  |
| AC-45 на iOS | iosClient: `PhoneClientTest.ac45 the files are not in a backup`<br/>Swift: `SessionKeychainTests.theSessionStaysOnThisPhoneAndIsThereOnALockedOne` | восстановление из iCloud ждёт iPhone |
| AC-46 | UI: `ApplicationsUITests.testFiveHundredApplications`<br/>Swift: `NetworkTests.aLongListOpensWithoutANetworkInASecond` |  |
| AC-48 | client: `AnalysisViewModelTest.a lost answer does not hide the analysis that has started` |  |
| AC-49 | client: `AnalysisViewModelTest.without a network the vacancy stays as it was and the user knows it`<br/>UI: `ResultsUITests.testATextInsteadOfAPageWaitsForTheServer` |  |
| AC-50 | client: `AnalysisViewModelTest.a ready analysis is asked for once more when the screen opens again` |  |
| AC-51 | UI: `ApplicationsUITests.testTheSectionsSayWhatToDoToday` |  |
| AC-52 | client: `OutboxTest.spec 003 ac52 an accepted vacancy is in the list without the list of the server`<br/>client: `SectionsTest.ac26 every application is in one section and in the right place`<br/>UI: `ApplicationsUITests.testAVacancyThatTheServerHasIsInTheList` |  |
| AC-53 | client: `OutboxTest.spec 003 ac53 a deletion goes before a new vacancy` |  |
| AC-54 | client: `ApplicationRepositoryTest.ac54 a refused change does not stop the others` |  |
| AC-55 | client: `ApplicationRepositoryTest.ac55 a change is not lost while the list is on its way` |  |
| AC-56 | client: `ApplicationsViewModelTest.a list that has never come is not an empty list`<br/>UI: `ApplicationsUITests.testAListThatWasNeverLoaded` |  |
| AC-57 | client: `AnalysisViewModelTest.without a network an analysis that was never opened still has its application`<br/>UI: `ApplicationsUITests.testWithoutANetworkTheListAndTheOpenedAnalysisAreThere`<br/>UI: `ResultsUITests.testWithoutANetwork` |  |
| AC-58 | client: `MigrationTest.a vacancy of the first version is still there in the last one` |  |
| AC-59 | client: `AnalysisViewModelTest.the same status changes nothing` |  |
| AC-60 | client: `ApplicationsViewModelTest.what waits is sent when the server is back or the user asks` |  |
| AC-61 на iOS | client: `SectionsTest.ac26 every application is in one section and in the right place` | включение телефона ждёт iPhone |
| AC-62 | Swift: `ReminderTests.aDayHasOneRequestAtNine`<br/>client: `RemindersTest.ac62 nine o'clock is where the phone is` | показ в другом поясе ждёт iPhone |
| AC-63 | Swift: `ReminderPlanTests.aNotificationLosesTheStepsThatAreOver`<br/>client: `RemindersTest.ac63 the notification keeps only what still needs an action` |  |
| AC-64 | client: `RemindersTest.ac64 a date that appears after nine does not remind`<br/>Swift: `ReminderPlanTests.aStepForTodayComesWithoutANotification`<br/>client: `SectionsTest.ac26 every application is in one section and in the right place` |  |
| AC-65 | UI: `ReminderUITests.testTheFirstDateAsksForNotifications` | вручную 2026-12-28: вопрос приходит после первой даты |
| AC-66 | UI: `ShareUITests.testAStepOpensAClosedApp`<br/>UI: `ReminderUITests.testOneStepOpensItsAnalysisOverTheOpenScreen`<br/>Swift: `NavigatorTests.aNotificationKeepsWhatIsOpen` |  |
| AC-67 | UI: `ReminderUITests.testTheFirstDateAsksForNotifications` |  |
| AC-70 | Swift: `ReminderTests.whenTextsAreAlwaysVisibleThereIsNoCompany` |  |
| AC-71 | Swift: `ReminderTests.oneStepSaysTheCompanyAndTheTitle`<br/>Swift: `ReminderPlanTests.aNotificationLosesTheStepsThatAreOver` | экран блокировки ждёт iPhone |
| AC-72 | Swift: `ReminderPlanTests.iosGetsTheNearestDaysOnly` |  |
| AC-73 | Swift: `ReminderPlanTests.ofTwoStepsOneIsLeft` |  |
| AC-74 | Swift: `ReminderPlanTests.aDateThatIsGoneOnTheServerIsGoneHere`<br/>Swift: `ReminderPlanTests.aNotificationLosesTheStepsThatAreOver`<br/>Swift: `ReminderPlanTests.aDateThatIsGoneTakesItsNotificationAway` |  |
| AC-75 | UI: `LooksUITests.testWithTheLargeFontAX3` | вручную 2026-12-28: снимки четырёх экранов с AX3 просмотрены |

## Спека 004: профиль и критерии

[004-profile-and-criteria.md](004-profile-and-criteria.md)

| Критерий | Тесты | Вручную или ждёт |
|---|---|---|
| AC-1 | client: `AccountTest.ac1 the first sign-in opens the criteria`<br/>client: `CriteriaViewModelTest.the first criteria close the form`<br/>UI: `SignInUITests.testANewPersonSignsInAndFillsTheCriteria` |  |
| AC-2 | client: `CriteriaFormTest.nothing is chosen for the user`<br/>UI: `ProfileUITests.testTheCriteria` |  |
| AC-10 | client: `ApplicationRepositoryTest.after new criteria every verdict is old until the server sends it again`<br/>client: `AnalysisViewModelTest.after new criteria the old verdict is out of date until the server answers`<br/>UI: `ProfileUITests.testOldVerdictsAreGoneWithTheOldCriteria` |  |
| AC-13 | client: `CriteriaViewModelTest.without an answer nothing is saved and the user can try again`<br/>UI: `ProfileUITests.testWithoutTheServerNothingIsLost` |  |
| AC-17 | client: `CvViewModelTest.a failure keeps the text in the field and the old CV` |  |
| AC-19 | client: `CvViewModelTest.deleting sends null and empties the field`<br/>UI: `ProfileUITests.testTheCv` |  |
| AC-20 | Swift: `NetworkTests.anAnswerLeavesNothingInTheFilesOfTheSystem`<br/>UI: `ProfileUITests.testWithoutTheServerNothingIsLost` |  |
| AC-21 | client: `AccountTest.ac11 every reason has its own answer`<br/>client: `SignInViewModelTest.ac11 the button works after every failure`<br/>UI: `SignInUITests.testEveryRefusalHasItsWords` |  |
| AC-22 | Swift: `SessionKeychainTests.theSessionStaysOnThisPhoneAndIsThereOnALockedOne`<br/>client: `AccountTest.nfr2 an answer does not show the secrets` | вручную 2026-12-28: в логе приложения, 1418 строк, нет ни сессии, ни CV |
| AC-23 | client: `AccountTest.ac19 the same person goes on after the end of the session`<br/>client: `AccountTest.ac20 another person has to decide about what is not sent`<br/>client: `OutboxTest.spec 004 ac23 and ac24 a new session sends what waits`<br/>client: `ApplicationRepositoryTest.an ended session keeps the changes until there is a new one` |  |
| AC-24 | UI: `ShareUITests.testWithoutASignInTheVacancyWaits`<br/>client: `AccountTest.ac21 and ac32 what was here before the first sign-in goes to the first person`<br/>client: `OutboxTest.spec 004 ac23 and ac24 a new session sends what waits`<br/>Swift: `SendingTests.theFirstShareWaitsForTheFirstSignIn` |  |
| AC-26 | Swift: `DeletionTests.ac51_nothingIsLeftOnThePhone`<br/>client: `DataDeletionTest.ac26 ac41 nothing is left and nothing is sent any more`<br/>UI: `ProfileUITests.testEverythingIsDeleted` |  |
| AC-27 | client: `DataDeletionTest.ac27 the server is silent and the phone keeps everything`<br/>client: `ProfileViewModelTest.ac27 a failure stays in the question and the next try works`<br/>Swift: `DeletionTests.aFailureDeletesNothing`<br/>UI: `ProfileUITests.testEverythingIsDeleted` |  |
| AC-31 | client: `CvViewModelTest.after a save the field has what the server keeps`<br/>UI: `ProfileUITests.testTheCv` |  |
| AC-35 | client: `AccountTest.ac1 the first sign-in opens the criteria`<br/>client: `CriteriaViewModelTest.the first criteria close the form`<br/>UI: `SignInUITests.testANewPersonSignsInAndFillsTheCriteria`<br/>UI: `ProfileUITests.testTheCriteria` |  |
| AC-36 | client: `AnalysisViewModelTest.after new criteria the old verdict is out of date until the server answers`<br/>UI: `ProfileUITests.testOldVerdictsAreGoneWithTheOldCriteria` |  |
| AC-37 | client: `CriteriaFormTest.hours are from 1 to 80`<br/>client: `CriteriaFormTest.a rate is above zero and has no separators of thousands`<br/>UI: `ProfileUITests.testTheCriteria` |  |
| AC-38 | client: `ProfileViewModelTest.shows what the server has every time it opens`<br/>UI: `ProfileUITests.testTheCriteria`<br/>UI: `ProfileUITests.testWithoutTheServerNothingIsLost` |  |
| AC-39 | UI: `ProfileUITests.testATurnOfThePhoneLosesNothing` |  |
| AC-40 | client: `ApplicationRepositoryTest.after new criteria every verdict is old until the server sends it again`<br/>UI: `ProfileUITests.testOldVerdictsAreGoneWithTheOldCriteria` |  |
| AC-41 | client: `DataDeletionTest.ac26 ac41 nothing is left and nothing is sent any more` |  |
| AC-42 | client: `DataDeletionTest.ac42 the deletion goes on without the screen` |  |
| AC-43 | client: `ProfileViewModelTest.ac43 nothing is deleted without an answer`<br/>UI: `ProfileUITests.testEverythingIsDeleted` |  |
| AC-44 | client: `AccountTest.ac1 the first sign-in opens the criteria`<br/>UI: `ProfileUITests.testEverythingIsDeleted` |  |
| AC-45 | UI: `ProfileUITests.testThePolicyWorksWithoutASessionAndANetwork` |  |
| AC-49 | UI: `ProfileUITests.testTheCvIsInNoFile` | вручную 2026-12-28: на снимке iOS заставка |
| AC-50 | iosClient: `PhoneClientTest.ac50 the first start after an installation wipes the old session`<br/>Swift: `SessionKeychainTests.theSessionOutlivesTheApp`<br/>UI: `ProfileUITests.testThePolicyWorksWithoutASessionAndANetwork` |  |
| AC-51 | Swift: `DeletionTests.ac51_nothingIsLeftOnThePhone`<br/>Swift: `SessionKeychainTests.theSessionOutlivesTheApp`<br/>Swift: `ReminderPlanTests.aDateThatIsGoneOnTheServerIsGoneHere` |  |
| AC-52 | iosClient: `PhoneClientTest.ac52 the window saves nothing while the app deletes everything`<br/>iosClient: `VaultSessionStoreTest.ac52 nothing is sent while another process deletes everything`<br/>Swift: `DeletionTests.theWindowSavesNothingWhileTheAppDeletes` |  |
| AC-53 | Swift: `NetworkTests.anAnswerLeavesNothingInTheFilesOfTheSystem` |  |

## Спека 005: вход и лимиты

[005-sign-in-and-limits.md](005-sign-in-and-limits.md)

| Критерий | Тесты | Вручную или ждёт |
|---|---|---|
| AC-1 | UI: `SignInUITests.testANewPersonSignsInAndFillsTheCriteria`<br/>client: `AccountTest.ac1 the first sign-in opens the criteria` |  |
| AC-2 | UI: `SignInUITests.testANewPersonSignsInAndFillsTheCriteria`<br/>UI: `SignInUITests.testAnotherPersonSeesWhatWillBeLost`<br/>Swift: `NetworkTests.theListComesFromTheServer` |  |
| AC-11 | UI: `SignInUITests.testEveryRefusalHasItsWords`<br/>UI: `SignInUITests.testAClosedWindowOfGoogleIsNotAnError`<br/>client: `AccountTest.ac11 every reason has its own answer`<br/>client: `SignInViewModelTest.ac11 the button works after every failure` |  |
| AC-16 | client: `AccountTest.ac16 after a sign-out there is nothing on the phone and no session on the server`<br/>Swift: `DeletionTests.aSignOutLeavesNothing` |  |
| AC-17 | client: `AccountTest.ac17 the app knows what is not sent`<br/>client: `ProfileViewModelTest.spec 005 ac17 a sign-out waits for a yes when something is not sent`<br/>UI: `SignInUITests.testASignOutAsksAboutTheUnsent`<br/>UI: `SignInUITests.testEverySignOutOpensTheSignIn` |  |
| AC-18 | client: `AccountTest.ac18 a sign-out works without a network`<br/>UI: `SignInUITests.testASignOutAsksAboutTheUnsent` |  |
| AC-19 | client: `AccountTest.ac19 the same person goes on after the end of the session` |  |
| AC-20 | client: `AccountTest.ac20 another person has to decide about what is not sent`<br/>client: `AccountTest.ac20 a vacancy on its way does not go to the account of another person`<br/>UI: `SignInUITests.testAnotherPersonSeesWhatWillBeLost` |  |
| AC-21 | client: `AccountTest.ac21 and ac32 what was here before the first sign-in goes to the first person`<br/>UI: `PasteUITests.testAVacancyWaitsForTheSignIn`<br/>UI: `ShareUITests.testWithoutASignInTheVacancyWaits` |  |
| AC-26 | client: `SendingViewModelTest.the screen follows the vacancy until the server accepts it`<br/>Swift: `WordsTests.theLimitSaysWhenItOpens` |  |
| AC-34 | UI: `ProfileUITests.testEverythingIsDeleted`<br/>client: `ProfileViewModelTest.ac27 a failure stays in the question and the next try works` |  |
| AC-35 | UI: `ShareUITests.testTheWindowOfTheOldPersonCloses`<br/>iosClient: `VaultSessionStoreTest.ac35 the window has no session when another person has come`<br/>Swift: `NavigatorTests.theScreensOfTheOldPersonCloseWhenAnotherOneComes` |  |
| AC-35 на iOS | UI: `ShareUITests.testTheWindowOfTheOldPersonCloses`<br/>iosClient: `VaultSessionStoreTest.ac35 the window has no session when another person has come`<br/>client: `JobHunterApiTest.nothing is sent without a session` |  |
| AC-36 | UI: `SignInUITests.testAClosedWindowOfGoogleIsNotAnError`<br/>client: `AccountTest.ac11 every reason has its own answer` | вручную 2026-12-28: настоящий вопрос iOS, «Отмена», сообщения нет |
| AC-37 | UI: `SignInUITests.testANewPersonSignsInAndFillsTheCriteria`<br/>Swift: `SessionKeychainTests.theSessionOutlivesTheApp` | вручную 2026-12-28, вход автора на симуляторе: в Keychain приложения одна запись, сессия |
| AC-38 | client: `AccountTest.ac16 after a sign-out there is nothing on the phone and no session on the server` | не проверено: повторный вход с настоящим аккаунтом Google |

## Спека 006: сравнение с cv

[006-cv-match.md](006-cv-match.md)

| Критерий | Тесты | Вручную или ждёт |
|---|---|---|
| AC-3 | client: `ComparisonTest.the button starts a comparison and waits for it`<br/>UI: `AnalysisUITests.testAStopShowsTheCriterionTheFactAndTheQuote` |  |
| AC-34 | UI: `AnalysisUITests.testAStopShowsTheCriterionTheFactAndTheQuote`<br/>UI: `SkillsUITests.testTheSkills`<br/>UI: `SkillsUITests.testEveryStateHasItsWordsAndItsButton` |  |
| AC-35 | UI: `SkillsUITests.testTheSkills`<br/>UI: `SkillsUITests.testEveryStateHasItsWordsAndItsButton` |  |
| AC-36 | UI: `AnalysisUITests.testTheAnalysisComesByItselfAndCanBeReplaced`<br/>UI: `SkillsUITests.testTheSkills` |  |
| AC-37 | UI: `SkillsUITests.testEveryStateHasItsWordsAndItsButton` |  |
| AC-38 | client: `ComparisonTest.the result appears by itself while the screen is visible`<br/>client: `ComparisonTest.a lost network does not stop the waiting`<br/>UI: `SkillsUITests.testTheResultComesByItself` |  |
| AC-39 | client: `ComparisonTest.the quotes from the CV are on the screen but not on the phone`<br/>UI: `SkillsUITests.testWithoutTheServer` |  |
| AC-41 | client: `ComparisonTest.a repeated comparison keeps the old answers`<br/>UI: `SkillsUITests.testEveryStateHasItsWordsAndItsButton` |  |
| AC-44 | client: `ComparisonTest.a reached limit is next to the button and changes nothing`<br/>client: `ComparisonTest.a lost answer is a failure only until the server shows that the comparison runs`<br/>client: `ComparisonTest.a comparison that has started is waited for without a network`<br/>client: `ComparisonTest.a CV that is gone on another phone is seen after the button`<br/>UI: `SkillsUITests.testWhyItDoesNotStart` |  |
| AC-45 | UI: `SkillsUITests.testTheFactsStayInTheirPlace` |  |
| AC-46 | client: `ComparisonTest.after a new CV the old answers are gone without a network too`<br/>client: `CvViewModelTest.after a save the field has what the server keeps`<br/>client: `CvViewModelTest.deleting sends null and empties the field`<br/>UI: `SkillsUITests.testWithoutTheServer` |  |
