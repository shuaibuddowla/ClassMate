-- 202612260002_seed_archive_course_catalog_by_batch.sql
-- Exact batch-wise Archive course catalog for MBSTU CSE.
-- Supports optional courses sharing the same course code (e.g. CSE2109 Optional I).
-- Only seeds completed + active semesters per batch (no future semesters; CSE 20 Y3 S2 left blank).
-- Safe & idempotent: never modifies live semesters, routines, attendance, or Course Materials.

begin;

-- 1. Create batch-specific archive course catalog table
create table if not exists classmate.archive_course_catalog (
  id uuid primary key default gen_random_uuid(),
  department_id uuid not null references classmate.departments(id) on delete cascade,
  batch_number smallint not null check (batch_number between 1 and 99),
  semester_number smallint not null check (semester_number between 1 and 8),
  course_code text not null,
  course_title text not null,
  credit numeric(4,2),
  course_type text check (course_type in ('theory', 'lab')),
  is_optional boolean not null default false,
  created_at timestamptz not null default now(),
  unique (department_id, batch_number, semester_number, course_code, course_title)
);

alter table classmate.archive_course_catalog enable row level security;

revoke all on table classmate.archive_course_catalog from public, anon;
grant select on table classmate.archive_course_catalog to authenticated;

drop policy if exists "archive_course_catalog_read" on classmate.archive_course_catalog;
create policy "archive_course_catalog_read"
  on classmate.archive_course_catalog
  for select
  to authenticated
  using (classmate.can_access_archive_department(department_id));

-- 2. Seed exact courses per batch & semester
do $$
declare
  v_dept_id uuid;
begin
  select id into v_dept_id
  from classmate.departments
  where lower(code) = 'cse'
  limit 1;

  if v_dept_id is null then
    raise exception 'CSE department not found.';
  end if;

  -- --------------------------------------------------------------------------
  -- CSE 23 — Y1 S1 ONLY (Semester 1, newer syllabus from official routine)
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  values
    (v_dept_id, 23, 1, 'CSE1101',  'Computer Fundamentals and Basis Programming',     3.00, 'theory', false),
    (v_dept_id, 23, 1, 'CSE1102',  'Basic Programming Lab',                         1.00, 'lab',    false),
    (v_dept_id, 23, 1, 'EEE1103',  'Electrical Circuit Analysis',                   3.00, 'theory', false),
    (v_dept_id, 23, 1, 'EEE1104',  'Electrical Circuit Analysis Lab',               1.00, 'lab',    false),
    (v_dept_id, 23, 1, 'PHY1105',  'Physics',                                       3.00, 'theory', false),
    (v_dept_id, 23, 1, 'PHY1106',  'Physics Lab',                                   1.00, 'lab',    false),
    (v_dept_id, 23, 1, 'MATH1107', 'Differential Calculus and Coordinate Geometry', 3.00, 'theory', false),
    (v_dept_id, 23, 1, 'CHEM1109', 'Chemistry',                                     2.00, 'theory', false),
    (v_dept_id, 23, 1, 'ELT1111',  'English',                                       3.00, 'theory', false),
    (v_dept_id, 23, 1, 'HUM1880',  'Bhashani Studies',                              0.00, 'theory', false)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- Shared Y1 S1 (Semester 1) — Batches 20, 21, 22
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  select v_dept_id, b.batch_num::smallint, 1::smallint, c.code, c.title, c.credit, c.ctype, false
  from (values (20), (21), (22)) as b(batch_num)
  cross join (values
    ('CSE1101', 'Computer Basics & Programming Fundamentals',      3.00::numeric, 'theory'),
    ('CSE1102', 'Computer Basics & Programming Fundamentals Lab',  1.50::numeric, 'lab'),
    ('CSE1103', 'Electrical Circuit Analysis',                     3.00::numeric, 'theory'),
    ('CSE1104', 'Electrical Circuit Analysis Lab',                 0.75::numeric, 'lab'),
    ('CSE1105', 'Discrete and Concrete Mathematics',               3.00::numeric, 'theory'),
    ('CSE1107', 'Differential Calculus and Coordinates Geometry',  3.00::numeric, 'theory'),
    ('CSE1109', 'Chemistry',                                       2.00::numeric, 'theory'),
    ('CSE1111', 'English',                                         3.00::numeric, 'theory'),
    ('CSE1113', 'Viva-Voce',                                       0.50::numeric, 'theory'),
    ('CSE1880', 'Bhashani Studies',                                0.00::numeric, 'theory')
  ) as c(code, title, credit, ctype)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- Shared Y1 S2 (Semester 2) — Batches 20, 21, 22
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  select v_dept_id, b.batch_num::smallint, 2::smallint, c.code, c.title, c.credit, c.ctype, false
  from (values (20), (21), (22)) as b(batch_num)
  cross join (values
    ('CSE1201', 'Electronic Devices and Circuits',                          3.00::numeric, 'theory'),
    ('CSE1202', 'Electronic Devices and Circuits Lab',                      0.75::numeric, 'lab'),
    ('CSE1203', 'Structured Programming',                                   3.00::numeric, 'theory'),
    ('CSE1204', 'Structured Programming Lab',                               1.50::numeric, 'lab'),
    ('CSE1205', 'Digital Electronics and Pulse Techniques',                 3.00::numeric, 'theory'),
    ('CSE1206', 'Digital Electronics and Pulse Techniques Lab',             0.75::numeric, 'lab'),
    ('CSE1207', 'Physics',                                                  3.00::numeric, 'theory'),
    ('CSE1208', 'Physics Lab',                                              0.75::numeric, 'lab'),
    ('CSE1209', 'Statistics',                                               2.00::numeric, 'theory'),
    ('CSE1211', 'Integral Calculus, Differential Equations, Series Solution', 3.00::numeric, 'theory'),
    ('CSE1214', 'Engineering Drawing',                                      0.75::numeric, 'lab'),
    ('CSE1215', 'Viva-Voce',                                                0.50::numeric, 'theory')
  ) as c(code, title, credit, ctype)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- Shared Y2 S1 (Semester 3) — Batches 20, 21, 22 (incl. 3 Optional I options)
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  select v_dept_id, b.batch_num::smallint, 3::smallint, c.code, c.title, c.credit, c.ctype, c.is_opt
  from (values (20), (21), (22)) as b(batch_num)
  cross join (values
    ('CSE2101', 'Object Oriented Programming',                     3.00::numeric, 'theory', false),
    ('CSE2102', 'Object Oriented Programming Lab',                 1.50::numeric, 'lab',    false),
    ('CSE2103', 'Data Structures and Algorithms',                  3.00::numeric, 'theory', false),
    ('CSE2104', 'Data Structures and Algorithms Lab',              1.50::numeric, 'lab',    false),
    ('CSE2105', 'Computer Organization and Architecture',          3.00::numeric, 'theory', false),
    ('CSE2107', 'Matrix and Linear Algebra',                       3.00::numeric, 'theory', false),
    ('CSE2109', 'Sociology & Economics',                           2.00::numeric, 'theory', true),
    ('CSE2109', 'Governance & Leadership',                         2.00::numeric, 'theory', true),
    ('CSE2109', 'Bangladesh Studies',                              2.00::numeric, 'theory', true),
    ('CSE2111', 'Financial and Managerial Accounting',             2.00::numeric, 'theory', false),
    ('CSE2114', 'Software Development Project-I & Industrial Tour', 0.75::numeric, 'lab',   false)
  ) as c(code, title, credit, ctype, is_opt)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- Shared Y2 S2 (Semester 4) — Batches 20, 21 (NOT Batch 22 — future semester)
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  select v_dept_id, b.batch_num::smallint, 4::smallint, c.code, c.title, c.credit, c.ctype, false
  from (values (20), (21)) as b(batch_num)
  cross join (values
    ('CSE2201', 'Algorithm Design & Analysis',                              3.00::numeric, 'theory'),
    ('CSE2202', 'Algorithm Design & Analysis Lab',                          1.50::numeric, 'lab'),
    ('CSE2203', 'Database Management Systems',                              3.00::numeric, 'theory'),
    ('CSE2204', 'Database Management Systems Lab',                          1.50::numeric, 'lab'),
    ('CSE2205', 'Object Oriented Analysis and Design',                      2.00::numeric, 'theory'),
    ('CSE2206', 'Object Oriented Analysis and Design Lab',                  0.75::numeric, 'lab'),
    ('CSE2207', 'Microprocessor and Interfacing',                           3.00::numeric, 'theory'),
    ('CSE2208', 'Assembly Language and Interfacing Lab',                    0.75::numeric, 'lab'),
    ('CSE2209', 'Data and Communication Engineering',                       3.00::numeric, 'theory'),
    ('CSE2210', 'Data and Communication Engineering Lab',                   0.75::numeric, 'lab'),
    ('CSE2211', 'Fourier Analysis, Laplace Transforms and Complex Variable', 3.00::numeric, 'theory'),
    ('CSE2213', 'Viva-Voce',                                                0.50::numeric, 'theory')
  ) as c(code, title, credit, ctype)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- Shared Y3 S1 (Semester 5) — Batches 20, 21
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  select v_dept_id, b.batch_num::smallint, 5::smallint, c.code, c.title, c.credit, c.ctype, false
  from (values (20), (21)) as b(batch_num)
  cross join (values
    ('CSE3101', 'Operating System',                                 3.00::numeric, 'theory'),
    ('CSE3102', 'Operating System Lab',                             0.75::numeric, 'lab'),
    ('CSE3103', 'Computer Based Numerical Methods',                 2.00::numeric, 'theory'),
    ('CSE3104', 'Computer Based Numerical Methods Lab',             0.75::numeric, 'lab'),
    ('CSE3105', 'Software Engineering',                             3.00::numeric, 'theory'),
    ('CSE3106', 'Software Pattern Design Lab',                      0.75::numeric, 'lab'),
    ('CSE3107', 'Multimedia and Web Engineering',                   2.00::numeric, 'theory'),
    ('CSE3108', 'Multimedia and Web Engineering Lab',               1.50::numeric, 'lab'),
    ('CSE3112', 'Relational Database Management Systems Lab',       0.75::numeric, 'lab'),
    ('CSE3114', 'Java and Mobile Application Development Lab',      1.50::numeric, 'lab'),
    ('CSE3116', 'Software Development Project-II & Industrial Tour', 0.75::numeric, 'lab')
  ) as c(code, title, credit, ctype)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;

  -- --------------------------------------------------------------------------
  -- CSE 20 — Y3 S2 (Semester 6) intentionally left blank to add later.
  -- --------------------------------------------------------------------------

  -- --------------------------------------------------------------------------
  -- CSE 20 — Y4 S1 (Semester 7)
  -- --------------------------------------------------------------------------
  insert into classmate.archive_course_catalog
    (department_id, batch_number, semester_number, course_code, course_title, credit, course_type, is_optional)
  values
    (v_dept_id, 20, 7, 'CSE4101', 'Artificial Intelligence',                   3.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4102', 'Artificial Intelligence Lab',               1.50, 'lab',    false),
    (v_dept_id, 20, 7, 'CSE4103', 'Digital Signal Processing',                 3.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4104', 'Digital Signal Processing Lab',             0.75, 'lab',    false),
    (v_dept_id, 20, 7, 'CSE4105', 'VLSI Design',                               2.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4106', 'VLSI Design Lab',                           0.75, 'lab',    false),
    (v_dept_id, 20, 7, 'CSE4107', 'Engineering Statistics',                    2.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4109', 'Digital Image Processing',                  2.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4110', 'Digital Image Processing Lab',              0.75, 'lab',    false),
    (v_dept_id, 20, 7, 'CSE4111', 'Technology Entrepreneurship & Management',  2.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4113', 'IoT and Cloud Computing',                   2.00, 'theory', false),
    (v_dept_id, 20, 7, 'CSE4114', 'IoT and Cloud Computing Lab',               0.75, 'lab',    false)
  on conflict (department_id, batch_number, semester_number, course_code, course_title) do nothing;
end $$;

-- 3. Update department_archive_course_options to return exact batch courses
--    and keep optional courses with the same code (deduplicated by code + title)
create or replace function classmate.department_archive_course_options(
  target_batch uuid,
  target_semester_number smallint
)
returns jsonb
language plpgsql
stable security definer
set search_path to ''
as $$
declare
  v_dept uuid;
  v_batch_num smallint;
begin
  select department_id, batch_number
  into v_dept, v_batch_num
  from classmate.batches
  where id = target_batch and is_active;

  if v_dept is null or not classmate.can_access_archive_department(v_dept) then
    return '[]'::jsonb;
  end if;

  return coalesce((
    select jsonb_agg(to_jsonb(q) order by q.course_code, q.course_title)
    from (
      select distinct on (norm_code, norm_title)
        course_code,
        course_title,
        semester_course_id,
        is_optional
      from (
        -- Priority 1: Live course offerings registered for this batch + semester
        select
          1 as prio,
          upper(regexp_replace(coalesce(sc.code_override, c.course_code), '[^A-Za-z0-9]', '', 'g')) as norm_code,
          lower(trim(coalesce(sc.title_override, c.course_title))) as norm_title,
          upper(trim(coalesce(sc.code_override, c.course_code))) as course_code,
          trim(coalesce(sc.title_override, c.course_title)) as course_title,
          sc.id as semester_course_id,
          false as is_optional
        from classmate.semester_courses sc
        join classmate.semesters s on s.id = sc.semester_id
        join classmate.courses c on c.id = sc.course_id
        where s.batch_id = target_batch and s.semester_number = target_semester_number

        union all

        -- Priority 2: Exact batch-wise archive course catalog
        select
          2 as prio,
          upper(regexp_replace(acc.course_code, '[^A-Za-z0-9]', '', 'g')) as norm_code,
          lower(trim(acc.course_title)) as norm_title,
          upper(trim(acc.course_code)) as course_code,
          trim(acc.course_title) as course_title,
          null::uuid as semester_course_id,
          acc.is_optional
        from classmate.archive_course_catalog acc
        where acc.department_id = v_dept
          and acc.batch_number = v_batch_num
          and acc.semester_number = target_semester_number

        union all

        -- Priority 3: Previously uploaded archive file course labels for this batch + semester
        select
          3 as prio,
          upper(regexp_replace(fm.archive_course_code, '[^A-Za-z0-9]', '', 'g')) as norm_code,
          lower(trim(coalesce(fm.archive_course_title, fm.archive_course_code))) as norm_title,
          upper(trim(fm.archive_course_code)) as course_code,
          trim(coalesce(fm.archive_course_title, fm.archive_course_code)) as course_title,
          null::uuid as semester_course_id,
          false as is_optional
        from classmate.file_metadata fm
        where fm.batch_id = target_batch
          and fm.semester_number = target_semester_number
          and fm.archive_course_code is not null
          and fm.status = 'active'
      ) src
      where norm_code is not null and norm_code <> ''
      order by norm_code, norm_title, prio asc
    ) q
  ), '[]'::jsonb);
end;
$$;

revoke all on function classmate.department_archive_course_options(uuid, smallint) from public, anon;
grant execute on function classmate.department_archive_course_options(uuid, smallint) to authenticated;

notify pgrst, 'reload schema';

commit;
