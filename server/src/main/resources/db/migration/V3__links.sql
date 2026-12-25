alter table vacancies
    -- Null until the page of the link is read.
    alter column text drop not null,
    -- Only for a vacancy that began with a link: the link without advertising marks. The same link finds the same row.
    add column link_key text unique,
    -- Why the page gave no text.
    add column reason text
        check (reason in ('blocked', 'forbidden_by_site', 'not_found', 'site_error', 'bad_link', 'unsupported_content',
                          'too_large', 'no_text')),
    drop constraint vacancies_status_check,
    add constraint vacancies_status_check
        check (status in ('processing', 'done', 'not_a_vacancy', 'unsupported_language', 'failed', 'page_unavailable')),
    add constraint vacancies_reason_only_for_a_page check ((status = 'page_unavailable') = (reason is not null)),
    add constraint vacancies_text_or_link check (text is not null or source_url is not null),
    add constraint vacancies_result_needs_a_text
        check (text is not null or status in ('processing', 'failed', 'page_unavailable'));

-- The journal of loaded pages (spec 002, FR-16). Only the name of the site: the rest of a link may hold personal marks.
create table page_loads (
    id uuid primary key default uuidv7(),
    vacancy_id uuid references vacancies on delete set null,
    finished_at timestamptz not null default now(),
    site text,
    size_bytes bigint not null check (size_bytes >= 0),
    duration_ms bigint not null check (duration_ms >= 0),
    -- The same list as in `vacancies`. Null for a page that was read.
    reason text
        check (reason in ('blocked', 'forbidden_by_site', 'not_found', 'site_error', 'bad_link', 'unsupported_content',
                          'too_large', 'no_text'))
);

create index page_loads_vacancy on page_loads (vacancy_id);
