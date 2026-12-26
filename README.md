# JobHunter2

Share a vacancy from your phone and learn in half a minute whether it is worth applying.
Kotlin Multiplatform, Jetpack Compose (Android), Ktor + PostgreSQL (backend), LLM for fact extraction and CV matching.

Personal learning and portfolio project. Not related to the code of the older Python tool in `~/job-hunter`.

## Status

Stage 1 of the brief is done: fact models and stop-factor rules, labels for 30 vacancies (see [evals/README.md](evals/README.md)),
fact extraction with an LLM, 17 invented test texts, the measurement script. Sonnet 5.6 and Opus 5.6 reach the stage 1
threshold, Haiku 5.5 does not (see [the plan](docs/specs/001-plan.md)). The server will use Sonnet 5.6 (ADR-007).
Stage 2, the backend, has started: the server analyses a vacancy by its text or its link and stores the result.
People sign in with Google, everybody sees only their own data (ADR-031), and a daily limit stops the spending (ADR-015).

## Build

```bash
./gradlew build
```

Docker must be running: the server tests start their own PostgreSQL and remove it at the end. They do not touch the local database.

- `:shared` — data models that the server and the app exchange, Kotlin Multiplatform.
- `:rules` — facts and criteria in, verdict out. Kotlin/JVM, no LLM and no network.
- `:extraction` — prompts, JSON schemas and the LLM client, Kotlin/JVM.
- `:pages` — one link in, the text of the vacancy or a reason out. Kotlin/JVM.
- `:server` — HTTP API on Ktor, PostgreSQL, Kotlin/JVM.
- `:evals` — quality check, Kotlin/JVM.
- `:androidApp` — the Android app, Jetpack Compose. It shows what the server decided and computes no verdicts.

The build needs the Android SDK, platform 37.0: set `ANDROID_HOME`, or `sdk.dir` in `local.properties`.

GitHub runs the same build after every push: [.github/workflows/ci.yml](.github/workflows/ci.yml) (ADR-017).

## Run the server

Start the database, then the server:

```bash
docker compose up -d --wait
```

```bash
./gradlew :server:run
```

The server creates and updates the tables when it starts. `docker compose stop` stops the database and keeps the data,
`docker compose down -v` deletes the data.

The report shows on one page if the product keeps its promises: quality, decisions in a day, price, time and failures
([spec 007](docs/specs/007-metrics-report.md)). It is free and opens `build/metrics.html`. With the address of the deployed server it takes
the numbers from there:

```bash
deploy/metrics.sh
```

The server calls Claude, so it needs access to the Claude API:

```bash
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

| Request | Answer |
|---|---|
| `POST /vacancies` with `{"text": "..."}` | `202` and the `id`. The text is a vacancy or a link to it. The analysis runs in the background and costs about $0.014. A link that was analysed before: `200` and the old `id`, for free |
| `GET /vacancies/{id}` | Status, verdict, facts with quotes, questions for the recruiter, and `cv_match`: the comparison with the CV. `page_unavailable` with a `reason`: send the text with `PUT` |
| `POST /vacancies/{id}/cv-match` | `202`. Compares the vacancy with the CV in the background. Without a stop factor this starts by itself after the analysis. A comparison that runs or is up to date is not paid for again |
| `PUT /vacancies/{id}/text` with `{"text": "..."}` | `202`. Replaces the text and analyses it again |
| `DELETE /vacancies/{id}` | `204`. Deletes the vacancy and its application, only the price of the analysis stays |
| `GET /applications` | All applications with short data of their vacancies, the newest first. Every vacancy is an application |
| `PATCH /applications/{id}` with `status`, `next_step_on`, `note` | The changed application. An absent field stays, `null` clears it |
| `GET /profile` | The criteria and the CV, or `404` when there are none |
| `PUT /profile` with `criteria`, `cv` or both | The saved profile. New criteria change all verdicts at once, without the LLM. Contacts are removed from the CV |
| `DELETE /profile` | `204`. Deletes the account with its profile and all vacancies |
| `POST /sign-in/nonce` | `{"nonce": "..."}`. A number for the token of Google, good for 10 minutes and one sign-in |
| `POST /sign-in` with `{"id_token": "..."}` | `{"session": "...", "account_id": "..."}`. Only for people from `INVITED_EMAILS`, others get `403 not_invited` |
| `POST /sign-out` | `204`. Closes the session of the request |
| `GET /health` | `{"status":"ok"}`, or `503` when the database does not answer |

Only `GET /health` and the two requests of the sign-in are open. Every other one needs the header `Authorization: Bearer <session>`, otherwise
the answer is `401 unauthorized`. Everybody sees only their own data: for a record of somebody else the answer is `404`.
When the money for today is spent, `POST` and `PUT` of a vacancy answer `429 limit_reached` with the time when the next day begins. Reading and links that were analysed before still work.

The contract is in section 6 of the specs [001](docs/specs/001-vacancy-analysis.md), [002](docs/specs/002-vacancy-intake.md),
[003](docs/specs/003-analysis-and-applications.md), [004](docs/specs/004-profile-and-criteria.md), [005](docs/specs/005-sign-in-and-limits.md) and
[006](docs/specs/006-cv-match.md).

Requests by hand need no Google. This command makes a session for one hour. In a new database it also makes an account:

```bash
SESSION=$(./gradlew -q :server:run --args=session)
```

A new database has no criteria, so an analysis has facts but no verdict. This command saves the invented criteria. Use
`evals/private/criteria.json` for your own:

```bash
jq '{criteria: .}' evals/synthetic/criteria.json | curl -s -X PUT -H "Authorization: Bearer $SESSION" -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/profile
```

An example with an invented vacancy:

```bash
jq -Rs '{text: .}' evals/synthetic/texts/hidden-office.txt | curl -s -H "Authorization: Bearer $SESSION" -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/vacancies
```

The server loads a page once and respects `robots.txt` of the site. It opens only public addresses, so a link to `localhost` does not work.

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | Address to listen on. `0.0.0.0` lets other computers connect |
| `PORT` | `8080` | Port to listen on |
| `DATABASE_URL` | none | `jdbc:postgresql://host:port/name` |
| `DATABASE_USER` | none | User of the database |
| `DATABASE_PASSWORD` | none | Password of the database |
| `GOOGLE_CLIENT_ID` | none | Number of the app in Google Cloud, the client of the type "Web application" |
| `INVITED_EMAILS` | none | Who may sign in: addresses of Google accounts with commas between them |
| `DAILY_LIMIT_USD` | `1` | What all analyses and comparisons of one UTC day may cost, of all people together. `0` stops all paid work |
| `DAILY_LIMIT_PER_PERSON_USD` | `DAILY_LIMIT_USD` | The same for one person |
| `ANTHROPIC_API_KEY` | none | Key of the Claude API. Not needed after `ant auth login` |

The server does not start without the `DATABASE_…`, `GOOGLE_CLIENT_ID` and `INVITED_EMAILS` variables. Only `./gradlew :server:run` fills them
in: the database from [compose.yaml](compose.yaml), and a client id and an address with which nobody can sign in.

## Deploy the server

[deploy/README.md](deploy/README.md): one small server in AWS Lightsail with HTTPS and daily copies of the database (ADR-019).

## Run the app

Share a vacancy from a browser and choose JobHunter, or paste a link or a text in the app. The app shows the verdict, the dealbreakers
with quotes from the text, the questions for the recruiter and all the facts. Without a network the vacancy waits on the phone and goes on
its own later. The first start asks for the sign-in with Google and then for the criteria: without them there is no verdict. The criteria and the CV
are in the profile, the server removes contacts from the CV.

The first screen is the list of applications: what to do today, what to decide, what is in progress. An application has a status, a date
of the next step and a note. The list, the opened analyses and every change work without a network. On the day of the step, from 9:00, the
phone reminds of it. This works without a network too.

The profile also has the privacy policy (what is kept, where it goes, for how long) and a button that deletes all data from the server and
the phone.

Run the server first. With a phone or an emulator connected:

```bash
./gradlew :androidApp:installDebug
```

The debug app looks for the server at `127.0.0.1:8080`. This command makes that address lead from the phone to your computer. Repeat it
after you connect the phone again:

```bash
adb reverse tcp:8080 tcp:8080
```

The sign-in needs a project in Google Cloud: [deploy/README.md](deploy/README.md#the-sign-in-with-google). Give its client id to the server on
this computer in `GOOGLE_CLIENT_ID`, your address in `INVITED_EMAILS`, and the client id to the app with `-PgoogleClientId=...`. Without it the
button says that the sign-in did not work.

The release for a phone has its own key and address: [docs/RELEASE.md](docs/RELEASE.md).

The emulator tests delete the app and its session from the device at the end:

```bash
./gradlew :androidApp:connectedDebugAndroidTest
```

## Docs

- [docs/AGENT_PROMPT.md](docs/AGENT_PROMPT.md) — implementation brief (requirements, architecture, stages).
- [docs/ROADMAP.md](docs/ROADMAP.md) — tasks of every stage: backend, Android, launch.
- [docs/specs/](docs/specs/README.md) — feature specs and their status.
- [docs/decisions.md](docs/decisions.md) — architecture decision records.
- [docs/RELEASE.md](docs/RELEASE.md) — how to sign the app, install it on a phone and see its crashes.
- [docs/BACKLOG.md](docs/BACKLOG.md) — work outside the first version.
