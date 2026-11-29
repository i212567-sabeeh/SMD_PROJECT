-- Consent fixes (security review of 20261130000000_init.sql).
--
-- * A captain reads the contact details only of players who joined the team, not of everyone they invited.
-- * Organizers can change only an entry's status, never whether the captain asked to enter (which is what opens
--   the squad's contact details). decided_at is set by the database.
-- * Captains can change only a member's shirt number and position. Joining and accepting an invite stay with the
--   player (join_team, respond_invite).
-- * People can only mark their own notifications read.

create or replace function private.captains_player(p_player uuid) returns boolean
language sql stable security definer set search_path = '' as $$
  select exists (
    select 1 from public.team_members m join public.teams t on t.id = m.team_id
    where m.player_id = p_player and m.status = 'active' and t.captain_id = auth.uid());
$$;

revoke update on public.competition_teams from authenticated;
grant update (status) on public.competition_teams to authenticated;

create or replace function private.stamp_decision() returns trigger
language plpgsql set search_path = '' as $$
begin
  if new.status is distinct from old.status then
    new.decided_at := case when new.status = 'pending' then null else now() end;
  end if;
  return new;
end;
$$;
drop trigger if exists stamp_decision on public.competition_teams;
create trigger stamp_decision before update on public.competition_teams
for each row execute function private.stamp_decision();

revoke update on public.team_members from authenticated;
grant update (shirt_number, position) on public.team_members to authenticated;

revoke update on public.notifications from authenticated;
grant update (read_at) on public.notifications to authenticated;

revoke all on function private.stamp_decision() from public, anon;
