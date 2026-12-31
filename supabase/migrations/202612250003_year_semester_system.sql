-- 202612250003_year_semester_system.sql
-- Zero-downtime migration to Year (1–4) & Semester (1–2) system.
-- Keeps semester_number (1–8) intact so existing Android APKs and historical data continue working.

begin;

-- ============================================================================
-- 1. Helper: format_year_semester(semester_number smallint)
-- ============================================================================
create or replace function classmate.format_year_semester(n smallint)
returns text
language sql
immutable
as $$
  select case
    when n is null or n not between 1 and 8 then null
    else
      (case ((n - 1) / 2) + 1
        when 1 then '1st Year'
        when 2 then '2nd Year'
        when 3 then '3rd Year'
        else '4th Year'
      end)
      || ', ' ||
      (case ((n - 1) % 2) + 1
        when 1 then '1st Semester'
        else '2nd Semester'
      end)
  end;
$$;

revoke all on function classmate.format_year_semester(smallint) from public, anon;
grant execute on function classmate.format_year_semester(smallint) to authenticated;

-- ============================================================================
-- 2. Add academic_year & academic_semester generated columns (non-destructive)
-- ============================================================================
alter table classmate.semesters
  add column if not exists academic_year smallint generated always as (((semester_number - 1) / 2) + 1) stored,
  add column if not exists academic_semester smallint generated always as (((semester_number - 1) % 2) + 1) stored;

alter table classmate.file_metadata
  add column if not exists academic_year smallint generated always as (
    case when semester_number between 1 and 8 then ((semester_number - 1) / 2) + 1 else null end
  ) stored,
  add column if not exists academic_semester smallint generated always as (
    case when semester_number between 1 and 8 then ((semester_number - 1) % 2) + 1 else null end
  ) stored;

-- Track once-per-batch confirmation of current Year & Semester by CR/interim CR/Admin
alter table classmate.batches
  add column if not exists term_confirmed_at timestamptz,
  add column if not exists term_confirmed_by uuid references classmate.profiles(id) on delete set null;

-- ============================================================================
-- 3. RPC: confirm_batch_year_semester(target_batch, target_year, target_semester)
--    Allowed for Owner, Admin, CR, or interim CR of that batch.
--    Switches active semester if changed, and stamps term_confirmed_at so
--    other CRs/Admins of that batch are not prompted again.
-- ============================================================================
create or replace function classmate.confirm_batch_year_semester(
  target_batch uuid,
  target_year smallint,
  target_semester smallint
)
returns jsonb
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_sem_num smallint;
  v_target_sem_id uuid;
  v_current_sem_id uuid;
begin
  if not (classmate.is_owner() or classmate.can_manage_batch(target_batch)) then
    raise exception 'Permission denied: Only Admin or CR can update batch year and semester.' using errcode = '42501';
  end if;

  if target_year not between 1 and 4 or target_semester not between 1 and 2 then
    raise exception 'Invalid year (1–4) or semester (1–2).';
  end if;

  v_sem_num := ((target_year - 1) * 2) + target_semester;

  select id into v_target_sem_id
  from classmate.semesters
  where batch_id = target_batch and semester_number = v_sem_num
  limit 1;

  if v_target_sem_id is null then
    raise exception 'Target semester (%) not found for this batch.', v_sem_num;
  end if;

  select id into v_current_sem_id
  from classmate.semesters
  where batch_id = target_batch and status = 'active'
  limit 1;

  if v_current_sem_id is distinct from v_target_sem_id then
    perform classmate.publish_semester(v_target_sem_id);
  end if;

  update classmate.batches
  set
    term_confirmed_at = now(),
    term_confirmed_by = auth.uid()
  where id = target_batch;

  return jsonb_build_object(
    'batch_id', target_batch,
    'semester_number', v_sem_num,
    'academic_year', target_year,
    'academic_semester', target_semester,
    'academic_label', classmate.format_year_semester(v_sem_num),
    'term_confirmed_at', now()
  );
end;
$$;

revoke all on function classmate.confirm_batch_year_semester(uuid, smallint, smallint) from public, anon;
grant execute on function classmate.confirm_batch_year_semester(uuid, smallint, smallint) to authenticated;

-- ============================================================================
-- 4. Update available_batches() to expose year/semester & term_confirmed_at
-- ============================================================================
create or replace function classmate.available_batches()
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $function$
begin
  if not classmate.is_active() then
    raise exception 'Active account required' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q))
    from (
      select
        b.id,
        b.department_id,
        b.batch_number,
        b.academic_session,
        coalesce(b.calendar_in_timetable, true) as calendar_in_timetable,
        classmate.is_attendance_feature_enabled(b.id) as attendance_enabled,
        b.term_confirmed_at,
        (select s.id from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_semester_id,
        (select s.semester_number from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_semester_number,
        (select s.academic_year from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_academic_year,
        (select s.academic_semester from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_academic_semester,
        (select classmate.format_year_semester(s.semester_number) from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_academic_label,
        jsonb_build_object('code', d.code, 'name', d.name) as departments,
        jsonb_build_object(
          'id', coalesce(i.id, 'a0000000-0000-0000-0000-000000000001'::uuid),
          'short_name', coalesce(i.short_name, 'MBSTU'),
          'name', coalesce(i.name, 'Mawlana Bhashani Science and Technology University'),
          'weekend_days', coalesce(i.weekend_days, '{4,5}'::int[]),
          'has_bus_transit', coalesce(i.has_bus_transit, true),
          'has_academic_calendar', coalesce(i.has_academic_calendar, true)
        ) as institution
      from classmate.batches b
      join classmate.departments d on d.id = b.department_id
      left join classmate.institutions i on i.id = d.institution_id
      where b.is_active
        and classmate.can_read_batch(b.id)
        and (
          classmate.is_owner()
          or not exists (select 1 from classmate.profiles p where p.id = (select auth.uid()) and p.role = 'teacher')
          or classmate.teacher_has_active_course_in_batch(b.id)
        )
      order by d.code, b.batch_number
    ) q
  ), '[]'::jsonb);
end;
$function$;

revoke all on function classmate.available_batches() from public, anon;
grant execute on function classmate.available_batches() to authenticated;

-- ============================================================================
-- 5. Update batch_semester_summary & Archive RPCs with year/semester labels
-- ============================================================================
create or replace function classmate.batch_semester_summary(target_batch uuid)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
begin
  if not (classmate.is_owner() or classmate.can_manage_batch(target_batch)) then
    raise exception 'Permission denied: Only Admin or the active CR can view semester summary' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.semester_number)
    from (
      select
        s.id,
        s.batch_id,
        s.semester_number,
        s.academic_year,
        s.academic_semester,
        classmate.format_year_semester(s.semester_number) as academic_label,
        s.status,
        s.published_at,
        (select count(*) from classmate.semester_courses sc where sc.semester_id = s.id)::int as courses_count,
        (
          select count(*) from classmate.routine_slots rs
          join classmate.semester_courses sc on sc.id = rs.semester_course_id
          where sc.semester_id = s.id
        )::int as routine_count,
        (
          select count(*) from classmate.notices n
          join classmate.semester_courses sc on sc.id = n.semester_course_id
          where sc.semester_id = s.id
        )::int as notices_count,
        (
          select count(*) from classmate.assessments a
          where a.semester_id = s.id
            or (a.semester_id is null and exists (
              select 1 from classmate.semester_courses sc where sc.id = a.course_id and sc.semester_id = s.id
            ))
        )::int as assessments_count,
        (
          select count(*) from classmate.file_metadata fm
          join classmate.semester_courses sc on sc.id = fm.semester_course_id
          where sc.semester_id = s.id and fm.status = 'active'
        )::int as files_count,
        (
          select count(*) from classmate.attendance_sessions sess
          where exists (
            select 1 from classmate.semester_courses sc
            where sc.semester_id = s.id
              and (
                sess.semester_course_id = sc.id
                or exists (
                  select 1 from classmate.routine_slots rs
                  where rs.id = sess.routine_slot_id and rs.semester_course_id = sc.id
                )
              )
          )
        )::int as sessions_count
      from classmate.semesters s
      where s.batch_id = target_batch
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.batch_semester_summary(uuid) from public, anon;
grant execute on function classmate.batch_semester_summary(uuid) to authenticated;

create or replace function classmate.department_archive_semesters(target_batch uuid)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
begin
  select department_id into v_dept from classmate.batches where id = target_batch and is_active;
  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    raise exception 'Archive access denied' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.semester_number desc)
    from (
      select
        fm.semester_number,
        (((fm.semester_number - 1) / 2) + 1)::smallint as academic_year,
        (((fm.semester_number - 1) % 2) + 1)::smallint as academic_semester,
        classmate.format_year_semester(fm.semester_number) as academic_label,
        coalesce((select s.status::text from classmate.semesters s where s.batch_id = target_batch and s.semester_number = fm.semester_number limit 1), 'completed') as status,
        count(distinct coalesce(fm.archive_course_code, fm.semester_course_id::text, 'GENERAL'))::int as courses_count,
        count(*) filter (where fm.category <> 'questions')::int as materials_count,
        count(*) filter (where fm.category = 'questions')::int as questions_count,
        count(*)::int as total_files
      from classmate.file_metadata fm
      where fm.batch_id = target_batch
        and fm.status = 'active'
        and fm.semester_number is not null
      group by fm.semester_number
      having count(*) > 0
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_semesters(uuid) from public, anon;
grant execute on function classmate.department_archive_semesters(uuid) to authenticated;

notify pgrst, 'reload schema';

commit;
