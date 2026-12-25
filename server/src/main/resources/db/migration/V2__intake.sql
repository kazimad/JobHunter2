alter table vacancies
    -- The first link of the text that the user sent. The full link never goes to the logs.
    add column source_url text,
    -- One share in the app has one key: a repeated request finds the same row.
    add column idempotency_key uuid unique,
    -- Every new text gets the next number. A result is saved only for the number it was made for (ADR-011).
    add column revision integer not null default 1,
    add column analyzed_at timestamptz;
