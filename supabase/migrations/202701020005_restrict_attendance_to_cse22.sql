-- Enforce that attendance sessions can only be started for CSE 22 batch.
-- Session-start notifications (attendance_open) remain disabled; only card-tap (attendance_marked) notifies the student.

begin;

create or replace function classmate.start_adhoc_attendance_session(
  target_semester_course uuid,
  target_device text default 'ESP32-READER-01'::text
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller_id uuid := auth.uid();
  v_batch uuid;
  v_dept uuid;
  v_dept_code text;
  v_batch_number int;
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
      raise exception 'Authentication required' using errcode = '42501';
    end if;
  end if;

  select sem.batch_id, b.department_id, lower(d.code), b.batch_number,
         coalesce(sc.code_override, c.course_code),
         coalesce(sc.title_override, c.course_title)
  into v_batch, v_dept, v_dept_code, v_batch_number, v_course_code, v_course_title
  from classmate.semester_courses sc
  join classmate.semesters sem on sem.id = sc.semester_id
  join classmate.courses c on c.id = sc.course_id
  join classmate.batches b on b.id = sem.batch_id
  join classmate.departments d on d.id = b.department_id
  where sc.id = target_semester_course;

  if not found then
    raise exception 'Course offering not found' using errcode = '42704';
  end if;

  -- Restrict RFID attendance station strictly to CSE 22 batch
  if not (v_dept_code = 'cse' and v_batch_number = 22) then
    raise exception 'This attendance feature has been built only for the CSE 22 batch. If you want it for your batch, please contact our admin.'
      using errcode = '42501';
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
    raise exception 'Unauthorized to start attendance session for this course' using errcode = '42501';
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

  -- Session-start push notifications (attendance_open) are intentionally disabled.
  -- Students receive a personal push (attendance_marked) only when their card tap is recorded.

  return jsonb_build_object(
    'session_id', sess_id,
    'session_secret', sec,
    'status', 'open',
    'course_code', v_course_code,
    'course_title', v_course_title,
    'batch_id', v_batch,
    'routine_slot_id', v_slot_id
  );
end;
$$;

commit;
