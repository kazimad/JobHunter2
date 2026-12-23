# Architecture decisions

## ADR-001: Relation to the Python project in `~/job-hunter`
- **Status:** accepted by the owner, 2026-12-23.
- **Context:** `~/job-hunter` already collects vacancies, filters them, prepares CVs and tracks applications on a Mac.
- **Options:** (a) separate product, the old project is only a source of rules and test data; (b) mobile client and backend
  on top of the old project; (c) replace the old project over time.
- **Decision:** (a). They are two separate projects in separate folders: `~/job-hunter` and `~/JobHunter2`.
- **Consequences:** the old tool keeps running unchanged; the backend is written from scratch; until B-003 is done,
  applications are tracked in two places.

## ADR-002: Fact fields and the evaluation set
- **Status:** proposed; the owner checks the fields while labelling.
- **Context:** stage 1 needs manual labels for 30 vacancies and a schema that the extraction script can share.
- **Decision:** one schema, `evals/fields.json`, for the labelling form and the extraction script. Fields: work mode, region,
  contract, Polish, English, workload, rate, exclusivity. Every stated fact has a quote; `not_stated` is a normal answer.
  The label also holds the owner's own verdict, to check the stop-factor rules separately from the extraction.
- **Why region was added:** it is not in the brief, but "remote, US only" is a frequent reason to reject a vacancy.
- **Labelling (changed 2026-12-23 at the owner's request):** an LLM drafts the answers, the owner checks every vacancy. Five
  vacancies are labelled from scratch to measure how far the draft is from the owner.
- **Known gap:** a keyword search over 6,049 developer vacancies found exclusivity wording at only 2 companies. This field needs
  synthetic test texts, and the app cannot rely on the vacancy text for it.

## ADR-003: Spec-driven development
- **Status:** accepted 2026-12-23: the owner closed all open questions of the first spec.
- **Context:** the quality threshold and the fact schema exist, but nothing defined how facts turn into a verdict.
- **Decision:** each feature starts with a spec in `docs/specs/`: goal, scope, requirements, acceptance criteria, open questions.
  Code starts after the owner closes the open questions. Each acceptance criterion becomes a test.
- **Consequences:** a spec is written right before its stage, not all at once. The stage 1 quality threshold still decides
  whether stage 2 starts. `docs/AGENT_PROMPT.md` keeps priority over the specs.

## ADR-004: The quality check script is written in Kotlin
- **Status:** accepted by the owner, 2026-12-23.
- **Context:** the script counts missed stop factors, so it needs the same rules as the server.
- **Options:** (a) Kotlin, calls the rules in `:shared`; (b) Python, faster to start, but the rules exist twice and can drift apart.
- **Decision:** (a).
- **Consequences:** stage 1 now includes the Gradle project, `:shared` with the rules and their tests. The LLM interface is written
  once and reused by `:server`. The sample builder and the labelling form stay in Python: they do not use the rules.
