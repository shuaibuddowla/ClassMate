-- Allow viewing active admin profiles belonging to the same batch in Batchmates.

begin;

create or replace function classmate.batch_directory_member(target_batch uuid, target_profile uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists(
    select 1
    from classmate.profiles p
    join classmate.batches b on b.id = target_batch and b.is_active
    where p.id = target_profile
      and p.verification_status = 'active'
      and p.role in ('student', 'admin')
      and p.batch_id = b.id
      and p.department_id = b.department_id
  );
$$;

commit;
