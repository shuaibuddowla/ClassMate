-- Owner-only RPCs to list, add, and revoke ClassMate Admins (app_owners)
-- Verified against live schemas of classmate.app_owners, classmate.profiles, and classmate.audit_log.

begin;

-- Allow multiple active admins (drop legacy single-owner unique index)
drop index if exists classmate.one_active_owner;

create or replace function classmate.list_app_owners()
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
begin
  if not classmate.is_owner() then
    raise exception 'Owner permission required' using errcode = '42501';
  end if;

  return coalesce((
    select jsonb_agg(
      jsonb_build_object(
        'email', o.email,
        'active', o.active,
        'full_name', coalesce(p.full_name, ''),
        'student_id', coalesce(p.student_id, ''),
        'role', coalesce(p.role::text, ''),
        'is_self', (lower(o.email) = lower(coalesce((select u.email from auth.users u where u.id = auth.uid()), '')))
      )
      order by o.active desc, o.email asc
    )
    from classmate.app_owners o
    left join classmate.profiles p on lower(p.email) = lower(o.email)
  ), '[]'::jsonb);
end;
$$;

create or replace function classmate.set_app_owner(
  target_email text,
  make_active boolean default true
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_email text := lower(trim(coalesce(target_email, '')));
  v_caller_email text;
  v_target_profile_id uuid;
begin
  if not classmate.is_owner() then
    raise exception 'Owner permission required' using errcode = '42501';
  end if;

  if v_email = '' or position('@' in v_email) = 0 then
    raise exception 'Please enter a valid email address' using errcode = '22023';
  end if;

  select lower(email) into v_caller_email from auth.users where id = auth.uid();

  -- Prevent accidental self-lockout
  if not coalesce(make_active, true) and v_email = v_caller_email then
    raise exception 'You cannot remove your own admin access' using errcode = '22023';
  end if;

  -- Keep primary admin permanently protected
  if not coalesce(make_active, true) and v_email = 'ce25045@mbstu.ac.bd' then
    raise exception 'Primary admin cannot be removed' using errcode = '42501';
  end if;

  insert into classmate.app_owners (email, active)
  values (v_email, coalesce(make_active, true))
  on conflict (email) do update set active = excluded.active;

  -- Lookup existing profile (nullable uuid for audit_log.target_id)
  select id into v_target_profile_id
  from classmate.profiles
  where lower(email) = v_email
  limit 1;

  -- Sync profile role if user already has a profile row
  -- Clear is_cr/cr_batch_id when promoting to admin to satisfy profiles_check1
  if v_target_profile_id is not null then
    if coalesce(make_active, true) then
      update classmate.profiles
      set role = 'admin',
          is_cr = false,
          cr_batch_id = null
      where id = v_target_profile_id and (role <> 'admin' or is_cr);
    else
      update classmate.profiles
      set role = 'student'
      where id = v_target_profile_id and role = 'admin';
    end if;
  end if;

  -- Matches exact live classmate.audit_log columns: (actor_id, action, target_id uuid, details jsonb)
  insert into classmate.audit_log (actor_id, action, target_id, details)
  values (
    auth.uid(),
    case when coalesce(make_active, true) then 'grant_admin' else 'revoke_admin' end,
    v_target_profile_id,
    jsonb_build_object('email', v_email, 'active', coalesce(make_active, true))
  );

  return jsonb_build_object('email', v_email, 'active', coalesce(make_active, true));
end;
$$;

revoke all on function classmate.list_app_owners() from public, anon;
revoke all on function classmate.set_app_owner(text, boolean) from public, anon;
grant execute on function classmate.list_app_owners() to authenticated, service_role;
grant execute on function classmate.set_app_owner(text, boolean) to authenticated, service_role;

commit;
