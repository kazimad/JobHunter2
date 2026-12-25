-- A vacancy and its application are one record with one id (spec 003, FR-11), so they are one row.
alter table vacancies
    add column application_status text not null default 'deciding'
        check (application_status in ('deciding', 'applied', 'interview', 'offer', 'rejected', 'skipped')),
    add column application_status_changed_at timestamptz,
    add column next_step_on date,
    -- Names and phones may be in it, so it never goes to the logs.
    add column note text check (char_length(note) <= 2000),
    add constraint vacancies_no_next_step_after_the_end
        check (next_step_on is null or application_status not in ('rejected', 'skipped'));

update vacancies set application_status_changed_at = created_at;

alter table vacancies
    alter column application_status_changed_at set default now(),
    alter column application_status_changed_at set not null;

-- For the metric "a decision in a day" (spec 003, FR-29 and FR-30). The same list of statuses as in `vacancies`.
create table status_changes (
    id uuid primary key default uuidv7(),
    vacancy_id uuid not null references vacancies on delete cascade,
    old_status text not null
        check (old_status in ('deciding', 'applied', 'interview', 'offer', 'rejected', 'skipped')),
    new_status text not null
        check (new_status in ('deciding', 'applied', 'interview', 'offer', 'rejected', 'skipped')),
    -- When the user did it on the phone.
    changed_at timestamptz not null,
    -- When the server learned about it.
    recorded_at timestamptz not null default now(),
    check (old_status <> new_status)
);

create index status_changes_vacancy on status_changes (vacancy_id);

-- One person until the login appears (T33), so one row.
create table profile (
    is_only boolean primary key default true check (is_only),
    -- Null when only the CV was saved. Then there are no verdicts.
    criteria jsonb,
    -- Without contacts: the code removes them before this table.
    cv text check (char_length(cv) <= 20000),
    updated_at timestamptz not null default now()
);

-- The criteria came from a variable of the server before. Every verdict has a copy of them.
insert into profile (criteria) select criteria from verdicts order by computed_at desc limit 1;
