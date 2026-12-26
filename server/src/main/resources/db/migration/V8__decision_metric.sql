-- The metric "a decision in a day" (spec 003, FR-30), in percent: select * from decision_in_a_day;
-- A decision is the first change from `deciding`. A return to `deciding` does not cancel it, a deleted vacancy is not counted.
create view decision_in_a_day as
select
    count(*) as vacancies,
    count(*) filter (where decided_at <= created_at + interval '24 hours') as decided,
    round(100.0 * count(*) filter (where decided_at <= created_at + interval '24 hours') / nullif(count(*), 0)) as percent
from (
    select
        created_at,
        (select min(changed_at) from status_changes where vacancy_id = vacancies.id and old_status = 'deciding') as decided_at
    from vacancies
    where status = 'done' and created_at <= now() - interval '24 hours'
) as old_enough;
