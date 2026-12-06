-- Keep privileged database code outside PostgREST's exposed public schema.
-- Public RPC signatures remain stable, but become SECURITY INVOKER wrappers.
-- The private implementations are SECURITY DEFINER with fixed search_path and
-- explicit auth.uid() checks.

create schema if not exists private;
revoke all on schema private from public, anon;
grant usage on schema private to authenticated, service_role;

create or replace function private.duo_is_member(target_pair uuid)
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select exists (
    select 1
    from public.duo_pair_members m
    where m.pair_id = target_pair
      and m.user_id = (select auth.uid())
  );
$$;
revoke all on function private.duo_is_member(uuid) from public, anon, authenticated;
grant execute on function private.duo_is_member(uuid) to authenticated, service_role;

create or replace function public.duo_is_member(target_pair uuid)
returns boolean
language sql
stable
security invoker
set search_path = public, pg_temp
as $$
  select private.duo_is_member(target_pair);
$$;
revoke all on function public.duo_is_member(uuid) from public, anon, authenticated;
grant execute on function public.duo_is_member(uuid) to authenticated, service_role;

create or replace function private.duo_create_pair_invite()
returns table(pair_id uuid, invite_code text, expires_at timestamptz)
language plpgsql
security definer
set search_path = public, extensions, pg_temp
as $$
declare
  v_user_id uuid := auth.uid();
  v_pair uuid;
  v_code text;
  v_exp timestamptz;
begin
  if v_user_id is null then
    raise exception 'authentication required';
  end if;

  select m.pair_id into v_pair
  from public.duo_pair_members m
  where m.user_id = v_user_id;

  if v_pair is null then
    insert into public.duo_pairs(created_by)
    values (v_user_id)
    returning id into v_pair;

    insert into public.duo_pair_members(pair_id, user_id, role)
    values (v_pair, v_user_id, 'owner');
  end if;

  if (
    select count(*)
    from public.duo_pair_members m
    where m.pair_id = v_pair
  ) >= 2 then
    raise exception 'pair is full';
  end if;

  v_code := upper(encode(gen_random_bytes(5), 'hex'));
  v_exp := now() + interval '24 hours';

  insert into public.duo_invites(pair_id, code_hash, created_by, expires_at)
  values (
    v_pair,
    encode(extensions.digest(v_code, 'sha256'), 'hex'),
    v_user_id,
    v_exp
  );

  return query select v_pair, v_code, v_exp;
end;
$$;
revoke all on function private.duo_create_pair_invite() from public, anon, authenticated;
grant execute on function private.duo_create_pair_invite() to authenticated, service_role;

create or replace function public.duo_create_pair_invite()
returns table(pair_id uuid, invite_code text, expires_at timestamptz)
language sql
security invoker
set search_path = public, pg_temp
as $$
  select * from private.duo_create_pair_invite();
$$;
revoke all on function public.duo_create_pair_invite() from public, anon, authenticated;
grant execute on function public.duo_create_pair_invite() to authenticated, service_role;

create or replace function private.duo_accept_pair_invite(input_code text)
returns uuid
language plpgsql
security definer
set search_path = public, extensions, pg_temp
as $$
declare
  v_user_id uuid := auth.uid();
  v_inv public.duo_invites%rowtype;
  v_pair_count integer;
  v_locked_pair uuid;
begin
  if v_user_id is null then
    raise exception 'authentication required';
  end if;

  if input_code is null or input_code !~ '^[A-F0-9]{10}$' then
    raise exception 'invalid invite code';
  end if;

  if exists (
    select 1
    from public.duo_pair_members
    where user_id = v_user_id
  ) then
    raise exception 'user already belongs to a pair';
  end if;

  select * into v_inv
  from public.duo_invites
  where code_hash = encode(extensions.digest(upper(input_code), 'sha256'), 'hex')
    and used_at is null
    and expires_at > now()
  for update;

  if not found then
    raise exception 'invite is invalid or expired';
  end if;

  -- Serialize all acceptances for this pair on the parent row.
  select id into v_locked_pair
  from public.duo_pairs
  where id = v_inv.pair_id
  for update;

  if not found then
    raise exception 'pair no longer exists';
  end if;

  select count(*) into v_pair_count
  from public.duo_pair_members
  where pair_id = v_inv.pair_id;

  if v_pair_count >= 2 then
    raise exception 'pair is full';
  end if;

  insert into public.duo_pair_members(pair_id, user_id, role)
  values (v_inv.pair_id, v_user_id, 'member');

  update public.duo_invites
  set used_at = now()
  where id = v_inv.id;

  return v_inv.pair_id;
end;
$$;
revoke all on function private.duo_accept_pair_invite(text) from public, anon, authenticated;
grant execute on function private.duo_accept_pair_invite(text) to authenticated, service_role;

create or replace function public.duo_accept_pair_invite(input_code text)
returns uuid
language sql
security invoker
set search_path = public, pg_temp
as $$
  select private.duo_accept_pair_invite(input_code);
$$;
revoke all on function public.duo_accept_pair_invite(text) from public, anon, authenticated;
grant execute on function public.duo_accept_pair_invite(text) to authenticated, service_role;
