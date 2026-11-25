# FinTrack for Android

A native Android app for FinTrack, built for my Galaxy S26 Ultra on One UI 9. It reads the same
`Drive/FinTrack/Database` the website reads, and shows it with Samsung's look: big titles that sit low
enough to reach, rounded cards, a floating tab bar, a deep charcoal dark mode, and the phone's own font.

The website in `../public` is untouched and still works on its own. The app doesn't load any of the
website's code: the money logic was translated to Kotlin, and tests check that the two give the same
answers (see *Tests*).

## What's in it

Everything the website has is in the app.

| Page | What's on it |
|---|---|
| **Overview** | Spent this month (and where the month is heading), money in, net, spendable, invested, **Ask** box, the no-spend streak, spending by category, the pace chart with its forecast (on All time, monthly spending by group instead), budgets (set them here: **Edit**), recent activity, what needs a look (unusual activity included) |
| **Spendable** | Spendable now, **Next 30 days** (forecast, bills and income it expects, warnings), how it adds up, how long it lasts, the card |
| **Activity** | Every transaction by day, with the website's full search language (`cat:food`, `>50`, `on:2026-09-05`, `-starbucks`…), filters (pick an account or a category from a list), a *Search tips* cheat-sheet, **saved searches** (shared with the website), and *Ask this instead* for a question |
| **Insights** | This week, the month-end projection, unusual activity (*Looks fine*), recurring charges, top merchants, by day of the week, no-spend streaks, *What could that have been?* (with *Your comparisons*), Compare, the PDF report, the year in review |
| **Flow** | Where money came from and went, monthly spending by group (tap a month to open it), moves between accounts, money in vs spending |
| **Accounts** | Balances (each account opens its own Activity), the card with its trend and what paid it, who is signed in, Open database, Export PDF, Saving changes, theme, font, widget colours, Hide amounts, **Lock FinTrack**, the morning summary, sync, sign out |
| **Review** | Notes for tonight's sync, **changes waiting for tonight's sync** (with Undo), missing card screenshots, unusual activity (and what you marked as fine, with Restore), flagged transactions, receipts waiting for a match, how to correct things, the sync log, standing rules |

Pages that open from a card or a link, each sliding in with a back button: **Ask** (questions in plain
English, answered on the phone), **Compare** (any two months or ranges of days), a **merchant's page**
(every visit, by month), **When you spend** (the calendar of every day and the time-of-day grid),
**Year in review**, **No-spend streaks** (overall or one category), **Subscription watch** (Keep / Plan
to cancel).

Tapping a transaction opens a sheet with everything about it, **Edit**, and *All purchases at …*.
Review is the flag button in the top bar. Every page ends with a verse, as on the website.

## One UI and the phone

- **Layout**: laid out like One UI 9's own apps, checked side by side with Samsung's Settings on the
  phone. A tab's title sits right under the status bar, on the same line as its buttons, and shrinks into
  the bar as you scroll; a page you go into (Review) has its title in the bar beside a round back button.
  26dp rounded cards on a flat background (the dark card colour matches Samsung's to within a shade),
  a floating pill-shaped tab bar, a deep charcoal dark mode. Samsung doesn't publish One UI 9's measurements,
  so the numbers in `ui/theme/Metrics.kt` are kept in one place to tune.
- **Font**: *Same as phone* (One UI Sans, or whatever is picked in Settings) by default. Accounts also
  offers Poppins (the website's), Inter, DM Sans and Nunito. Those are Google Fonts that Google Play
  services downloads and keeps on the phone, so nothing is bundled in the app; until one arrives, text
  shows in the phone's font. Play services is checked against Google's certificates first
  (`res/values/font_certs.xml`, copied from Android's official samples).
- **Colors**: FinTrack's gold, or *Match wallpaper colors* in Accounts to use the One UI color palette.
- **Icon**: an adaptive icon with a monochrome layer, so One UI's themed icons recolor it.
- **Edge to edge, predictive back, haptics**: the content runs under the status and gesture bars, the
  back gesture previews where it goes, and taps, tab switches and switches give the light tick One UI's own controls do.
- **Splash screen**: Android's own, held until the first real screen is ready (no blank flash).
- **App shortcuts**: press and hold the icon for Spendable, Activity, Review and Insights. Each can be
  dragged onto the home screen.
- **Widgets** (all stretchable, all hide their amounts with Hide amounts, all redraw after every sync):
  - *Spendable* (3×1): what you can spend, and this month's spending.
  - *Spent this month* (3×2): the total, against last month by the same day, and a bar toward your total budget.
  - *Budgets* (3×2): each budget as a bar, the ones most at risk first; taller fits more.
  - *Coming up* (3×2): the bills and money in the 30-day forecast expects, and the lowest spendable will get.

  **Glass.** The widgets sit on glass like One UI 9.5's own: a see-through tint, a hairline edge, the
  launcher's own corner radius, content pinned to the top on taller widgets, a quiet grey label and a big
  medium-weight figure. The tint and type were matched on the S26 Ultra against Samsung's Screen time
  widget (its glass measured #444045 over the wallpaper; FinTrack's #454244). One thing an app can't copy:
  One UI blurs the wallpaper behind its own widgets, and Android gives other apps no way to ask for that,
  so the tint is a little denser to keep figures readable on any wallpaper.

  **Widget colours** in Accounts: *Phone theme* (the default) tints the glass with the phone's own palette
  (Settings → Wallpaper and style → Colour palette) and uses its accent for bars; *FinTrack* uses
  charcoal and paper with FinTrack's gold. Both follow dark mode. Green for money in and red for over
  budget stay in both, because they mean something.
- **Recents**: while Hide amounts is on, the Recents screen shows a blank card instead of your balances.
- **Links into the app**: `fintrack://open/<page>` (overview, spendable, activity, insights, flow,
  accounts, review, subscriptions, year), and `fintrack://open/ask?q=how much on coffee this month` to
  ask straight away. Shortcuts, the widget and notifications use them; so can a Samsung Routine.
  Pages that take parameters open from `fintrack://<page>?...` with the website's own parameters:
  `fintrack://activity?cat=Groceries`, `fintrack://activity?q=uber`, `fintrack://merchant?name=Uber`,
  `fintrack://compare?a=2026-09&b=2026-10`, `fintrack://year?y=2025`, `fintrack://streaks?cat=Dining Out`.
- **Notices at the top of every page**, as on the website: *You're offline* (with how old the saved
  copy is), *Heads up.* for each problem the nightly sync reported, *The nightly sync last ran ...*
  when that was over 36 hours ago, and *Showing your saved copy from ...* with a Refresh button until a
  sync works after the app opens. Amounts in a notice blur under Hide amounts. None in the demo.

## Editing from the app

The detail sheet's **Edit** changes a transaction's category or note, and for a purchase can make it a
standing rule ("Also for every purchase at County Grocer"). A flagged transaction has **Looks right**.
Budgets are set from Overview, items are marked as fine on Insights and Review, subscriptions are kept
or marked to cancel on Subscription watch, searches are saved on Activity, and the comparisons list is
edited on Insights.

Everything shows straight away, and works the website's way, so the two never disagree:

- **Changes to transactions** become a file in the FinTrack folder, the same as the website writes:
  `FinTrack app - <what it's about>.txt`, whose text starts "Changes made in the FinTrack app on …", with
  the change itself as JSON in the file's Drive description. The nightly run applies it (runbook step
  3e). Until then the change shows on the transaction ("Saved · applies at tonight's sync", with Undo)
  and in Review under *Waiting for tonight's sync*. Undo before it's sent just drops it; after, it moves
  the file to Drive's trash.
- **Settings** (budgets, marked as fine, subscription decisions, saved searches, comparisons) go into
  `Database/app-settings.json`, merged with what's already there, so a change made on the website at the
  same time isn't lost, and fields this version doesn't know are kept.
- Nothing is ever lost offline: an edit waits on the phone and goes at the next sync (the 5 am one
  included). The first edit asks Google once for `drive.file`, as a note does.
- In the demo, edits stay on the phone and are forgotten when you leave it.

## Lock FinTrack

**Accounts → Lock FinTrack** asks for your fingerprint (or face, or the phone's PIN) when the app opens,
and again when you come back after more than a minute away, using Android's own prompt, the same one
Samsung's apps use. Turning it on asks for your fingerprint first, so it can't lock you out. While it's
on, the Recents screen shows a blank card. The widgets and the morning notification aren't covered by it:
they follow Hide amounts and the lock-screen notification setting.

## Export a PDF

The download button in the top bar of every page (it opens on the period you are looking at), **Accounts → Export PDF**,
**Insights → Spending report → Make a PDF report**, or the download button on Year in review. The same
report as the website's: the totals, spending by category and by merchant, the table of every merchant,
and optionally the full transaction history (off by default; transfers, card payments and investing
moves between your own accounts are left out). Pick a month, a year, all time or any range of days, then
**Share** (Drive, Gmail, Samsung Notes…) or **Download** (to the phone's Downloads folder). It comes out
in the app's light or dark theme.

A transaction with a receipt shows the picture in its detail sheet (downloaded from Drive when it is an
image) and an **Open receipt** button that opens the file in Drive.

## The 5 am sync and the morning summary

Once Google Drive is connected, the app downloads the database by itself every morning at about 5 am
(the nightly job finishes around 1 am), with the app closed. Android picks the exact minute to save
battery, and waits for a connection. Opening the app syncs again if the copy is more than 10 minutes old.

Turn on **Accounts → Morning summary** and a notification follows each sync, with the same words as
the ntfy message from `sync/morning_notification.py` (a test checks they match).

**Amounts on the lock screen.** The notification is marked private, with a lock-screen version that
never names an amount. But Android only uses that version when **the phone** is set to hide notification
content on the lock screen; with the phone's default (show everything), Android shows the full
notification there, and no app can override that. So the app checks the phone's setting:

- Phone hides content (One UI: *Settings → Notifications → Lock screen notifications → Hide content*):
  the lock screen says "October is running 15% ahead of September · 2 things need a look", and after
  unlocking the same notification shows the amounts.
- Phone shows everything: the summary leaves amounts out entirely. Accounts says so, with a button to
  the phone's notification settings.
- Hide amounts on: always without amounts.

Tested on the Android 17 emulator both ways. *Send a sample now* in Accounts shows what it looks like.

**Heads-ups.** The same switch also sends the website's other notifications after each sync (the 5 am
one and one in the app), never for the demo, each only once (the ids already sent are kept on the phone,
the newest 500, as on the website):

- *New unusual activity* from the last 7 days: one notification each for the first 3, then "N more
  things to look at". Tapping opens Insights.
- *A budget is over, or heading over*: one for each category (3 at most, then a summary), once a month
  per category and status. Tapping opens Overview.
- *Money may get tight*, from the 30-day forecast, once per level of warning per month. Tapping opens Spendable.

They follow the lock-screen rule above: with the phone hiding content (and Hide amounts off) they name
the item and the amount once unlocked; otherwise there is one safe notification per kind ("2 new
things to look at", "A budget needs a look"), and the lock screen only ever shows the safe version.
Each kind has its own channel (Unusual activity, Budgets, Money getting tight) in the phone's settings.

## Notes for tonight's sync

**Review → Notes for tonight's sync → Write a note.** Write instructions in plain English, one per line,
the same as a `.txt` dropped in the FinTrack folder: "The cash deposit on Aug 17 was money from home",
"Always put Walmart under Groceries". The next nightly Claude run applies every line (runbook step 3d,
*Override note*: "Always…" lines become standing rules, the rest apply once).

- The note is kept on the phone first, so writing one never fails, even offline. It's saved to Drive as
  `Note from phone - Nov 17, 9.35 am.txt` in the FinTrack folder straight away when it can be, otherwise
  at the next sync (the 5 am one included).
- It shows as waiting ("In your FinTrack folder · applies tonight") until the nightly run moves it to
  `Processed`; then it leaves the list. **Undo** deletes a note that hasn't gone yet and moves a sent one
  to Drive's trash.
- Saving needs one more permission, `drive.file`: FinTrack can create files and change or trash only the
  files it made itself; it can't see anything new or touch the database. Google asks once, the first time
  you save a note. The FinTrack project in Google Cloud already lists that scope for the website.
- **Accounts → Saving changes** shows whether saving is allowed. **Allow** explains the permission and asks
  Google. Once allowed it reads **On**; the permission can be taken back at
  myaccount.google.com/permissions.
- In the demo, notes stay on the phone.

The nightly runbook needs no change: a `.txt` whose name doesn't start with "FinTrack app" is already
treated as an override note.

## Bixby

**Not built, on purpose.** What would be ideal, "Hi Bixby, how much have I spent on clothing this month?",
is exactly what Bixby *capsules* were for, but:

**A Bixby capsule isn't worth building.** The capsule tools (Bixby Developer Studio) still exist but
look frozen (the newest SDK is from 2024), they target the old Bixby, not the LLM-based Bixby that
One UI 8.5 introduced, the Marketplace only covers the US and Korea, and I couldn't confirm that private
testing on your own phone still works. The new Bixby has no public way for apps to plug in, and Bixby
Quick commands were removed in favor of Modes and Routines.

What works instead, with nothing extra to install:

- "Hi Bixby, open FinTrack" opens the app.
- **Modes and Routines** can open the app, and can be started by voice or a tap. Make a routine
  ("Check budget" → *Open app* → FinTrack). If your Routines version offers *Open shortcut* or a link,
  use `fintrack://open/spendable` or one of the app shortcuts to land on a page.
- The app shortcuts (press and hold the icon) and the widget give one-tap access to a page.

Google's newer "AppFunctions" (for Gemini) needs the app to be in Google's developer preview and
distributed through Play, so it doesn't help a sideloaded app either.

## Connecting Google Drive (once)

The app asks Google for read-only access to Drive (`drive.readonly`), through Google Play services on
the phone, and for `drive.file` once you save a note. Google needs to know the app first: in the **FinTrack** project in Google Cloud:

1. **Google Auth Platform → Clients → Create client**, type **Android**.
2. Package name: `me.parjanya.fintrack`.
3. SHA-1 certificate fingerprint: the key the APK is signed with. Builds from this computer use the
   Android debug key, whose SHA-1 is printed by:
   ```
   keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -alias androiddebugkey -storepass android
   ```
   (On this laptop it is `16:1A:6B:79:DA:BD:58:23:F4:A1:19:CC:94:95:D0:EB:D5:F3:92:91`. A build from
   another computer has a different key and needs its own Android client.)
4. Make sure `.../auth/drive.readonly` and `.../auth/drive.file` are under **Data Access**, and your
   account is a test user (all already true for the website).

Then **Connect Google Drive** on the app's welcome screen. If Google says the app isn't recognised, the
Android client in step 1 is missing or its SHA-1 doesn't match the APK's key.

While the OAuth app stays in **Testing**, Google may ask you to consent again about once a week. When
that happens at 5 am, the app posts "Open FinTrack to sign in again" instead of syncing.

The Drive sign-in path is written but **not yet tested against a real account**: it needs the Android
client from step 1, which only you can create.

## Build and install

Needs the Android SDK (Android Studio installs it). From `android/`:

```
gradlew.bat assembleRelease
```

The APK is `app/build/outputs/apk/release/app-release.apk`. It's the one to put on the phone: shrunk
and optimized, noticeably smoother than a debug build. It's signed with the debug key so it installs
without any key set-up (it's sideloaded, never published).

To install over USB: turn on *Developer options → USB debugging* on the phone, connect it, then
```
adb install -r app/build/outputs/apk/release/app-release.apk
```
Or open the `android` folder in Android Studio and press Run.

## Releases from GitHub

Every push to the `android` branch runs `.github/workflows/android-release.yml`: it runs the tests,
builds the release APK, and publishes it as a GitHub release named *FinTrack for Android, build N*
(tag `android-build-N`). To install, open the release on the phone, download `FinTrack-N.apk` and
open it. Each build's version is its run number (0.1.N), so it always installs over the last one.
The repository is private, so the releases are too.

The APK has to be signed with the same key as the PC builds: Google sign-in only works with the key
registered in Google Cloud, and Android only updates an app with an APK signed by the same key. So
the workflow needs that key once, as the secret `ANDROID_DEBUG_KEYSTORE`. From PowerShell, with the
GitHub CLI signed in:

```
gh secret set ANDROID_DEBUG_KEYSTORE --repo Wizards-god/FinTrack --body ([Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\debug.keystore")))
```

Without it the workflow stops with a message saying so. A build installed from Android Studio or
`adb` is version 1, so the first GitHub build installs over it.

## Tests

```
gradlew.bat :core:test
```

`:core` holds the records and every money sum, with no Android in it, so its tests run in seconds.
Each test compares the Kotlin with **the website's own code**: before the tests, Gradle runs
`tools/export-web-answers.mjs`, which loads the real modules from `public/js`, runs them on the demo
data (and on small made-up databases built to reach the edge cases) with the clock frozen, and saves
their answers in `core/build/web-answers/`. The tests recompute everything in Kotlin and check it
matches, field by field, to the cent. The answers aren't kept in git: they're made again whenever the
website's code, the demo data or the scripts change, so the tests always check against the website
as it is now. That step needs Node.js, and Python for the morning summary.

100 tests across 24 suites: the database, totals, spending, spendable, the card, formatting, the search
language, recurring charges, the 30-day forecast, patterns, the month-end projection, budgets,
merchants, Compare, Flow, moves between accounts, changes and settings made in the app, unusual
activity, marked as fine, this week, no-spend streaks, subscriptions, the year in review, *What could
that have been?*, Ask (about 9,300 questions over nine databases), the verse shuffle, JavaScript-style rounding, and the morning
summary (against the Python script).

The app also builds the verse list from the website's own `public/js/data/verses.js` (with Node), so
there is only ever one copy of the verses.

## Layout

```
android/
  core/                      plain Kotlin: no Android, so it's quick to test
    data/                    the database files, the records with plain names, settings, the search language
    finance/                 the money logic, one file per website module (Totals.kt = totals.js…; ask/ = ask.js)
    verses/                  the verse shuffle bag
    format/                  money, dates and words, written exactly as the website writes them
    notify/MorningSummary.kt the morning summary's words (the same as sync/morning_notification.py)
  app/                       the Android app
    data/                    loading: the demo, the copy saved on the phone, Google sign-in and Drive
    sync/DailySync.kt        the 5 am sync
    notify/Notifier.kt       notifications, and the lock-screen check
    notify/HeadsUps.kt       which heads-ups are due after a sync (unusual activity, budgets, forecast)
    data/Notes.kt            notes for the nightly sync: kept on the phone, sent to the FinTrack folder
    data/EditQueues.kt       edits made in the app that haven't reached Drive yet
    export/                  the PDF spending report, and the sheet that makes and shares it
    security/                Lock FinTrack: the fingerprint prompt and the lock screen
    widget/                  the four home-screen widgets, and their shared colours (WidgetStyle.kt)
    ui/theme/                colors, text, fonts, sizes and motion: the One UI look, all in one place
    ui/components/           the pieces pages are built from: page frame, cards, rows, tab bar, buttons
    ui/charts/               bars and the line chart
    ui/screens/              one folder per page
  tools/                     the script that records the website's answers for the tests
```
