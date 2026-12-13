-- 202611280002_notification_templates_and_save_assessment_rpc.sql
-- 1. Server-side notification_templates table so wording/formatting can be updated
--    without requiring Android or Web app updates.
-- 2. Atomic save_assessment_and_notice(...) RPC for thin clients, while keeping
--    v1.1.50 triggers (z_format_assessment_notice & sync_assessment_notice) 100% compatible.

begin;

create table if not exists classmate.notification_templates (
  key text primary key,
  title_template text not null,
  body_template text not null,
  is_enabled boolean not null default true,
  updated_at timestamptz not null default now()
);

alter table classmate.notification_templates enable row level security;
revoke all on classmate.notification_templates from anon, public, authenticated;
grant all on classmate.notification_templates to service_role;

drop policy if exists notification_templates_owner_all on classmate.notification_templates;
create policy notification_templates_owner_all on classmate.notification_templates
  for all to authenticated
  using (classmate.is_owner())
  with check (classmate.is_owner());

insert into classmate.notification_templates (key, title_template, body_template, is_enabled)
values (
  'assessment_created',
  '{{type}} • {{course_display}}',
  E'{{details_block}}Tap below to view full syllabus & details.\n\n[assessment_id:{{id}}]',
  true
)
on conflict (key) do nothing;

-- Update build_assessment_notice_text to render from notification_templates with safe fallback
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
  tpl record;
  v_type_label text;
  v_course_display text;
  v_date_str text;
  v_schedule text := '';
  v_details text := '';
  v_details_block text := '';
  v_title_tpl text := '{{type}} • {{course_display}}';
  v_body_tpl text := E'{{details_block}}Tap below to view full syllabus & details.\n\n[assessment_id:{{id}}]';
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

  select title_template, body_template, is_enabled
  into tpl
  from classmate.notification_templates
  where key = 'assessment_created'
  limit 1;

  if found and coalesce(tpl.is_enabled, true) then
    if nullif(trim(tpl.title_template), '') is not null then
      v_title_tpl := tpl.title_template;
    end if;
    if nullif(trim(tpl.body_template), '') is not null then
      v_body_tpl := tpl.body_template;
    end if;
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
    v_details_block := v_details || E'\n\n';
  end if;

  notice_title := replace(
    replace(
      replace(
        replace(v_title_tpl, '{{type}}', v_type_label),
        '{{course_display}}', v_course_display
      ),
      '{{course_code}}', a.course_code
    ),
    '{{course_title}}', a.course_title
  );

  notice_body := replace(
    replace(
      replace(
        replace(
          replace(
            replace(v_body_tpl, '{{details_block}}', v_details_block),
            '{{topic}}', a.title
          ),
          '{{schedule}}', v_schedule
        ),
        '{{type}}', v_type_label
      ),
      '{{course_display}}', v_course_display
    ),
    '{{id}}', a.id
  );

  if position('[assessment_id:' in notice_body) = 0 then
    notice_body := notice_body || E'\n\n[assessment_id:' || a.id || ']';
  end if;

  return next;
end;
$$;

-- Atomic RPC for thin clients (Android & Web): saves assessment + formats & posts notice server-side
create or replace function classmate.save_assessment_and_notice(
  p_id text,
  p_batch_id uuid,
  p_course_id uuid default null,
  p_course_code text default '',
  p_course_title text default '',
  p_type text default 'class_test',
  p_title text default '',
  p_deadline_date date default current_date,
  p_deadline_time text default '',
  p_room text default '',
  p_syllabus text default '',
  p_posted_by text default '',
  p_created_at bigint default null,
  p_also_post_notice boolean default true
)
returns classmate.assessments
language plpgsql
security definer
set search_path = ''
as $$
declare
  caller_id uuid := auth.uid();
  v_dept_id uuid;
  v_norm_type text;
  v_saved classmate.assessments;
  v_formatted record;
  v_notice_id uuid;
  v_created_ms bigint := coalesce(p_created_at, (extract(epoch from now()) * 1000)::bigint);
begin
  if caller_id is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;

  if not classmate.can_post(p_batch_id, p_course_id) then
    raise exception 'Permission denied to manage assessments for this course or batch' using errcode = '42501';
  end if;

  select department_id into v_dept_id
  from classmate.batches
  where id = p_batch_id;

  if v_dept_id is null then
    raise exception 'Batch not found' using errcode = 'P0002';
  end if;

  v_norm_type := case lower(trim(coalesce(p_type, 'class_test')))
    when 'ct' then 'class_test'
    when 'class_test' then 'class_test'
    when 'assignment' then 'assignment'
    when 'quiz' then 'quiz'
    when 'lab' then 'lab_report'
    when 'lab_report' then 'lab_report'
    when 'presentation' then 'presentation'
    else 'class_test'
  end;

  insert into classmate.assessments (
    id,
    batch_id,
    course_id,
    course_code,
    course_title,
    type,
    title,
    deadline_date,
    deadline_time,
    room,
    syllabus,
    posted_by,
    created_at
  ) values (
    p_id,
    p_batch_id,
    p_course_id,
    coalesce(trim(p_course_code), ''),
    coalesce(trim(p_course_title), ''),
    v_norm_type,
    coalesce(trim(p_title), ''),
    p_deadline_date,
    coalesce(trim(p_deadline_time), ''),
    coalesce(trim(p_room), ''),
    coalesce(trim(p_syllabus), ''),
    coalesce(trim(p_posted_by), ''),
    v_created_ms
  )
  on conflict (id) do update set
    course_id = excluded.course_id,
    course_code = excluded.course_code,
    course_title = excluded.course_title,
    type = excluded.type,
    title = excluded.title,
    deadline_date = excluded.deadline_date,
    deadline_time = excluded.deadline_time,
    room = excluded.room,
    syllabus = excluded.syllabus
  returning * into v_saved;

  if p_also_post_notice and v_saved.notice_id is null then
    select notice_title, notice_body
    into v_formatted
    from classmate.build_assessment_notice_text(v_saved.id)
    limit 1;

    if found then
      insert into classmate.notices (
        department_id,
        batch_id,
        semester_course_id,
        author_id,
        title,
        body
      ) values (
        v_dept_id,
        p_batch_id,
        p_course_id,
        caller_id,
        v_formatted.notice_title,
        v_formatted.notice_body
      )
      returning id into v_notice_id;

      update classmate.assessments
      set notice_id = v_notice_id
      where id = v_saved.id
      returning * into v_saved;
    end if;
  end if;

  return v_saved;
end;
$$;

revoke all on function classmate.save_assessment_and_notice(
  text, uuid, uuid, text, text, text, text, date, text, text, text, text, bigint, boolean
) from public, anon;

grant execute on function classmate.save_assessment_and_notice(
  text, uuid, uuid, text, text, text, text, date, text, text, text, text, bigint, boolean
) to authenticated, service_role;

commit;
