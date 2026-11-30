// Checks the database's access rules against the real Supabase project, signed in as three test accounts.
// Run from LeagueX/:  node supabase/tests/rules-check.mjs
// It reads supabase.url and supabase.key from local.properties, and the accounts from supabase/tests/accounts.json:
//   { "organizer": { "email": "…", "password": "…" }, "captain": { … }, "player": { … } }
// It creates a league, a team, a match and an upload, checks each rule, then deletes everything it made.
import { readFileSync } from "node:fs";

const props = Object.fromEntries(
  readFileSync(new URL("../../local.properties", import.meta.url), "utf8")
    .split(/\r?\n/)
    .filter((l) => l.includes("=") && !l.trim().startsWith("#"))
    .map((l) => [l.slice(0, l.indexOf("=")).trim(), l.slice(l.indexOf("=") + 1).trim()]),
);
const BASE = props["supabase.url"];
const KEY = props["supabase.key"];
const accounts = JSON.parse(readFileSync(new URL("./accounts.json", import.meta.url), "utf8"));

// A 1×1 JPEG.
const JPEG = Buffer.from(
  "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA=",
  "base64",
);

let failures = 0;
function check(name, ok, detail = "") {
  console.log(`${ok ? "PASS" : "FAIL"}  ${name}${ok || !detail ? "" : `  (${detail})`}`);
  if (!ok) failures++;
}

async function call(token, method, path, body, extraHeaders = {}) {
  const headers = { apikey: KEY, ...extraHeaders };
  if (token) headers.Authorization = `Bearer ${token}`;
  let payload;
  if (body instanceof Buffer) payload = body;
  else if (body !== undefined) {
    headers["Content-Type"] = "application/json";
    payload = JSON.stringify(body);
  }
  const res = await fetch(`${BASE}${path}`, { method, headers, body: payload });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch { json = text; }
  return { status: res.status, json };
}

async function signIn(who) {
  const { email, password } = accounts[who];
  const r = await call(null, "POST", "/auth/v1/token?grant_type=password", { email, password });
  if (r.status !== 200) throw new Error(`${who} can't sign in: ${r.status} ${JSON.stringify(r.json)}`);
  return { token: r.json.access_token, id: r.json.user.id };
}

const rest = (u, method, path, body, prefer) =>
  call(u.token, method, `/rest/v1/${path}`, body, prefer ? { Prefer: prefer } : {});
const rpc = (u, fn, args) => call(u.token, "POST", `/rest/v1/rpc/${fn}`, args);
const rows = async (u, path) => {
  const r = await rest(u, "GET", path);
  return Array.isArray(r.json) ? r.json : [];
};

const organizer = await signIn("organizer");
const captain = await signIn("captain");
const player = await signIn("player");
const made = { competition: null, team: null, awayTeam: null, upload: null };

try {
  // 1. An organizer creates a league and gets a join code.
  const created = await rest(organizer, "POST", "competitions", { name: "Rules Check League", kind: "league" }, "return=representation");
  const competition = created.json?.[0];
  made.competition = competition?.id;
  const code = (await rows(organizer, `competition_codes?competition_id=eq.${competition?.id}`))[0]?.join_code ?? "";
  check("join code", created.status === 201 && /^[A-Z]{1,3}-[A-HJ-NP-Z2-9]{6}$/.test(code), `${created.status} ${code} ${JSON.stringify(created.json)}`);

  // 2. A player can't rename someone else's competition.
  await rest(player, "PATCH", `competitions?id=eq.${competition.id}`, { name: "Hacked" });
  const name = (await rows(organizer, `competitions?id=eq.${competition.id}`))[0]?.name;
  check("player can't edit competition", name === "Rules Check League", name);

  // 3. A captain creates a team and enters it with the join code.
  const team = (await rest(captain, "POST", "teams", { name: "Rules Check FC", short_code: "RCF" }, "return=representation")).json?.[0];
  made.team = team?.id;
  const entered = await rpc(captain, "request_entry", { p_join_code: code.toLowerCase(), p_team_id: team?.id });
  const entry = () => rows(organizer, `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`);
  check("entry request", entered.json === competition.id && (await entry())[0]?.status === "pending", JSON.stringify(entered.json));

  // 4. A player can't approve it.
  await rest(player, "PATCH", `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`, { status: "approved" });
  check("player can't approve", (await entry())[0]?.status === "pending");

  // 5. The organizer approves it, and the captain is told.
  await rest(organizer, "PATCH", `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`, { status: "approved" });
  const told = await rows(captain, `notifications?kind=eq.entry_decision&competition_id=eq.${competition.id}`);
  check("organizer approves", (await entry())[0]?.status === "approved" && told.length >= 1, `${told.length} notifications`);

  // 6. After a decline, the captain can ask again.
  await rest(organizer, "PATCH", `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`, { status: "declined" });
  await rpc(captain, "request_entry", { p_join_code: code, p_team_id: team.id });
  check("re-request after decline", (await entry())[0]?.status === "pending");
  await rest(organizer, "PATCH", `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`, { status: "approved" });

  // 7. A player joins with the captain's invite code; joining twice is still one membership.
  const invite = (await rows(captain, `team_codes?team_id=eq.${team.id}`))[0]?.invite_code;
  await rpc(player, "join_team", { p_code: invite });
  await rpc(player, "join_team", { p_code: ` ${invite?.toLowerCase()} ` });
  const membership = await rows(player, `team_members?team_id=eq.${team.id}&player_id=eq.${player.id}`);
  check("join twice", membership.length === 1 && membership[0].status === "active", JSON.stringify(membership));

  // 8. Contact details: the captain and the organizer see the player's; the player doesn't see the captain's.
  const playerSeesCaptain = await rows(player, `profile_contacts?profile_id=eq.${captain.id}`);
  const captainSeesPlayer = await rows(captain, `profile_contacts?profile_id=eq.${player.id}`);
  const organizerSeesPlayer = await rows(organizer, `profile_contacts?profile_id=eq.${player.id}`);
  check("contacts", playerSeesCaptain.length === 0 && captainSeesPlayer.length === 1 && organizerSeesPlayer.length === 1,
    `${playerSeesCaptain.length}/${captainSeesPlayer.length}/${organizerSeesPlayer.length}`);

  // 9. The organizer can publish once. Invalid batches are rolled back, and retrying keeps the same fixtures.
  const away = (await rest(captain, "POST", "teams", { name: "Rules Check Away", short_code: "RCA" }, "return=representation")).json?.[0];
  made.awayTeam = away?.id;
  await rest(organizer, "POST", "competition_teams", { competition_id: competition.id, team_id: away?.id, status: "approved" });
  const fixture = { round: 1, home_team_id: team.id, away_team_id: away?.id, venue: "Court 1" };
  const args = { p_competition_id: competition.id, p_matches: [fixture] };
  const schedule = () => rows(organizer, `matches?competition_id=eq.${competition.id}`);
  const status = async () => (await rows(organizer, `competitions?id=eq.${competition.id}`))[0]?.status;
  const denied = await rpc(player, "publish_fixtures", args);
  check("only the organizer can publish fixtures", denied.status >= 400 && (await schedule()).length === 0);
  const invalid = await rpc(organizer, "publish_fixtures", { ...args, p_matches: [fixture, fixture] });
  check("invalid fixture batches roll back", invalid.status >= 400 && (await schedule()).length === 0 && (await status()) === "open");
  const results = await Promise.all([
    rpc(organizer, "publish_fixtures", args),
    rpc(organizer, "publish_fixtures", args),
  ]);
  const fixtures = await schedule();
  check("fixture publication is atomic and safe to retry", results.every((r) => r.status < 300) && fixtures.length === 1 && (await status()) === "running");

  // The same event uploaded twice is one row, and the score follows the goals.
  const match = fixtures[0];
  const goal = { id: crypto.randomUUID(), match_id: match?.id, kind: "goal", team_id: team.id, player_id: player.id, minute: 6, recorded_at: new Date().toISOString() };
  await rest(organizer, "POST", "match_events", goal, "resolution=ignore-duplicates");
  await rest(organizer, "POST", "match_events", goal, "resolution=ignore-duplicates");
  const events = await rows(organizer, `match_events?match_id=eq.${match?.id}`);
  const scored = (await rows(organizer, `matches?id=eq.${match?.id}`))[0];
  check("event once", events.length === 1 && scored?.home_score === 1 && scored?.away_score === 0, `${events.length} events, ${scored?.home_score}–${scored?.away_score}`);

  // 10. A player can't add match events.
  const forged = await rest(player, "POST", "match_events", { ...goal, id: crypto.randomUUID() });
  check("player can't add events", forged.status >= 400 && (await rows(organizer, `match_events?match_id=eq.${match?.id}`)).length === 1, `${forged.status}`);

  // 11. Uploads: your own folder only; anyone can GET a public image.
  const path = `${captain.id}/rules-check.jpg`;
  const own = await call(captain.token, "POST", `/storage/v1/object/photos/${path}`, JPEG, { "Content-Type": "image/jpeg", "x-upsert": "true" });
  made.upload = own.status === 200 ? path : null;
  const other = await call(captain.token, "POST", `/storage/v1/object/photos/${player.id}/rules-check.jpg`, JPEG, { "Content-Type": "image/jpeg" });
  const fetched = await fetch(`${BASE}/storage/v1/object/public/photos/${path}`);
  check("storage", own.status === 200 && other.status >= 400 && fetched.status === 200, `${own.status}/${other.status}/${fetched.status}`);

  // 12. Notifications are private.
  check("notifications private", (await rows(player, `notifications?user_id=eq.${captain.id}`)).length === 0);

  // 13. Codes are private: players can't read invite codes, captains can't read join codes.
  check("codes private", (await rows(player, "team_codes")).length === 0 && (await rows(captain, "competition_codes")).length === 0);

  // 14. Consent: inviting someone doesn't open their contacts, and the captain can't accept for them.
  await rest(captain, "POST", "team_members", { team_id: team.id, player_id: organizer.id, status: "invited" });
  const invitedContacts = await rows(captain, `profile_contacts?profile_id=eq.${organizer.id}`);
  const forcedJoin = await rest(captain, "PATCH", `team_members?team_id=eq.${team.id}&player_id=eq.${organizer.id}`, { status: "active" });
  const invitedRow = (await rows(organizer, `team_members?team_id=eq.${team.id}&player_id=eq.${organizer.id}`))[0];
  check("invite needs consent", invitedContacts.length === 0 && forcedJoin.status >= 400 && invitedRow?.status === "invited",
    `${invitedContacts.length}/${forcedJoin.status}/${invitedRow?.status}`);

  // 15. Organizers can't turn an entry they made into a captain's request (which opens contacts).
  const flipped = await rest(organizer, "PATCH", `competition_teams?competition_id=eq.${competition.id}&team_id=eq.${team.id}`, { requested_by_captain: false });
  check("entry flag is fixed", flipped.status >= 400, `${flipped.status}`);

  // 15b. Codes are long and random: an invite code has 10 characters, a join code the initials and 6.
  const inviteNow = (await rows(captain, `team_codes?team_id=eq.${team.id}`))[0]?.invite_code ?? "";
  const joinNow = (await rows(organizer, `competition_codes?competition_id=eq.${competition.id}`))[0]?.join_code ?? "";
  check("codes are long", /^[A-HJ-NP-Z2-9]{10}$/.test(inviteNow) && /^[A-Z]{1,3}-[A-HJ-NP-Z2-9]{6}$/.test(joinNow), `${inviteNow} ${joinNow}`);

  // 15c. Guessing codes doesn't work: a wrong one finds nothing, and after 10 wrong ones the account must wait.
  // (The organizer redeems no codes in this check, so it's the one locked out; a rerun within 15 minutes starts
  // already locked, which also passes.)
  let locked = false;
  let quiet = true;
  for (let i = 0; i < 11 && !locked; i++) {
    const guess = await rpc(organizer, "team_by_invite", { p_code: `WRONG${i}${Date.now()}` });
    if (guess.status === 429) locked = true;
    else if (!(guess.status === 200 && Array.isArray(guess.json) && guess.json.length === 0)) quiet = false;
  }
  check("guessing codes is stopped", locked && quiet, `locked=${locked} quiet=${quiet}`);
} finally {
  // 16. Clean up everything this run made.
  const results = [];
  if (made.upload) results.push((await call(captain.token, "DELETE", `/storage/v1/object/photos/${made.upload}`)).status);
  if (made.competition) results.push((await rest(organizer, "DELETE", `competitions?id=eq.${made.competition}`)).status);
  if (made.team) results.push((await rest(captain, "DELETE", `teams?id=eq.${made.team}`)).status);
  if (made.awayTeam) results.push((await rest(captain, "DELETE", `teams?id=eq.${made.awayTeam}`)).status);
  const left = made.competition ? (await rows(organizer, `competitions?id=eq.${made.competition}`)).length : 0;
  check("cleanup", results.every((s) => s < 300) && left === 0, results.join("/"));
}

console.log(failures === 0 ? "\nAll checks passed." : `\n${failures} check(s) failed.`);
process.exit(failures === 0 ? 0 : 1);
