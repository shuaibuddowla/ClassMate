-- Batch-scoped Admin read receipts & seen count/viewers audit fixes
-- Rules:
--   1. If an admin/owner has read_receipts_enabled = false -> invisible in ALL batches.
--   2. If an admin/owner has read_receipts_enabled = true  -> visible ONLY in their own home batch (p.batch_id = n.batch_id).
--   3. Seen count (notice_feed_details) and viewers list (notice_readers_page) share the exact same filter
--      so counts always match, and authors/owners never hit 403 opening viewers.

begin;

create or replace function classmate.is_visible_notice_reader(
  p_reader_id uuid,
  p_notice_batch_id uuid
)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select
    -- Never show readers who explicitly turned off read receipts
    not exists (
      select 1 from classmate.owner_preferences op
      where op.profile_id = p_reader_id
        and op.read_receipts_enabled = false
    )
    and
    -- Admins/owners only count inside their own home batch (never in other batches)
    not exists (
      select 1
      from classmate.profiles p
      where p.id = p_reader_id
        and p.role = 'admin'
        and p.batch_id is distinct from p_notice_batch_id
    );
$$;

create or replace function classmate.mark_notices_read(target_ids uuid[])
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_is_admin boolean := false;
  v_receipts_enabled boolean := true;
  v_home_batch uuid;
begin
  if not classmate.is_active() then
    raise exception 'Active account required' using errcode = '42501';
  end if;

  select (p.role = 'admin' or classmate.is_owner()), p.batch_id
  into v_is_admin, v_home_batch
  from classmate.profiles p
  where p.id = v_uid
  limit 1;

  if v_is_admin then
    select coalesce(op.read_receipts_enabled, true)
    into v_receipts_enabled
    from classmate.owner_preferences op
    where op.profile_id = v_uid;
    v_receipts_enabled := coalesce(v_receipts_enabled, true);

    if not v_receipts_enabled then
      return;
    end if;
  end if;

  insert into classmate.notice_reads(notice_id, profile_id)
  select n.id, v_uid
  from classmate.notices n
  where n.id = any(target_ids)
    and classmate.can_read_notice(n.id)
    and (not v_is_admin or v_home_batch = n.batch_id)
  on conflict do nothing;
end;
$$;

create or replace function classmate.notice_feed_details(target_ids uuid[])
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
with permitted as materialized (
  select n.id, n.batch_id, n.author_id, n.resource_id
  from classmate.notices n
  where n.id = any(target_ids[1:100])
    and (
      auth.uid() is null
      or classmate.is_owner()
      or n.author_id = auth.uid()
      or classmate.can_read_notice(n.id)
      or exists (select 1 from classmate.profiles p where p.id = auth.uid() and p.role = 'admin')
    )
), engagement as (
  select n.id notice_id,
    (select count(*) from classmate.notice_reactions r
      where r.notice_id = n.id and (r.liked or nullif(trim(r.reaction_emoji),'') is not null)) like_count,
    (select count(*) from classmate.notice_comments c
      where c.notice_id = n.id and c.deleted_at is null) comment_count,
    (coalesce(own.liked,false) or nullif(trim(own.reaction_emoji),'') is not null) is_liked,
    case
      when nullif(trim(own.reaction_emoji),'') is not null then own.reaction_emoji
      when coalesce(own.liked,false) then '❤️'
      else null
    end as my_reaction,
    coalesce((
      select jsonb_agg(jsonb_build_object('emoji', agg.emoji, 'count', agg.cnt) order by agg.cnt desc, agg.emoji asc)
      from (
        select coalesce(nullif(trim(r.reaction_emoji),''), '❤️') as emoji, count(*) as cnt
        from classmate.notice_reactions r
        where r.notice_id = n.id and (r.liked or nullif(trim(r.reaction_emoji),'') is not null)
        group by 1
      ) agg
    ), '[]'::jsonb) as reaction_summary,
    coalesce(own.pinned,false) is_pinned,
    own.reminder_at
  from permitted n
  left join classmate.notice_reactions own on own.notice_id = n.id and own.profile_id = (select auth.uid())
), authors as (
  select n.id notice_id,
    coalesce(nullif(trim(p.full_name),''),'ClassMate member') author_name,
    coalesce(
      nullif(trim(p.avatar_url), ''),
      case when left(coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture',''),8)='https://'
        then coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture') end
    ) as avatar_url
  from permitted n
  join classmate.profiles p on p.id = n.author_id
  left join auth.users u on u.id = p.id
), reads as (
  select n.id notice_id,
    (select count(*) from classmate.notice_reads r
      where r.notice_id = n.id
        and classmate.is_visible_notice_reader(r.profile_id, n.batch_id)
    ) read_count,
    exists(
      select 1 from classmate.notice_reads r
      where r.notice_id = n.id and r.profile_id = (select auth.uid())
    ) read_by_me
  from permitted n
), previews as (
  select n.id notice_id, r.profile_id,
    coalesce(nullif(trim(p.full_name),''),'ClassMate member') reader_name,
    coalesce(
      nullif(trim(p.avatar_url), ''),
      case when left(coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture',''),8)='https://'
        then coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture') end
    ) as avatar_url,
    r.read_at
  from permitted n
  cross join lateral (
    select profile_id, read_at
    from classmate.notice_reads r0
    where r0.notice_id = n.id
      and classmate.is_visible_notice_reader(r0.profile_id, n.batch_id)
    order by r0.read_at desc, r0.profile_id
    limit 4
  ) r
  join classmate.profiles p on p.id = r.profile_id
  left join auth.users u on u.id = p.id
), polls as (
  select p.notice_id, p.id as poll_id, p.question, p.is_multiple_choice, p.is_anonymous, p.expires_at,
    (p.expires_at is not null and p.expires_at < now()) as is_closed,
    (select count(distinct voter_id) from classmate.poll_votes pv where pv.poll_id = p.id) as total_voters,
    (select count(*) from classmate.poll_votes pv where pv.poll_id = p.id) as total_votes,
    (
      select jsonb_agg(
        jsonb_build_object(
          'id', opt.id,
          'option_text', opt.option_text,
          'position', opt.position,
          'votes_count', opt.votes_count,
          'is_my_vote', exists(
            select 1 from classmate.poll_votes pv
            where pv.poll_id = p.id and pv.option_id = opt.id and pv.voter_id = (select auth.uid())
          )
        ) order by opt.position asc
      )
      from classmate.poll_options opt
      where opt.poll_id = p.id
    ) as options
  from permitted n
  join classmate.polls p on p.notice_id = n.id
), attachments as (
  select a.notice_id, a.id, a.storage_key, a.file_name, a.mime_type, a.size_bytes, a.created_at,
    classmate.resolve_notice_attachment_url(a.storage_key) as url
  from permitted n
  join public.notice_attachments a on a.notice_id = n.id
  order by a.created_at asc
), resources as (
  select n.id as notice_id, f.id as resource_id, f.slug, f.title, f.file_type, f.size_bytes,
    f.mime_type, f.link_url,
    coalesce(sc.title_override, c.course_title) as course_title,
    coalesce(sc.code_override, c.course_code) as course_code
  from permitted n
  join classmate.file_metadata f on f.id = n.resource_id
  left join classmate.semester_courses sc on sc.id = f.semester_course_id
  left join classmate.courses c on c.id = sc.course_id
  where f.status = 'active'
)
select jsonb_build_object(
  'engagement', coalesce((select jsonb_agg(to_jsonb(e)) from engagement e), '[]'::jsonb),
  'authors', coalesce((select jsonb_agg(to_jsonb(a)) from authors a), '[]'::jsonb),
  'reads', coalesce((select jsonb_agg(to_jsonb(r)) from reads r), '[]'::jsonb),
  'previews', coalesce((select jsonb_agg(to_jsonb(p)) from previews p), '[]'::jsonb),
  'polls', coalesce((select jsonb_agg(to_jsonb(pl)) from polls pl), '[]'::jsonb),
  'attachments', coalesce((select jsonb_agg(to_jsonb(att)) from attachments att), '[]'::jsonb),
  'resources', coalesce((select jsonb_agg(to_jsonb(res)) from resources res), '[]'::jsonb)
);
$$;

create or replace function classmate.notice_readers_page(
  target_notice uuid,
  before_time timestamp with time zone default null,
  before_id uuid default null,
  page_size integer default 50
)
returns table(profile_id uuid, reader_name text, read_at timestamp with time zone, avatar_url text)
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_batch_id uuid;
  v_author_id uuid;
begin
  select n.batch_id, n.author_id
  into v_batch_id, v_author_id
  from classmate.notices n
  where n.id = target_notice;

  if v_batch_id is null then
    raise exception 'Notice not found' using errcode = 'P0002';
  end if;

  -- Align permission check with notice_feed_details so authors & admins never hit 403
  if not (
    classmate.is_owner()
    or v_author_id = auth.uid()
    or coalesce(classmate.can_read_notice(target_notice), false)
    or exists (select 1 from classmate.profiles p where p.id = auth.uid() and p.role = 'admin')
  ) then
    raise exception 'Notice access required' using errcode = '42501';
  end if;

  if (before_time is null) <> (before_id is null) then
    raise exception 'Both cursor values are required';
  end if;

  return query
  select r.profile_id,
    coalesce(nullif(trim(p.full_name),''),'ClassMate member'),
    r.read_at,
    coalesce(
      nullif(trim(p.avatar_url), ''),
      case when left(coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture',''),8)='https://'
        then coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture') end
    ) as avatar_url
  from classmate.notice_reads r
  join classmate.profiles p on p.id = r.profile_id
  left join auth.users u on u.id = p.id
  where r.notice_id = target_notice
    and classmate.is_visible_notice_reader(r.profile_id, v_batch_id)
    and (before_time is null or r.read_at < before_time or (r.read_at = before_time and r.profile_id > before_id))
  order by r.read_at desc, r.profile_id
  limit least(greatest(page_size, 1), 50);
end;
$$;

revoke all on function classmate.is_visible_notice_reader(uuid, uuid) from public, anon;
grant execute on function classmate.is_visible_notice_reader(uuid, uuid) to authenticated, service_role;

commit;
