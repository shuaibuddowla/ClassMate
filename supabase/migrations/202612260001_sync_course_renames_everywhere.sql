-- 202612260001_sync_course_renames_everywhere.sql
-- Keeps file_metadata (CSE Archive & Question Bank) automatically in sync
-- whenever a course code or title is renamed on classmate.courses or classmate.semester_courses.

begin;

-- 1. Trigger when a course offering override is updated in Batch Admin
create or replace function classmate.sync_semester_course_rename_to_files()
returns trigger
language plpgsql
security definer
set search_path to ''
as $$
declare
  v_code text;
  v_title text;
begin
  select
    upper(trim(coalesce(new.code_override, c.course_code))),
    trim(coalesce(new.title_override, c.course_title))
  into v_code, v_title
  from classmate.courses c
  where c.id = new.course_id;

  if v_code is not null or v_title is not null then
    update classmate.file_metadata fm
    set
      archive_course_code = coalesce(nullif(v_code, ''), fm.archive_course_code),
      archive_course_title = coalesce(nullif(v_title, ''), fm.archive_course_title)
    where fm.semester_course_id = new.id
      and (
        fm.archive_course_code is distinct from v_code
        or fm.archive_course_title is distinct from v_title
      );
  end if;

  return new;
end;
$$;

drop trigger if exists trg_sync_semester_course_rename_to_files on classmate.semester_courses;
create trigger trg_sync_semester_course_rename_to_files
  after update of code_override, title_override, course_id on classmate.semester_courses
  for each row
  execute function classmate.sync_semester_course_rename_to_files();

-- 2. Trigger when a base course code or title is updated in classmate.courses
create or replace function classmate.sync_course_rename_to_files()
returns trigger
language plpgsql
security definer
set search_path to ''
as $$
begin
  update classmate.file_metadata fm
  set
    archive_course_code = upper(trim(coalesce(sc.code_override, new.course_code))),
    archive_course_title = trim(coalesce(sc.title_override, new.course_title))
  from classmate.semester_courses sc
  where fm.semester_course_id = sc.id
    and sc.course_id = new.id
    and (
      fm.archive_course_code is distinct from upper(trim(coalesce(sc.code_override, new.course_code)))
      or fm.archive_course_title is distinct from trim(coalesce(sc.title_override, new.course_title))
    );

  return new;
end;
$$;

drop trigger if exists trg_sync_course_rename_to_files on classmate.courses;
create trigger trg_sync_course_rename_to_files
  after update of course_code, course_title on classmate.courses
  for each row
  execute function classmate.sync_course_rename_to_files();

-- 3. One-time sync for all existing linked files (fixes CSE 23 & any other renamed course immediately)
update classmate.file_metadata fm
set
  archive_course_code = upper(trim(coalesce(sc.code_override, c.course_code))),
  archive_course_title = trim(coalesce(sc.title_override, c.course_title))
from classmate.semester_courses sc
join classmate.courses c on c.id = sc.course_id
where fm.semester_course_id = sc.id
  and (
    fm.archive_course_code is distinct from upper(trim(coalesce(sc.code_override, c.course_code)))
    or fm.archive_course_title is distinct from trim(coalesce(sc.title_override, c.course_title))
  );

notify pgrst, 'reload schema';

commit;
