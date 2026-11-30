-- LeagueX finishing fixes (30 Nov 2026). Safe to run more than once.
--   1. A player who leaves or is removed from a squad can't come back with the invite code they knew: the team gets a
--      new code, which the captain's screens show the next time they load.
--   2. A match moved to a new kick-off time gets a reminder before the new time.

create or replace function private.on_member_gone() returns trigger
language plpgsql security definer set search_path = '' as $$
begin
  if old.status = 'active' then
    update public.team_codes set invite_code = private.random_code(10) where team_id = old.team_id;
  end if;
  return null;
end;
$$;

drop trigger if exists rotate_invite_code on public.team_members;
create trigger rotate_invite_code after delete on public.team_members
for each row execute function private.on_member_gone();

create or replace function private.on_match_moved() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.kickoff_at is distinct from old.kickoff_at then
    new.reminder_sent_at := null;
  end if;
  return new;
end;
$$;

drop trigger if exists remind_again on public.matches;
create trigger remind_again before update of kickoff_at on public.matches
for each row execute function private.on_match_moved();

revoke all on function private.on_member_gone() from public, anon, authenticated;
revoke all on function private.on_match_moved() from public, anon, authenticated;
