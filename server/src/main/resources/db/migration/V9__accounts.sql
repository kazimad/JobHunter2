-- A person on this server (spec 005). Google gives a permanent number, and it is all that is kept: no mail, no name.
create table accounts (
    id uuid primary key default uuidv7(),
    -- Null only for the data that was there before the first sign-in. The first person who signs in gets them (FR-28).
    google_sub text unique,
    created_at timestamptz not null default now()
);

create unique index accounts_one_without_a_person on accounts ((google_sub is null)) where google_sub is null;

-- What a phone shows instead of a password.
create table sessions (
    -- SHA-256 of the key. The key itself is only on the phone.
    hash bytea primary key,
    -- Null after the data were deleted from this session: a repeated deletion then gets the same answer (FR-23).
    account_id uuid references accounts on delete cascade,
    created_at timestamptz not null default now(),
    last_used_at timestamptz not null default now(),
    -- Only for a session that ends in any case, however often it is used.
    ends_at timestamptz,
    check (account_id is not null or ends_at is not null)
);

create index sessions_account on sessions (account_id);

insert into accounts (id)
select uuidv7() where exists (select from vacancies) or exists (select from profile);

alter table vacancies add column account_id uuid references accounts on delete cascade;
update vacancies set account_id = (select id from accounts);
alter table vacancies
    alter column account_id set not null,
    drop constraint vacancies_idempotency_key_key,
    drop constraint vacancies_link_key_key,
    -- Two people can share the same link. Each of them has their own row (FR-21).
    add constraint vacancies_one_per_key unique (account_id, idempotency_key),
    add constraint vacancies_one_per_link unique (account_id, link_key);

alter table profile add column account_id uuid references accounts on delete cascade;
update profile set account_id = (select id from accounts);
alter table profile
    drop column is_only,
    add primary key (account_id);

-- The price stays for the common limit when the person is gone (spec 004, FR-24).
alter table llm_runs add column account_id uuid references accounts on delete set null;
update llm_runs set account_id = (select id from accounts);
create index llm_runs_account on llm_runs (account_id, finished_at);

alter table page_loads add column account_id uuid references accounts on delete cascade;
delete from page_loads where not exists (select from accounts);
update page_loads set account_id = (select id from accounts);
alter table page_loads alter column account_id set not null;
create index page_loads_account on page_loads (account_id);
