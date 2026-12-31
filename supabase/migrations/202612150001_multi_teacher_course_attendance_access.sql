-- ============================================================================
-- Migration: 202612150001_multi_teacher_course_attendance_access.sql
-- Description:
-- Enable all teachers assigned to a course (via course_teachers,
-- teacher_course_assignments, semester_courses.teacher_record_id, or
-- routine_slots.teacher_record_id) to view and manage attendance sessions
-- from their teacher attendance dashboard, even if they didn't conduct
-- the class or aren't the primary teacher.
-- ============================================================================

begin;

create or replace function classmate.is_teacher_for_course(
  target_semester_course uuid,
  target_caller uuid default auth.uid()
)
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
  select target_semester_course is not null
    and target_caller is not null
    and (
      exists (
        select 1 from classmate.teacher_course_assignments tca
        where tca.semester_course_id = target_semester_course
          and tca.teacher_id = target_caller
          and tca.active
      )
      or exists (
        select 1
        from classmate.semester_courses sc
        join classmate.teacher_directory td on td.id = sc.teacher_record_id
        join classmate.profiles pr on pr.id = target_caller
        where sc.id = target_semester_course
          and (
            td.profile_id = target_caller
            or lower(trim(td.email)) = lower(trim(pr.email))
            or (
              coalesce(trim(td.email), '') <> ''
              and split_part(lower(trim(td.email)), '@', 1) = split_part(lower(trim(pr.email)), '@', 1)
            )
          )
      )
      or exists (
        select 1
        from classmate.course_teachers ct
        join classmate.teacher_directory td on td.id = ct.teacher_record_id
        join classmate.profiles pr on pr.id = target_caller
        where ct.semester_course_id = target_semester_course
          and (
            td.profile_id = target_caller
            or lower(trim(td.email)) = lower(trim(pr.email))
            or (
              coalesce(trim(td.email), '') <> ''
              and split_part(lower(trim(td.email)), '@', 1) = split_part(lower(trim(pr.email)), '@', 1)
            )
          )
      )
      or exists (
        select 1
        from classmate.routine_slots rs
        join classmate.teacher_directory td on td.id = rs.teacher_record_id
        join classmate.profiles pr on pr.id = target_caller
        where rs.semester_course_id = target_semester_course
          and (
            td.profile_id = target_caller
            or lower(trim(td.email)) = lower(trim(pr.email))
            or (
              coalesce(trim(td.email), '') <> ''
              and split_part(lower(trim(td.email)), '@', 1) = split_part(lower(trim(pr.email)), '@', 1)
            )
          )
      )
    );
$function$;

revoke all on function classmate.is_teacher_for_course(uuid, uuid) from public, anon;
grant execute on function classmate.is_teacher_for_course(uuid, uuid) to authenticated, service_role;

create or replace function classmate.can_manage_attendance_slot(target_slot uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $function$
  select current_user in ('postgres', 'supabase_admin')
    or classmate.is_owner()
    or exists (
      select 1
      from classmate.routine_slots rs
      left join classmate.profiles p on p.id = auth.uid()
      where rs.id = target_slot
        and (
          p.role = 'admin'
          or classmate.is_teacher_for_course(rs.semester_course_id, auth.uid())
        )
    );
$function$;

create or replace function classmate.can_manage_attendance_session(target_session uuid)
returns boolean
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  caller_id uuid := auth.uid();
  sess record;
begin
  if caller_id is null then
    if current_user in ('postgres', 'supabase_admin') then return true; end if;
    return false;
  end if;

  if current_user in ('postgres', 'supabase_admin') or classmate.is_owner() then
    return true;
  end if;

  select s.id, s.routine_slot_id, s.semester_course_id, s.batch_id, s.started_by
  into sess
  from classmate.attendance_sessions s
  where s.id = target_session;

  if not found then return false; end if;

  if sess.started_by = caller_id then return true; end if;
  if exists (select 1 from classmate.profiles where id = caller_id and role = 'admin') then return true; end if;

  if sess.routine_slot_id is not null and classmate.can_manage_attendance_slot(sess.routine_slot_id) then
    return true;
  end if;

  if sess.semester_course_id is not null and classmate.is_teacher_for_course(sess.semester_course_id, caller_id) then
    return true;
  end if;

  if sess.batch_id is not null and exists (
    select 1 from classmate.profiles
    where id = caller_id and is_cr = true and batch_id = sess.batch_id
  ) then
    return true;
  end if;

  if sess.routine_slot_id is not null and exists (
    select 1 from classmate.routine_slots rs
    join classmate.semester_courses sc on sc.id = rs.semester_course_id
    join classmate.semesters sem on sem.id = sc.semester_id
    join classmate.profiles p on p.id = caller_id
    where rs.id = sess.routine_slot_id and p.is_cr = true and p.batch_id = sem.batch_id
  ) then
    return true;
  end if;

  return false;
end;
$function$;

create or replace function classmate.start_adhoc_attendance_session(
  target_semester_course uuid,
  target_device text default 'ESP32-READER-01'::text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $function$
declare
  caller_id uuid := auth.uid();
  v_batch uuid;
  v_dept uuid;
  v_course_code text;
  v_course_title text;
  v_slot_id uuid;
  sess_id uuid;
  sec text;
begin
  if caller_id is null then
    if current_user in ('postgres', 'supabase_admin') then
      select id into caller_id from classmate.profiles where role = 'admin' limit 1;
    else
      raise exception 'Authentication required' using errcode='42501';
    end if;
  end if;

  select sem.batch_id, b.department_id,
         coalesce(sc.code_override, c.course_code),
         coalesce(sc.title_override, c.course_title)
  into v_batch, v_dept, v_course_code, v_course_title
  from classmate.semester_courses sc
  join classmate.semesters sem on sem.id = sc.semester_id
  join classmate.courses c on c.id = sc.course_id
  join classmate.batches b on b.id = sem.batch_id
  where sc.id = target_semester_course;

  if not found then
    raise exception 'Course offering not found' using errcode='42704';
  end if;

  if not (
    current_user in ('postgres', 'supabase_admin')
    or classmate.is_owner()
    or exists (select 1 from classmate.profiles where id = caller_id and role = 'admin')
    or classmate.is_teacher_for_course(target_semester_course, caller_id)
    or exists (
      select 1 from classmate.profiles p
      where p.id = caller_id and p.is_cr = true and p.batch_id = v_batch
    )
  ) then
    raise exception 'Unauthorized to start attendance session for this course' using errcode='42501';
  end if;

  update classmate.attendance_sessions
  set status = 'closed', closed_at = now()
  where semester_course_id = target_semester_course and status = 'open';

  select id into v_slot_id
  from classmate.routine_slots
  where semester_course_id = target_semester_course
    and day_of_week = extract(dow from (now() at time zone 'Asia/Dhaka'))::int
  order by abs(extract(epoch from (start_time - (now() at time zone 'Asia/Dhaka')::time))) asc
  limit 1;

  sec := encode(extensions.gen_random_bytes(16), 'hex');

  insert into classmate.attendance_sessions (
    routine_slot_id, semester_course_id, batch_id, started_by, session_secret, status
  ) values (
    v_slot_id, target_semester_course, v_batch, caller_id, sec, 'open'
  )
  returning id into sess_id;

  if target_device is not null then
    update classmate.attendance_devices
    set active_session_id = sess_id, last_heartbeat = now()
    where id = target_device;
  end if;

  insert into classmate.notification_outbox(
    kind, record_id, batch_id, department_id, routing_label
  ) values (
    'attendance_open', sess_id, v_batch, v_dept, classmate.routing_label(v_batch)
  ) on conflict (kind, record_id) do update set
    delivered_at = null,
    jobs_prepared = false,
    attempts = 0,
    created_at = now();

  perform classmate.request_notification_dispatch();

  return jsonb_build_object(
    'session_id', sess_id,
    'session_secret', sec,
    'status', 'open',
    'course_code', v_course_code,
    'course_title', v_course_title,
    'batch_id', v_batch,
    'routine_slot_id', v_slot_id
  );
end $function$;

create or replace function classmate.teacher_course_attendance_overview(
  target_batch uuid,
  target_course uuid default null::uuid
)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $function$
declare
  caller_id uuid := auth.uid();
  is_admin boolean := classmate.is_owner();
  caller_role text;
  caller_is_cr boolean := false;
  v_enrolled integer := 0;
  res jsonb;
begin
  if caller_id is null then
    if current_user in ('postgres', 'supabase_admin') then
      select id into caller_id from classmate.profiles where role = 'admin' limit 1;
      is_admin := true;
    else
      raise exception 'Authentication required' using errcode='42501';
    end if;
  end if;

  select p.role, coalesce(p.is_cr, false)
  into caller_role, caller_is_cr
  from classmate.profiles p
  where p.id = caller_id;

  if not is_admin and coalesce(caller_role, '') not in ('teacher', 'admin') and not caller_is_cr then
    raise exception 'Unauthorized to view teacher attendance overview' using errcode='42501';
  end if;

  select count(*)
  into v_enrolled
  from classmate.profiles p
  where p.batch_id = target_batch
    and p.role in ('student', 'admin')
    and p.verification_status = 'active';

  select coalesce(jsonb_agg(
    jsonb_build_object(
      'semester_course_id', course_data.offering_id,
      'offering_id', course_data.offering_id,
      'course_code', course_data.course_code,
      'course_title', course_data.course_title,
      'course_type', course_data.course_type,
      'credit', course_data.credit,
      'teacher_name', course_data.teacher_name,
      'attendance_enabled', course_data.attendance_enabled,
      'total_sessions', course_data.total_sessions,
      'enrolled_students', v_enrolled,
      'average_percentage', course_data.avg_percentage,
      'last_session_at', course_data.last_session_at,
      'last_session_present', course_data.last_session_present,
      'sessions', course_data.sessions
    ) order by (course_data.total_sessions > 0) desc, course_data.course_code asc
  ), '[]'::jsonb) into res
  from (
    select
      sc.id as offering_id,
      coalesce(sc.code_override, c.course_code) as course_code,
      coalesce(sc.title_override, c.course_title) as course_title,
      coalesce(sc.type_override, c.course_type) as course_type,
      coalesce(sc.credit_override, c.credit, 3.0) as credit,
      coalesce(td.full_name, 'Instructor') as teacher_name,
      coalesce(sc.attendance_enabled, false) as attendance_enabled,
      coalesce(agg.total_sessions, 0) as total_sessions,
      case
        when coalesce(agg.total_sessions, 0) > 0 and v_enrolled > 0
        then least(
          100.0,
          round((coalesce(agg.total_present, 0)::numeric / (agg.total_sessions * v_enrolled)::numeric) * 100, 1)
        )
        else 0
      end as avg_percentage,
      agg.last_session_at as last_session_at,
      coalesce((
        select count(distinct r.student_id)
        from classmate.attendance_records r
        where r.session_id = (
          select s2.id from classmate.attendance_sessions s2
          left join classmate.routine_slots rs2 on rs2.id = s2.routine_slot_id
          where s2.semester_course_id = sc.id or rs2.semester_course_id = sc.id
          order by s2.started_at desc limit 1
        )
      ), 0) as last_session_present,
      coalesce(
        (
          select jsonb_agg(
            jsonb_build_object(
              'session_id', s_inner.id,
              'routine_slot_id', s_inner.routine_slot_id,
              'started_at', s_inner.started_at,
              'closed_at', s_inner.closed_at,
              'status', s_inner.status,
              'room', coalesce(
                rs_inner.room,
                (
                  select rs2.room from classmate.routine_slots rs2
                  where rs2.semester_course_id = sc.id
                    and rs2.day_of_week = extract(dow from (s_inner.started_at at time zone 'Asia/Dhaka'))::int
                  limit 1
                ),
                (
                  select rs3.room from classmate.routine_slots rs3
                  where rs3.semester_course_id = sc.id
                  limit 1
                ),
                'Classroom'
              ),
              'present_count', coalesce(rec_stat.pres_cnt, 0),
              'total_count', v_enrolled,
              'percentage', case
                when v_enrolled > 0
                then least(100.0, round((coalesce(rec_stat.pres_cnt, 0)::numeric / v_enrolled::numeric) * 100, 1))
                else 0 end
            ) order by s_inner.started_at desc
          )
          from classmate.attendance_sessions s_inner
          left join classmate.routine_slots rs_inner on rs_inner.id = s_inner.routine_slot_id
          left join lateral (
            select count(distinct r_in.student_id) as pres_cnt
            from classmate.attendance_records r_in
            where r_in.session_id = s_inner.id
          ) rec_stat on true
          where s_inner.semester_course_id = sc.id or rs_inner.semester_course_id = sc.id
        ),
        '[]'::jsonb
      ) as sessions
    from classmate.semester_courses sc
    join classmate.semesters sem on sem.id = sc.semester_id
    join classmate.courses c on c.id = sc.course_id
    left join classmate.teacher_directory td on td.id = sc.teacher_record_id
    left join lateral (
      select
        count(distinct s_uniq.id) as total_sessions,
        max(s_uniq.started_at) as last_session_at,
        coalesce(sum(rec_stat.pres), 0) as total_present
      from (
        select distinct s_in.id, s_in.started_at
        from classmate.attendance_sessions s_in
        left join classmate.routine_slots rs_in on rs_in.id = s_in.routine_slot_id
        where s_in.semester_course_id = sc.id or rs_in.semester_course_id = sc.id
      ) s_uniq
      left join lateral (
        select count(distinct r.student_id) as pres
        from classmate.attendance_records r
        where r.session_id = s_uniq.id
      ) rec_stat on true
    ) agg on true
    where sem.batch_id = target_batch
      and (target_course is null or sc.id = target_course)
      and (is_admin or caller_is_cr or coalesce(sc.attendance_enabled, false) = true)
      and (
        is_admin
        or caller_is_cr
        or classmate.is_teacher_for_course(sc.id, caller_id)
      )
  ) course_data;

  return res;
end $function$;

revoke all on function classmate.teacher_course_attendance_overview(uuid, uuid) from public, anon;
grant execute on function classmate.teacher_course_attendance_overview(uuid, uuid) to authenticated;

commit;
