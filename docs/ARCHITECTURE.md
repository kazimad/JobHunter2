# Architecture

Five pictures: [where everything runs](#where-everything-runs), [the modules](#the-modules), [the layers of the apps](#the-layers-of-the-apps),
[the way of a vacancy](#the-way-of-a-vacancy) and [the tables](#the-tables). The short version is in the [README](../README.md#how-it-works), the reasons are in [decisions.md](decisions.md).

Whoever adds a module, a table, a container or an outside service changes the picture in the same commit.

Where a box has a color, blue is our side, yellow is the LLM, grey is a service of somebody else.

## Where everything runs

```mermaid
flowchart TB
    subgraph phone["Android phone, or the iOS simulator"]
        direction LR
        app["<b>App</b><br/>shows, saves, sends"] --- room[("<b>Room</b><br/>the list and what<br/>is not sent yet")]
    end

    subgraph aws["AWS Lightsail: one server, Docker Compose"]
        direction LR
        caddy["<b>Caddy</b><br/>HTTPS"] --> server["<b>Server</b><br/>Ktor, all the logic"] --> db[("<b>PostgreSQL</b>")]
        backup["<b>Backup</b><br/>a copy every day,<br/>kept for 14 days"] --> db
    end

    firebase["<b>Firebase Crashlytics</b><br/>crashes without texts"]
    google["<b>Google</b><br/>says who signs in"]
    claude["<b>Claude API</b><br/>finds facts<br/>and requirements"]
    sites["<b>Job sites</b><br/>the page of a link"]

    phone -- "HTTPS" --> aws
    phone -. "only Android" .-> firebase
    phone --> google
    aws --> google
    aws --> claude
    aws --> sites

    classDef code fill:#DCE6FF,stroke:#1D3BD1,color:#141A26
    classDef llm fill:#FFE9B8,stroke:#B26A00,color:#141A26
    classDef other fill:#E8EAEE,stroke:#5A6478,color:#141A26
    class app,room,caddy,server,db,backup code
    class claude llm
    class sites,google,firebase other
    style phone fill:none,stroke:#5A6478
    style aws fill:none,stroke:#5A6478
```

- Of the four containers only Caddy is open to the internet. The database and the backup have no way out ([ADR-019](decisions.md#adr-019-one-lightsail-server-with-docker-compose-a-certificate-for-its-ip-address)).
- The key of the Claude API is only on the server. The app never talks to Claude.
- The two apps talk to the same server in the same way. The iOS app runs only in the simulator and tells nobody about its crashes
  ([ADR-041](decisions.md#adr-041-the-ios-app-has-no-release-and-no-crash-reports)).
- Google gives the phone a signed token. The server checks it with the public keys of Google and gives its own session ([ADR-031](decisions.md#adr-031-how-the-sign-in-and-the-separation-of-data-work)).

How a change gets there. CI only checks, it has no secrets and deploys nothing:

```mermaid
flowchart LR
    mac["<b>Computer of the author</b>"]
    ci["<b>GitHub Actions</b><br/>build, tests, recorded<br/>answers of the model"]
    lightsail["<b>Server</b><br/>AWS Lightsail"]
    phone["<b>Android phone</b>"]
    simulator["<b>iOS simulator</b><br/>on the same computer"]
    crash["<b>Firebase Crashlytics</b>"]

    mac -- "git push" --> ci
    mac -- "deploy.sh, SSH" --> lightsail
    mac -- "signed APK, USB" --> phone
    mac -- "ios-simulator.sh" --> simulator
    mac -- "names for<br/>crash reports" --> crash

    classDef code fill:#DCE6FF,stroke:#1D3BD1,color:#141A26
    classDef other fill:#E8EAEE,stroke:#5A6478,color:#141A26
    class mac,lightsail,phone,simulator code
    class ci,crash other
```

## The modules

An arrow means "uses". A dotted arrow is only for tests.

```mermaid
flowchart TB
    androidApp["<b>:androidApp</b><br/>screens, work in<br/>the background"]
    iosApp["<b>iosApp</b><br/>SwiftUI screens,<br/>window Share"]
    iosClient["<b>:iosClient</b><br/>what Swift sees<br/>of the common code"]
    client["<b>:client</b><br/>state of the screens, network,<br/>copy of the list, queue"]
    server["<b>:server</b><br/>HTTP API, database,<br/>background work"]
    evals["<b>:evals</b><br/>measures the quality<br/>of the model"]
    pages["<b>:pages</b><br/>a link in,<br/>the text of the ad out"]
    extraction["<b>:extraction</b><br/>prompts, client of Claude,<br/>check of quotes"]
    rules["<b>:rules</b><br/>facts and criteria in,<br/>verdict out"]
    shared["<b>:shared</b><br/>the data that the apps<br/>and the server exchange"]

    server --> pages & extraction & rules
    evals --> pages & extraction & rules
    server -.-> evals
    extraction -.-> rules
    pages & extraction & rules --> shared
    androidApp --> client --> shared
    iosApp --> iosClient --> client

    classDef code fill:#DCE6FF,stroke:#1D3BD1,color:#141A26
    classDef llm fill:#FFE9B8,stroke:#B26A00,color:#141A26
    class androidApp,iosApp,iosClient,client,server,evals,pages,rules,shared code
    class extraction llm
```

`:server` and `:evals` also use `:shared` directly. The picture leaves these two arrows out.

- **The apps cannot compute a verdict.** They see only `:client` and `:shared`, and the rules are not there ([ADR-008](decisions.md#adr-008-the-server-decides-the-app-only-shows)).
- **Both apps have the same code behind their screens.** `:client` has no code of one system, and its tests run on both ([ADR-037](decisions.md#adr-037-the-data-code-of-the-apps-lives-in-client),
  [ADR-038](decisions.md#adr-038-the-viewmodels-are-common-and-the-platform-gives-its-parts-to-one-container)). Swift sees it through `:iosClient`
  ([ADR-040](decisions.md#adr-040-swift-sees-the-common-code-through-iosclient)).
- **Only `:extraction` knows Claude.** Another model means another `LlmClient` ([ADR-006](decisions.md#adr-006-fact-extraction-lives-in-its-own-module)).
- **`:evals` measures the code of the server,** not a copy of it. The tests of the server take its recorded answers ([ADR-030](decisions.md#adr-030-ci-replays-recorded-answers-of-the-model)).

## The layers of the apps

An arrow means "knows". The names are examples.

```mermaid
flowchart TB
    subgraph di["di: makes all objects"]
        androidGraph["<b>AndroidGraph</b><br/>:androidApp"] --> clientGraph["<b>ClientGraph</b><br/>:client"]
    end
    phoneClient["<b>PhoneClient</b><br/>:iosClient, for Swift"] --> clientGraph

    presentation["<b>presentation</b><br/>screens, ViewModels,<br/>words, navigation"]
    domain["<b>domain</b><br/>Account, Reminders, models,<br/>interfaces of what it needs"]
    data["<b>data</b><br/>Room, Ktor, Keystore, Keychain,<br/>WorkManager"]

    di --> presentation & data
    presentation --> domain
    data --> domain

    classDef code fill:#DCE6FF,stroke:#1D3BD1,color:#141A26
    class androidGraph,clientGraph,phoneClient,presentation,domain,data code
    style di fill:none,stroke:#5A6478
```

| Module | `domain` | `data` | `presentation` |
|---|---|---|---|
| `:client` | all of it | Room, the client of the server, the queue | ViewModels, words of the facts, back stack |
| `:androidApp` | | Keystore, Google, WorkManager, crashes | Compose, the window "Share", the notification |
| `:iosClient` | | the session in the Keychain | functions for Swift |
| `iosApp` | | Keychain, Google, the background task | SwiftUI, the window "Share", the notification |

- **The domain knows nobody.** A repository is an interface there, and `data` implements it. `LayersTest` checks the imports of Kotlin
  ([ADR-044](decisions.md#adr-044-the-code-of-the-apps-has-three-layers-and-a-test-keeps-them-apart)).
- **Metro makes the objects** and finds a missing one during the build ([ADR-045](decisions.md#adr-045-metro-makes-the-objects)).

## The way of a vacancy

```mermaid
sequenceDiagram
    autonumber
    participant A as App
    participant S as Server
    participant D as PostgreSQL
    participant W as Job site
    participant C as Claude API

    Note over A: "Share" in any app
    A->>A: Saves the vacancy on the phone
    A->>S: POST /vacancies with its own key
    S->>D: Checks the daily limit, saves the row as "processing"
    S-->>A: 202 and the id

    par The app waits
        loop Every 2 seconds, after a minute every 10
            A->>S: GET /vacancies/{id}
        end
    and The server works
        opt It is a link
            S->>W: robots.txt, then the page
            W-->>S: HTML
            S->>D: Text of the ad
        end
        S->>C: Text of the ad
        C-->>S: 8 facts, each with a quote
        S->>S: Looks for every quote in the text
        opt A quote is not there
            S->>C: Asks once more about these facts
            C-->>S: New quotes
        end
        S->>S: Rules compare the facts with the criteria
        S->>D: Facts, verdict, price, "done"
        opt No stop factor, and there is a CV
            S->>C: Text of the ad and the CV
            C-->>S: Requirements with quotes from both
            S->>S: Looks for every quote in both texts
            S->>D: Comparison and its price
        end
    end
```

- **Nothing is lost.** Without a network the vacancy waits on the phone. WorkManager sends it later, and on iOS a task in the background or the
  next start of the app. The key makes one record out of repeated
  requests ([ADR-021](decisions.md#adr-021-a-vacancy-is-saved-on-the-phone-first-then-two-senders-bring-it-to-the-server)).
- **The row is the queue.** After a restart the server takes every row that is still "processing"
  ([ADR-011](decisions.md#adr-011-analyses-run-in-the-background-inside-the-server)).
- **It can end in another way:** `not_a_vacancy`, `unsupported_language`, `failed`, or `page_unavailable`. After the last one the app asks for the text.
- **New criteria need no LLM.** The server computes all verdicts again from the saved facts.
- **The verdict does not wait for the comparison** and does not depend on it
  ([ADR-025](decisions.md#adr-025-the-comparison-with-the-cv-is-a-second-llm-call-with-its-own-row-and-it-shows-only-quotes)).

## The tables

The database of the server. All columns are in the [migrations](../server/src/main/resources/db/migration).

```mermaid
erDiagram
    accounts |o--o{ sessions : "signs in"
    accounts ||--o| profile : "has"
    accounts ||--o{ vacancies : "owns"
    accounts |o--o{ llm_runs : "spends"
    accounts ||--o{ page_loads : "owns"
    vacancies ||--o{ status_changes : "history"
    vacancies |o--o{ page_loads : "link"
    vacancies |o--o{ llm_runs : "price"
    vacancies ||--o| facts : "analysis"
    llm_runs ||--o| facts : "found"
    facts ||--o| verdicts : "rules"
    facts ||--o| cv_matches : "comparison"
```

| Table | What is in it | Main columns |
|---|---|---|
| `accounts` | A person: a number from Google, no mail and no name | `google_sub` |
| `sessions` | Only the hash of a key. The key itself is on the phone | `hash`, `last_used_at` |
| `profile` | What the person looks for, and the CV without contacts | `criteria`, `cv` |
| `vacancies` | The ad, the state of its analysis, and the application | `text`, `source_url`, `status`, `revision`, `application_status`, `next_step_on`, `note` |
| `status_changes` | Every move of an application, for the metric "a decision in a day" | `old_status`, `new_status`, `changed_at` |
| `facts` | What Claude found in the ad, with quotes | `title`, `company`, `facts` |
| `verdicts` | What the rules said, with a copy of the criteria | `verdict`, `stop_factors`, `questions`, `criteria` |
| `cv_matches` | The comparison with the CV, with quotes | `status`, `requirements`, `outdated` |
| `llm_runs` | Every analysis and comparison: model, tokens, price, time | `kind`, `model`, `cost_usd`, `duration_ms` |
| `page_loads` | Every loaded page. Only the name of the site, not the link | `site`, `reason`, `duration_ms` |

- **A vacancy and its application are one row** ([ADR-020](decisions.md#adr-020-the-profile-is-in-the-database-an-application-is-a-part-of-its-vacancy)).
- **Facts and verdicts are apart:** new criteria change only `verdicts`.
- **`llm_runs` stays after a deletion,** without the person and the vacancy. The common daily limit is counted from it
  ([ADR-034](decisions.md#adr-034-two-daily-limits-and-the-server-says-when-they-open)).

The phone has a small database of its own ([ADR-026](decisions.md#adr-026-the-phone-keeps-a-copy-of-the-list-and-a-queue-of-changes)):

| Table | What is in it |
|---|---|
| `outgoing` | Vacancies on their way to the server |
| `applications` | The list, as the server sent it |
| `analyses` | The analyses that the user has opened, without quotes from the CV |
| `changes` | What the user changed and the server does not know yet |
| `list_refresh` | When the list came the last time |

On iOS the app and the window "Share" are two processes. The database lies in the App Group, where both can open it, and the session lies in
the Keychain that they share ([spec 004](specs/004-profile-and-criteria.md), section 9).
