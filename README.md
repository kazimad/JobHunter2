# JobHunter2

Share a vacancy from your phone and learn in half a minute whether it is worth applying.
Kotlin Multiplatform, Jetpack Compose (Android), Ktor + PostgreSQL (backend), LLM for fact extraction and CV matching.

Personal learning and portfolio project. Not related to the code of the older Python tool in `~/job-hunter`.

## Status

Stage 1 of the brief is done: fact models and stop-factor rules, labels for 30 vacancies (see [evals/README.md](evals/README.md)),
fact extraction with an LLM, 17 invented test texts, the measurement script. Sonnet 5.6 and Opus 5.6 reach the stage 1
threshold, Haiku 5.5 does not (see [the plan](docs/specs/001-plan.md)). The server will use Sonnet 5.6 (ADR-007).
Stage 2, the backend, has started: the server analyses a vacancy by its text or its link and stores the result.
Every request needs a personal token, and a daily limit stops the spending (ADR-015).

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

The metric "a decision in a day" shows which part of the vacancies got a decision in 24 hours (spec 003, FR-30):

```bash
docker compose exec db psql -U jobhunter2 -c 'select * from decision_in_a_day'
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
| `DELETE /profile` | `204`. Deletes the profile and all vacancies |
| `GET /health` | `{"status":"ok"}`, or `503` when the database does not answer. The only request without a token |

Every other request needs the header `Authorization: Bearer <ACCESS_TOKEN>`, otherwise the answer is `401 unauthorized`.
When the money for today is spent, `POST` and `PUT` of a vacancy answer `429 limit_reached`. Reading and links that were analysed before still work.

The contract is in section 6 of the specs [001](docs/specs/001-vacancy-analysis.md), [002](docs/specs/002-vacancy-intake.md),
[003](docs/specs/003-analysis-and-applications.md), [004](docs/specs/004-profile-and-criteria.md) and [006](docs/specs/006-cv-match.md).

A new database has no criteria, so an analysis has facts but no verdict. This command saves the invented criteria. Use
`evals/private/criteria.json` for your own:

```bash
jq '{criteria: .}' evals/synthetic/criteria.json | curl -s -X PUT -H 'Authorization: Bearer local-only-token-for-this-computer' -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/profile
```

An example with an invented vacancy:

```bash
jq -Rs '{text: .}' evals/synthetic/texts/hidden-office.txt | curl -s -H 'Authorization: Bearer local-only-token-for-this-computer' -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/vacancies
```

The server loads a page once and respects `robots.txt` of the site. It opens only public addresses, so a link to `localhost` does not work.

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | Address to listen on. `0.0.0.0` lets other computers connect |
| `PORT` | `8080` | Port to listen on |
| `DATABASE_URL` | none | `jdbc:postgresql://host:port/name` |
| `DATABASE_USER` | none | User of the database |
| `DATABASE_PASSWORD` | none | Password of the database |
| `ACCESS_TOKEN` | none | Secret that every request must carry, at least 32 characters. Make one with `openssl rand -hex 32` |
| `DAILY_LIMIT_USD` | `1` | What all analyses and comparisons of one UTC day may cost. `0` stops all paid work |
| `ANTHROPIC_API_KEY` | none | Key of the Claude API. Not needed after `ant auth login` |

The server does not start without the `DATABASE_…` variables and `ACCESS_TOKEN`. Only `./gradlew :server:run` fills them in: the
database from [compose.yaml](compose.yaml) and the token `local-only-token-for-this-computer`. Everybody can read it here, so with
another `HOST` the server asks for your own.

## Deploy the server

[deploy/README.md](deploy/README.md): one small server in AWS Lightsail with HTTPS and daily copies of the database (ADR-019).

## Run the app

Share a vacancy from a browser and choose JobHunter, or paste a link or a text in the app. The app shows the verdict, the dealbreakers
with quotes from the text, the questions for the recruiter and all the facts. Without a network the vacancy waits on the phone and goes on
its own later. The first start asks for the token and then for the criteria: without them there is no verdict. The criteria and the CV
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

At the first start the app asks for the token. For a server on this computer it is `local-only-token-for-this-computer`.
The release app has no server address before T21.

The emulator tests delete the app and its token from the device at the end:

```bash
./gradlew :androidApp:connectedDebugAndroidTest
```

## Docs

- [docs/AGENT_PROMPT.md](docs/AGENT_PROMPT.md) — implementation brief (requirements, architecture, stages).
- [docs/ROADMAP.md](docs/ROADMAP.md) — tasks of every stage: backend, Android, launch.
- [docs/specs/](docs/specs/README.md) — feature specs and their status.
- [docs/decisions.md](docs/decisions.md) — architecture decision records.
- [docs/BACKLOG.md](docs/BACKLOG.md) — work outside the first version.
