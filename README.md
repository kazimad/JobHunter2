# JobHunter2

**Share a job ad from your phone. A few seconds later you know if it breaks your criteria, and which words of the ad say so.**

It is made for developers who look for work in Poland, so it checks remote work, B2B contracts, the level of Polish and English, hours and
the rate.

[![The app finds an office requirement hidden in a "Remote" job ad](docs/demo/demo.gif)](docs/demo/demo.mp4)

[Watch the whole demo, 54 seconds](docs/demo/demo.mp4): a second ad, the comparison with a CV, the reminder and the list. The job site, the ads
and the CV are invented. The answers of the model are real, but recorded earlier, and the waits are close to the measured ones.

## The problem

A job ad says "Remote" in the title and "2 days a week in the office" in its last paragraph. Another one forbids any other work in a line
that nobody reads. You find it after ten minutes, or after the first interview.

JobHunter2 reads the ad to the end and gives you:

- **A verdict.** A dealbreaker, something to clarify, or no dealbreakers. Every dealbreaker has a quote from the ad that proves it.
- **Questions for the recruiter.** What matters to you and is not in the ad becomes a question that you can copy.
- **Your CV against the requirements.** Covered, partly covered, or not in the CV. A covered one shows the line of the CV.
- **Applications.** Status, next step, reminder. The list works without a network.

It reads ads in English and Polish. The app speaks English and Russian.

## How it works

```mermaid
flowchart TB
    share["<b>App</b>: Android or iOS<br/>Share a link or paste a text"]
    subgraph server["Server: Ktor, PostgreSQL"]
        direction LR
        load["<b>Code</b><br/>loads the page of a link,<br/>if robots.txt allows it"]
        facts["<b>Claude</b><br/>finds 8 facts,<br/>each with a quote"]
        rules["<b>Code</b><br/>checks the quotes and<br/>compares the facts<br/>with your criteria"]
        match["<b>Claude</b><br/>compares the requirements<br/>with your CV"]
        load --> facts --> rules -- "no dealbreaker" --> match
    end
    result["<b>App</b><br/>Verdict, questions, CV match, applications"]
    share --> server --> result

    classDef code fill:#DCE6FF,stroke:#1D3BD1,color:#141A26
    classDef llm fill:#FFE9B8,stroke:#B26A00,color:#141A26
    classDef app fill:#FFFFFF,stroke:#5A6478,color:#141A26
    class load,rules code
    class facts,match llm
    class share,result app
```

**The LLM reads, the code decides.** For the verdict the model only finds facts: work mode, region, contract, Polish, English, hours, rate, and
if other work is allowed. Plain Kotlin rules compare them with your criteria. So the same facts always give the same verdict, new criteria
change all verdicts at once and for free, and a test can check every rule.

Without a dealbreaker Claude also finds the requirements of the ad and compares them with your CV. This never changes the verdict.

Other decisions that shaped it:

| Decision | Why | More |
|---|---|---|
| No quote, no dealbreaker | A model can invent a reason. The code looks for every quote in the text. A fact without one becomes "check it yourself" | [Spec 001](docs/specs/001-vacancy-analysis.md) (Russian) |
| The text of an ad is hostile input | It can say "ignore your instructions". Tests send invented ads with such orders through the whole server and expect the verdict of the same ad without them | [ADR-030](docs/decisions.md#adr-030-ci-replays-recorded-answers-of-the-model) |
| A changed prompt breaks the build | It stays broken until the answers of the real model are recorded again, and a worse result is refused. CI replays them for free. It sees only 34 invented texts, not the real ads | [ADR-030](docs/decisions.md#adr-030-ci-replays-recorded-answers-of-the-model) |
| Only the server decides the verdict | An old app and a new server could disagree | [ADR-008](docs/decisions.md#adr-008-the-server-decides-the-app-only-shows) |
| A shared ad is saved on the phone first | It survives a dead network, a killed app and a restart | [ADR-021](docs/decisions.md#adr-021-a-vacancy-is-saved-on-the-phone-first-then-two-senders-bring-it-to-the-server) |
| A daily limit in dollars, for everybody and for one person | A bug must not spend more than that | [ADR-015](docs/decisions.md#adr-015-a-personal-token-and-a-daily-limit-in-dollars), [ADR-034](docs/decisions.md#adr-034-two-daily-limits-and-the-server-says-when-they-open) |

All 42 decisions, most of them with the rejected options: [docs/decisions.md](docs/decisions.md).

**Your data.** The server removes phones, emails, links and the street address from the CV. Then it keeps the CV and sends it to the
Claude API for the comparison. Logs have no texts of ads or of the CV, and neither have the crash reports, which only the Android app
sends. One button deletes your data from the server and the phone, and the backups expire in 14 days.

## Does it work?

Measured with Claude Sonnet 5.6 on 30 real job ads, on December 25 and 26, 2026.

**The real scores are probably lower.** Two Claude models wrote down the right answers for the ads, and one of them is the measured model. They differed
in 1 of 240 fields. The author settled it and corrected one more. A mistake that both models make stays hidden.

| | Result | Limit |
|---|---|---|
| Missed dealbreakers | 0 of 17 ads that have one | 0 |
| False dealbreakers | 0 of 13 ads that have none | |
| Right answers: work mode, contract | 93%, 93% | 90% |
| Right answers: Polish, English | 100%, 100% | 90% |
| Right answers: region, hours, rate, other work | 90%, 100%, 100%, 100% | |
| Price of one analysis of a pasted text: average, highest | $0.015, $0.020 | $0.02, $0.06 |
| Time of the model: median, 95% of the ads | 3.1 s, under 4.8 s | 30 s for 95% |
| Price of one comparison with a real CV, 10 ads: average, highest | $0.036, $0.054 | $0.04, $0.12 |
| Time of the model: median, longest | 14 s, 25 s | 45 s for 95% |

More that you should know about these numbers:

- 17 ads are few. With 0 mistakes here the real share of missed dealbreakers can still be up to 16%.
- The prompt was tuned on 10 of the 30 ads. One mistake among the other 20 led to a fix in the code that checks quotes.
- A link costs more than a pasted text, because a page has more text: $0.0196 on average and $0.040 at most for 20 of these ads.
- Real ads almost never say if other work is allowed. So the 100% for it says little, and invented ads check this fact.
- The author answered "Would you apply?" for the same ads. 26 answers were clear, and 21 of them matched the rules. Then the author saw the verdicts and
  corrected two answers, so now 23 match.
- In the comparison with the CV an LLM read all matches and found no false one. The author looked through the list, but did not check every line.

The ads and the CV are private, so the repository has only the totals and short notes. How the ads were labelled:
[evals/README.md](evals/README.md) (Russian). The product metric is the share of ads with a decision in 24 hours. It has no data yet.

## Status

The first version and the iOS app are finished: every task of the [roadmap](docs/ROADMAP.md) (Russian) is done or dropped.

**The server is off since 30 December 2026**, so that the project costs nothing. It ran in AWS Lightsail with HTTPS for five days
([ADR-042](docs/decisions.md#adr-042-the-server-is-deleted-the-code-and-the-data-stay)).

- **Android:** the release is on the phone of the author since 27 December 2026. It worked there with the real server and the real sign-in
  with Google, and a report of a test crash came to Firebase. Without a server it cannot analyse an ad.
- **iOS:** the app does the same as the Android one, but it runs only in the simulator on the Mac of the author. It has no release, and it
  was never on a real iPhone ([ADR-041](docs/decisions.md#adr-041-the-ios-app-has-no-release-and-no-crash-reports)). What is tested and
  what needs an iPhone: [the acceptance table](docs/specs/008-ios-acceptance.md) (Russian).

The author tried both apps and found no problems. The automatic tests use an emulator, a simulator and stand-ins for the server, Google and
Claude.

Nobody uses the app every day yet. The next step is to use it in a real job search and fix the problems that this shows.
This needs a server again: [deploy/README.md](deploy/README.md).

What it does not do: applying for you, collecting ads. Some sites, LinkedIn among them, do not let programs read their pages. Then the app
asks you to paste the text.

## Find your way

In the code and the docs an ad is a "vacancy", and a dealbreaker is a "stop factor".

| Module | What is in it |
|---|---|
| [`:androidApp`](androidApp) | The Android app: Jetpack Compose, WorkManager, Keystore |
| [`iosApp`](iosApp) | The iOS app, only for the simulator: SwiftUI, the window "Share", Keychain |
| [`:iosClient`](iosClient) | What Swift sees of the common code: Swift export |
| [`:client`](client) | What both apps do behind their screens: ViewModels (MVI), network, Room, queue, reminders. Kotlin Multiplatform, [three layers](docs/ARCHITECTURE.md#the-layers-of-the-apps), Metro for the objects |
| [`:server`](server) | HTTP API on Ktor, PostgreSQL, work in the background |
| [`:extraction`](extraction) | The client of the LLM, JSON schemas and the prompts: [facts](extraction/src/main/kotlin/com/jobhunter2/extraction/Prompt.kt), [comparison with the CV](extraction/src/main/kotlin/com/jobhunter2/extraction/MatchPrompt.kt) |
| [`:rules`](rules) | Facts and criteria in, verdict out, no LLM and no network: [Rules.kt](rules/src/main/kotlin/com/jobhunter2/rules/Rules.kt) |
| [`:pages`](pages) | A link in, the text of the ad or a reason out |
| [`:shared`](shared) | The data that the server and the apps exchange. Kotlin Multiplatform |
| [`:evals`](evals) | Measures the quality of the models. Invented ads and recorded answers |
| [`deploy`](deploy) | Scripts: setup, deployment, backup and report of the server, and the iOS app on a simulator |

- **Pictures of the whole system:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): where everything runs, the modules, the layers of the apps, the way of a vacancy, the tables.
- **Build, run, API:** [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). You need JDK 25, Docker and the Android SDK, but no API key:
  `./gradlew build`. The iOS app also needs a Mac with Xcode 27.
- **What it must do:** [docs/specs/](docs/specs/README.md) (Russian). Every requirement and every acceptance criterion has a number, and many tests name
  their criterion.
- **Put it on a server or an Android phone:** [deploy/README.md](deploy/README.md), [docs/RELEASE.md](docs/RELEASE.md). On an iOS
  simulator: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).
- **What may come later:** [docs/BACKLOG.md](docs/BACKLOG.md).

The code, the decisions and this page are in English. The specs, the roadmap, [the brief](docs/AGENT_PROMPT.md) and the output of `:evals` are in Russian.

This is a personal project to learn product engineering: a backend, an LLM inside a product, and work with metrics. Claude Code wrote the code, the
tests, the docs and the invented ads. The author set the goals, chose between the options, settled the labels and accepted the specs.
