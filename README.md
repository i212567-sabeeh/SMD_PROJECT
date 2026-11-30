# LeagueX

An Android app for running and following local football and futsal leagues and knockout tournaments. Organizers create
a league and make its fixtures (with playoffs if they like), or a tournament and its draw. Captains register their teams and build squads. On match day the organizer records the match live,
even with no signal. Everyone else follows the scores, the table, player stats, announcements and notifications.

## What it does

| Requirement | How LeagueX does it |
|---|---|
| Sign up and log in | Email and password through Supabase Auth. A 6-digit code confirms the email, and another resets a forgotten password. |
| Lists and search boxes | Leagues, fixtures, results, tables, squads, announcements and notifications are lists. Search finds leagues, teams and players by name, with city filters for leagues and players and position filters for players. It also searches cached data offline. |
| Lists and search boxes | Leagues, fixtures, results, tables, squads, announcements and notifications are lists. Search finds leagues, teams and players by name as you type, online or offline, and its filters narrow leagues and players by province and city, and players by position. |
| Data stored on the phone | Everything the app loads is kept in a Room database, so every screen shows saved data straight away and with no connection. |
| Upload when back online | Changes made offline wait in an outbox: goals, cards, substitutions, the match clock, line-ups, notification read status, profile edits and a new profile photo. WorkManager uploads them, oldest first, as soon as there's a connection, even if the app is closed. **Sync status** shows what's waiting and lets you retry anything refused. |
| Data stored in the cloud | Supabase: Postgres with row-level security on every table, plus Auth and Storage. |
| Images over web APIs | Profile photos, team logos and league banners are shrunk on the phone, sent to Supabase Storage's web API with a POST, and shown with a GET of their public address. Coil keeps a copy, so pictures you've seen still show offline. |
| Push notifications | The database writes each notification and sends it through an Edge Function to Firebase Cloud Messaging topics. Notifications cover goals, results, moved matches, announcements, entry requests and decisions, and invites. Followers also get a reminder in the hour before kick-off. |

## Run it

1. **Backend:** set up a Supabase project as [supabase/README.md](supabase/README.md) describes. That means
   running the SQL, setting up the email templates and SMTP, and, for pushes, Firebase and the `push` function.
2. **Keys:** put the project's address and publishable key in `local.properties`. Git ignores this file:

   ```properties
   supabase.url=https://<project>.supabase.co
   supabase.key=sb_publishable_…
   ```

3. **Push (optional):** put the Firebase app's `google-services.json` in `app/`. Git ignores it too. Without it the
   app builds and works, and notifications show only inside the app.
4. **Android Studio:** open this folder, wait for the Gradle sync, pick a phone and press **Run 'app'**. The project
   uses Android Gradle Plugin 9.4.1, Kotlin 2.4, compile SDK 37 and min SDK 24.
5. **An earlier build on the phone?** If a development build of LeagueX from before 30 Nov 2026 is installed,
   uninstall it first. The phone's database changed shape, and the old one isn't converted.

The app opens on the splash screen. It goes to Home when you're signed in, and to Welcome when you aren't.

## Tests

- `./gradlew :app:testDebugUnitTest` runs 146 tests on the JVM with Robolectric, with no emulator needed.
- `node supabase/tests/rules-check.mjs` (from this folder) signs in as three test accounts and checks the
  database's access rules against the real project.

| Test | What it checks |
|---|---|
| `SyncProcessorTest` | Uploads go oldest first. An event queued twice is stored once. A lost connection keeps everything for later. An expired session is refreshed and nothing is lost. A refusal marks only that change failed, and retrying puts it back. |
| `RecordMatchTest`, `RecordMatchRestoreTest` | A goal recorded offline shows at once, waits to upload, and counts in the score. The clock and events survive the app being closed. |
| `SyncStatusTest` | A refused upload says so, and tapping it retries. |
| `ImageApiTest`, `PicturesTest` | The upload's address and headers, the public GET address, and shrinking photos without changing their shape. |
| `SearchRepositoryTest`, `SupabaseRequestsTest` | Urdu names and any case are found. `%` and `_` are matched literally. Online results stay for offline. Filters narrow by province, city and position, online and offline. |
| `CodesTest`, `LogOutTest`, `SupabaseSignUpTest` | Codes typed in small letters, without the hyphen or in pieces still work. Logging out leaves nothing behind. Signing up with an email that has an account says so. |
| `AccountScreensTest`, `AuthRepositoryTest`, `ValidationTest` | Sign up, email codes, log in, password reset and form checks. |
| `LeagueRepositoriesTest`, `LeagueScreensTest` | Creating a league, registering a team and joining one, the empty tabs, and search. |
| `DomainTest` | Fixtures (round robin), the table with head-to-head, player stats, and the match clock. |
| `BracketTest`, `KnockoutTest` | A draw with byes, the next round from the winners, penalties deciding a level match, playoff seeds (1 v 4, 2 v 3), and a tournament drawn and played to its final. |
| `AnnouncementRepositoryTest`, `NotificationsTest` | Posting announcements, and opening a notification. |
| `TopicsTest`, `TopicSyncTest`, `PushServiceTest` | Push topic names, keeping subscriptions in step, and showing a push on its channel. |
| `ProductionReadinessTest` | No sample data in the app, no hard-coded backend address, Splash is the launcher, and every screen opens with nothing saved. |
| `BackStackTest`, `BackTest`, `DarkModeTest`, `RowsTest` | Navigation, the back button, the light look in dark mode, and list rows. |

## How it's built

- **App:** Kotlin, XML layouts with view binding, and Material 3. There is one activity per screen, grouped by area
  in `start`, `home`, `league`, `news`, `players`, `captains`, `organizer`, `matchday` and `across`.
- **Data** (`app/src/main/java/com/leaguex/app/data`):
  - `remote`: the Supabase calls.
  - `local`: the Room database.
  - `repo`: what screens use. Each repository shows the phone's copy and refreshes it from the backend.
  - `sync`: the outbox, the uploader and the WorkManager worker.
  - `images`: the Storage web API and photo shrinking.
- **Rules** (`domain`): fixtures, standings and the match clock, all tested without Android.
- **Push** (`push`): topics, the Firebase service and the notification channels.
- **Backend** (`supabase`): the SQL migrations, the `push` Edge Function, the email templates and the rules check.

## Not in this version

- Knockout tournaments, playoffs and penalty shootouts. The design has them; the app offers leagues.
- Extra time, a third-place match, and recording a shootout kick by kick. A knockout match that's level at full time
  goes straight to penalties, and the organizer enters the shootout's score.
