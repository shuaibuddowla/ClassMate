-- 202701020003_resource_notice_course_name.sql
-- Fix classmate.sync_resource_notice() so uploaded course material/file notices ALWAYS include
-- the course name (matching classmate.create_library_link), and backfill existing file notices.

BEGIN;

CREATE OR REPLACE FUNCTION classmate.sync_resource_notice()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO ''
AS $function$
declare
  resource_title text;
  v_active_sem smallint;
  v_course_title text;
  v_body text;
begin
  if old.status = 'pending' and new.status = 'active' then
    if new.archive_batch_number is not null or new.category = 'questions' then
      return new;
    end if;

    if new.semester_number is not null then
      select s.semester_number into v_active_sem
      from classmate.semesters s
      where s.batch_id = new.batch_id and s.status = 'active'
      limit 1;
      if v_active_sem is not null and new.semester_number <> v_active_sem then
        return new;
      end if;
    end if;

    if new.semester_course_id is not null then
      select coalesce(nullif(trim(sc.title_override), ''), nullif(trim(c.course_title), ''))
      into v_course_title
      from classmate.semester_courses sc
      left join classmate.courses c on c.id = sc.course_id
      where sc.id = new.semester_course_id;
    end if;

    if v_course_title is not null and trim(v_course_title) <> '' then
      v_body := 'A new resource has been shared for **' || trim(v_course_title) || '**. Open the file below.';
    else
      v_body := 'A new learning resource has been shared. Open the file below.';
    end if;

    resource_title := left('Resource: ' || new.title, 200);
    insert into classmate.notices(
      department_id, batch_id, semester_course_id,
      author_id, title, body, resource_id
    )
    values (
      new.department_id, new.batch_id, new.semester_course_id,
      new.uploaded_by, resource_title,
      v_body, new.id
    );
  elsif old.status in ('active', 'deleting') and new.status = 'archived' then
    delete from classmate.notification_outbox o
      using classmate.notices n
      where n.resource_id = new.id and o.kind = 'notice' and o.record_id = n.id;
    delete from classmate.notices where resource_id = new.id;
  end if;
  return new;
end;
$function$;

-- Backfill existing course-material notices that were missing the course name
UPDATE classmate.notices n
SET body = 'A new resource has been shared for **' || trim(course_info.course_title) || '**. Open the file below.'
FROM (
  SELECT
    sc.id AS semester_course_id,
    coalesce(nullif(trim(sc.title_override), ''), nullif(trim(c.course_title), '')) AS course_title
  FROM classmate.semester_courses sc
  LEFT JOIN classmate.courses c ON c.id = sc.course_id
) course_info
WHERE n.resource_id IS NOT NULL
  AND n.semester_course_id = course_info.semester_course_id
  AND course_info.course_title IS NOT NULL
  AND course_info.course_title <> ''
  AND n.body = 'A new learning resource has been shared. Open the file below.';

COMMIT;
