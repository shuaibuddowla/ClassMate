-- Official CSE 4th Year 1st Semester (CSE Batch 20 — Session 2022-2023)
-- Effective from: 26/09/2026
-- Idempotent: safe to run once or re-run; matches existing teacher_directory records before inserting.

begin;

do $$
declare
  v_dept_id uuid;
  v_batch_id uuid;
  v_sem_id uuid;
  v_sem_course_id uuid;
  v_course_id uuid;
  v_teacher_id uuid;
  v_code text;

  -- Map teacher short code -> UUID in classmate.teacher_directory
  v_teachers jsonb := '{}'::jsonb;
  t_rec record;
  c_rec record;
  s_rec record;
begin
  -- 1. Locate CSE department & existing CSE Batch 20
  select id into v_dept_id
  from classmate.departments
  where lower(code) = 'cse'
  limit 1;

  if v_dept_id is null then
    raise exception 'CSE department not found.';
  end if;

  select id into v_batch_id
  from classmate.batches
  where department_id = v_dept_id
    and batch_number = 20
  limit 1;

  if v_batch_id is null then
    raise exception 'CSE Batch 20 not found in classmate.batches.';
  end if;

  -- 2. Ensure Semester 7 (4th Year, 1st Semester) exists and is active for CSE Batch 20
  select id into v_sem_id
  from classmate.semesters
  where batch_id = v_batch_id
    and semester_number = 7
  limit 1;

  if v_sem_id is null then
    update classmate.semesters
    set status = 'completed'
    where batch_id = v_batch_id
      and status = 'active';

    insert into classmate.semesters (batch_id, semester_number, status, published_at)
    values (v_batch_id, 7, 'active', now())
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

  -- 3. Match existing teachers in classmate.teacher_directory (or insert if missing)
  for t_rec in
    select * from (values
      ('MHT', 'Dr. Mehedi Hasan Talukder'),
      ('MMR', 'Dr. Mohammad Motiur Rahman'),
      ('MKN', 'Dr. Mostofa Kamal Nasir'),
      ('MSH', 'Md. Sazzad Hossain'),
      ('MB',  'Dr. Mahbuba Begum'),
      ('MHR', 'Muhammad Hadifur Rahman'),
      ('DH',  'A.S.M. Delowar Hossain'),
      ('MSM', 'Shishir Mia')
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

  -- 4. Upsert all 12 courses (20.50 credits total) & link to CSE 20 Semester 7
  for c_rec in
    select * from (values
      ('CSE4101', 'Artificial Intelligence',                  3.00::numeric, 'theory', 'MSH'),
      ('CSE4102', 'Artificial Intelligence Lab',              1.50::numeric, 'lab',    'MHT'),
      ('CSE4103', 'Digital Signal Processing',                3.00::numeric, 'theory', 'MB'),
      ('CSE4104', 'Digital Signal Processing Lab',            0.75::numeric, 'lab',    'MB'),
      ('CSE4105', 'VLSI Design',                              2.00::numeric, 'theory', 'MHR'),
      ('CSE4106', 'VLSI Design Lab',                          0.75::numeric, 'lab',    'MHR'),
      ('CSE4107', 'Engineering Statistics',                   2.00::numeric, 'theory', 'MSM'),
      ('CSE4109', 'Digital Image Processing',                 2.00::numeric, 'theory', 'MMR'),
      ('CSE4110', 'Digital Image Processing Lab',             0.75::numeric, 'lab',    'MMR'),
      ('CSE4111', 'Technology Entrepreneurship & Management', 2.00::numeric, 'theory', 'DH'),
      ('CSE4113', 'IoT and Cloud Computing',                  2.00::numeric, 'theory', 'MKN'),
      ('CSE4114', 'IoT and Cloud Computing Lab',              0.75::numeric, 'lab',    'MKN')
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

    v_teacher_id := (v_teachers ->> c_rec.teacher_short)::uuid;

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

    -- Clear any previous slots for this course in CSE 20 Semester 7 before re-inserting
    delete from classmate.routine_slots
    where semester_course_id = v_sem_course_id;
  end loop;

  -- 5. Insert all 21 verified routine slots (0=Sun, 1=Mon, 2=Tue, 3=Wed, 6=Sat)
  for s_rec in
    select * from (values
      -- Saturday (6)
      (6::smallint, '11:00'::time, '11:50'::time, 'CSE4109', '339',    'class'),
      (6::smallint, '12:00'::time, '12:50'::time, 'CSE4103', '339',    'class'),
      (6::smallint, '13:45'::time, '15:10'::time, 'CSE4104', 'Lab-01', 'lab'),

      -- Sunday (0)
      (0::smallint, '10:00'::time, '11:50'::time, 'CSE4111', '341',    'class'),
      (0::smallint, '12:00'::time, '12:50'::time, 'CSE4101', '338',    'class'),
      (0::smallint, '13:45'::time, '14:25'::time, 'CSE4103', '339',    'class'),
      (0::smallint, '14:30'::time, '15:55'::time, 'CSE4110', 'Lab 01', 'lab'),

      -- Monday (1)
      (1::smallint, '09:00'::time, '09:50'::time, 'CSE4113', '339',    'class'),
      (1::smallint, '10:00'::time, '11:50'::time, 'CSE4114', 'Lab-02', 'lab'),
      (1::smallint, '12:00'::time, '12:50'::time, 'CSE4101', '340',    'class'),
      (1::smallint, '13:45'::time, '14:25'::time, 'CSE4105', '340',    'class'),
      (1::smallint, '14:30'::time, '15:10'::time, 'CSE4107', '340',    'class'),
      (1::smallint, '15:15'::time, '15:55'::time, 'CSE4109', '340',    'class'),

      -- Tuesday (2)
      (2::smallint, '09:00'::time, '10:50'::time, 'CSE4102', 'Lab-02', 'lab'),
      (2::smallint, '11:00'::time, '11:50'::time, 'CSE4101', '341',    'class'),
      (2::smallint, '12:00'::time, '12:50'::time, 'CSE4103', '341',    'class'),
      (2::smallint, '13:45'::time, '14:25'::time, 'CSE4105', '339',    'class'),
      (2::smallint, '14:30'::time, '15:55'::time, 'CSE4106', 'Lab 02', 'lab'),

      -- Wednesday (3)
      (3::smallint, '10:00'::time, '10:50'::time, 'CSE4113', '339',    'class'),
      (3::smallint, '11:00'::time, '12:50'::time, 'CSE4102', 'Lab-02', 'lab'),
      (3::smallint, '14:30'::time, '15:10'::time, 'CSE4107', '338',    'class')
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
