-- 202611280001_server_format_assessment_notices.sql
-- Server-side canonical formatting for assessment notices so older app versions (e.g. v1.1.50)
-- and Web clients automatically produce identical, rich Option 1 notices in the feed and push alerts.

begin;

create or replace function classmate.build_assessment_notice_text(
  p_assessment_id text
)
returns table(notice_title text, notice_body text)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  a record;
  v_type_label text;
  v_course_display text;
  v_date_str text;
  v_schedule text := '';
  v_details text := '';
begin
  select
    id,
    type,
    coalesce(nullif(trim(course_code), ''), '') as course_code,
    coalesce(nullif(trim(course_title), ''), '') as course_title,
    coalesce(nullif(trim(title), ''), '') as title,
    deadline_date,
    coalesce(nullif(trim(deadline_time), ''), '') as deadline_time,
    coalesce(nullif(trim(room), ''), '') as room
  into a
  from classmate.assessments
  where id = p_assessment_id
  limit 1;

  if not found then
    return;
  end if;

  v_type_label := case lower(trim(coalesce(a.type, '')))
    when 'class_test' then 'Class Test'
    when 'ct' then 'Class Test'
    when 'assignment' then 'Assignment'
    when 'quiz' then 'Quiz'
    when 'lab_report' then 'Lab Report'
    when 'lab' then 'Lab Report'
    when 'presentation' then 'Presentation'
    else 'Assessment'
  end;

  if a.course_code <> '' and a.course_title <> '' then
    v_course_display := a.course_code || ' (' || a.course_title || ')';
  elsif a.course_title <> '' then
    v_course_display := a.course_title;
  else
    v_course_display := a.course_code;
  end if;

  notice_title := case
    when v_course_display <> '' then v_type_label || ' • ' || v_course_display
    else v_type_label
  end;

  v_date_str := to_char(a.deadline_date, 'FMDD Mon');
  if v_date_str <> '' and a.deadline_time <> '' then
    v_schedule := v_date_str || ', ' || a.deadline_time;
  elsif v_date_str <> '' then
    v_schedule := v_date_str;
  end if;

  if a.room <> '' then
    if v_schedule <> '' then
      v_schedule := v_schedule || ' • ' || a.room;
    else
      v_schedule := a.room;
    end if;
  end if;

  if a.title <> '' then
    v_details := '*Topic:* ' || a.title;
  end if;

  if v_schedule <> '' then
    if v_details <> '' then
      v_details := v_details || E'\n*Schedule:* ' || v_schedule;
    else
      v_details := '*Schedule:* ' || v_schedule;
    end if;
  end if;

  if v_details <> '' then
    notice_body := v_details || E'\n\nTap below to view full syllabus & details.\n\n[assessment_id:' || a.id || ']';
  else
    notice_body := E'Tap below to view full syllabus & details.\n\n[assessment_id:' || a.id || ']';
  end if;

  return next;
end;
$$;

revoke all on function classmate.build_assessment_notice_text(text) from public, anon;
grant execute on function classmate.build_assessment_notice_text(text) to authenticated, service_role;

-- 1. Normalize assessment notices on insert/update (handles v1.1.50 & all clients)
create or replace function classmate.trg_format_assessment_notice()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_assessment_id text;
  v_formatted record;
begin
  if new.body is null then
    return new;
  end if;

  v_assessment_id := substring(new.body from '\[assessment_id:([^\]]+)\]');
  if v_assessment_id is null or trim(v_assessment_id) = '' then
    return new;
  end if;

  select notice_title, notice_body
  into v_formatted
  from classmate.build_assessment_notice_text(trim(v_assessment_id))
  limit 1;

  if found then
    new.title := v_formatted.notice_title;
    new.body := v_formatted.notice_body;
  end if;

  return new;
end;
$$;

drop trigger if exists z_format_assessment_notice on classmate.notices;
create trigger z_format_assessment_notice
  before insert or update of title, body on classmate.notices
  for each row
  execute function classmate.trg_format_assessment_notice();

-- 2. Keep linked notices synced whenever an assessment is updated or saved after its notice
create or replace function classmate.trg_sync_assessment_notice()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_formatted record;
begin
  select notice_title, notice_body
  into v_formatted
  from classmate.build_assessment_notice_text(new.id)
  limit 1;

  if not found then
    return new;
  end if;

  update classmate.notices n
  set
    title = v_formatted.notice_title,
    body = v_formatted.notice_body
  where (
    (new.notice_id is not null and n.id::text = new.notice_id::text)
    or n.body like '%[assessment_id:' || new.id || ']%'
  )
  and (n.title is distinct from v_formatted.notice_title or n.body is distinct from v_formatted.notice_body);

  return new;
end;
$$;

drop trigger if exists sync_assessment_notice on classmate.assessments;
create trigger sync_assessment_notice
  after insert or update of type, title, course_code, course_title, deadline_date, deadline_time, room, notice_id
  on classmate.assessments
  for each row
  execute function classmate.trg_sync_assessment_notice();

-- 3. Backfill existing assessment notices so the feed is immediately consistent
update classmate.notices n
set
  title = f.notice_title,
  body = f.notice_body
from classmate.assessments a
cross join lateral classmate.build_assessment_notice_text(a.id) f
where (
  (a.notice_id is not null and n.id::text = a.notice_id::text)
  or n.body like '%[assessment_id:' || a.id || ']%'
)
and (n.title is distinct from f.notice_title or n.body is distinct from f.notice_body);

commit;
