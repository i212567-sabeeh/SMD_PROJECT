-- LeagueX: join and invite codes from a cryptographic random source, and long enough that guessing one is hopeless.
-- A team invite code makes the person a squad member at once, so it has 10 characters (about 50 bits). A league join
-- code only asks the organizer to approve an entry, so it has 6 after the initials (about 30 bits). Codes made
-- before this file runs are kept. Run it after 20261130010000_consent.sql.

create extension if not exists pgcrypto with schema extensions;

-- A code from an alphabet without look-alike characters (no I, O, 0 or 1). The alphabet has 32 symbols, so each
-- random byte maps to one with no bias (256 is a multiple of 32).
create or replace function private.random_code(p_length int) returns text
language sql volatile set search_path = '' as $$
  select string_agg(substr('ABCDEFGHJKLMNPQRSTUVWXYZ23456789', 1 + get_byte(r.bytes, i) % 32, 1), '' order by i)
  from (select extensions.gen_random_bytes(p_length) as bytes) r, generate_series(0, p_length - 1) as i;
$$;

-- A new competition gets a unique join code like IFL-7K2QX9, and its organizer follows it.
create or replace function private.on_new_competition() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  prefix text;
  code text;
begin
  select upper(string_agg(left(w, 1), '')) into prefix
  from (
    select w from regexp_split_to_table(regexp_replace(new.name, '[^A-Za-z]+', ' ', 'g'), ' ') as w
    where w <> '' limit 3
  ) words;
  prefix := coalesce(nullif(prefix, ''), 'LX');
  loop
    code := prefix || '-' || private.random_code(6);
    exit when not exists (select 1 from public.competition_codes where join_code = code);
  end loop;
  insert into public.competition_codes (competition_id, join_code) values (new.id, code);
  insert into public.follows (user_id, competition_id) values (new.organizer_id, new.id) on conflict do nothing;
  return null;
end;
$$;

-- A new team gets a unique 10-character invite code, and its captain is in its squad.
create or replace function private.on_new_team() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  code text;
begin
  loop
    code := private.random_code(10);
    exit when not exists (select 1 from public.team_codes where invite_code = code);
  end loop;
  insert into public.team_codes (team_id, invite_code) values (new.id, code);
  insert into public.team_members (team_id, player_id, status) values (new.id, new.captain_id, 'active')
  on conflict (team_id, player_id) do nothing;
  return null;
end;
$$;
