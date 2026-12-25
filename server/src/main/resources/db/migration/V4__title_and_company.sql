-- They come from the same answer of the LLM as the facts, so they live and disappear together with them (ADR-014).
-- Null when the text does not name them, and for analyses made before this migration.
alter table facts
    add column title text,
    add column company text;
