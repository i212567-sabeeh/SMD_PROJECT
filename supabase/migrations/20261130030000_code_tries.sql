-- LeagueX: wrong join and invite codes are counted per account. After 10 wrong codes in 15 minutes the account has
-- to wait (HTTP 429), so nobody can find a code by trying many. Only signed-in, confirmed, non-anonymous accounts
-- may try codes, calls go one at a time per account, and read-only (GET) calls are refused, so the count can't be
-- dodged. A wrong code now answers "no such code" (null, or no rows) instead of raising an error: an error would
-- undo the count along with everything else. Safe to run again. Run it after 20261130020000_codes.sql.
--
-- Not limited across accounts on purpose: an invite code has about 50 bits, so even a thousand confirmed accounts
-- at 10 tries each per 15 minutes would take thousands of years to find one, while a global limit would let anyone
-- lock everyone out.

create table if not exists private.code_tries (
  user_id uuid not null,
  tried_at timestamptz not null default now()
);
create index if not exists code_tries_user on private.code_tries (user_id, tried_at);
revoke all on table private.code_tries from public, anon, authenticated;

-- Stops an account that has tried too many wrong codes lately. PostgREST answers PT429 as HTTP 429.
create or replace function private.check_code_tries() returns void
language plpgsql security definer set search_path = '' as $$
begin
  -- Only a real, confirmed account may try codes: not a signed-out caller, and not an anonymous sign-in.
  if auth.uid() is null
     or coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false)
     or not exists (select 1 from auth.users where id = auth.uid() and email_confirmed_at is not null) then
    raise exception 'Sign in with a confirmed account to use codes' using errcode = '42501';
  end if;
  -- PostgREST runs GET requests read-only, where a wrong code couldn't be counted, so codes need a POST.
  if current_setting('transaction_read_only') = 'on' then
    raise exception 'Codes are checked with POST' using errcode = '25006';
  end if;
  -- One code check at a time per account (held to the end of the call), so parallel calls can't all slip under
  -- the limit before any of their wrong codes is counted.
  perform pg_advisory_xact_lock(hashtext('leaguex-code-tries:' || auth.uid()::text));
  if (select count(*) from private.code_tries
      where user_id = auth.uid() and tried_at > now() - interval '15 minutes') >= 10 then
    raise exception 'Too many wrong codes. Wait a few minutes, then try again.' using errcode = 'PT429';
  end if;
end;
$$;

-- Counts one wrong code for the signed-in account, forgetting tries older than a day.
create or replace function private.note_code_miss() returns void
language plpgsql security definer set search_path = '' as $$
begin
  delete from private.code_tries where tried_at < now() - interval '1 day';
  insert into private.code_tries (user_id) values (auth.uid());
end;
$$;

revoke all on function private.check_code_tries() from public, anon, authenticated;
revoke all on function private.note_code_miss() from public, anon, authenticated;

-- A captain asks to enter their team with a competition's join code: the entry waits for the organizer. A
-- declined entry can ask again. A wrong code answers null.
create or replace function public.request_entry(p_join_code text, p_team_id uuid) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  target uuid;
begin
  if not exists (select 1 from public.teams where id = p_team_id and captain_id = auth.uid()) then
    raise exception 'Only the team''s captain can enter it' using errcode = '42501';
  end if;
  perform private.check_code_tries();
  select cc.competition_id into target
  from public.competition_codes cc join public.competitions c on c.id = cc.competition_id
  where cc.join_code = private.clean_code(p_join_code) and c.status = 'open';
  if target is null then
    perform private.note_code_miss();
    return null;
  end if;
  insert into public.competition_teams (competition_id, team_id, status, requested_by_captain)
  values (target, p_team_id, 'pending', true)
  on conflict (competition_id, team_id) do update set
    status = case when public.competition_teams.status = 'declined' then 'pending' else public.competition_teams.status end,
    requested_by_captain = true,
    requested_at = case when public.competition_teams.status = 'declined' then now() else public.competition_teams.requested_at end;
  return target;
end;
$$;

-- The team behind an invite code, so the player can see it before joining. A wrong code gives no rows.
create or replace function public.team_by_invite(p_code text)
returns table (id uuid, name text, short_code text, color text, logo_path text, captain_name text, members int)
language plpgsql volatile security definer set search_path = '' as $$
begin
  perform private.check_code_tries();
  return query
    select t.id, t.name, t.short_code, t.color, t.logo_path, p.full_name,
      (select count(*)::int from public.team_members m where m.team_id = t.id and m.status = 'active')
    from public.team_codes c
      join public.teams t on t.id = c.team_id
      join public.profiles p on p.id = t.captain_id
    where c.invite_code = private.clean_code(p_code);
  if not found then
    perform private.note_code_miss();
  end if;
end;
$$;

-- A player joins a team with its invite code. Joining twice is still one membership. A wrong code answers null.
create or replace function public.join_team(p_code text) returns uuid
language plpgsql security definer set search_path = '' as $$
declare
  target uuid;
begin
  if auth.uid() is null then
    raise exception 'Not signed in' using errcode = '42501';
  end if;
  perform private.check_code_tries();
  select team_id into target from public.team_codes where invite_code = private.clean_code(p_code);
  if target is null then
    perform private.note_code_miss();
    return null;
  end if;
  insert into public.team_members (team_id, player_id, status) values (target, auth.uid(), 'active')
  on conflict (team_id, player_id) do update set status = 'active';
  insert into public.follows (user_id, competition_id)
  select auth.uid(), ct.competition_id from public.competition_teams ct
  where ct.team_id = target and ct.status = 'approved'
  on conflict do nothing;
  return target;
end;
$$;
