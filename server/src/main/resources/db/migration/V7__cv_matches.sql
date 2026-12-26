-- The journal holds two kinds of LLM work now (spec 006, FR-26).
alter table llm_runs add column kind text not null default 'facts' check (kind in ('facts', 'cv_match'));
alter table llm_runs alter column kind drop default;

-- The comparison of a vacancy with the CV. New facts mean a new text, so the old comparison goes with the old facts (FR-21).
create table cv_matches (
    vacancy_id uuid primary key references facts on delete cascade,
    -- The state of the last comparison. `not_started` is only for one that did not fit into the daily limit.
    status text not null check (status in ('not_started', 'processing', 'done', 'failed')),
    -- Every comparison has its own number. A result is saved only while its number is here.
    task_id uuid not null default uuidv7(),
    attempts integer not null default 0,
    limit_reached_at timestamptz,
    -- The last finished comparison, in the shape of `Requirement` from :shared. It stays while a new one runs and after its failure.
    requirements jsonb,
    matched_at timestamptz,
    -- The CV has changed after it.
    outdated boolean not null default false,
    check ((requirements is null) = (matched_at is null)),
    check (status <> 'done' or requirements is not null),
    check ((status = 'not_started') = (limit_reached_at is not null))
);
