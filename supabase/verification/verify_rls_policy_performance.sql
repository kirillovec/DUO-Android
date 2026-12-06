-- Read-only assertions for migration 20261206160625.
-- Run with a privileged SQL role after applying the migration.

do $$
declare
  missing_indexes integer;
  duplicate_policies integer;
  unsafe_auth_calls integer;
begin
  if exists (
    select 1 from pg_policies
    where schemaname = 'public'
      and tablename in ('duo_events','duo_shopping_items','duo_tasks','duo_wishes')
      and policyname in (
        'members add events','members update events','members delete events',
        'members add shopping','members update shopping','members delete shopping',
        'members add tasks','members update tasks','members delete tasks',
        'members add wishes','members update wishes','members delete wishes'
      )
  ) then
    raise exception 'duplicate legacy shared-content policies remain';
  end if;

  if exists (
    select 1 from pg_policies
    where schemaname = 'public'
      and (
        (tablename = 'duo_answers' and policyname = 'users manage own answers')
        or (tablename = 'duo_moods' and policyname = 'users manage own moods')
        or (tablename = 'duo_expenses' and policyname = 'members manage expenses')
      )
  ) then
    raise exception 'broad ALL policy remains where table grants are narrower';
  end if;

  if not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_answers' and policyname='members read answers' and cmd='SELECT')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_answers' and policyname='users add own answers' and cmd='INSERT')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_answers' and policyname='users update own answers' and cmd='UPDATE')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_moods' and policyname='members read moods' and cmd='SELECT')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_moods' and policyname='users add own moods' and cmd='INSERT')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_expenses' and policyname='members read expenses' and cmd='SELECT')
     or not exists (select 1 from pg_policies where schemaname='public' and tablename='duo_expenses' and policyname='members add expenses' and cmd='INSERT') then
    raise exception 'shared-read / owner-write policy set is incomplete';
  end if;

  select count(*) into missing_indexes
  from (values
    ('public','duo_answers_user_id_idx'),('public','duo_events_created_by_idx'),
    ('public','duo_expenses_created_by_idx'),('public','duo_invites_created_by_idx'),
    ('public','duo_invites_pair_id_idx'),('public','duo_memories_created_by_idx'),
    ('public','duo_messages_sender_id_idx'),('public','duo_moods_pair_id_idx'),
    ('public','duo_moods_user_id_idx'),('public','duo_pairs_created_by_idx'),
    ('public','duo_shopping_items_created_by_idx'),('public','duo_shopping_items_pair_id_idx'),
    ('public','duo_tasks_assigned_to_idx'),('public','duo_tasks_created_by_idx'),
    ('public','duo_wishes_created_by_idx'),('public','duo_wishes_pair_id_idx')
  ) expected(schema_name,index_name)
  where not exists (
    select 1 from pg_indexes i
    where i.schemaname = expected.schema_name and i.indexname = expected.index_name
  );

  if missing_indexes <> 0 then
    raise exception '% expected foreign-key indexes are missing', missing_indexes;
  end if;

  select count(*) into duplicate_policies
  from (
    select schemaname, tablename, roles, cmd
    from pg_policies
    where schemaname='public'
      and tablename in ('duo_answers','duo_events','duo_expenses','duo_moods','duo_shopping_items','duo_tasks','duo_wishes')
      and permissive='PERMISSIVE'
    group by schemaname, tablename, roles, cmd
    having count(*) > 1
  ) duplicated;

  if duplicate_policies <> 0 then
    raise exception '% multiple-permissive policy groups remain in the reviewed tables', duplicate_policies;
  end if;
end;
$$;
