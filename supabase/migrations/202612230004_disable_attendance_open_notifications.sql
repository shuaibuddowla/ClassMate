-- 202612230004_disable_attendance_open_notifications.sql
-- Server-side only fix (no APK/Web update required):
-- Stop broadcasting batch-wide push notifications when an attendance session starts
-- (`attendance_open`). Keep personal confirmation pushes (`attendance_marked`)
-- when a student's own attendance is actually recorded.

begin;

-- ============================================================================
-- 1. Hard-block `attendance_open` in classmate.notification_recipients
--    so zero recipients are ever returned even if an older caller queues it.
--    (`attendance_marked` with recipient_profile_id continues unchanged.)
-- ============================================================================
create or replace function classmate.notification_recipients(target_event uuid)
returns table(profile_id uuid, fcm_token text)
language plpgsql
security definer
set search_path to ''
as $$
declare
  e classmate.notification_outbox%rowtype;
begin
  select * into e from classmate.notification_outbox where id = target_event;
  if e.id is null then return; end if;

  -- Never send batch-wide notifications when an attendance session opens
  if e.kind = 'attendance_open' then
    return;
  end if;

  -- Case A: App update announcement -> Deliver to active non-teacher users on previous app versions
  if e.kind = 'app_update' then
    return query
      select distinct p.id, dt.fcm_token
      from classmate.profiles p
      join classmate.device_tokens dt on dt.profile_id = p.id
      join classmate.app_releases ar on ar.id = e.record_id
      where p.verification_status = 'active'
        and p.role <> 'teacher'
        and (dt.app_version is null or dt.app_version < ar.version_code);
    return;
  end if;

  -- Case B: Targeted personal event (student ban, ban lifted, dues reminder, fund deposit, attendance_marked)
  if e.recipient_profile_id is not null then
    if e.kind in ('student_ban', 'student_ban_lifted') then
      return query
        select distinct p.id, dt.fcm_token
        from classmate.profiles p
        join classmate.device_tokens dt on dt.profile_id = p.id
        where p.id = e.recipient_profile_id and p.verification_status = 'active';
      return;
    end if;

    return query
      select distinct p.id, dt.fcm_token
      from classmate.profiles p
      join classmate.device_tokens dt on dt.profile_id = p.id
      where p.id = e.recipient_profile_id
        and p.verification_status = 'active'
        and (e.batch_id is null or p.batch_id = e.batch_id)
        and not exists (
          select 1 from classmate.student_bans sb
          where sb.profile_id = p.id
            and sb.lifted_at is null
            and sb.starts_at <= now()
            and sb.ends_at > now()
        );
    return;
  end if;

  -- Case C: Blood Request Broadcast -> Targeted strictly to eligible donors matching criteria across campus
  if e.kind = 'blood_request' then
    return query
      select distinct p.id, dt.fcm_token
      from classmate.profiles p
      join classmate.device_tokens dt on dt.profile_id = p.id
      where p.verification_status = 'active'
        and classmate.blood_broadcast_allowed(e.record_id, p.id);
    return;
  end if;

  -- Case D: Batch / academic event broadcast (notices, routine changes, class cancellations, resources, assessment reminders)
  return query
    select distinct p.id, dt.fcm_token
    from classmate.profiles p
    join classmate.device_tokens dt on dt.profile_id = p.id
    left join classmate.batches b on b.id = e.batch_id and b.department_id = e.department_id and b.is_active
    where (
      (
        p.role in ('student', 'admin')
        and p.batch_id = b.id
        and p.department_id = b.department_id
        and p.verification_status = 'active'
        and not exists (
          select 1 from classmate.student_bans sb
          where sb.profile_id = p.id
            and sb.lifted_at is null
            and sb.starts_at <= now()
            and sb.ends_at > now()
        )
      )
      or (p.role = 'teacher' and p.verification_status = 'active' and (
        (e.semester_course_id is not null and (
          exists (
            select 1 from classmate.course_teachers ct
            join classmate.teacher_directory td on td.id = ct.teacher_record_id
            where ct.semester_course_id = e.semester_course_id
              and (td.profile_id = p.id or lower(trim(td.email)) = lower(trim(p.email)))
          )
          or exists (
            select 1 from classmate.teacher_course_assignments a
            where a.teacher_id = p.id and a.semester_course_id = e.semester_course_id and a.active
          )
        ))
        or (e.semester_course_id is null and p.department_id = b.department_id)
      ))
    );
end;
$$;

revoke all on function classmate.notification_recipients(uuid) from public, anon;
grant execute on function classmate.notification_recipients(uuid) to service_role;

-- ============================================================================
-- 2. Stop queueing `attendance_open` in start_adhoc_attendance_session
-- ============================================================================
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

  -- Session-start push notifications (`attendance_open`) are intentionally disabled.
  -- Students receive a personal push (`attendance_marked`) when their attendance is recorded.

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

revoke all on function classmate.start_adhoc_attendance_session(uuid, text) from public, anon;
grant execute on function classmate.start_adhoc_attendance_session(uuid, text) to authenticated;

-- ============================================================================
-- 3. Stop queueing `attendance_open` in start_attendance_session
-- ============================================================================
create or replace function classmate.start_attendance_session(
  target_slot uuid,
  client_secret text default null
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  sess_id uuid;
  sec text;
  today_date date;
  existing_sess classmate.attendance_sessions%rowtype;
begin
  if not classmate.can_manage_attendance_slot(target_slot) then
    raise exception 'Unauthorized to start attendance for this routine slot' using errcode='42501';
  end if;

  today_date := (now() at time zone 'Asia/Dhaka')::date;

  select * into existing_sess
  from classmate.attendance_sessions
  where routine_slot_id = target_slot
    and (started_at at time zone 'Asia/Dhaka')::date = today_date
  order by started_at desc
  limit 1;

  if existing_sess.id is not null then
    if existing_sess.session_secret is null or trim(existing_sess.session_secret) = '' then
      existing_sess.session_secret := coalesce(nullif(trim(client_secret), ''), encode(extensions.gen_random_bytes(24), 'hex'));
      update classmate.attendance_sessions
      set session_secret = existing_sess.session_secret
      where id = existing_sess.id;
    end if;

    if existing_sess.status <> 'open' then
      update classmate.attendance_sessions
      set status = 'open', closed_at = null
      where id = existing_sess.id;
    end if;

    update classmate.attendance_devices
    set active_session_id = existing_sess.id, last_heartbeat = now()
    where id = 'ESP32-READER-01';

    return jsonb_build_object(
      'session_id', existing_sess.id,
      'session_secret', existing_sess.session_secret,
      'status', 'open',
      'is_resumed', true
    );
  end if;

  sec := coalesce(nullif(trim(client_secret), ''), encode(extensions.gen_random_bytes(24), 'hex'));

  insert into classmate.attendance_sessions (routine_slot_id, started_by, session_secret, status)
  values (target_slot, coalesce(auth.uid(), (select id from classmate.profiles where role = 'admin' limit 1)), sec, 'open')
  returning id into sess_id;

  update classmate.attendance_devices
  set active_session_id = sess_id, last_heartbeat = now()
  where id = 'ESP32-READER-01';

  -- Session-start push notifications (`attendance_open`) are intentionally disabled.
  -- Students receive a personal push (`attendance_marked`) when their attendance is recorded.

  return jsonb_build_object(
    'session_id', sess_id,
    'session_secret', sec,
    'status', 'open',
    'is_resumed', false
  );
end $$;

revoke all on function classmate.start_attendance_session(uuid, text) from public, anon;
grant execute on function classmate.start_attendance_session(uuid, text) to authenticated;

-- ============================================================================
-- 4. Keep notify_attendance_session as a safe no-op for older APK/Web clients
-- ============================================================================
create or replace function classmate.notify_attendance_session(target_session uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  return jsonb_build_object(
    'sent', 0,
    'disabled', true,
    'message', 'Session-start push notifications are disabled. Students are notified when their attendance is recorded.'
  );
end $$;

revoke all on function classmate.notify_attendance_session(uuid) from public, anon;
grant execute on function classmate.notify_attendance_session(uuid) to authenticated;

-- ============================================================================
-- 5. Cancel any unsent queued `attendance_open` jobs/outbox rows
-- ============================================================================
delete from classmate.notification_jobs j
using classmate.notification_outbox e
where j.event_id = e.id
  and e.kind = 'attendance_open'
  and j.state in ('pending', 'leased');

update classmate.notification_outbox
set delivered_at = coalesce(delivered_at, now()),
    jobs_prepared = true
where kind = 'attendance_open'
  and delivered_at is null;

notify pgrst, 'reload schema';

commit;
