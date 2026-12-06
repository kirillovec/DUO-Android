-- 0010: make account deletion safe under retries and concurrent partner deletion.
-- A pending cleanup row bridges the database transaction and Storage API: the
-- pair can be deleted atomically while Storage cleanup remains retryable.

-- Author anonymization is the only permitted creator change. Client roles do
-- not have UPDATE privilege on created_by (migration 0008).
create or replace function public.duo_prevent_creator_change()
returns trigger
language plpgsql
set search_path = public, pg_temp
as $$
begin
  if new.created_by is distinct from old.created_by
     and new.created_by is not null then
    raise exception 'created_by is immutable except for privacy anonymization';
  end if;
  return new;
end;
$$;

create table if not exists public.duo_storage_cleanup (
  id bigint generated always as identity primary key,
  requested_user_id uuid not null,
  pair_id uuid not null,
  created_at timestamptz not null default now(),
  unique (requested_user_id, pair_id)
);
create index if not exists duo_storage_cleanup_user_idx
  on public.duo_storage_cleanup(requested_user_id);
alter table public.duo_storage_cleanup enable row level security;
revoke all on public.duo_storage_cleanup from public, anon, authenticated;
grant all on public.duo_storage_cleanup to service_role;

create or replace function public.duo_prepare_account_deletion(target_user uuid)
returns table(pair_id uuid, retained_for_partner boolean)
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  current_pair uuid;
  remaining_user uuid;
begin
  if target_user is null then
    raise exception 'target user is required';
  end if;

  -- Lock the parent pair row so simultaneous deletion requests for both
  -- participants serialize and exactly one request performs final cleanup.
  for current_pair in
    select p.id
    from public.duo_pairs p
    join public.duo_pair_members m on m.pair_id = p.id
    where m.user_id = target_user
    order by p.id
    for update of p
  loop
    select m.user_id into remaining_user
    from public.duo_pair_members m
    where m.pair_id = current_pair and m.user_id <> target_user
    order by m.joined_at asc
    limit 1;

    if remaining_user is null then
      insert into public.duo_storage_cleanup(requested_user_id, pair_id)
      values (target_user, current_pair)
      on conflict (requested_user_id, pair_id) do nothing;

      delete from public.duo_pairs p where p.id = current_pair;
      pair_id := current_pair;
      retained_for_partner := false;
      return next;
    else
      update public.duo_pairs
      set created_by = remaining_user
      where id = current_pair;

      update public.duo_pair_members
      set role = 'owner'
      where pair_id = current_pair and user_id = remaining_user;

      update public.duo_messages set sender_id = null
        where duo_messages.sender_id = target_user and duo_messages.pair_id = current_pair;
      update public.duo_memories set created_by = null
        where duo_memories.created_by = target_user and duo_memories.pair_id = current_pair;
      update public.duo_tasks set created_by = null
        where duo_tasks.created_by = target_user and duo_tasks.pair_id = current_pair;
      update public.duo_tasks set assigned_to = null
        where duo_tasks.assigned_to = target_user and duo_tasks.pair_id = current_pair;
      update public.duo_events set created_by = null
        where duo_events.created_by = target_user and duo_events.pair_id = current_pair;
      update public.duo_shopping_items set created_by = null
        where duo_shopping_items.created_by = target_user and duo_shopping_items.pair_id = current_pair;
      update public.duo_expenses set created_by = null
        where duo_expenses.created_by = target_user and duo_expenses.pair_id = current_pair;
      update public.duo_wishes set created_by = null
        where duo_wishes.created_by = target_user and duo_wishes.pair_id = current_pair;
      update public.duo_moods set user_id = null
        where duo_moods.user_id = target_user and duo_moods.pair_id = current_pair;
      update public.duo_answers set user_id = null
        where duo_answers.user_id = target_user and duo_answers.pair_id = current_pair;
      delete from public.duo_invites i
        where i.pair_id = current_pair and i.created_by = target_user;
      delete from public.duo_pair_members m
        where m.pair_id = current_pair and m.user_id = target_user;

      pair_id := current_pair;
      retained_for_partner := true;
      return next;
    end if;
  end loop;
end;
$$;

revoke all on function public.duo_prepare_account_deletion(uuid) from public, anon, authenticated;
grant execute on function public.duo_prepare_account_deletion(uuid) to service_role;
