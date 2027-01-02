-- Targeted notification sent ONLY to the newly promoted Admin when granted access via set_app_owner.

begin;

-- 1. Allow 'admin_promoted' without requiring batch_id / department_id
alter table classmate.notification_outbox drop constraint if exists notification_scope_required;
alter table classmate.notification_outbox add constraint notification_scope_required check (
  (kind = any (array['app_update'::text, 'blood_request'::text, 'chat_message'::text, 'admin_promoted'::text]))
  or ((batch_id is not null) and (department_id is not null))
);

-- 2. Strict recipient-only job context for admin_promoted notifications
create or replace function classmate.admin_promotion_notification_job_context(
  target_event uuid,
  target_hash text,
  target_lease uuid
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  e classmate.notification_outbox%rowtype;
  j classmate.notification_jobs%rowtype;
begin
  select * into e from classmate.notification_outbox where id = target_event;
  if not found or e.kind <> 'admin_promoted' then
    return null;
  end if;

  select * into j from classmate.notification_jobs
  where event_id = target_event
    and token_hash = target_hash
    and lease_id = target_lease
    and state = 'leased'
    and lease_until > now();
  if not found or not classmate.notification_device_allowed(target_event, j.profile_id, target_hash) then
    return null;
  end if;

  -- Strict security guard: NEVER deliver to anyone other than the promoted user
  if e.recipient_profile_id is null or e.recipient_profile_id <> j.profile_id then
    return null;
  end if;

  return jsonb_build_object(
    'fcm_token', (select fcm_token from classmate.device_tokens where token_hash = target_hash and profile_id = j.profile_id),
    'batch_id', coalesce((select batch_id from classmate.profiles where id = j.profile_id)::text, ''),
    'recipient_id', j.profile_id,
    'kind', e.kind,
    'record_id', e.record_id::text,
    'title', 'You are now a ClassMate Admin',
    'body', 'You are now an Admin of the ClassMate ecosystem.',
    'failures', j.failures
  );
end;
$$;

-- 3. Hook admin_promotion_notification_job_context into web_notification_job_context
create or replace function classmate.web_notification_job_context(
  target_event uuid,
  target_hash text,
  target_lease uuid
)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  content jsonb;
  platform text;
  browser_origin text;
begin
  content := classmate.notification_job_context(target_event, target_hash, target_lease);
  if content is null then
    content := classmate.student_ban_notification_job_context(target_event, target_hash, target_lease);
  end if;
  if content is null then
    content := classmate.admin_promotion_notification_job_context(target_event, target_hash, target_lease);
  end if;
  if content is null then
    return null;
  end if;
  select client_platform, web_origin into platform, browser_origin
  from classmate.device_tokens
  where token_hash = target_hash;
  if platform = 'web' and not exists (
    select 1 from classmate.web_push_origins where origin = browser_origin
  ) then
    return null;
  end if;
  return content || jsonb_build_object('client_platform', coalesce(platform, 'android'));
end;
$$;

-- 4. Update set_app_owner to enqueue a targeted notification ONLY when promoting a user to active admin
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
  v_was_active boolean := false;
  v_make_active boolean := coalesce(make_active, true);
begin
  if not classmate.is_owner() then
    raise exception 'Owner permission required' using errcode = '42501';
  end if;

  if v_email = '' or position('@' in v_email) = 0 then
    raise exception 'Please enter a valid email address' using errcode = '22023';
  end if;

  select lower(email) into v_caller_email from auth.users where id = auth.uid();

  -- Prevent accidental self-lockout
  if not v_make_active and v_email = v_caller_email then
    raise exception 'You cannot remove your own admin access' using errcode = '22023';
  end if;

  -- Keep primary admin permanently protected
  if not v_make_active and v_email = 'ce25045@mbstu.ac.bd' then
    raise exception 'Primary admin cannot be removed' using errcode = '42501';
  end if;

  select active into v_was_active
  from classmate.app_owners
  where lower(email) = v_email
  limit 1;

  insert into classmate.app_owners (email, active)
  values (v_email, v_make_active)
  on conflict (email) do update set active = excluded.active;

  -- Lookup existing profile (nullable uuid for audit_log.target_id)
  select id into v_target_profile_id
  from classmate.profiles
  where lower(email) = v_email
  limit 1;

  -- Sync profile role if user already has a profile row
  -- Clear is_cr/cr_batch_id when promoting to admin to satisfy profiles_check1
  if v_target_profile_id is not null then
    if v_make_active then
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

  -- Enqueue targeted notification ONLY to the newly promoted user (never to anyone else)
  if v_make_active and v_target_profile_id is not null and not coalesce(v_was_active, false) then
    insert into classmate.notification_outbox (kind, record_id, recipient_profile_id, routing_label)
    values ('admin_promoted', gen_random_uuid(), v_target_profile_id, 'admin_promoted');
  end if;

  insert into classmate.audit_log (actor_id, action, target_id, details)
  values (
    auth.uid(),
    case when v_make_active then 'grant_admin' else 'revoke_admin' end,
    v_target_profile_id,
    jsonb_build_object('email', v_email, 'active', v_make_active)
  );

  return jsonb_build_object('email', v_email, 'active', v_make_active);
end;
$$;

revoke all on function classmate.admin_promotion_notification_job_context(uuid, text, uuid) from public, anon, authenticated;
grant execute on function classmate.admin_promotion_notification_job_context(uuid, text, uuid) to service_role;

commit;
