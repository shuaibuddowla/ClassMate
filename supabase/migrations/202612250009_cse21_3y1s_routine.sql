-- Official CSE 3rd Year 1st Semester (CSE Batch 21 — Session 2023-2024)
-- Effective from: 26/09/2026
-- Idempotent: creates CSE Batch 21 if missing (academic_session = 24 -> displays 2023-2024),
-- activates Semester 5 (3rd Year, 1st Semester), matches existing teachers before inserting,
-- registers all 11 courses (16.75 credits total), and inserts all 18 verified weekly slots.

begin;

do $$
declare
  v_dept_id uuid;
  v_dept_offset smallint;
  v_batch_id uuid;
  v_sem_id uuid;
  v_sem_course_id uuid;
  v_course_id uuid;
  v_teacher_id uuid;

  v_teachers jsonb := '{}'::jsonb;
  t_rec record;
  c_rec record;
  s_rec record;
begin
  -- 1. Locate CSE department
  select id, coalesce(session_offset, 3) into v_dept_id, v_dept_offset
  from classmate.departments
  where lower(code) = 'cse'
  limit 1;

  if v_dept_id is null then
    raise exception 'CSE department not found.';
  end if;

  -- 2. Ensure CSE Batch 21 exists (academic_session = 21 + 3 = 24 -> 2023-2024)
  select id into v_batch_id
  from classmate.batches
  where department_id = v_dept_id
    and batch_number = 21
  limit 1;

  if v_batch_id is null then
    insert into classmate.batches (department_id, batch_number, academic_session, is_active)
    values (v_dept_id, 21, (21 + v_dept_offset)::smallint, true)
    returning id into v_batch_id;
  else
    update classmate.batches
    set is_active = true
    where id = v_batch_id;
  end if;

  -- 3. Ensure Semester 5 (3rd Year, 1st Semester) exists and is active for CSE Batch 21
  select id into v_sem_id
  from classmate.semesters
  where batch_id = v_batch_id
    and semester_number = 5
  limit 1;

  if v_sem_id is null then
    update classmate.semesters
    set status = 'completed'
    where batch_id = v_batch_id
      and status = 'active';

    insert into classmate.semesters (batch_id, semester_number, status, published_at)
    values (v_batch_id, 5, 'active', now())
    returning id into v_sem_id;
  else
    update classmate.semesters
    set status = 'completed'
    where batch_id = v_batch_id
      and status = 'active'
      and id <> v_sem_id;

    update classmate.semesters
    set status = 'active',
        published_at = coalesce(published_at, now())
    where id = v_sem_id;
  end if;

  -- 4. Match existing teachers in classmate.teacher_directory (or insert if missing)
  for t_rec in
    select * from (values
      ('MKN', 'Dr. Mostofa Kamal Nasir'),
      ('MSM', 'Shishir Mia'),
      ('MB',  'Dr. Mahbuba Begum'),
      ('MR',  'Md. Mahfuz Reza'),
      ('AR',  'Abdur Rakib')
    ) as t(short_code, full_name)
  loop
    select td.id into v_teacher_id
    from classmate.teacher_directory td
    where td.department_id = v_dept_id
      and (
        lower(trim(td.full_name)) = lower(trim(t_rec.full_name))
        or lower(regexp_replace(td.full_name, '[^a-zA-Z0-9]', '', 'g'))
           = lower(regexp_replace(t_rec.full_name, '[^a-zA-Z0-9]', '', 'g'))
      )
    limit 1;

    if v_teacher_id is null then
      insert into classmate.teacher_directory (department_id, full_name)
      values (v_dept_id, t_rec.full_name)
      returning id into v_teacher_id;
    end if;

    v_teachers := jsonb_set(v_teachers, array[t_rec.short_code], to_jsonb(v_teacher_id::text));
  end loop;

  -- 5. Upsert all 11 courses (16.75 credits total) & link to CSE 21 Semester 5
  for c_rec in
    select * from (values
      ('CSE3101', 'Operating System',                                    3.00::numeric, 'theory', 'MKN'),
      ('CSE3102', 'Operating System Lab',                                0.75::numeric, 'lab',    'MKN'),
      ('CSE3103', 'Computer Based Numerical Methods',                    2.00::numeric, 'theory', 'MB'),
      ('CSE3104', 'Computer Based Numerical Methods Lab',                0.75::numeric, 'lab',    'MB'),
      ('CSE3105', 'Software Engineering',                                3.00::numeric, 'theory', 'MSM'),
      ('CSE3106', 'Software Pattern Design Lab',                         0.75::numeric, 'lab',    'MSM'),
      ('CSE3107', 'Multimedia and Web Engineering',                      2.00::numeric, 'theory', 'AR'),
      ('CSE3108', 'Multimedia and Web Engineering Lab',                  1.50::numeric, 'lab',    'AR'),
      ('CSE3112', 'Relational Database Management Systems Lab',          0.75::numeric, 'lab',    'MR'),
      ('CSE3114', 'Java and Mobile Application Development Lab',         1.50::numeric, 'lab',    'MSM'),
      ('CSE3116', 'Software Development Project-II & Industrial Tour',   0.75::numeric, 'lab',    null)
    ) as c(code, title, credit, ctype, teacher_short)
  loop
    select id into v_course_id
    from classmate.courses
    where department_id = v_dept_id
      and upper(replace(replace(course_code, ' ', ''), '-', '')) = upper(c_rec.code)
    limit 1;

    if v_course_id is null then
      insert into classmate.courses (department_id, course_code, course_title, credit, course_type)
      values (v_dept_id, c_rec.code, c_rec.title, c_rec.credit, c_rec.ctype)
      returning id into v_course_id;
    end if;

    v_teacher_id := case
      when c_rec.teacher_short is not null then (v_teachers ->> c_rec.teacher_short)::uuid
      else null
    end;

    insert into classmate.semester_courses (
      semester_id, course_id, teacher_record_id,
      code_override, title_override, credit_override, type_override
    )
    values (
      v_sem_id, v_course_id, v_teacher_id,
      c_rec.code, c_rec.title, c_rec.credit, c_rec.ctype
    )
    on conflict (semester_id, course_id) do update
    set teacher_record_id = excluded.teacher_record_id,
        code_override     = excluded.code_override,
        title_override    = excluded.title_override,
        credit_override   = excluded.credit_override,
        type_override     = excluded.type_override
    returning id into v_sem_course_id;

    -- Clear any previous slots for this course in CSE 21 Semester 5 before re-inserting
    delete from classmate.routine_slots
    where semester_course_id = v_sem_course_id;
  end loop;

  -- 6. Insert all 18 verified routine slots (0=Sun, 1=Mon, 2=Tue, 3=Wed, 6=Sat)
  for s_rec in
    select * from (values
      -- Saturday (6)
      (6::smallint, '10:00'::time, '10:50'::time, 'CSE3105', '338',    'class'),
      (6::smallint, '11:00'::time, '12:50'::time, 'CSE3106', 'Lab-01', 'lab'),
      (6::smallint, '13:45'::time, '14:25'::time, 'CSE3107', '338',    'class'),
      (6::smallint, '14:30'::time, '15:55'::time, 'CSE3108', 'Lab-03', 'lab'),

      -- Sunday (0)
      (0::smallint, '09:00'::time, '09:50'::time, 'CSE3101', '339',    'class'),
      (0::smallint, '10:00'::time, '11:50'::time, 'CSE3102', 'Lab-02', 'lab'),
      (0::smallint, '12:00'::time, '12:50'::time, 'CSE3103', '339',    'class'),
      (0::smallint, '13:45'::time, '14:25'::time, 'CSE3107', '338',    'class'),
      (0::smallint, '14:30'::time, '15:55'::time, 'CSE3108', 'Lab-03', 'lab'),

      -- Monday (1)
      (1::smallint, '10:00'::time, '11:50'::time, 'CSE3112', 'Lab-01', 'lab'),
      (1::smallint, '12:00'::time, '12:50'::time, 'CSE3103', '338',    'class'),
      (1::smallint, '13:45'::time, '14:25'::time, 'CSE3105', '339',    'class'),

      -- Tuesday (2)
      (2::smallint, '09:00'::time, '09:50'::time, 'CSE3101', '340',    'class'),
      (2::smallint, '10:00'::time, '11:50'::time, 'CSE3104', 'Lab-01', 'lab'),
      (2::smallint, '13:45'::time, '15:10'::time, 'CSE3114', 'Lab-03', 'lab'),
      (2::smallint, '15:15'::time, '15:55'::time, 'CSE3105', '338',    'class'),

      -- Wednesday (3)
      (3::smallint, '09:00'::time, '09:50'::time, 'CSE3101', '338',    'class'),
      (3::smallint, '10:00'::time, '11:50'::time, 'CSE3114', 'Lab-01', 'lab')
    ) as s(dow, st, et, code, room, rtype)
  loop
    select sc.id into v_sem_course_id
    from classmate.semester_courses sc
    join classmate.courses c on c.id = sc.course_id
    where sc.semester_id = v_sem_id
      and upper(coalesce(sc.code_override, c.course_code)) = upper(s_rec.code)
    limit 1;

    if v_sem_course_id is null then
      raise exception 'Could not locate semester_course for %', s_rec.code;
    end if;

    insert into classmate.routine_slots (semester_course_id, day_of_week, start_time, end_time, room, type)
    values (v_sem_course_id, s_rec.dow, s_rec.st, s_rec.et, s_rec.room, s_rec.rtype);
  end loop;
end $$;

commit;
