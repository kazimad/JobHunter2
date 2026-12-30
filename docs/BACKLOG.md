# Backlog

Work outside the first version. One item = one section. Newest ideas go to the bottom of their priority group.

**Statuses:** `todo` · `in progress` · `done` · `dropped`
**Priority:** P1 (next) · P2 (soon) · P3 (someday)

| ID | Title | Priority | Status |
|---|---|---|---|
| B-001 | iOS app with all functions of the Android app: SwiftUI on top of a common Kotlin module, sign-in with Google. Only for the simulator, without a release (ADR-041). Plan: [specs/008-ios-plan.md](specs/008-ios-plan.md) | P2 | done |
| B-002 | Agent with tools: company research, reminders | P2 | todo |
| B-003 | Import applications from `~/job-hunter` | P3 | todo |
| B-004 | Time zone and required working-hours overlap as a fact field | P2 | todo |
| B-005 | Update exchange rates automatically (now fixed: NBP, 2026-12-23) | P3 | todo |
| B-006 | Monthly rate with part-time or flexible hours: ask instead of dividing by 168 h. Owner's decision of 2026-12-23: keep FR-11 as is | P3 | todo |
| B-007 | Control measurement with `gpt-oss:20b` in Ollama: a model from another family shows how much to trust the reference set (ADR-005) | P3 | todo |
| B-008 | RAG, "Similar vacancies": find similar vacancies in the `~/job-hunter` dump (about 20,000 distinct full texts) and compare them with the new one, with quotes. Needs PostgreSQL (T14) with pgvector, an embedding model (Anthropic has none) and its own spec. Start with about 1,300 texts that mention Android or Kotlin. Measure keyword, vector and combined search on 20–30 labelled queries. It never changes the verdict (ADR-008). Next step: questions to the whole base | P2 | todo |
| B-009 | Copy the questions for the recruiter in Polish when the vacancy is in Polish. Now they are always copied in English (spec 003, FR-6). The server has to return the language of the vacancy | P3 | todo |
| B-010 | Say that a vacancy is closed. Some sites keep the page and answer `200`, for example bulldogjob.pl writes "Job expired". Now such a vacancy gets an ordinary verdict | P2 | todo |
| B-011 | Closed test in Google Play (was T41). The owner gave it up on 2026-12-25. Whoever returns to it: a new personal account needs at least 12 testers for 14 days, and an app with accounts needs a web page where a person can ask to delete the account | P3 | dropped |
| B-012 | "I know this, but it is not in my CV": a button on a row with `missing`. A gap in the CV is not always a gap in the skills. The app collects such answers into a list of what to add to the CV. The answer itself stays `missing` until the words are in the CV (spec 006, FR-12) | P2 | todo |
| B-013 | The second "Share" got lost. When the screen of an earlier "Share" was open and the other app asked for a new task (`FLAG_ACTIVITY_NEW_TASK`), Android 15 and 16 only brought the old screen to the front: `ShareActivity` did not get the new text, neither in `onCreate` nor in `onNewIntent`. Fixed on 2026-12-26: every "Share" gets a new window, and it closes the older one (spec 002, FR-18, ADR-021). Checked on emulators with `am start` and all sets of flags, not with real browsers | P1 | done |
| B-014 | A switch "Send reports of crashes" in the privacy policy, before other people get the app. Now the release always sends them (ADR-033). Crashlytics has `setCrashlyticsCollectionEnabled` for it | P3 | todo |
| B-015 | Two small things that the demo showed (T44). The criterion of the work mode reads "Remote, Remote, rare visits": two values with a comma, and one of them has a comma inside (`FactWords.kt`). After the first "Share" the list shows "Share your first vacancy" for a moment, until the server answers | P2 | todo |
| B-016 | The iOS app does not bring back typed text (a pasted vacancy, a note, criteria) after the system has closed it. Android does. A CV must never be saved this way (ADR-024) | P3 | todo |
| B-017 | `PageTextTest.strangePagesAreReadInTime` depends on the speed of the machine. It allows 10 seconds. A Mac needs 1.5, but on 2026-12-30 GitHub failed it twice in a row and passed the third run of the same code. Compare the time of a page with the time of a page twice as long instead of a fixed limit | P3 | todo |
