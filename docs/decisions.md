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
- **Known gap:** a keyword search over 6,049 developer vacancies found exclusivity wording at only 2 companies. This field needs
  synthetic test texts, and the app cannot rely on the vacancy text for it.
