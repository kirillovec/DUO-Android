-- 0011: qualify the membership pair column in the deletion RPC.
-- The RETURNS TABLE output variable is also named pair_id, so every reference
-- to the table column must be qualified to avoid PL/pgSQL ambiguity.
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
      on conflict on constraint duo_storage_cleanup_requested_user_id_pair_id_key do nothing;

      delete from public.duo_pairs p where p.id = current_pair;
      pair_id := current_pair;
      retained_for_partner := false;
      return next;
    else
      update public.duo_pairs p
      set created_by = remaining_user
      where p.id = current_pair;

      update public.duo_pair_members pm
      set role = 'owner'
      where pm.pair_id = current_pair and pm.user_id = remaining_user;

      update public.duo_messages m set sender_id = null
        where m.sender_id = target_user and m.pair_id = current_pair;
      update public.duo_memories m set created_by = null
        where m.created_by = target_user and m.pair_id = current_pair;
      update public.duo_tasks t set created_by = null
        where t.created_by = target_user and t.pair_id = current_pair;
      update public.duo_tasks t set assigned_to = null
        where t.assigned_to = target_user and t.pair_id = current_pair;
      update public.duo_events e set created_by = null
        where e.created_by = target_user and e.pair_id = current_pair;
      update public.duo_shopping_items s set created_by = null
        where s.created_by = target_user and s.pair_id = current_pair;
      update public.duo_expenses e set created_by = null
        where e.created_by = target_user and e.pair_id = current_pair;
      update public.duo_wishes w set created_by = null
        where w.created_by = target_user and w.pair_id = current_pair;
      update public.duo_moods m set user_id = null
        where m.user_id = target_user and m.pair_id = current_pair;
      update public.duo_answers a set user_id = null
        where a.user_id = target_user and a.pair_id = current_pair;
      delete from public.duo_invites i
        where i.pair_id = current_pair and i.created_by = target_user;
      delete from public.duo_pair_members pm
        where pm.pair_id = current_pair and pm.user_id = target_user;

      pair_id := current_pair;
      retained_for_partner := true;
      return next;
    end if;
  end loop;
end;
$$;

revoke all on function public.duo_prepare_account_deletion(uuid) from public, anon, authenticated;
grant execute on function public.duo_prepare_account_deletion(uuid) to service_role;
