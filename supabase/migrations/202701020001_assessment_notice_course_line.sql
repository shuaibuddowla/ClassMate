-- 202701020001_assessment_notice_course_line.sql
-- 1. Always include *Course:* <course name> directly under *Topic:* in assessment notice bodies.
-- 2. Remove the redundant "Tap below to view full syllabus & details." sentence from the body.
-- 3. Backfill existing assessment notices so the latest CT/test notices reflect the cleaner layout immediately.

BEGIN;

-- 1. Update server-side template
UPDATE classmate.notification_templates
SET
  body_template = E'{{details_block}}[assessment_id:{{id}}]',
  updated_at = now()
WHERE key = 'assessment_created';

-- 2. Update classmate.build_assessment_notice_text
CREATE OR REPLACE FUNCTION classmate.build_assessment_notice_text(
  p_assessment_id text
)
RETURNS TABLE(notice_title text, notice_body text)
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = ''
AS $$
declare
  a record;
  tpl record;
  v_type_label text;
  v_course_display text;
  v_course_name text;
  v_date_str text;
  v_schedule text := '';
  v_details text := '';
  v_details_block text := '';
  v_title_tpl text := '{{type}} • {{course_display}}';
  v_body_tpl text := E'{{details_block}}[assessment_id:{{id}}]';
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

  v_course_name := case
    when a.course_title <> '' then a.course_title
    else a.course_code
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

  if v_course_name <> '' then
    if v_details <> '' then
      v_details := v_details || E'\n*Course:* ' || v_course_name;
    else
      v_details := '*Course:* ' || v_course_name;
    end if;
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

-- 3. Backfill existing linked assessment notices cleanly
UPDATE classmate.notices n
SET
  title = f.notice_title,
  body = f.notice_body
FROM classmate.assessments a
CROSS JOIN LATERAL classmate.build_assessment_notice_text(a.id) f
WHERE a.notice_id = n.id
  AND n.body IS DISTINCT FROM f.notice_body;

COMMIT;
