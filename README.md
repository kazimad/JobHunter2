# JobHunter2

Share a vacancy from your phone and learn in half a minute whether it is worth applying.
Kotlin Multiplatform, Jetpack Compose (Android), Ktor + PostgreSQL (backend), LLM for fact extraction and CV matching.

Personal learning and portfolio project. Not related to the code of the older Python tool in `~/job-hunter`.

## Status

Stage 1 of the brief is done: fact models and stop-factor rules, labels for 30 vacancies (see [evals/README.md](evals/README.md)),
fact extraction with an LLM, 17 invented test texts, the measurement script. Sonnet 5.6 and Opus 5.6 reach the stage 1
threshold, Haiku 5.5 does not (see [the plan](docs/specs/001-plan.md)). The server will use Sonnet 5.6 (ADR-007).
Next: stage 2, the backend.

## Build

```bash
./gradlew build
```

- `:shared` — fact models and rules, Kotlin Multiplatform, no LLM and no network.
- `:extraction` — prompt, JSON schema and the LLM client, Kotlin/JVM.
- `:evals` — quality check, Kotlin/JVM.

## Docs

- [docs/AGENT_PROMPT.md](docs/AGENT_PROMPT.md) — implementation brief (requirements, architecture, stages).
- [docs/ROADMAP.md](docs/ROADMAP.md) — tasks of every stage: backend, Android, launch.
- [docs/specs/](docs/specs/README.md) — feature specs and their status.
- [docs/decisions.md](docs/decisions.md) — architecture decision records.
- [docs/BACKLOG.md](docs/BACKLOG.md) — work outside the first version.
