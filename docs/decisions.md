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
- **Status:** accepted by the owner, 2026-12-23. The code moved in T13, 2026-12-25.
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
  - ADR-004 stays: the quality check and the server still call the same rules. Only the module changes.

## ADR-009: The server skeleton
- **Status:** accepted 2026-12-25, during T13.
- **Context:** the brief picks Ktor. The skeleton fixes how the server starts, reads settings and reports errors. T14–T21 build on it.
- **Decision:**
  - Ktor 3.6.3 with Netty, started from `main`. No Ktor Gradle plugin and no configuration file: the `application` plugin of Gradle
    already makes a folder that runs, and T21 can put it into Docker.
  - Settings come only from environment variables, `ServerConfig` reads them once. A wrong value stops the start and the message
    names the variable, not the value: later variables hold secrets.
  - By default only the same computer can connect (`HOST=127.0.0.1`). Docker sets `HOST=0.0.0.0`.
  - Every error has one body: `code` and `request_id` (FR-17). Codes are in `:shared` and are only added, never renamed.
  - Exception messages go neither to the answer nor to the logs. The log has the type and the place in the code. A JSON error quotes
    the text it could not read, so its message can hold a vacancy.
  - The request number is always made by the server. A number from the client could put any text into the logs.
- **Consequences:** debugging has less to look at: the log shows where it broke, but not on what data. No dependency injection
  library yet: `main` creates the few objects by hand.

## ADR-010: PostgreSQL 18, plain JDBC and SQL migrations
- **Status:** accepted 2026-12-25, during T14.
- **Context:** the brief picks PostgreSQL. FR-14 wants facts and verdicts apart, FR-16 wants a record of every analysis.
  Later B-008 needs vector search in the same database.
- **Options for access:** (a) plain JDBC with a small transaction helper; (b) Exposed: queries in Kotlin, but the tables are described
  twice, in the migration and in the code; (c) SQLDelight or jOOQ: code from SQL, one more build step.
- **Decision:**
  - (a). The server needs about ten queries, and SQL stays visible. HikariCP keeps the connections, Flyway runs the migrations
    from `server/src/main/resources/db/migration` when the server starts.
  - PostgreSQL 18 from the official Debian image. pgvector has an image with the same base (`pg18-trixie`), so B-008 can switch
    without a rebuild of text indexes.
  - Four tables:

    | Table | One row is | When a vacancy is deleted |
    |---|---|---|
    | `vacancies` | a vacancy: text and status | |
    | `llm_runs` | one analysis: model, prompt, tokens, price, time, error | stays without the link: it holds no text, and the daily limit needs the price |
    | `facts` | the current facts of a vacancy, JSON in the shape of `Facts` | deleted |
    | `verdicts` | the current verdict and the criteria it was computed with | deleted |

  - A verdict cannot exist without facts: the database checks it.
  - Facts are JSON, not eight tables: the server always reads them together, and the shape is already fixed by `:shared`.
- **Vacancy text in logs (FR-16):** a PostgreSQL error can quote the whole row. The driver option `logServerErrorDetail=false` keeps it
  out of exceptions, `log_error_verbosity=terse` keeps it out of the log of the database.
- **Tests:** they run on a real PostgreSQL in Docker (Testcontainers), not on a replacement such as H2. Without Docker they fail
  and are not skipped: a green build must mean that the database code works.
- **Consequences:** `./gradlew build` needs a running Docker. An applied migration is never edited, a change is a new file.
  T18 adds the link, the site and the status `page_unavailable` (spec 002) that way. The allowed values of statuses and errors
  are both in the migration and in Kotlin, a test keeps them equal.

## ADR-011: Analyses run in the background inside the server
- **Status:** accepted 2026-12-25, during T15.
- **Context:** an analysis takes up to 60 seconds and costs money. A phone can lose the network in that time, so `POST` answers at once
  and the app asks for the result later. The work must survive a restart and must not be paid for twice.
- **Options:** (a) coroutines in the server, the state is in PostgreSQL; (b) a queue in PostgreSQL that workers poll; (c) a separate
  broker such as RabbitMQ.
- **Decision:** (a). There is one server and one user. The row itself is the queue:
  - `processing` means "to be analysed". At the start the server takes all such rows again.
  - Every new text gets the next `revision`. A result is saved only when the row still has the revision it was made for.
    The journal gets its row in any case: the money is spent.
  - The server remembers the revisions it works on, so a repeated request does not start a second analysis.
  - At most four analyses go to the LLM at the same time, the rest wait.
  - An unexpected exception gives `failed`, so no vacancy waits forever. Three interrupted attempts give it too (ADR-015).
- **The user's criteria** come from the variable `CRITERIA` until the profile appears (T23, ADR-020). The verdict is stored with the
  criteria it was computed with.
- **Size of a request:** 256 KB. It is enough for 20,000 characters in any JSON encoding. A larger body is `text_too_long` and is not
  read to the end.
- **Consequences:**
  - Only one server may work with a database: a second one would take the same rows at its start.
  - An analysis that a stop interrupts is paid for, but is not in the journal: its tokens are unknown.
  - Until T19 anyone who reaches the port can spend money. T19 closed this (ADR-015).

## ADR-012: Verdicts are stored and computed again when the server starts
- **Status:** accepted 2026-12-25, during T16.
- **Context:** a verdict depends on the facts, the criteria and the code of the rules. The facts cost money, the other two are free
  to apply again. FR-14 forbids showing a verdict for old criteria.
- **Options:** (a) store only the facts and compute the verdict on every read; (b) store the verdict and compute it again when
  the criteria or the rules change.
- **Decision:** (b). The list of vacancies (T29) and the metrics (T31) need the verdict in SQL, and the row shows which criteria gave it.
  - At the start, before the first request, the server computes every verdict from the saved facts and updates only the rows
    that differ. It always checks all rows: a new version may have new rules with the same criteria.
  - It is one transaction: after an error all verdicts stay as they were, and the server does not start.
  - Facts that the new version cannot read are skipped, and the log has the number of the vacancy.
- **Consequences:** until the profile appears, new criteria need a restart. T23 calls the same code when the profile changes.
  An analysis can run at that moment, so T23 has to make sure that it does not save a verdict for the old criteria.

## ADR-013: Pages are loaded and cleaned in the module `:pages`
- **Status:** accepted 2026-12-25, during T18.
- **Context:** the server opens links that strangers can choose (spec 002). Such a link can lead into the internal network, and the page
  can be huge, slow, or full of other vacancies. The measurement in `:evals` needs the same code as the server.
- **Decision:**
  - A separate JVM module `:pages`: one link in, the text of the vacancy or a reason out. It does not know the database or the LLM.
  - **OkHttp** makes the requests. The Anthropic SDK already brings it, so the version is the same. Redirects are followed by our code:
    every step goes through the same checks.
  - **The address is checked in the socket**, at the moment of the connection. A check of the name before the request is not enough:
    the name can point to another address a moment later. One check covers names, plain addresses and redirects. Only public
    addresses are allowed, everything else is refused, IPv6 included. System proxies are switched off, they would hide the address.
  - **`robots.txt`** is read by our own parser (RFC 9309, about 100 lines): the longest rule wins. Patterns are compared without
    regular expressions, because the file is written by strangers. The first 500 KB are used. Rules live in memory for a day.
  - The program calls itself `vacancy-reader/0.1`: honest, but without personal data.
  - **jsoup** reads HTML. Our code removes hidden blocks, menus and other vacancies, then adds those lines of the `JobPosting`
    markup that the visible text does not have.
- **Rejected:** a browser on the server (heavy, and it runs scripts of strangers); only the markup (it is incomplete);
  an instruction for the LLM to skip other vacancies (it changes the prompt, and tests cannot prove it).
- **Consequences:** pages that are built only by scripts give `no_text`, and the user pastes the text. A new site can need a new rule
  for its block of similar vacancies.

## ADR-014: The title and the company come from the same LLM call
- **Status:** accepted 2026-12-25. The owner chose the same call (spec 003) and one common measurement for the new prompt.
- **Context:** a list of applications needs a name for every vacancy (spec 003, FR-1). The page of a site also names the site,
  its partners and sometimes other companies.
- **Decision:**
  - The answer of the LLM gets two strings, `title` and `company`. An empty string means that the text does not name it.
  - Code keeps a value only if the text has it word for word, by the same rules as for quotes. Otherwise the field is empty.
    There is no second call for it: a missing name does not change the verdict.
  - The company is the one that published the offer, a recruiting agency too. This is the one the user talks to.
  - Both values are stored next to the facts, in the same row. A new text removes them together with the facts.
- **Rejected:** the title of the page (sites add their own name and advertising to it, and a pasted text has no page);
  the `JobPosting` markup alone (pasted texts do not have it); a separate call (it costs almost as much as the analysis).
- **Consequences:** the prompt and the schema are new, so the measurement of 001 is repeated. Vacancies that were analysed
  before have no title until the next analysis.

## ADR-015: A personal token and a daily limit in dollars
- **Status:** accepted 2026-12-25, during T19. The token is gone since T33 (ADR-031), the limit stays. The limit per user is ADR-034.
- **Context:** every analysis costs money. Before T21 opens the port to the internet, a stranger must not be able to spend it, and
  a mistake in our own code must not spend it without an end.
- **Decision, the token:**
  - One secret in `ACCESS_TOKEN`, at least 32 characters. The server does not start without it.
  - The check stands in front of all routes, only `/health` is open. So a new route is closed until somebody opens it.
  - The server keeps only the hash and compares hashes in constant time. The token is random and long, so there is no lock after
    wrong attempts.
- **Decision, the limit:**
  - `DAILY_LIMIT_USD`, 1 dollar by default: about 60 analyses. `0` stops all paid work.
  - The sum is computed from the journal (`llm_runs`), so it survives a restart and a deletion of vacancies. There is no counter
    that can drift away from it.
  - An analysis that still runs counts as $0.02, otherwise a hundred vacancies sent at once would all pass. The check is in
    the same transaction that accepts the vacancy, and an advisory lock lets only one such check run at a time.
  - The day is a UTC day: in Poland it begins at one or two in the morning.
  - An analysis that was interrupted three times becomes `failed`. Its attempts are not in the journal, so the limit alone would
    not stop a server that falls and starts again.
- **Rejected:** `ktor-server-auth`: a route is open until it is put inside `authenticate`, and T33 will choose the real login anyway;
  a limit on the number of analyses (a long text costs four times more than a short one); a sliding window of 24 hours (the user
  cannot tell when it opens again); the spending limit of the Claude Console alone (it stops the server with an error that looks
  like a broken key).
- **Consequences:** the spending can pass the limit a little: running analyses can cost more than $0.02 each. The spending limit in
  the Claude Console stays a good second barrier. To change the token, change the variable and restart the server.

## ADR-016: The Android app is one module with Navigation 3 and a small MVI base class
- **Status:** accepted 2026-12-25 (T24)
- **Context:** stage 3 needs an app that only shows what the server decided (ADR-008). It has about six screens and one developer.
- **Decision:**
  - One module, `:androidApp`, with a package per screen. It depends on `:shared` and must not depend on `:rules`.
  - `:shared` gets no Android target: it has no Android code, and an Android app can use the JVM variant (Java 11 bytecode).
  - MVI: a screen has a `State` and an `Intent`, `MviViewModel` keeps the state in a `StateFlow`. A message is a part of the
    state, there is no stream of one-time events: an event is lost when nobody listens.
  - Text that a person types lives in the `TextFieldState` of the screen, not in the ViewModel. This keeps the cursor in place.
    It is saved, so it survives a rotation and the death of the process.
  - Navigation 3: the back stack is a list that the app owns, so its rules are plain functions with plain tests.
    The list of applications is always at the bottom.
  - The colours come from the approved mockups and not from the wallpaper, so the contrast is known. A test checks it (WCAG AA).
  - Android 8 (API 26) and newer. No backup of the data (spec 003, FR-28).
- **Rejected:** Navigation Compose with routes (the stack is hidden inside the library); an MVI library (the base class is
  a few lines); Koin now (there is nothing to inject yet, T25 decides); a module per feature (too much for this size).
- **Consequences:** Compose is held at BOM 2026.09.00: newer versions need Android SDK 37.1, and 37.0 is installed. `./gradlew build`
  now needs the Android SDK. The emulator tests are a separate command, they are not a part of `build`.

## ADR-017: One CI job on GitHub checks every push
- **Status:** accepted 2026-12-25, during T20
- **Context:** two sessions write code in one folder, and the build needs things that one computer may have by chance. The repository
  is private: the free plan gives about 2,000 minutes a month, and every job is rounded up to a whole minute.
- **Decision:**
  - One job runs `./gradlew build`: all modules, all tests, ktlint and Android lint. It also compiles the emulator tests.
  - It runs on every push to every branch, also when only documents changed. There is no separate run for a pull request: it would
    check the same commit twice. A new push stops the older run of the same branch.
  - The image is `ubuntu-26.04` and not `ubuntu-latest`, so GitHub does not change it for us. It has JDK 25, Docker and the Android
    SDK 37.0. The database tests start their own PostgreSQL, the same as here.
  - No secrets. Tests use a fake LLM, so CI cannot spend money. It does not see `evals/private/`.
  - Actions are pinned to a commit. The job may only read the repository.
  - The cache of Gradle is the open-source one. Only `main` writes it, other branches read it.
- **Rejected:** a job per module (each one is rounded up and prepares the computer again); the default cache of `setup-gradle`
  (proprietary, only a free preview for private repositories); emulator tests in CI (slow, two tests now); skipping documents (a rule to
  maintain that saves a few minutes).
- **Consequences:** when the free minutes end, GitHub stops the checks until the next month, it does not send a bill. Versions of the
  actions are updated by hand. After a change of a version or a build file the first run downloads everything again.

## ADR-018: The app talks to the server through one small Ktor client, the token lives in the Keystore
- **Status:** accepted 2026-12-25 (T25)
- **Context:** the app needs three requests now and about ten later. The token opens paid work (ADR-015), so it must not leak from the
  phone. The person has to see what to do after every error (spec 004, FR-18, FR-19).
- **Decision:**
  - Ktor client with the OkHttp engine, in `:androidApp`. The models are the ones from `:shared`.
  - A request returns `ApiResult`: a value or an `ApiFailure`. A failure is what the person can do about it, not an HTTP code. No answer,
    a page of a Wi-Fi login and an error 5xx are all "the server does not answer". A code that the app does not know shows the
    number of the request. An answer that the app cannot read asks to update the app.
  - The app checks a token with `GET /profile`: "not found" also means that the server let the request in. A wrong token never replaces
    the saved one.
  - The client does not follow redirects and has no log, so the token goes only to our server and to no file.
  - The token is encrypted with AES-GCM. The key is in the Android Keystore, the encrypted token is in DataStore. When the key is lost or
    the data is damaged, there is no token and the app asks for it again.
  - A text keeps its `Idempotency-Key` until it changes. Sending it again after a lost answer does not pay twice.
  - The address of the server is a part of the build. HTTP without encryption is allowed only in the debug build and only to `127.0.0.1`.
    The release build has an address in `.invalid` until T21.
  - Objects are created by hand in `JobHunterApp`. There are two of them. (Until ADR-045: now Metro creates them.)
- **Rejected:** Retrofit (a second way to describe JSON next to `:shared`); `EncryptedSharedPreferences` (deprecated); Koin or Hilt (two
  objects); a field for the address of the server (one more thing to type and a way to send the token to a stranger); a new endpoint
  to check the token (`GET /profile` comes with T23 anyway).
- **Consequences:** until T23 the server has no `/profile`, and the check relies on its `404`. A move to iOS would take the client out of
  `:androidApp`. The key was lost when the process died before the answer. The queue of T26
  keeps it (ADR-021).

## ADR-019: One Lightsail server with Docker Compose, a certificate for its IP address
- **Status:** accepted 2026-12-25 (T21), the hosting is chosen by the owner. The server worked until 2026-12-30, then it was
  deleted (ADR-042).
- **Context:** the server must run all the time, because analyses continue after the answer (ADR-011), and only one copy of it may work
  with the database. Under load it takes about 320 MB, PostgreSQL about 90 MB. There is one user and no domain.
- **Decision:**
  - AWS Lightsail in Stockholm, 2 GB of memory, $12 a month. A new AWS account gets a credit of at least $100 for six months.
  - Docker Compose: Caddy, the server, PostgreSQL and a container that copies the database. Only Caddy has open ports. The database is in
    a network without the internet.
  - HTTPS: Let's Encrypt gives free certificates for an IP address, Caddy gets and renews them. No domain and no other service.
  - Gradle runs on the developer's computer, the server only puts the result on a Java image. It has too little memory for Gradle, and
    there is no registry to pay for. `deploy.sh` takes the last commit and not the working folder: two sessions write there.
  - Secrets are in one file on the server that only its owner can read. `setup.sh` makes the token and the password, the person
    types the key of the Claude API.
  - A copy of the database is made every day and before every deploy. Copies are kept for 14 days. Each deploy also brings one to
    the developer's computer, so the end of the AWS account does not take the data away.
- **Rejected:** Netcup (half the price later, but six months are paid at once); Hetzner and OVHcloud (cheap servers were sold out on
  2026-12-25); Fly.io (no limit of spending, copies are kept for one day); Google Cloud Run (from $45 when it runs all the time);
  the managed database of Lightsail ($15 more a month); `sslip.io` (its shared limit of certificates ran out in 2026).
- **Consequences:**
  - The free plan of AWS closes the account after six months or when the credit ends. Before that: a paid plan or a move.
  - The terms of the free plan do not allow sensitive data. Go to a paid plan before a CV is saved there (T28).
  - A certificate lives six days, so a failed renewal is noticed soon. Look at it after the first week. The address is a part of the app
    (ADR-018), so a new address needs a new build. One user can live with that and without a domain (ADR-023).
  - Job sites can refuse requests from a data centre. On 2026-12-25 the start pages of eight sites answered the server and the
    developer's computer in the same way: five opened, `bulldogjob.pl`, `theprotocol.it` and `pracuj.pl` refused both.
  - A deploy stops the server for about ten seconds. An analysis that runs at that moment starts again and is paid twice.
  - Deleted data stays in the copies for up to 14 days. The privacy policy has to say so (T39).

## ADR-020: The profile is in the database, an application is a part of its vacancy
- **Status:** accepted 2026-12-25 (T23). ADR-019 is the deployment (T21). Replaces the variable `CRITERIA` of ADR-011 and the restart
  after new criteria of ADR-012.
- **Context:** the person changes the criteria in the app and expects new verdicts at once (spec 004, FR-5 to FR-8). An analysis can end
  at the same moment. A vacancy without an application cannot exist (spec 003).
- **Decision:**
  - The status, the date of the next step and the note are columns of `vacancies`, so one `id` serves both. Every change of the status
    also adds a row to `status_changes`, for the metrics of T31.
  - The table `profile` has one row until sign-in appears (T33). The migration takes the criteria from the newest saved verdict.
  - `PUT /profile` saves the criteria and all new verdicts in one transaction. The rules compute them from the saved facts, without
    the LLM. 500 vacancies must take less than 2 seconds, a test checks it.
  - A finished analysis reads the criteria in the transaction that saves its verdict. An advisory lock keeps it apart from
    `PUT /profile`: analyses share the lock, the profile takes it alone. A lock on the row would not work for the very first criteria.
  - Without criteria an analysis has facts and no verdict.
  - The server removes contacts from the CV with regular expressions before it saves the text, and says which kinds it removed. The
    text with contacts is in no table and in no log.
  - A deletion during an analysis wins: the result is dropped, only the price stays in `llm_runs`.
  - In a `PATCH` an absent field and `null` are different. The type `Change` in `:shared` keeps this difference in both directions.
- **Rejected:** a separate table for applications (a second `id` for the same thing); an LLM that cleans the CV (it would have to read
  the contacts first); cleaning on the phone (ADR-008); recalculation in the background (the app would show old verdicts for a while).
- **Consequences:** the cleaning is a guess. It keeps a bare domain, because it can be the name of a company, so the person checks the
  text (FR-15). A deleted analysis that still runs is not counted as running, so at most four of them, about $0.08, can pass the daily
  limit.

## ADR-021: A vacancy is saved on the phone first, then two senders bring it to the server
- **Status:** accepted 2026-12-25 (T26)
- **Context:** the person shares a vacancy in two taps, often in a lift or in the metro (spec 002, FR-1, FR-3, FR-18). It must not be lost
  without a network, without a token or after the death of the process, and it must not be paid for twice.
- **Decision:**
  - Every vacancy goes to a table of Room 3 before the first request. The row keeps the text, the `Idempotency-Key` and the reason why it
    is not sent yet. The text is deleted from the phone when the server has accepted it, and the row when it is 7 days old.
  - The app sends the vacancy at once. WorkManager sends what is left when there is a network: after the death of the process and after
    a restart of the phone too. A lock for each key and the same `Idempotency-Key` make one record out of both.
  - Only a failure that can pass on its own is repeated: no network, a silent server. Without a valid token the vacancy waits for a new
    one. After the daily limit or an unknown error it waits for the person.
  - `ShareActivity` is a separate activity in its own task with one screen in the stack, so "Back" returns to the browser. It shows the
    same screens as the app. Since 2026-12-26 every "Share" gets a new window (`documentLaunchMode="always"`), and it closes the older one,
    unless another app is over it. Without that Android only showed the old window when the other app asked for a new task, and the new text was
    lost (B-013).
  - A text longer than 40,000 characters is not saved. A shorter one always fits into the 256 KB of a request, so the server can answer
    with a clear reason. The other limits stay on the server (ADR-008).
- **Rejected:** only WorkManager (the system chooses the moment, and the person waits for the answer on the screen); only a request from
  the screen (lost with the process); a file or DataStore for the queue (the list of T29 needs Room anyway); a notification when the
  analysis is ready (decision of the owner in T12).
- **Consequences:**
  - A vacancy that the person deletes while its request is on the way can still appear on the server.
  - After "Force stop" in the settings Android starts nothing in the background. The vacancy goes when the person opens the app.
  - Every app on the phone can send a text to `ShareActivity`, this is how "Share" works. The daily limit (ADR-015) caps the price.
  - A change of the table needs a migration. The schema of each version is in `client/schemas/` (moved by ADR-037).
  - A vacancy that went without the person is not visible in the app before the list of T29.

## ADR-022: The analysis screen shows what the server sent and asks again when it opens
- **Status:** accepted 2026-12-25 (T27)
- **Context:** the server decides everything about a vacancy (ADR-008). The screen has to show eight facts, a verdict and every kind of
  failure in two languages, and the questions for the recruiter in English on any phone (spec 003, FR-3…FR-10). A verdict can change
  after the analysis, because the person changed the criteria.
- **Decision:**
  - The server sends codes, the app has the words for them in its string resources. One class, `FactWords`, turns facts, criteria and
    questions into text. The English copy of the questions comes from the same table through a `Context` in English.
  - Dates and numbers follow the language of the words, not of the system. A string resource named `language` says which one it is.
  - The screen asks the server each time it becomes visible. A ready analysis stays when the server does not answer.
  - Another text for a saved vacancy is not queued like a new one (ADR-021): it stays in the field. When the answer is lost, the app asks
    for the status before it says that nothing has happened.
  - A status or a field that this version does not know means "update the app". An unknown value of a criterion is shown as it came.
- **Rejected:** words from the server (every new language would need a release of the server, and the app could not check them); a queue for
  replaced texts (two texts of one vacancy could race, and the person looks at the screen anyway); a refresh by hand only (an old verdict
  looks like a new one).
- **Consequences:**
  - A new value of a fact needs a release of the app before the server may send it.
  - The app bundle is not split by language, so all words are on every phone.
  - Without a network the screen is empty after the death of the process. The cache comes with T29.

## ADR-023: Sign in with Google, our own sessions, no closed test
- **Status:** accepted 2026-12-25 (T32). The code is from T33 (ADR-031) and T34. It replaces the personal token of ADR-015.
- **Context:** the plan had ten testers. The owner gave up the closed test, so there is one user. The owner still wants the sign-in and the
  separation of data, to learn how it is done. The server has an IP address and no domain (ADR-019).
- **Decision:**
  - The app gets an ID token from Google through Credential Manager. The server checks it and opens its own session.
  - The server knows a person by `sub`. Google says that it never changes and is never reused, an e-mail address can change.
  - Only addresses from a list in the settings of the server may enter. The address is compared at sign-in and is not saved.
  - A session is a random key, the database has only its hash. So a session can be closed at once, and Google is needed only at sign-in.
  - A nonce from the server makes an ID token work once.
  - A record of another person is `404`, not `403`: the answer does not say that the record exists.
- **Rejected:** a code by e-mail (needs a domain, a mail service and saved addresses); an invitation code (a lost phone means lost data);
  Firebase Authentication (one more service with user data between the app and our server); signed tokens without a table of sessions (they work
  until they expire, even after a sign-out); passkeys (more work for the same single user).
- **Consequences:**
  - The owner has to create a project in Google Cloud before T33.
  - Google shows the name of the app in its window only after a check of the brand, and that check needs a page on an own domain. Without
    it the sign-in works, the window just does not show the name.
  - A phone without Google services cannot sign in.
  - Every table and every query gets an owner. T33 is easier after stage 3, when the app has its last tables.

## ADR-024: The criteria and the CV are only on the server, the app keeps no copy
- **Status:** accepted 2026-12-25 (T28)
- **Context:** the server computes every verdict from the criteria (ADR-008), and new criteria change old verdicts at once. The answer to a
  save can get lost. An analysis can be open while the criteria change in another window of the app. A CV is personal data, and Android
  writes the saved state of a screen to its own storage (spec 004, FR-4…FR-17).
- **Decision:**
  - The forms load what the server has each time they open. A save needs the network and is not queued like a vacancy (ADR-021). The same
    save can be sent again, so a lost answer costs only one more tap.
  - What the person enters in the form for the criteria is in the saved state of the screen. The text of the CV is only in the memory of the app:
    it survives a rotation, but not the death of the process.
  - A number in the app grows with every save of the criteria. An open analysis knows the number that its verdict belongs to. When they differ,
    it hides the verdict, the dealbreakers and the questions until the server answers. The facts stay, they do not depend on the criteria.
  - The first form opens by itself after the token and closes after the save. Later the form stays and says how many verdicts changed.
  - The app checks only what it can explain next to a field: what is missing, the limits, and "24,000", which is 24 in one country and
    24 thousand in another. The limits are in `:shared`, the server checks everything again.
- **Rejected:** a copy of the profile in Room (new criteria could stand next to old verdicts, and the CV would be on the phone); a queue for saves
  (the same problem, only later); removing contacts on the phone (a second set of rules, and it needs a release of the app to improve).
- **Consequences:**
  - Without a network the profile shows an error instead of the criteria.
  - A long text of a CV that is not saved is lost when Android stops the app.
  - The list of T29 has to use the same number. The answer to a save gets its button «Список» there too: today the list has no verdicts.

## ADR-025: The comparison with the CV is a second LLM call with its own row, and it shows only quotes
- **Status:** accepted 2026-12-25 (T35).
- **Context:** the analysis answers "may I apply", the comparison answers "do I know enough". The worst mistake is a skill that the CV does
  not have. The CV is private, the vacancy is a text of a stranger, and both go to the LLM together.
- **Decision:**
  - The comparison is a separate call after the verdict. The verdict does not wait for it and does not depend on it (ADR-008).
  - The LLM returns rows: a quote from the vacancy, `must` or `nice`, a quote from the CV and `have`, `partial` or `missing`. It writes no
    words of its own, so code can check everything that the user sees.
  - A quote is found only as whole words and only in its own text. `have` without a quote in the CV becomes `missing` with a mark.
  - One second call repairs only the rows with a wrong quote. The rows have numbers. A second answer about another requirement is ignored.
  - The rows of the first answer stand in the user message, not in the instructions: they can hold words of the vacancy.
  - The table `cv_matches` has one row for one analysis. A `task_id` marks the comparison that may write its result: a new text, a new CV or a
    deleted record changes it, and a late answer is dropped. Its price stays in the journal.
  - Analyses and comparisons use the same runner, the same journal `llm_runs` with a new column `kind`, and the same daily limit.
    A running comparison counts as $0.04.
  - Contacts are removed by the code in `:extraction`, so the server and the measurement send the same text.
- **Rejected:** one call for facts and comparison (the verdict would wait, and a stop factor would not save the money); embeddings or RAG (one
  CV fits into the prompt, see B-008); a percentage of the match and free explanations (nothing can check them); a new comparison of all
  vacancies after every change of the CV (50 vacancies cost about two dollars).
- **Consequences:**
  - A vacancy without a stop factor costs about three and a half times more than before: a comparison took $0.036 on average with a real CV
    and ten real vacancies, an analysis takes $0.014. On the short invented texts it was $0.011.
  - Saved analyses are not compared by themselves, they wait for the button.
  - After a change of the CV the old answers stay with a mark, and quotes that the new CV does not have are deleted from the database.
  - A server that dies in the middle loses the price of that one call. The next start pays for it again, at most three times. The same
    happens when the database does not answer for ten seconds right after the LLM: the comparison stays `processing` until the next start.
  - A change of the profile takes the facts before the comparisons, as a deletion does. In the other order the two would block each other.

## ADR-026: The phone keeps a copy of the list and a queue of changes
- **Status:** accepted 2026-12-26 (T29)
- **Context:** the list, the opened analyses, a status, a date, a note and a deletion must work without a network (spec 003, FR-25…FR-27).
  The server stays the owner of the data (ADR-008). An answer to an old request can come after a new tap. The number of ADR-024 that hides old
  verdicts lives in the memory of the process, and a saved verdict lives longer.
- **Decision:**
  - The second version of the Room database has the list, the opened analyses, the changes that the server does not have, and the time of the
    last refresh. The first three are JSON of the API: a new field of the server needs no migration. Room makes the migration from version 1.
  - Screens read only the database. An answer of the server goes there, never straight to a screen.
  - A tap changes the row and adds a change to the queue in one transaction. The queue goes to the server in the order of the taps, with the time
    of each tap. Every answer of the server is saved together with the changes that still wait, so an old status never comes back.
  - A counter grows when the server accepts a change. An answer that was asked for before that is thrown away and asked for again.
  - A refused change leaves the queue, the next ones go on, and the list is loaded again. A silent server or a wrong token stops the queue.
  - A deletion goes before new vacancies. The other order would find the old record by its link and then delete it.
  - The mark "this verdict is about old criteria" is a column. It replaces the number of ADR-024 and survives a restart of the app.
  - The app chooses the date 7 days after an application and sends it. The sections and their order are also on the phone. Verdicts, the number of
    dealbreakers and the reason of a closed page come from the server: `stop_count` and `reason` in the list are new.
- **Rejected:** columns for every field (a migration for every change of the API, and nothing here searches in SQL); only the last state instead of
  a queue (the server would lose the events for the metric of FR-30); a request at every tap with an error (the user would have to repeat it).
- **Consequences:**
  - The server must be deployed before the app. An old server sends no `stop_count`, and the list would say "0 dealbreakers".
  - Two phones with one token: the last change wins, nobody sees a conflict.
  - The texts of the opened vacancies are on the phone, inside the storage of the app. They are not in the backup of Android (FR-28).
  - The analysis is saved as it is, except the quotes from the CV: the database takes them out (ADR-027).

## ADR-027: The app shows a whole phrase of the vacancy and never saves words of the CV
- **Status:** accepted 2026-12-26 (T36)
- **Context:** a requirement is often one word, for example `Kotlin`. One word does not prove what the vacancy wants. The quote from the CV proves
  the answer, but the CV is not on the phone (spec 004, FR-16). A comparison ends while the user reads the same screen.
- **Decision:**
  - The server adds `vacancy_phrase` to a requirement: the sentence or the line around the quote, 300 characters at most. Code cuts it out of the
    text. The LLM does not know about it, so the prompt and its measurement stay the same.
  - A word can stand in several places. The phrase with the most other requirements wins: it is the list of requirements, not the title.
    A phrase that adds nothing to the quote is not sent.
  - The database of the phone gets a comparison without quotes from the CV. The quotes of the last answer live in the memory of the screen. They
    are shown only while the answers in the database are the same. Without a network the screen says that they will load, and it asks again.
  - A saved or deleted CV removes all comparisons from the phone, because every answer there is about the old CV.
  - The button of the comparison has its own failure in the state. A failed comparison does not hide the verdict, and the reverse.
  - The skills stand between the questions and the facts. When a comparison ends and its start is above the screen, the scroll moves by the
    change of the height, so the text under it stays in place. What the user opens grows down.
- **Rejected:** a phrase from the LLM (more output tokens, a new measurement, and one more text to check); a phrase cut on the phone (the logic is
  on the server, ADR-008); encrypted quotes in the database (a copy of the CV by parts, and FR-16 says no); a separate screen for the skills
  (the user decides on one screen).
- **Consequences:**
  - The server must be deployed before the app. An old server sends no `cv_match`, and then the app shows no skills.
  - In a text with a line of tags, such as `Skills: …`, the tags sometimes win over the sentence. It is true, but it says less.
  - After a change of the CV the comparisons come back one by one, when the user opens an analysis with a network.

## ADR-028: The phone plans one reminder at a time and remembers which ones have come
- **Status:** accepted 2026-12-26 (T30)
- **Context:** a reminder comes on the day of the next step, from 9:00 of the phone, without a network and after a restart (spec 003,
  FR-20…FR-24). Dates change on the phone and on the server. WorkManager counts a delay, not a time of the day. After a restart it plans its
  work again, but it does not listen to a new time or time zone.
- **Decision:**
  - There is one unique work for the nearest 9:00. Every change of a date in the database replaces it. The work takes all the steps whose time has
    come, shows one notification and plans the next work.
  - `reminded_on` in the row of an application is the date that the user already knows about. A reminder is ahead while it differs from the date of
    the step. So nothing comes twice, and a phone that was off gets its reminder later.
  - A date that appears after 9:00 of its day is marked at once: the user has just chosen it, or sees it in "Today".
  - Our own receiver makes a new plan when the clock or the time zone changes.
  - A reminder that falls in the time without the permission is marked as shown. Old reminders do not come in a crowd after the permission.
  - The app asks for the permission when the first date appears, and does not ask again after a refusal. Then the card has a button to the settings.
  - The app itself hides the companies on the locked screen. A locked phone gets a notification without them. A notification for an unlocked phone
    is secret, so the locked screen does not have it.
- **Rejected:** exact alarms (a special permission, and a reminder does not need a minute); a work that runs every day (it wakes the phone for
  nothing, and its hour moves); a push from the server (it needs Firebase and a network, the dates are already on the phone); a private notification
  with a public version (checked on Android 11, 13 and 15: with the default settings the locked screen shows the company).
- **Consequences:**
  - The system can delay the work, for example in the sleep mode of the phone. The spec promises "from 9:00", not the minute.
  - Android holds the work until the next start of the app in two cases: the user has force-stopped the app, or the power was cut soon after the
    first start. The second case was seen on Android 11 after `adb reboot`: the system had not saved yet that the app is in use. A usual restart
    keeps the reminder, so check it with `adb shell svc power reboot`.
  - Two phones with one token both remind.

## ADR-029: The metric "a decision in a day" is a view in the database
- **Status:** accepted 2026-12-26 (T31)
- **Context:** the product metric is the share of vacancies with a decision in 24 hours (spec 003, FR-30). The events are already there: every
  change of a status leaves a row in `status_changes` with the time of the tap (ADR-020). One person reads the number by hand, later a report
  reads it too (T42).
- **Decision:** the view `decision_in_a_day` holds the query, Flyway creates it, tests check it on a real PostgreSQL. It has one row: how many
  vacancies are old enough, how many got a decision in 24 hours, and the percent. An empty percent means that there is nothing to count yet.
- **Rejected:** a request of the API (nobody but the owner needs the number, and the app shows no metrics); a job that saves the number every
  day (the events stay, so any past day can be counted later); an analytics service (it would get private data about the job search).
- **Consequences:**
  - A migration that changes a column of the view must first drop the view and then create it again.
  - After the sign-in (T33) the view counts all the users together.
  - A deleted vacancy takes its events with it, so the metric can change for past days.

## ADR-030: CI replays recorded answers of the model
- **Status:** accepted 2026-12-26 (T37, T38)
- **Context:** a worse quality must break the build. CI has no secrets and must not spend money (ADR-017). The 30 real vacancies are private,
  so CI cannot see them. An answer of a model changes from call to call, so a live check would fail by accident.
- **Decision:**
  - `./gradlew :evals:record` asks the model of the server about the invented texts: 17 for the facts, 17 for the comparison with the CV. The
    raw answers lie in git, in `evals/recorded/answers.json`. The first recording cost $0.43 for all 38 answers and has no mistakes.
  - The tests give these answers to the code of today: parsing, the check of quotes, the second request, the rules. The score must reach the
    thresholds of specs 001 and 006, and no number may be worse than in `evals/recorded/quality.json`.
  - An answer has a key: a hash of the model, its settings, the instructions, the schema and the text. After a change of any of them the build
    fails and asks for a new recording. Only new keys are paid for: a change of one prompt does not pay for the other one.
  - A new recording that is worse than the old one is refused. `--args="worse"` accepts it, and then git shows the lower numbers. Nobody can
    accept a missed dealbreaker, a false `have`, an invented name, or a result below the threshold. The answers of a refused run are kept, because they are paid for.
  - The same answers go through the HTTP API of the server (T38). A vacancy with a foreign instruction must get the same verdict, dealbreakers
    and comparison as the same vacancy without it.
  - The model of the server is one constant, `SERVER_MODEL`. The recording and the server cannot use different models.
- **Rejected:** a call to the real model in CI (a key in GitHub, a price for every push, random failures); the private set in a closed storage (real
  vacancies and the CV would leave the computer of the owner); only fake answers written by hand (they say nothing about the model).
- **Consequences:**
  - A change of a prompt needs a paid recording before the push. The owner agrees to the price first.
  - The check sees a worse prompt, model or code. It does not see that the provider has changed the model behind the same name. The full
    measurement on the 30 real vacancies does (`:evals:measure`), and it stays a manual step before a release.
  - The invented texts are cleaner than real ones. A good result here is needed, but it is not a proof.

## ADR-031: How the sign-in and the separation of data work
- **Status:** accepted 2026-12-26 (T33)
- **Context:** ADR-023 chose Google and our own sessions. T33 had to put an owner into every table and query, check the tokens of Google, and never
  mix two people, neither in the database nor on one phone. The tests have no network and no Google account.
- **Decision, the server:**
  - Nimbus JOSE + JWT checks the token of Google: signature, issuer, time, our client id. It is one jar without other libraries, and it keeps
    the keys of Google for an hour. A key that Google does not have is a wrong token (`401`), no answer from Google is `503`.
  - Every method of a store takes the account as its first parameter, and every query has it in `where`. A forgotten owner does not compile. The
    test `TwoPeopleTest` calls every address with the numbers of another person and compares the answers with those for random numbers.
  - Every transaction locks the row of the account first and the vacancies after it. With another order the deletion of an account and a running
    analysis could stop each other for ever. People no longer wait for each other: the old lock of the profile was one for the whole server.
  - The numbers for a sign-in (nonce) and the counter of attempts are in memory. There is one server process. After a restart the person only
    presses the button again.
  - A session whose data were deleted stays for a day without an account, so a repeated `DELETE /profile` gets its `204`. The server deletes ended
    sessions every hour, apart from any request: a person who never comes back must not leave them for ever.
  - The commands `session` and `close-sessions` are arguments of the same program. They need the terminal of the server, HTTP has no way to them.
- **Decision, the app:**
  - The phone remembers the number of the account that owns its data, also after the end of the session. So it notices another person.
  - Another person comes in this order: delete the old data, then save the new session. A sender reads the session first and the vacancy after it.
    So a vacancy of one person cannot go to the account of another, even when it was already on its way.
  - Every window of the app watches that number. When it changes, the screens with data of the old person close. The screen of the sign-in cannot do
    it alone: "Share" has its own window, and the person can leave the sign-in before it ends.
  - A sign-out works without a network. The request to the server goes after it and nobody waits for it. It empties the phone with the same step
    as the deletion of everything (ADR-032), but it does not wait for what is on its way: that goes to the account where it belongs.
  - The window of Google is behind an interface, because an emulator has no Google account. The client id comes from the Gradle property
    `googleClientId`. It is not a secret.
- **Rejected:** the client library of Google for Java (ten more libraries for one check); PostgreSQL row level security (one more place with rules, and
  the pool of connections would have to set the person every time); one more table for the numbers of a sign-in; encryption of the number of the
  account on the phone (it says nothing without the server).
- **Consequences:**
  - Without a project in Google Cloud nobody can sign in. On a computer of a developer the command `session` is enough for `curl`.
  - The server does not start without `GOOGLE_CLIENT_ID` and `INVITED_EMAILS`. `deploy.sh` checks them before it touches the old version.
  - All sessions are closed together, because the server does not know whose address is whose (ADR-023).
  - A second server process would need the numbers and the counter in the database.

## ADR-032: Deleting everything stops the sending first, and the privacy policy lives in the app
- **Status:** accepted 2026-12-26 (T39)
- **Context:** one button deletes everything on the server and on the phone (spec 004, FR-22 to FR-25). The phone has a queue: a vacancy or a
  status that reaches the server a second after the deletion would stay there, and the person would think that nothing is left.
- **Decision:**
  - `DataDeletion` waits for what is on its way, holds the queue and the changes, asks the server, and only then empties the phone. A failure of the server changes nothing on the phone.
  - It runs in the scope of the app, so a closed screen does not cut it in half. The answer can get lost: a second request gets `204` too.
  - `clearAllTables` of Room empties the phone, so a new table cannot be forgotten. After it the app cuts the journal of SQLite: without that the
    deleted texts stayed in the file `app.db-wal` (seen on Android 13), and a test looks into the files now.
  - On the server a test asks PostgreSQL for the list of tables.
    A new table without a row in that test, or without `on delete cascade` from the account, breaks the build.
  - The name of a job site is no longer in the logs of the server, only in the journal of page loads. The deletion clears the journal and cannot
    reach the logs.
  - The policy is a screen of the app, in both languages, and works without a network. The strings are its only source.
- **Rejected:** a flag on the phone "the deletion has begun" to finish it after the death of the process (the window is a few milliseconds, the
  list empties itself with the next refresh, and a second tap repeats the deletion); a policy as a file in the repository (a second text that would
  differ from the first one); deleting the backups too (they protect from a broken disk, and they leave in two weeks by themselves).
- **Consequences:**
  - Whoever adds a kind of data, a receiver or a time of keeping changes the policy in the same commit. The next ones are the reports of
    crashes (T40).
  - Signing out (spec 005, FR-14 and FR-17) empties the phone with the same step, `Account.clearPhone`.
  - Caddy writes the IP address of a request that the server did not answer. The policy says so.
  - The numbers about Anthropic (30 days, 2 and 7 years, storage in the US) come from privacy.claude.com on 2026-12-26. They can change.
  - The policy has no contact address: the author is the only user. It needs one before other people get access.

## ADR-033: The release tells Firebase about crashes, but without texts
- **Status:** accepted 2026-12-26 (T40). The owner chose Crashlytics. The other options were a table on our own server and Sentry.
- **Context:** a crash on the phone must reach the author. A report of a crash can hold what the user wrote: Crashlytics sends the message of an
  error, and a JSON parser quotes the text that it could not read. Three things of the library were found in its code and not in its setup guide.
- **Decision, the reports:**
  - Our handler stands before the one of Crashlytics and gives it a copy of the error. The copy has the places in the code, and the name of the
    error instead of its message. No keys, logs or numbers of a person are added.
  - Crashlytics stays at 20.0.6. Since 21.1.0 it sends dumps of the whole memory after an "out of memory" from Android 17. They would hold
    vacancies, the CV and the session. Only a setting on the side of Google switches it, the app has no say.
  - Events about every start of the app are off (`firebase_sessions_enabled`). The console shows no share of starts without a crash.
  - The app starts Firebase itself. The settings lie in `src/release`, so the debug app, CI and a build without them never talk to Firebase.
- **Decision, the release:**
  - The key and its password, the address of the server and the client id are in `~/.gradle/gradle.properties`. `deploy/setup-release.sh` writes
    them. A release without them builds as before, but it has no signature and no server.
  - The address must begin with `https://`, otherwise the build stops: the session would travel without encryption.
  - R8 makes the app small: 3.4 MB instead of 11.8. It keeps the names of errors, because a report has them as a text.
  - The mapping goes to Google only with `-PuploadMapping`. Otherwise every `./gradlew build` on the computer of the author would send it.
- **Rejected:** the newest Crashlytics with the dumps switched off in the console (one wrong click there, and nobody notices); replacing the message
  inside the real error with reflection (it is a hidden field of Android); a release without R8 (four times larger, and nobody would see what R8
  breaks); the key in the secrets of GitHub (nobody builds a release there).
- **Consequences:**
  - In the console every crash has the type `Crash`. The real name stands in the place of the message. The groups come from the places in the code.
  - `google-services.json` has a key of the Firebase API, and it gets into the app. The rule "no API keys in the app" is about keys that spend money
    or open data. This one only says which project the reports belong to. It still stays out of git.
  - Google keeps reports for 90 days in any of its countries. "Delete all data" cannot reach them, because they have no link to an account. The
    policy says so.
  - An old Crashlytics gets no fixes. See [RELEASE.md](RELEASE.md) before an update.
  - Not checked before the first real release: that a report arrives in the console, and that the console reads the mapping.

## ADR-034: Two daily limits, and the server says when they open
- **Status:** accepted 2026-12-26 (T34)
- **Context:** one common limit (ADR-015) lets one person spend the money of everybody. The app has to say when the limit opens again
  (spec 005, FR-26), but it must not know the rules of the server (ADR-008).
- **Decision:**
  - `DAILY_LIMIT_PER_PERSON_USD` limits every person, `DAILY_LIMIT_USD` all of them together. Without the first one a person may spend everything, so
    nothing changes for a single user.
  - One query counts both sums from the journal and from the work that still runs, under the same lock as before. A second lock or a counter per
    person would only add a place for mistakes.
  - The answer has one code for both limits and the time when the next UTC day begins: `opens_at`. The app shows it in the local time. The time is
    saved with the vacancy that waits on the phone, so tomorrow the app does not say that the limit is still reached.
  - A deletion of the account starts the limit of the person again, because the server forgets who has spent the money. The common limit
    remembers it.
- **Rejected:** the header `Retry-After` (seconds from now, and nobody knows how long the answer lies on the phone); two codes for two limits (the person
  can only wait in both cases); the end of the UTC day computed in the app.
- **Consequences:** the database of the app has a new column (version 4). A person who deletes the account and comes back can spend up to the
  common limit.

## ADR-035: The report is one page, built on the computer of the owner
- **Status:** accepted 2026-12-26 (T42)
- **Context:** the numbers live in two places. Prices, times and decisions are in the database of the server. The answers of the model about the
  real vacancies are only on the computer of the owner and must not leave it. Nobody should add numbers by hand.
- **Decision:**
  - `deploy/metrics.sh` asks the server for its numbers through SSH and joins them with the quality into `build/metrics.html`. No LLM is asked.
  - The server counts, as everywhere (ADR-008): the new command `metrics` prints JSON with numbers, dates and codes. It has no address in
    the API, so nobody can ask for it through the internet.
  - The quality is counted again at every run: the saved answers go through the rules and the labels of today. The report says when these answers belong
    to an older prompt. Then a good number is no proof any more, but a bad one still counts.
  - Every number that has a limit in the specs is compared with it. "No data" is a state of its own: an empty table must not look like a good result.
  - The limits look at the last 28 days, and a table shows 12 weeks. Over all the time a new problem would drown in old numbers.
  - The view `vacancy_decisions` says what a decision in a day is. Both the report and `decision_in_a_day` (ADR-029) read it.
- **Rejected:** Grafana or another service (one more program to run and to protect, for one reader); a screen in the app or a page of the server
  (it would open private numbers to the internet, and the server does not have the real vacancies); a job that saves a report every week (the events stay
  in the database, so any past week can be counted again); a file with the numbers in git (it would be old after a day).
- **Consequences:**
  - The report works only on the computer that has `evals/private/`. Elsewhere the quality of the real vacancies says "no data".
  - A deleted vacancy leaves the product numbers, but its price stays. The two parts can count a different number of vacancies.
  - The product metric has no target yet, so the report shows it and does not judge it.

## ADR-036: Swift export connects the Kotlin code with SwiftUI
- **Status:** accepted 2026-12-28 (T46)
- **Context:** the iOS app has to share the network, the database and the ViewModels with Android ([plan](specs/008-ios-plan.md)). Swift export is
  Beta, and Gradle 9.9.0 with AGP 9.5.3 is newer than the versions that JetBrains has tested. A trial app with a share extension ran on the
  simulator (iPhone 17, iOS 27.3).
- **Decision:**
  - Swift export is the bridge. A `StateFlow` comes as an `AsyncSequence`, a sealed state as an enum with `sealedType()`, `suspend` as `async`.
  - Every ViewModel for iOS has a `state` with its own type. From the generic `MviViewModel<State, Intent>` Swift gets a state without a type, and
    every screen would need a cast.
  - Swift does not read `ChoiceFact<T>.value`: the cast to `WorkMode` always fails. Kotlin prepares the words, as planned.
  - The app asks the database again when it comes to the front. Room does not see the rows of another process, and
    `InvalidationTracker.refreshAsync()` does not help: the row was in the file, but not on the screen.
  - The name of the Keychain group comes from `Info.plist` with `$(AppIdentifierPrefix)`. Without the prefix iOS answers -34018.
  - The address of the server stays an IP (ADR-019). iOS trusts its certificate, with no exception in `Info.plist`.
  - The server does not change for the sign-in. GoogleSignIn 10.1.0 with the iOS client and the web client as `GIDServerClientID` gave a token with
    the `aud` of the web client and the nonce of the server, and `POST /sign-in` answered 200.
- **Rejected:** an Objective-C framework with KMP-NativeCoroutines. It was not tried, because Swift export was enough. It stays the way back.
- **Consequences:**
  - Swift 6 does not let a screen call a `suspend` function of a Kotlin class that it keeps, until the class is marked `@unchecked Sendable`.
    Screens that only send intents do not need this.
  - The app and the extension carry the Kotlin code twice: 13 of 27 MB in the release for the simulator.
  - The extension takes 31 MB with Room, Ktor and a simple screen. The simulator has no limit, so this is only a measurement.
  - Not checked: sharing a link from Safari, two processes that write at the same moment, a real iPhone.

## ADR-037: The data code of the apps lives in :client
- **Status:** accepted 2026-12-28 (T48)
- **Context:** iOS needs the same network, database, queue and reminders as Android ([plan](specs/008-ios-plan.md)). This code was in `:androidApp`.
  The phone of the author already has a database that must survive the update.
- **Decision:**
  - A new Kotlin Multiplatform module, `:client`, for Android, `iosArm64` and `iosSimulatorArm64`. It depends on `:shared` and must not depend on
    `:rules` (ADR-008). It takes the data code out of the one module of ADR-016. `:shared` stays the contract with the server.
  - The packages stay `com.jobhunter2.app…`. So the name of `AppDatabase` and its schemas are the same, and Android needs no migration.
  - Android keeps the SQLite of the phone. iOS gets the bundled one: Room needs a driver there.
  - Files with Keystore, WorkManager and notifications stay in `:androidApp`. The module knows only the interface or a function.
- **Rejected:** put it into `:shared` (the server would get a database of the phone); copy the code to Swift (two sets of rules for one queue).
- **Consequences:**
  - A test in `commonTest` runs on the JVM and on the iOS simulator. Its name cannot have a comma.
  - `./gradlew build` on a Mac needs Xcode. Linux compiles the code for iOS, but does not run its tests.
  - Room brings an old `kotlinx-serialization-json-okio` to the iOS tests, so its version is set by hand.

## ADR-038: The ViewModels are common, and the platform gives its parts to one container
- **Status:** accepted 2026-12-28 (T49, T50)
- **Context:** iOS needs the same behaviour of the screens. The ViewModels, the sign-in and the words of the facts used classes of Android:
  `Context`, `TextFieldState`, `Resources`, `NavKey`.
- **Decision:**
  - All 8 ViewModels, `Account`, `FactWords`, the types of the screens and the rules of the back stack are in `:client`. `:androidApp` keeps
    Compose and the services of Android.
  - `ClientContainer` creates the common objects and every ViewModel. It takes the parts of the platform as parameters: the engine of the network,
    the store of the session, the builder of the database, Google, the notification and the two schedulers. It follows ADR-018: no library.
    (Until ADR-045: `ClientGraph` took its place.)
  - Every ViewModel has a `state` of its own type (ADR-036). The one of `MviViewModel` is `protected`.
  - The window of Google needs an `Activity`. `:androidApp` remembers the one that the user sees, the common code does not know about it.
  - The screen keeps the text of the CV and sends it with the command to save. The state has a number, `texts`. It grows with every text of the
    server, and only then the field takes the text. On Android the field is in a small ViewModel, so the text still never gets into the saved
    state (ADR-024).
  - The common tests run on the JVM and on the iOS simulator. A second workflow, `ios.yml`, runs them on a Mac of GitHub (`xcode-27`) when the
    common code changes. It adds to ADR-017: `ci.yml` stays the check of everything else.
- **Rejected:** a ViewModel for each platform (two sets of rules for one screen); a common text field (Compose and SwiftUI have their own);
  one CI job on a Mac (it has no Docker for the tests of the database).
- **Consequences:**
  - Compose does not trust a null check of a property from another module. A screen copies such a value first.
  - The Mac of GitHub has no Android SDK. The tests of iOS do not need it: checked on a copy of the project without the SDK.
  - The back stack of Android is saved with the serializer of `Screen`. A stack that an older version has saved is not read.

## ADR-039: The texts of both apps are in the strings.xml of Android
- **Status:** accepted 2026-12-28 (T51)
- **Context:** the apps must say the same words in two languages. Android has 291 texts and 6 plural forms. iOS reads a String Catalog.
- **Decision:**
  - `androidApp/src/main/res/values*/strings.xml` stays the only source. The Gradle task `:client:iosStrings` makes
    `client/build/generated/strings/Localizable.xcstrings` out of it. The file is not in git.
  - What only the iPhone says is in `iosApp/Strings/values*/strings.xml`, in the same format. A text with the name of an Android one takes its place:
    so the privacy policy speaks about iOS.
  - The names are the same on both sides. `Word` lists the ones that the common code needs. Xcode makes a Swift name for every text, so a text that is
    missing does not compile.
  - The tests of `:client` read the catalog on every computer. They fail when a text has no translation, a number has no form, the
    languages have different arguments, or a text of the iPhone speaks about Android or Firebase.
- **Rejected:** a catalog that is written by hand (two sources go apart); Compose Resources (SwiftUI cannot use them); the catalog in git (nobody
  would notice an old one).
- **Consequences:**
  - The task stops on what it does not know: another tag, another format of a number, or one name for a text and a plural form.
  - iOS shows a text of only one language as its name. So a text that is not translated is written in both languages.
  - iOS puts separators of thousands into every number.
  - Three texts of the privacy policy are in both files. A change of one needs a change of the other.
  - Xcode looks into the catalog when it plans a build. If the file comes later, the app has no words at all. So the scheme makes the texts before the
    build, and a build that began without them stops with an error (T58).

## ADR-040: Swift sees the common code through :iosClient
- **Status:** accepted 2026-12-28 (T52–T58)
- **Context:** ADR-036 chose Swift export. The app and the window "Share" are two processes over the same files. Some things of `:client` cannot
  cross the border to Swift, and some are only about iOS.
- **Decision:**
  - A module of its own, `:iosClient`, is what Swift sees. `PhoneClient` is the only door: it makes the ViewModels, and it has what both processes
    ask for. `:client` keeps no code of one system. The constructors of the ViewModels are `internal`, so nobody can make one around the container.
  - Swift gives what only it can do as parameters: the Keychain, Google, the notifications, the network monitor and the background task.
  - **A list or a set of Kotlin enums never crosses the border.** It compiles, and the app crashes when Swift reads the first element. One enum
    value works, lists of classes work. `EnumSets.kt` and `FactLines.kt` have the functions for it.
  - **Reading again.** Room does not see what the other process writes. Every `resume()` raises a counter, and `ReadAgain.kt` starts every
    query again. The queries themselves stay the same for both systems.
  - **The mark of a deletion.** While one process deletes everything, a file says so. The other one saves nothing and sends nothing (spec 004,
    AC-52). A mark older than a minute is from a process that was killed, and it does not count.
  - **One window, one person.** The window "Share" remembers whose session it had first. When another person signs in, it has no session any more
    (spec 005, AC-35).
  - The session and its owner are one value in the Keychain, so one is never there without the other. The Keychain outlives the app, so the first
    start without the folder of the app wipes it (spec 004, AC-50).
  - The tests use the real network code of iOS against `iosApp/TestSupport/FakeServer.swift`, a small HTTP server in the test itself. Google is the
    only thing that has a stand-in: a debug build takes the answer from a launch variable. A release has no such code.
- **Rejected:** the facade inside `:client` (Android would see it, and Swift export needs `iosMain` types in its signatures); a notification between the
  processes (iOS does not wake a sleeping app for it, and reading again on `resume()` is enough); a stand-in for the network code.
- **Consequences:**
  - A new collection of enums in a state needs a function in `:iosClient`. Only a test that runs the app finds a missing one.
  - What needs a real iPhone is in section 8 of the plan: background sending, the memory of the window, the locked screen.

## ADR-041: The iOS app has no release and no crash reports
- **Status:** accepted 2026-12-28 (the owner dropped T59)
- **Context:** the owner has no iPhone and will use the iOS app only in the simulator on a Mac. The plan had Firebase Crashlytics and a release build
  as T59.
- **Decision:** no Firebase in the iOS app, no signing, no store. The app and its privacy policy say that no reports are sent. The owner builds the app from
  the code. The configuration `Release` stays: it takes the address of the real server, accepts only `https`, and has none of the code for tests.
- **Rejected:** Crashlytics in the simulator (iOS keeps the report of a crash on the same Mac anyway, in `~/Library/Logs/DiagnosticReports`).
- **Consequences:** the app gets a real iPhone, or other people get it: T59 and section 8 of the plan come first. Then the policy changes in the
  same commit (spec 004, FR-27).

## ADR-042: The server is deleted, the code and the data stay
- **Status:** accepted by the owner, 2026-12-30
- **Context:** the owner wants no paid services for this project. The server of ADR-019 ran on the free AWS plan, which ends in June 2027, and every
  analysis cost money in the Claude API.
- **Decision:**
  - The Lightsail server and its static IP are deleted.
  - The key of the Claude API that belonged to the server is disabled.
  - The Google Cloud project with the sign-in and Firebase stays. Billing is off there, so it costs nothing.
  - The code and the scripts in `deploy/` stay as they are.
- **Why deleted and not only stopped:** Lightsail counts the price of a stopped server too, and of a static IP without a server.
- **Consequences:**
  - The installed apps have the old address (ADR-018), so they cannot analyse a vacancy or sign in.
  - The last copy of the database is on the computer of the owner, in `~/JobHunter2-backups`. Its name starts with `final-`, so `pull-backup.sh`
    does not delete it after 14 days. The owner deletes it by hand.
  - To come back: a new server with the steps of `deploy/README.md`, a new key of the Claude API, the last copy put back, and a build of the app with
    the new address. The value of the old key was only on the server.

## ADR-043: AGP goes back to 9.3.0 for Android Studio

- **Status:** accepted by the owner, 2026-12-30
- **Context:** the Android Studio of the owner supports AGP up to 9.3.0 and warned about AGP 9.5.3.
- **Decision:** `agp = "9.3.0"` in `gradle/libs.versions.toml`.
- **Consequences:** `:androidApp:assembleDebug` passes. The iOS app builds for the simulator (`xcodebuild build`, scheme `JobHunter2`, Xcode 27.3). The iOS tests were not run.

## ADR-044: The code of the apps has three layers, and a test keeps them apart
- **Status:** accepted by the owner, 2026-12-30 (T63–T66)
- **Context:** the owner wants the code of the apps in Domain, Data and Presentation. The folders followed the functions of the app. The ViewModels asked
  `JobHunterApi` directly, and the classes with the rules were tables of Room at the same time.
- **Decision:**
  - The first folder is the layer, the second one is the function: `domain/outbox`, `data/outbox`. `:client` has all three, and `di`. `:androidApp`,
    `:iosClient` and `iosApp` have only `data` and `presentation`: the rules are common (ADR-038).
  - `domain` knows neither Room nor Ktor nor the screens. It says in interfaces what it needs: `ApplicationRepository`, `Outbox`, `ProfileRepository`,
    `SignInServer`, `ReminderStore`, `Network`, `SendingSchedule`, `ReminderSchedule`. `data` implements them, or the platform does.
  - `presentation` does not know `data`. A row of a table and the model of the domain are two classes.
  - The models of `:shared` are allowed in every layer. They are the contract with the server, and a copy of them would say nothing new.
  - `LayersTest` in `:client` and in `:androidApp` reads the imports and fails when a layer sees too much. Swift has no such test.
- **Names that had to survive the move,** because phones keep them:
  - WorkManager has the full name of a worker in its database. `AppWorkers` knows the old names and the new ones.
  - The saved back stack has the names of the screens. `@SerialName` keeps the old ones.
  - The launcher knows `MainActivity`, so it did not move.
  - The folder with the schemas of Room has the name of the class and moved with it. The database itself did not change.
- **Rejected:** a Gradle module for each layer (more work for Swift export, and there is one developer, ADR-016); folders by function first (the owner
  asked for the layers); copies of the models of `:shared`; a library that checks the architecture (a short test does it).
- **Consequences:**
  - A new file needs a layer, or `LayersTest` fails.
  - The old names in `AppWorkers` stay as long as a phone can have an old version. A reminder can wait for months.
  - Swift export makes a method out of an extension function only in the root package of a module. In a deeper package Swift calls it by the full name:
    `Ios.presentation.has(form, mode: …)`.

## ADR-045: Metro makes the objects
- **Status:** accepted by the owner, 2026-12-30 (T62, T67, T68). It replaces "no library" in ADR-018 and ADR-038
- **Context:** the owner wants Metro. With the layers there are more classes, and `ClientContainer` had to know the constructor of each of them.
- **Decision:**
  - Metro 1.6.1, a plugin of the Kotlin compiler. A missing object is an error of the build, not of the running app.
  - `ClientGraph` in `:client` makes the common objects and every ViewModel. The parts of the platform come through its factory, as they came to
    `ClientContainer`. The graph has to be in `:client`: the constructors of the ViewModels are `internal`.
  - `ClientBindings` has what a constructor cannot say: which class implements an interface, and how to make the objects of Room and Ktor.
  - `AndroidGraph` in `:androidApp` makes the parts of Android and `ClientGraph`. `JobHunterApp` only keeps it. The workers get their parts through the
    constructor. iOS needs no second graph: Swift gives its parts to `PhoneClient`.
  - The two graphs have different scopes. With one scope `AndroidGraph` could make a second `Reminders` without a word. Now the build fails.
  - A ViewModel with a parameter of its screen has `@AssistedInject` and a factory. The graph hides the factory behind a function with the screen.
  - The links are in one place, so there is no `@Contributes…`.
- **What the trial showed (T62):** Swift export gives the same Swift, byte for byte. Room with KSP, R8 and many threads on iOS work.
- **Rejected:** `metrox-viewmodel` (the graph gives 8 ViewModels itself, and Swift takes them from `PhoneClient`); `metrox-android` (it needs Android 9, the
  app starts from Android 8); Koin (without extra tools it finds a missing object only when the app runs); Hilt (it is only for Android).
- **Consequences:**
  - Metro is made for exact versions of Kotlin. A new Kotlin waits for a new Metro.
  - `reminders.follow()` starts together with the repository, in `ClientBindings`. Nobody has to ask for the reminders. The trial lost this
    start, and only the tests in Swift saw it. Now `ClientGraphTest` checks it.
