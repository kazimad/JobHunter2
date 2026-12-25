-- An applied migration is never edited: write a new file.

create table vacancies (
    id uuid primary key default uuidv7(),
    text text not null,
    status text not null default 'processing'
        check (status in ('processing', 'done', 'not_a_vacancy', 'unsupported_language', 'failed')),
    created_at timestamptz not null default now()
);

-- The journal of analyses (FR-16). It never holds the vacancy text or an exception message.
-- A deleted vacancy leaves its row here: the daily limit needs the price.
create table llm_runs (
    id uuid primary key default uuidv7(),
    vacancy_id uuid references vacancies on delete set null,
    finished_at timestamptz not null default now(),
    model text not null,
    prompt_version text not null,
    calls integer not null check (calls >= 0),
    input_tokens bigint not null check (input_tokens >= 0),
    output_tokens bigint not null check (output_tokens >= 0),
    cost_usd numeric(12, 6) not null check (cost_usd >= 0),
    duration_ms bigint not null check (duration_ms >= 0),
    error text
        check (error in ('timeout', 'unavailable', 'rejected_request', 'refused', 'truncated', 'broken_answer'))
);

create index llm_runs_vacancy on llm_runs (vacancy_id);
create index llm_runs_finished on llm_runs (finished_at);

-- The current facts of a vacancy, in the shape of `Facts` from :shared.
create table facts (
    vacancy_id uuid primary key references vacancies on delete cascade,
    llm_run_id uuid not null references llm_runs,
    facts jsonb not null,
    created_at timestamptz not null default now()
);

-- Apart from the facts (FR-14): new criteria change only this table. No facts, no verdict.
create table verdicts (
    vacancy_id uuid primary key references facts on delete cascade,
    verdict text not null check (verdict in ('stop', 'clarify', 'fit')),
    stop_factors jsonb not null,
    questions jsonb not null,
    criteria jsonb not null,
    computed_at timestamptz not null default now()
);
