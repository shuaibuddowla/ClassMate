-- Additive migration: add updated_at + deleted_at to classmate.notices
-- Enables true Telegram-style SQLite delta sync (new, edited, AI-enriched, and soft-deleted notices)

begin;

alter table classmate.notices
  add column if not exists updated_at timestamptz not null default now(),
  add column if not exists deleted_at timestamptz;

-- Backfill updated_at from published_at for existing rows
update classmate.notices
set updated_at = coalesce(published_at, now())
where updated_at > published_at + interval '1 second';

create or replace function classmate.set_notice_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists notices_set_updated_at on classmate.notices;
create trigger notices_set_updated_at
  before update on classmate.notices
  for each row execute function classmate.set_notice_updated_at();

create index if not exists notices_batch_updated_idx
  on classmate.notices(batch_id, updated_at desc);

commit;
