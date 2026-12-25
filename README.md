# JobHunter2

Share a vacancy from your phone and learn in half a minute whether it is worth applying.
Kotlin Multiplatform, Jetpack Compose (Android), Ktor + PostgreSQL (backend), LLM for fact extraction and CV matching.

Personal learning and portfolio project. Not related to the code of the older Python tool in `~/job-hunter`.

## Status

Stage 1 of the brief is done: fact models and stop-factor rules, labels for 30 vacancies (see [evals/README.md](evals/README.md)),
fact extraction with an LLM, 17 invented test texts, the measurement script. Sonnet 5.6 and Opus 5.6 reach the stage 1
threshold, Haiku 5.5 does not (see [the plan](docs/specs/001-plan.md)). The server will use Sonnet 5.6 (ADR-007).
Stage 2, the backend, has started: the server analyses a vacancy by its text or its link and stores the result.
There is no access token and no spending limit yet (T19).

## Build

```bash
./gradlew build
```

Docker must be running: the server tests start their own PostgreSQL and remove it at the end. They do not touch the local database.

- `:shared` — data models that the server and the app exchange, Kotlin Multiplatform.
- `:rules` — facts and criteria in, verdict out. Kotlin/JVM, no LLM and no network.
- `:extraction` — prompt, JSON schema and the LLM client, Kotlin/JVM.
- `:pages` — one link in, the text of the vacancy or a reason out. Kotlin/JVM.
- `:server` — HTTP API on Ktor, PostgreSQL, Kotlin/JVM.
- `:evals` — quality check, Kotlin/JVM.
- `:androidApp` — the Android app, Jetpack Compose. It shows what the server decided and computes no verdicts.

The build needs the Android SDK, platform 37.0: set `ANDROID_HOME`, or `sdk.dir` in `local.properties`.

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

The server calls Claude, so it needs access to the Claude API:

```bash
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

| Request | Answer |
|---|---|
| `POST /vacancies` with `{"text": "..."}` | `202` and the `id`. The text is a vacancy or a link to it. The analysis runs in the background and costs about $0.014. A link that was analysed before: `200` and the old `id`, for free |
| `GET /vacancies/{id}` | Status, verdict, facts with quotes, questions for the recruiter. `page_unavailable` with a `reason`: send the text with `PUT` |
| `PUT /vacancies/{id}/text` with `{"text": "..."}` | `202`. Replaces the text and analyses it again |
| `GET /health` | `{"status":"ok"}`, or `503` when the database does not answer |

The contract is in section 6 of the specs [001](docs/specs/001-vacancy-analysis.md) and [002](docs/specs/002-vacancy-intake.md).
An example with an invented vacancy:

```bash
jq -Rs '{text: .}' evals/synthetic/texts/hidden-office.txt | curl -s -H 'Content-Type: application/json' -d @- http://127.0.0.1:8080/vacancies
```

The server loads a page once and respects `robots.txt` of the site. It opens only public addresses, so a link to `localhost` does not work.

| Variable | Default | Meaning |
|---|---|---|
| `HOST` | `127.0.0.1` | Address to listen on. `0.0.0.0` lets other computers connect: do not use it before T19 |
| `PORT` | `8080` | Port to listen on |
| `DATABASE_URL` | none | `jdbc:postgresql://host:port/name` |
| `DATABASE_USER` | none | User of the database |
| `DATABASE_PASSWORD` | none | Password of the database |
| `CRITERIA` | none | What the user accepts, JSON like in [criteria.json](evals/synthetic/criteria.json) |
| `ANTHROPIC_API_KEY` | none | Key of the Claude API. Not needed after `ant auth login` |

The server does not start without the `DATABASE_…` variables and `CRITERIA`. Only `./gradlew :server:run` fills them in: the database
from [compose.yaml](compose.yaml), the criteria from `evals/private/criteria.json`, or the invented ones when there is no such file.

After a change of the criteria restart the server: it computes all saved verdicts again, without the LLM (ADR-012).

## Run the app

It has the navigation, the themes and two languages. It does not talk to the server yet (T25). With a phone or an emulator connected:

```bash
./gradlew :androidApp:installDebug
```

```bash
./gradlew :androidApp:connectedDebugAndroidTest
```

## Docs

- [docs/AGENT_PROMPT.md](docs/AGENT_PROMPT.md) — implementation brief (requirements, architecture, stages).
- [docs/ROADMAP.md](docs/ROADMAP.md) — tasks of every stage: backend, Android, launch.
- [docs/specs/](docs/specs/README.md) — feature specs and their status.
- [docs/decisions.md](docs/decisions.md) — architecture decision records.
- [docs/BACKLOG.md](docs/BACKLOG.md) — work outside the first version.
