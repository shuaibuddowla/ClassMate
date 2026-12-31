-- 202612230002_semester_system_and_teacher_isolation.sql
-- Comprehensive semester publishing, switching, cloning, preserved-data summary,
-- and strict active-semester isolation for teachers.

begin;

-- ============================================================================
-- 1. Helper: is_teacher_only() — active teacher account (not owner/admin)
-- ============================================================================
create or replace function classmate.is_teacher_only()
returns boolean
language sql
stable security definer
set search_path to ''
as $$
  select not classmate.is_owner()
    and exists (
      select 1 from classmate.profiles p
      where p.id = (select auth.uid())
        and p.role = 'teacher'
        and p.verification_status = 'active'
    );
$$;

revoke all on function classmate.is_teacher_only() from public, anon;
grant execute on function classmate.is_teacher_only() to authenticated;

-- ============================================================================
-- 2. Helper: teacher_has_active_course_in_batch(target_batch uuid)
--    Strictly checks ACTIVE semester only and strict email equality (no prefix match).
-- ============================================================================
create or replace function classmate.teacher_has_active_course_in_batch(target_batch uuid)
returns boolean
language sql
stable security definer
set search_path to ''
as $$
  select exists (
    select 1
    from classmate.profiles p
    join classmate.semesters s on s.batch_id = target_batch and s.status = 'active'
    join classmate.semester_courses sc on sc.semester_id = s.id
    where p.id = (select auth.uid())
      and p.role = 'teacher'
      and p.verification_status = 'active'
      and (
        exists (
          select 1 from classmate.course_teachers ct
          join classmate.teacher_directory td on td.id = ct.teacher_record_id
          where ct.semester_course_id = sc.id
            and (td.profile_id = p.id or lower(trim(td.email)) = lower(trim(p.email)))
        )
        or exists (
          select 1 from classmate.teacher_course_assignments a
          where a.teacher_id = p.id
            and a.semester_course_id = sc.id
            and a.active
        )
        or exists (
          select 1 from classmate.teacher_directory td
          where td.id = sc.teacher_record_id
            and (td.profile_id = p.id or lower(trim(td.email)) = lower(trim(p.email)))
        )
      )
  );
$$;

revoke all on function classmate.teacher_has_active_course_in_batch(uuid) from public, anon;
grant execute on function classmate.teacher_has_active_course_in_batch(uuid) to authenticated;

-- ============================================================================
-- 3. classmate.can_manage_course: Enforce ACTIVE semester for teachers
--    (Prevents teachers from managing/editing completed or draft semester courses)
-- ============================================================================
create or replace function classmate.can_manage_course(target_semester_course uuid)
returns boolean
language plpgsql
stable security definer
set search_path to ''
as $$
begin
  if classmate.is_owner() then
    return true;
  end if;

  if exists (
    select 1 from classmate.profiles p
    join classmate.semester_courses sc on sc.id = target_semester_course
    join classmate.semesters s on s.id = sc.semester_id
    join classmate.batches b on b.id = s.batch_id
    join classmate.departments d on d.id = b.department_id
    where p.id = (select auth.uid())
      and p.role = 'admin'
      and p.verification_status = 'active'
      and (p.institution_id is null or p.institution_id = d.institution_id)
  ) then
    return true;
  end if;

  return exists (
    select 1
    from classmate.profiles p
    join classmate.semester_courses sc on sc.id = target_semester_course
    join classmate.semesters s on s.id = sc.semester_id and s.status = 'active'
    where p.id = (select auth.uid())
      and p.role = 'teacher'
      and p.verification_status = 'active'
      and (
        exists (
          select 1 from classmate.course_teachers ct
          join classmate.teacher_directory td on td.id = ct.teacher_record_id
          where ct.semester_course_id = target_semester_course
            and (td.profile_id = p.id or lower(trim(td.email)) = lower(trim(p.email)))
        )
        or exists (
          select 1 from classmate.teacher_course_assignments a
          where a.teacher_id = p.id
            and a.semester_course_id = target_semester_course
            and a.active
        )
        or exists (
          select 1 from classmate.teacher_directory td
          where td.id = sc.teacher_record_id
            and (td.profile_id = p.id or lower(trim(td.email)) = lower(trim(p.email)))
        )
      )
  );
end;
$$;

revoke all on function classmate.can_manage_course(uuid) from public, anon;
grant execute on function classmate.can_manage_course(uuid) to authenticated;

-- ============================================================================
-- 4. classmate.can_read_batch: Teachers ONLY read batches where they teach in ACTIVE semester
--    (Removes blanket same-department access and removes completed/draft access)
-- ============================================================================
create or replace function classmate.can_read_batch(target_batch uuid)
returns boolean
language plpgsql
stable security definer
set search_path to ''
as $$
begin
  if classmate.is_owner() then
    return true;
  end if;

  return exists (
    select 1 from classmate.profiles p
    join classmate.batches b on b.id = target_batch
    join classmate.departments d on d.id = b.department_id
    where p.id = (select auth.uid())
      and p.verification_status = 'active'
      and (
        (p.role = 'admin' and (p.institution_id is null or p.institution_id = d.institution_id))
        or
        (p.role = 'student' and (p.batch_id = target_batch or p.effective_batch_id = target_batch))
        or
        (p.role = 'teacher' and classmate.teacher_has_active_course_in_batch(target_batch))
      )
  );
end;
$$;

revoke all on function classmate.can_read_batch(uuid) from public, anon;
grant execute on function classmate.can_read_batch(uuid) to authenticated;

-- ============================================================================
-- 5. classmate.can_post: Teachers can NEVER post general (course-less) batch notices
-- ============================================================================
create or replace function classmate.can_post(target_batch uuid, target_course uuid default null::uuid)
returns boolean
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  caller_id uuid := auth.uid();
  p classmate.profiles%rowtype;
begin
  if classmate.is_owner() then
    return true;
  end if;

  select * into p from classmate.profiles where id = caller_id and verification_status = 'active';
  if p.id is null then
    return false;
  end if;

  if p.role = 'admin' then
    return exists (
      select 1 from classmate.batches b
      join classmate.departments d on d.id = b.department_id
      where b.id = target_batch and b.is_active
        and (p.institution_id is null or p.institution_id = d.institution_id)
        and (
          target_course is null
          or exists (
            select 1 from classmate.semester_courses sc
            join classmate.semesters s on s.id = sc.semester_id
            where sc.id = target_course and s.batch_id = target_batch and s.status = 'active'
          )
        )
    );
  end if;

  if p.role = 'student' and p.is_cr
     and (p.cr_batch_id = target_batch or p.batch_id = target_batch)
     and (p.cr_valid_until is null or p.cr_valid_until > now()) then
    return exists (
      select 1 from classmate.batches b where b.id = target_batch and b.is_active
    ) and (
      target_course is null
      or exists (
        select 1 from classmate.semester_courses sc
        join classmate.semesters s on s.id = sc.semester_id
        where sc.id = target_course and s.batch_id = target_batch and s.status = 'active'
      )
    );
  end if;

  if p.role = 'teacher' then
    if target_course is null then
      return false;
    end if;
    return classmate.can_manage_course(target_course)
      and exists (
        select 1 from classmate.semester_courses sc
        join classmate.semesters s on s.id = sc.semester_id
        where sc.id = target_course and s.batch_id = target_batch and s.status = 'active'
      );
  end if;

  return false;
end;
$$;

revoke all on function classmate.can_post(uuid, uuid) from public, anon;
grant execute on function classmate.can_post(uuid, uuid) to authenticated;

-- ============================================================================
-- 6. classmate.available_batches: Strictly ACTIVE semester for teachers, no prefix match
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
        (select s.id from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_semester_id,
        (select s.semester_number from classmate.semesters s where s.batch_id = b.id and s.status = 'active' limit 1) as active_semester_number,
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
-- 7. classmate.batch_course_catalog & batch_timetable_catalog:
--    Consistent 3-way teacher matching + ACTIVE semester only
-- ============================================================================
create or replace function classmate.batch_course_catalog(target_batch uuid)
returns table(
  id uuid,
  offering_id uuid,
  course_code text,
  course_title text,
  course_type text,
  credit numeric,
  teacher_record_id uuid,
  teacher_name text,
  assigned_teachers jsonb
)
language plpgsql
stable security definer
set search_path to ''
as $$
begin
  if not classmate.is_active() or not classmate.can_read_batch(target_batch) then
    raise exception 'Batch access denied' using errcode = '42501';
  end if;

  return query select
    c.id,
    sc.id,
    coalesce(sc.code_override, c.course_code),
    coalesce(sc.title_override, c.course_title),
    coalesce(sc.type_override, c.course_type),
    coalesce(sc.credit_override, c.credit),
    sc.teacher_record_id,
    coalesce((
      select string_agg(td.full_name, ' • ' order by ct.is_primary desc, td.full_name)
      from classmate.course_teachers ct
      join classmate.teacher_directory td on td.id = ct.teacher_record_id
      where ct.semester_course_id = sc.id
    ), t.full_name, ''),
    coalesce((
      select jsonb_agg(jsonb_build_object('id', td.id, 'name', td.full_name))
      from classmate.course_teachers ct
      join classmate.teacher_directory td on td.id = ct.teacher_record_id
      where ct.semester_course_id = sc.id
    ), case when t.id is not null then jsonb_build_array(jsonb_build_object('id', t.id, 'name', t.full_name)) else '[]'::jsonb end)
  from classmate.semester_courses sc
  join classmate.semesters s on s.id = sc.semester_id
  join classmate.courses c on c.id = sc.course_id
  left join classmate.teacher_directory t on t.id = sc.teacher_record_id
  where s.batch_id = target_batch and s.status = 'active'
    and (
      not classmate.is_teacher_only()
      or classmate.can_manage_course(sc.id)
    )
  order by coalesce(sc.code_override, c.course_code), sc.id;
end;
$$;

revoke all on function classmate.batch_course_catalog(uuid) from public, anon;
grant execute on function classmate.batch_course_catalog(uuid) to authenticated;

create or replace function classmate.batch_timetable_catalog(target_batch uuid)
returns table(
  id uuid,
  offering_id uuid,
  course_code text,
  course_title text,
  course_type text,
  credit numeric,
  teacher_record_id uuid,
  teacher_name text,
  attendance_enabled boolean,
  assigned_teachers jsonb
)
language plpgsql
stable security definer
set search_path to ''
as $$
begin
  if not classmate.is_active() or not classmate.can_read_batch(target_batch) then
    raise exception 'Batch access denied' using errcode = '42501';
  end if;

  return query select
    c.id,
    sc.id,
    coalesce(sc.code_override, c.course_code),
    coalesce(sc.title_override, c.course_title),
    coalesce(sc.type_override, c.course_type),
    coalesce(sc.credit_override, c.credit),
    sc.teacher_record_id,
    coalesce(t.full_name, ''),
    coalesce(sc.attendance_enabled, false),
    coalesce((
      select jsonb_agg(jsonb_build_object('id', td.id, 'name', td.full_name))
      from classmate.course_teachers ct
      join classmate.teacher_directory td on td.id = ct.teacher_record_id
      where ct.semester_course_id = sc.id
    ), case when t.id is not null then jsonb_build_array(jsonb_build_object('id', t.id, 'name', t.full_name)) else '[]'::jsonb end)
  from classmate.semester_courses sc
  join classmate.semesters s on s.id = sc.semester_id
  join classmate.courses c on c.id = sc.course_id
  left join classmate.teacher_directory t on t.id = sc.teacher_record_id
  where s.batch_id = target_batch and s.status = 'active'
    and (
      not classmate.is_teacher_only()
      or classmate.can_manage_course(sc.id)
    )
  order by coalesce(sc.code_override, c.course_code), sc.id;
end;
$$;

revoke all on function classmate.batch_timetable_catalog(uuid) from public, anon;
grant execute on function classmate.batch_timetable_catalog(uuid) to authenticated;

-- ============================================================================
-- 8. Strict RLS isolation so teachers NEVER read completed/draft semesters
--    or unassigned courses directly via PostgREST
-- ============================================================================
drop policy if exists active_semesters on classmate.semesters;
create policy active_semesters on classmate.semesters for select to authenticated
  using (
    classmate.is_owner()
    or (
      classmate.can_read_batch(batch_id)
      and (
        (classmate.is_teacher_only() and status = 'active')
        or (not classmate.is_teacher_only() and (
          status in ('active', 'completed')
          or classmate.can_manage_batch(batch_id)
        ))
      )
    )
  );

drop policy if exists active_semester_courses on classmate.semester_courses;
create policy active_semester_courses on classmate.semester_courses for select to authenticated
  using (
    classmate.is_owner()
    or exists (
      select 1 from classmate.semesters s
      where s.id = classmate.semester_courses.semester_id
        and classmate.can_read_batch(s.batch_id)
        and (
          (classmate.is_teacher_only() and s.status = 'active' and classmate.can_manage_course(classmate.semester_courses.id))
          or (not classmate.is_teacher_only() and s.status in ('active', 'completed'))
        )
    )
  );

drop policy if exists active_routine on classmate.routine_slots;
create policy active_routine on classmate.routine_slots for select to authenticated
  using (
    classmate.is_owner()
    or exists (
      select 1 from classmate.semester_courses sc
      join classmate.semesters s on s.id = sc.semester_id
      where sc.id = classmate.routine_slots.semester_course_id
        and classmate.can_read_batch(s.batch_id)
        and (
          (classmate.is_teacher_only() and s.status = 'active' and classmate.can_manage_course(sc.id))
          or (not classmate.is_teacher_only() and s.status in ('active', 'completed'))
        )
    )
  );

drop policy if exists batch_notices on classmate.notices;
create policy batch_notices on classmate.notices for select to authenticated
  using (
    classmate.is_owner()
    or (
      classmate.can_read_batch(batch_id)
      and (
        (classmate.is_teacher_only()
          and semester_course_id is not null
          and classmate.can_manage_course(semester_course_id))
        or (not classmate.is_teacher_only() and (
          semester_course_id is null
          or classmate.can_manage_course(semester_course_id)
          or exists (
            select 1 from classmate.profiles p
            where p.id = (select auth.uid())
              and p.role = 'student'
              and (p.batch_id = classmate.notices.batch_id or p.effective_batch_id = classmate.notices.batch_id)
          )
        ))
      )
    )
  );

drop policy if exists batch_class_changes on classmate.class_changes;
create policy batch_class_changes on classmate.class_changes for select to authenticated
  using (
    classmate.is_owner()
    or (
      classmate.can_read_batch(batch_id)
      and (
        classmate.can_manage_course(semester_course_id)
        or (not classmate.is_teacher_only() and exists (
          select 1 from classmate.profiles p
          where p.id = (select auth.uid())
            and p.role = 'student'
            and (p.batch_id = classmate.class_changes.batch_id or p.effective_batch_id = classmate.class_changes.batch_id)
        ))
      )
    )
  );

drop policy if exists batch_files on classmate.file_metadata;
create policy batch_files on classmate.file_metadata for select to authenticated
  using (
    status = 'active'
    and (
      classmate.is_owner()
      or (
        classmate.can_read_batch(batch_id)
        and (
          (classmate.is_teacher_only()
            and semester_course_id is not null
            and classmate.can_manage_course(semester_course_id))
          or (not classmate.is_teacher_only() and (
            semester_course_id is null
            or exists (
              select 1 from classmate.semester_courses sc
              join classmate.semesters s on s.id = sc.semester_id
              where sc.id = classmate.file_metadata.semester_course_id
                and s.status in ('active', 'completed')
            )
          ) and (
            semester_course_id is null
            or classmate.can_manage_course(semester_course_id)
            or exists (
              select 1 from classmate.profiles p
              where p.id = (select auth.uid())
                and p.role = 'student'
                and (p.batch_id = classmate.file_metadata.batch_id or p.effective_batch_id = classmate.file_metadata.batch_id)
            )
          ))
        )
      )
    )
  );

drop policy if exists assessments_read on classmate.assessments;
create policy assessments_read on classmate.assessments for select to authenticated
  using (
    classmate.is_owner()
    or (
      classmate.can_read_batch(batch_id)
      and (
        (classmate.is_teacher_only()
          and course_id is not null
          and classmate.can_manage_course(course_id))
        or (not classmate.is_teacher_only())
      )
    )
  );

-- ============================================================================
-- 9. classmate.publish_semester: Preserve all prior semester data & close open sessions
-- ============================================================================
create or replace function classmate.publish_semester(target_semester uuid)
returns classmate.semesters
language plpgsql
security definer
set search_path to ''
as $$
declare
  s classmate.semesters%rowtype;
begin
  select * into s from classmate.semesters where id = target_semester;
  if s.id is null then raise exception 'Semester not found'; end if;

  if not (classmate.is_owner() or classmate.can_manage_batch(s.batch_id)) then
    raise exception 'Permission denied: Only Admin or the active CR can publish semesters' using errcode = '42501';
  end if;

  perform 1 from classmate.batches where id = s.batch_id for update;
  select * into s from classmate.semesters where id = target_semester for update;

  if s.status = 'active' then return s; end if;

  -- Mark previous active semester as completed (NO data is deleted or modified)
  update classmate.semesters set status = 'completed'
  where batch_id = s.batch_id and status = 'active' and id <> s.id;

  update classmate.semesters set status = 'active', published_at = coalesce(s.published_at, now())
  where id = s.id returning * into s;

  -- Close any lingering open attendance sessions from previous semesters of this batch
  update classmate.attendance_sessions sess
  set status = 'closed',
      closed_at = coalesce(sess.closed_at, now())
  where lower(sess.status) = 'open'
    and exists (
      select 1 from classmate.semester_courses sc
      join classmate.semesters sem on sem.id = sc.semester_id
      where sem.batch_id = s.batch_id
        and sem.id <> s.id
        and (
          sess.semester_course_id = sc.id
          or exists (
            select 1 from classmate.routine_slots rs
            where rs.id = sess.routine_slot_id and rs.semester_course_id = sc.id
          )
        )
    );

  insert into classmate.notification_outbox(kind, record_id, department_id, batch_id, routing_label)
  select 'semester', s.id, b.department_id, b.id, classmate.routing_label(b.id)
  from classmate.batches b where b.id = s.batch_id
  on conflict (kind, record_id) do nothing;

  insert into classmate.audit_log(actor_id, action, target_id)
  values (auth.uid(), 'publish_semester', s.id);

  return s;
end;
$$;

revoke all on function classmate.publish_semester(uuid) from public, anon;
grant execute on function classmate.publish_semester(uuid) to authenticated;

-- ============================================================================
-- 10. Remove semester cloning RPC
-- ============================================================================
drop function if exists classmate.clone_semester(uuid, uuid);

-- ============================================================================
-- 11. classmate.batch_semester_summary(target_batch uuid)
--     Returns all semesters (1–8) with preserved data counts for Admin/CR UI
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

-- ============================================================================
-- 12. Ensure teacher semester & assignment tables are in Realtime publication
-- ============================================================================
do $$
declare
  t text;
begin
  for t in select unnest(array[
    'semesters',
    'semester_courses',
    'course_teachers',
    'teacher_course_assignments'
  ])
  loop
    if not exists (
      select 1 from pg_publication_tables
      where pubname = 'supabase_realtime' and schemaname = 'classmate' and tablename = t
    ) then
      execute format('alter publication supabase_realtime add table classmate.%I', t);
    end if;
  end loop;
end $$;

notify pgrst, 'reload schema';

commit;
