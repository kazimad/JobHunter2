alter table vacancies
    -- How many times the server has begun this revision. More than one means that a stop or a crash interrupted it (ADR-015).
    add column attempts integer not null default 0;
