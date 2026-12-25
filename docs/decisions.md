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
- **Labelling (changed twice on 2026-12-23 at the owner's request):** two LLMs of different models label all 30 vacancies
  independently. The owner decides only the fields where the two differ, and gives the verdict ("Would you apply?").
  Before that, the owner was to check every draft and label five vacancies from scratch.
- **Result:** the two labellings differ in 1 of 240 fields. The owner decided it, and corrected one more field where both agreed.
- **Limit of this labelling:** both models are from the Claude family and had the same rules. If both make the same mistake,
  nobody notices it. High agreement is not proof of accuracy, and a Claude model will score too high on this set. Say so next to
  every published number.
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

## ADR-005: LLM provider and model
- **Status:** accepted by the owner, 2026-12-23. T10 picks the model.
- **Context:** the server needs one call per vacancy: text in, 8 facts with quotes out, in a strict schema. It must read English and
  Polish. At stage 4 the same provider also gets the owner's CV. The brief requires one interface that hides the provider.
- **Options** (list prices of 2026-12-23, USD per million tokens, input / output):

  | Model | Price | One analysis | 600 a month |
  |---|---|---|---|
  | Claude Haiku 5.5 | 0.10 / 0.50 | 0.001 | 0.7 |
  | Claude Sonnet 5.6 | 2 / 10 | 0.022 | 13 |
  | Claude Opus 5.6 | 4 / 20 | 0.044 | 26 |
  | OpenAI gpt-6-luna | 0.10 / 0.50 | 0.001 | 0.7 |
  | OpenAI gpt-6.2-sol | 2 / 10 | 0.022 | 13 |
  | Gemini 3.5 Flash-Lite | 0.30 / 2.50 | 0.005 | 3 |
  | gpt-oss:20b on the owner's Mac (Ollama) | free | 0 | 0 |

  The cost is an estimate, not a measurement: 3,500 input tokens and 1,500 output tokens, thinking included. T10 measures it.
- **Decision:**
  - The server calls Claude through the API, with the official Java SDK.
  - T10 runs Haiku 5.5, Sonnet 5.6 and Opus 5.6 on the same set. The cheapest one that reaches the threshold of stage 1 wins.
  - T10 also runs `gpt-oss:20b` locally. It is a control for the measurement only, not a candidate for the server.
- **Why:** the price does not separate the providers: OpenAI has the same price at both levels. The Claude API has strict JSON
  schemas on all three models and an official JVM SDK, and does not train on API data by default. OpenAI and Google were compared
  by price only.
- **Against:** Opus and Sonnet labelled the reference set (ADR-002), so their score on it will be too high. Haiku did not take
  part, but it is from the same family. The invented vacancies (T9) do not have this problem, because their answers are known in
  advance. The local model is from another family, so its answers show how much to trust the set.
- **Why no free model on the server:** a local model needs 14 GB of memory and a machine that is always on, and Haiku costs about
  $0.7 a month. The free tier of Gemini does not allow apps for users in the EU. Mistral has no free API.
- **Consequences:** there is no EU-only option. The model runs in `global` or `us`, and data at rest is stored in the US. This
  applies to the vacancy text and later to the CV. Opus 5.6 also requires 30-day data retention. The privacy policy (T39) must say this.
- **Sources:** platform.claude.com (pricing, data residency, API and data retention, structured outputs), privacy.claude.com,
  developers.openai.com (pricing), aistudio.google.com (pricing, terms), docs.mistral.ai (tiers), ollama.com (gpt-oss).

## ADR-006: Fact extraction lives in its own module
- **Status:** accepted 2026-12-23, during T8.
- **Context:** both the quality check (`:evals`, now) and the server (`:server`, stage 2) need the prompt, the schema and the LLM
  client. `:shared` goes into the Android app and must have no server dependencies.
- **Options:** (a) keep it in `:shared`: the app would carry the prompt and the SDK; (b) keep it in `:evals` and move it later;
  (c) a new JVM module `:extraction`.
- **Decision:** (c). `:extraction` depends on `:shared`. `:evals` and `:server` depend on `:extraction`.
- **Details:**
  - `LlmClient` is the interface that hides the provider. `ClaudeClient` is the only class that knows the Anthropic SDK.
  - The JSON schema is built from the Kotlin types of `:shared`. A new field without a schema does not compile.
  - The prompt version is a hash of the prompt and the schema, so nobody can forget to change it.
  - The Claude API can pass a refused request to another model (`fallbacks`). It is off: each record must show one model and its
    price, and Haiku 5.5 does not support it. A refusal gives the status `failed` (FR-15).
- **Consequences:** one more module. The measured code and the code on the server are the same.

## ADR-007: Sonnet 5.6 and the price limit of one analysis
- **Status:** accepted by the owner, 2026-12-23. Closes T11.
- **Context:** T10 measured three Claude models on 30 real and 17 invented texts. ADR-005 says that the cheapest model that reaches
  the threshold wins. The numbers are in `docs/specs/001-plan.md`.
- **Options:**

  | Model | Threshold | Missed stop factors | Wrong fields of 240 | One analysis | 600 real vacancies a month |
  |---|---|---|---|---|---|
  | Haiku 5.5 | not reached | 2 | 14 | $0.0008 | about $0.5 |
  | Sonnet 5.6 | reached | 0 | 8 | $0.0136 | about $9 |
  | Opus 5.6 | reached | 0 | 3 | $0.0244 | about $16 |

- **Decision:**
  - The server uses Sonnet 5.6.
  - NFR-2: one analysis costs $0.02 on average and $0.06 at most, the repeated call included.
  - Stage 2 may start.
- **Why this limit:** a real vacancy costs $0.015 on average, the most expensive one with a repeated call cost $0.037. The longest
  allowed text (20,000 characters) with a repeated call should cost about $0.056. This last number is an estimate.
- **Against:**
  - The margin is small: on vacancies 11–30 `work_mode` is right in 18 of 20 cases, exactly 90%.
  - Sonnet 5.6 and Opus 5.6 labelled the reference set, so their score is too high.
  - The limit is a target. The code does not stop an expensive answer: one call may return up to 8,000 tokens. The journal (T17)
    shows it and the daily limit (T19) bounds the total.
- **Consequences:** a new prompt, model or reference set needs a new measurement, about $0.65 for Sonnet. If it misses a stop factor
  or a key field falls below 90%, fix the prompt or switch to Opus: only the model name changes, but the average price breaks NFR-2.

## ADR-008: The server decides, the app only shows
- **Status:** accepted by the owner, 2026-12-23. The code moves in T13.
- **Context:** the brief put the stop factor rules into `:shared`, and `:shared` goes into the Android app. So the app could compute
  a verdict itself. An installed app can stay old for months. Then the phone and the server could give different verdicts.
- **Options:** (a) keep the rules in `:shared`, the app can recompute a verdict without a network; (b) the rules run only on the
  server, `:shared` keeps the data models; (c) no shared module, the app has its own copy of the models.
- **Decision:** (b).
- **Details:**
  - `:shared` keeps what the server and the app exchange: facts, criteria, analysis, error codes. It also keeps the text length
    limits as numbers. It has no logic that affects a verdict.
  - The rules and the rate conversion move to a new JVM module `:rules`. `:server` and `:evals` depend on it.
  - The quote check and the text length check move to `:extraction`: they are steps of the extraction. `:evals` gets them from there.
  - `:androidApp` depends only on `:shared`, so it cannot call the rules even by mistake.
  - The app may show a hint in a form, for example "the text is too short". The server checks everything again.
- **Why not (c):** with one set of classes, a renamed field breaks the build. With two copies it breaks on the phone.
  This does not protect an app that is already installed: the API must stay readable for older versions.
- **Consequences:**
  - New criteria go to the server, and the server recomputes the verdict without an LLM call (FR-14). This needs a network.
  - Without a network the app shows the last verdict it saved.
  - A changed rule works for everyone after a server deploy. Nobody has to update the app.
  - Until T13 the rules stay in `:shared`. No app exists yet, so nothing can misuse them.
  - ADR-004 stays: the quality check and the server still call the same rules. Only the module changes.
