-- Fix publish_semester session status casing ('open'/'closed' vs 'OPEN'/'CLOSED')
-- and ensure teacher semester/assignment tables broadcast via Supabase Realtime.

begin;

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

  update classmate.semesters set status = 'completed'
  where batch_id = s.batch_id and status = 'active' and id <> s.id;

  update classmate.semesters set status = 'active', published_at = coalesce(s.published_at, now())
  where id = s.id returning * into s;

  -- Close any open attendance sessions belonging to previous semesters of this batch
  -- attendance_sessions.status check constraint uses lowercase ('open', 'closed')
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

-- Ensure teacher semester & course-assignment tables are published for Realtime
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
