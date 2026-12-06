-- 0009: privacy-preserving account deletion.
-- If one partner leaves, retain shared content for the remaining partner and
-- anonymize the departing member's authorship. If the last member leaves,
-- deleting the pair cascades all shared rows. Shared Storage objects are retained while a partner remains; the final pair's
-- Storage folder is removed by the delete-account Edge Function.

alter table public.duo_messages alter column sender_id drop not null;
alter table public.duo_messages drop constraint if exists duo_messages_sender_id_fkey;
alter table public.duo_messages add constraint duo_messages_sender_id_fkey
  foreign key (sender_id) references auth.users(id) on delete set null;

alter table public.duo_memories alter column created_by drop not null;
alter table public.duo_memories drop constraint if exists duo_memories_created_by_fkey;
alter table public.duo_memories add constraint duo_memories_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_tasks alter column created_by drop not null;
alter table public.duo_tasks drop constraint if exists duo_tasks_created_by_fkey;
alter table public.duo_tasks add constraint duo_tasks_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_events alter column created_by drop not null;
alter table public.duo_events drop constraint if exists duo_events_created_by_fkey;
alter table public.duo_events add constraint duo_events_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_shopping_items alter column created_by drop not null;
alter table public.duo_shopping_items drop constraint if exists duo_shopping_items_created_by_fkey;
alter table public.duo_shopping_items add constraint duo_shopping_items_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_expenses alter column created_by drop not null;
alter table public.duo_expenses drop constraint if exists duo_expenses_created_by_fkey;
alter table public.duo_expenses add constraint duo_expenses_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_wishes alter column created_by drop not null;
alter table public.duo_wishes drop constraint if exists duo_wishes_created_by_fkey;
alter table public.duo_wishes add constraint duo_wishes_created_by_fkey
  foreign key (created_by) references auth.users(id) on delete set null;

alter table public.duo_moods alter column user_id drop not null;
alter table public.duo_moods drop constraint if exists duo_moods_user_id_fkey;
alter table public.duo_moods add constraint duo_moods_user_id_fkey
  foreign key (user_id) references auth.users(id) on delete set null;

alter table public.duo_answers alter column user_id drop not null;
alter table public.duo_answers drop constraint if exists duo_answers_user_id_fkey;
alter table public.duo_answers add constraint duo_answers_user_id_fkey
  foreign key (user_id) references auth.users(id) on delete set null;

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
  if target_user is null then raise exception 'target user is required'; end if;
  -- EXECUTE is revoked from PUBLIC, anon and authenticated below; only
  -- service_role can invoke this security-definer preparation RPC.

  for current_pair in
    select m.pair_id from public.duo_pair_members m where m.user_id = target_user
  loop
    select m.user_id into remaining_user
      from public.duo_pair_members m
      where m.pair_id = current_pair and m.user_id <> target_user
      order by m.joined_at asc
      limit 1;

    if remaining_user is null then
      delete from public.duo_pairs p where p.id = current_pair;
      pair_id := current_pair;
      retained_for_partner := false;
      return next;
    else
      -- Transfer pair ownership but do not attribute the departing member's
      -- authored content to the remaining person.
      update public.duo_pairs set created_by = remaining_user where id = current_pair;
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
