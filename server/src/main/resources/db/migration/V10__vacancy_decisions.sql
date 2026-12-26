-- The report by weeks (spec 007, FR-5) and the metric for all the time count a decision in the same way (spec 003, FR-30).
-- A decision is the first change from `deciding`. A return to `deciding` does not cancel it, a deleted vacancy is not counted.
-- Who asks also leaves out the vacancies that are younger than a day.
create view vacancy_decisions as
select
    id as vacancy_id,
    created_at,
    exists (
        select from status_changes
        where vacancy_id = vacancies.id and old_status = 'deciding' and changed_at <= created_at + interval '24 hours'
    ) as in_a_day
from vacancies
where status = 'done';

create or replace view decision_in_a_day as
select
    count(*) as vacancies,
    count(*) filter (where in_a_day) as decided,
    round(100.0 * count(*) filter (where in_a_day) / nullif(count(*), 0)) as percent
from vacancy_decisions
where created_at <= now() - interval '24 hours';
