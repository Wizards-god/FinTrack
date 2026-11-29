# Android app: where the work stands

This file is for picking the work up again, in a new session or after a break. Keep it current: update
it at the end of each step, not only at the end of a session. What the app is and how to build it is in
[README.md](README.md); this file is only about progress.

## How to resume

1. The app is in `android/` on `main`, next to the website (it had its own `android` branch until
   Nov 29, when its history was merged into `main`). Work in any checkout of the repository.
2. Read this file, then `git status` and `git log --oneline -5` to see what changed since.
3. Build and test from `android/` with `JAVA_HOME` set to Android Studio's JDK:
   `JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :core:test :app:assembleRelease`
   (needs Node for the parity answers and the verse list, and Python for the morning summary answers).
4. The phone (S26 Ultra, `R3GL709DSDF`) installs with
   `adb -s R3GL709DSDF install -r app/build/outputs/apk/release/app-release.apk`.
   It runs FHD+ at density 450 (about 384dp wide). The emulator AVD `fintrack_s26u` mimics QHD+ at 560.
   The phone's FinTrack runs the demo (no Drive yet), so editing can be tried there safely.
5. Pick up from **Open** below.

## Done

- `:core`: every money module of the website, ported and checked against the website's own answers:
  tested in `:core` (see README, *Tests*, for the current count), including Ask (about 9,300 questions), unusual activity,
  this week, dismissals, streaks, subscriptions, year in review, *What could that have been?*, changes
  and settings made in the app, the verse shuffle.
- Every page the website has: Overview (Ask box, streak strip, budgets with Edit), Spendable, Activity
  (saved searches, *Ask this instead*, opens with a website-style query), Insights (all the website's
  cards, in its order), Flow, Accounts, Review (waiting changes, unusual activity, marked as fine), and the
  inner pages Ask, Compare, merchant, When you spend, Year in review, No-spend streaks, Subscription watch.
  Links between pages carry the website's own filters (`routeForWebsiteLink` in Routes.kt).
- Editing: transaction category / note / Looks right / standing rule as change files (the website's
  format), settings (budgets, marked as fine, subscription marks, saved searches, comparisons) merged into
  app-settings.json, queued on the phone and sent at once or at the next sync, Undo before or after
  sending. Demo edits stay on the phone.
- One-time purchases (Nov 27), ported from the website (now merged into `main`): the `one_off` kind and the
  One-time category in `:core`, `was`, moving in and out of One-time (Edit, *Move back to*, *Mark as
  one-time* on unusual activity), the one-time totals everywhere the spec lists, hatched bars, the Spent
  widget line and the PDF. The tests compare it with the website. Built and tested, not
  yet tried on the phone.
- The improvements (Nov 27), matching the website's (merged into `main`).
  - A missed nightly run: the late rule is 27 hours; "Nothing new, hide for a day" on the notice; an "as of"
    line on all four widgets, amber when late; the morning summary's first line says the data is old; one
    discreet heads-up per missed night from the 5 am sync; the sign-in notification whatever the summary
    switch says.
  - Review's **Couldn't apply** card from `meta.processed` (Redo, Dismiss), counted in the badge and Overview.
  - "N changes waiting on this phone" with Sign in / Sync now; Sign out asks first and offers Send first.
  - Quick capture: the "Note for tonight" shortcut and sharing text to FinTrack; **Looks right** on each flagged
    row (Review and Overview) and **Mark all as right**.
  - A download is checked before it replaces the saved copy (notice if it fails); one earlier saved copy is kept.
- One-time fixes, round 2 (Nov 28), matching the website's (merged into `main`). How long it lasts
  leaves one-time purchases out (bank ones whole, card payments reduced by the one-time card charges each one
  paid off, matched oldest charge first) and says how much, with its own empty state when only one-time money left the accounts;
  This week says "Plus $X one-time, not counted." and "No regular purchases this week."; Compare's Net note
  and One-time row; Ask's one-time sentence on show, average and compare answers; the onetime search tip;
  the one-time lines on the Spendable and Budgets widgets; and a real link in the PDF footer, added as a
  PDF incremental update (core/pdf/PdfLinks.kt). Not yet tried on the phone.
- Note for tonight on the home screen (Nov 29): **Add to home screen** on Review's notes
  card (hidden once it's there) and a row in Accounts' appearance card pin the existing `note` shortcut with
  `ShortcutManager.requestPinShortcut`; "Added to your home screen" only when the launcher confirms
  (shortcuts/NoteShortcut.kt, a non-exported receiver); the by-hand steps where pinning isn't supported. Built,
  NoteShortcut.kt type-checked against Android 17's API; not yet compiled or tried on the phone.
- Quick Settings tile (Nov 29): *Spendable* in the pull-down shade, its line the widget's
  figure, *Unlock to see* while locked, ••••• under Hide amounts, *Not connected* with nothing connected; a tap opens
  Note for tonight (unlocking first). Accounts → Add to Quick Settings on Android 13 and later. The wording and the
  choice of line are in `:core` (SpendableTileTest). Built and core-tested, not yet compiled or tried on the phone.
- Snap a receipt (Nov 29): Review's Notes card has a **Snap a receipt** button that
  opens the phone's camera app (ActivityResultContracts.TakePicture, no CAMERA permission) and stages the photo
  in the screenshot queue, so the share sheet asks "Upload this receipt to FinTrack?" and it uploads or waits
  like a shared screenshot. The name ("Receipt - Nov 29, 9.35 am.jpg"), the picture type from its first bytes,
  and the sheet's, banner's and toasts' words are in `:core` (ReceiptPhotos.kt). The sheet's
  thumbnails now follow a photo's EXIF rotation. Built and core-tested, not yet compiled or tried on the phone.
- Monthly recap (Nov 29): on the 1st, last month in one line ("Spent $X, 8% less
  than September, plus $Y one-time. Net +$Z."), a lock-screen version with only the percentage, the morning
  summary's lock-screen rule, its own switch (on to begin with) and channel in Accounts, a sample, and tapping
  opens Compare. Sent by the 5 am sync or the first sync in the app, once per month, up to the 7th, never in the
  demo. Words and the "is it due" rule in core/notify/MonthlyRecap.kt. Built and
  core-tested, not yet compiled or tried on the phone.
- New since you last looked, and the sync tick (Nov 29): the transaction ids seen when
  the app last left the screen are kept on the phone; new ones get a New pill on their row and Overview says
  "12 new since you last looked", opening Activity with only those. A sync that lands while the app is open with
  new transactions gives a haptic tick and "6 new since last night" (or "from the latest sync") at the top of
  the page for about 8 seconds ("since last night" only when the copy it replaced was itself from the night
  before). Leaving the app only saves the seen list if the New marks were actually shown. The logic and words
  are in `core/data/NewSince.kt` (NewSinceTest). Built and
  core-tested, not yet compiled or tried on the phone.
- New build notice with in-app install (Nov 29): on opening or coming back, at most
  every 6 hours and never by itself on a PC build, the app asks GitHub's API for the latest release; a newer
  build shows "Build 9 is ready to install" on every page (Install / Not now, remembered per build), downloads
  into `cacheDir/updates` with progress and Cancel, checks size, sha256, package, build number and signing
  certificates, then installs with PackageInstaller (confirm screen from the status receiver, a best-effort reopen on
  MY_PACKAGE_REPLACED after an update FinTrack started, and a tap-to-open "FinTrack updated" notification). Accounts > About has "App version · build N" to check
  by hand on any build. `core/update` (parsing, address checks, decisions, words) has 22 tests; the framework
  files (ReleaseDownloads, ApkChecks, SelfInstall) type-check against Android 17's API.
  Built and core-tested, not yet tried on the phone.
- All the Nov 29 app features together (Nov 29, merged into what was then the `android` branch, with the website's side merged
  into `main`): Note for tonight on the home screen, the Quick Settings tile, Snap a receipt, the monthly
  recap, New since you last looked, and the new build notice, then the CSV export and By semester. On Accounts the appearance card has Add to home screen then Add to Quick Settings; Review's
  notes card has Write a note, Snap a receipt, then Add to home screen; the notice at the top of a page is the sync's
  "6 new" first, then the usual notices, upload progress (named for what is going up: screenshots, a receipt,
  files), and the new build last. Core-tested, not yet compiled or tried on the phone.
- Lock FinTrack (fingerprint / face / PIN, 60 s grace, blank Recents), Export a PDF (Share or Download),
  the verse at the foot of every page (exported from public/js/data/verses.js at build time).
- One UI styling, fonts, four glass widgets, shortcuts, `fintrack://open/<page>` links, 5 am sync,
  morning summary with lock-screen privacy.
- Tested on the phone, demo data (Nov 24): edit a category and Undo, Looks right, the Review waiting card,
  budgets sheet (validation), saved search save / open / delete, the verse, the fingerprint prompt
  appearing (and cancelling leaves it off), Ask and its Activity link, Insights end to end, Patterns,
  Streaks, Subscription watch, Compare, Year in review, a merchant page, PDF download (rendered and checked).

- Chanted verses (Nov 29): a Listen / Stop button beside "another verse". The recordings
  (`public/audio/verses/*.wav`, made with Vāgdhenu) are not in the APK: the first tap fetches the verse's WAV
  and `index.json` from the website into `filesDir/verse-audio/` (temporary file, renamed when complete, 4 MB
  cap), so replays work offline. One app-wide `ChantPlayer` (audio/) holds the state, so a rotation or a
  scrolled-away footer doesn't stop it; it stops on Stop, another verse, a different page (AppFrame passes the
  back stack entry id) and a lost audio focus. The line being chanted is in the accent colour, the others
  dim. `:core` has the index parser and the line-at-a-position rule (verses/VerseChants.kt, 6 tests). The
  Accounts About card credits Vāgdhenu. A chant that can't play (damaged file, audio focus refused during a call) shows "Couldn't play right now"; the app going to the background stops it. Built and unit-tested, not yet heard on the phone.

## Open

- [ ] Drive with real data: the owner has signed in and the fingerprint lock works (Nov 24, the
      owner's report). A sync, a note and an edit end to end against their Drive are still unchecked.

- [ ] The Nov 27 improvements are built and tested, not tried on the phone. Worth a look there: the widgets'
      "as of" line on the 3x1 widget, the four shortcuts (Note for tonight, Spendable, Review, Insights; Activity was dropped to fit a launcher's four), sharing text to
      FinTrack, Sign out with something waiting, and the consent screen moved to production (README).

- [x] Releases: `.github/workflows/release.yml` builds and publishes the APK on every push to
      `main` that changes the app (the `ANDROID_DEBUG_KEYSTORE` secret is set; README, "Releases from GitHub").

- [ ] Parity (Nov 24): every gap a parity audit found is built, each part reviewed adversarially and
      fixed (then on two branches: the app's on `android`, the website's on `main`). Not yet tried on the phone.
      - App: picking an account or category in Activity, search tips, "$ in" in Activity's summary,
        the all-time Overview's monthly chart and tapping a month to open it, account cards linking
        to their transactions and the Spendable link, the card's sparkline and "Paid from", "Signed
        in", "Open database", Export PDF in Accounts and every page's top bar, receipts from Drive
        (with the picture), the Saving changes Allow setting, banners for the nightly sync's alerts,
        a late sync and the saved copy, budget / forecast / unusual-activity notifications, and
        fintrack:// links for pages with parameters.
      - Website: notes for tonight's sync on Review (same Drive format as the app's), the merchant
        page's "Comes back on a schedule" card and "Most in <month>" line, and a "Same as device" theme.

- [ ] Note for tonight on the home screen (Nov 29), not tried on the phone. Worth a look there: Review >
      Add to home screen shows One UI's sheet; Add puts the icon on the home screen and then the toast says "Added
      to your home screen" (Cancel says nothing); the button then leaves Review and Accounts reads Added; tapping
      the icon opens Write a note; removing the icon brings the button back; the icon and label match the
      press-and-hold one.

- [ ] Round 2 (Nov 28) is tested on the computer, not on the phone. Worth a look there: How long it lasts
      with a one-time purchase in the last 30 days, the Spendable widget stretched taller and the one-row
      one (nothing new should squeeze in), the Budgets widget's one-time line, and a PDF made on the phone:
      tapping fintrack.parjanya.me in its footer should open the website.

- [ ] Quick Settings tile (Nov 29), on the phone: Accounts → Add to Quick Settings shows Android's prompt and the
      message after it; the tile's second line shows Spendable unlocked, *Unlock to see* on the lock screen, •••••
      with Hide amounts; a tap opens Review with Write a note (and asks to unlock first when locked); after a sync
      the line is the new figure the next time the shade opens; signed out and out of the demo it says Not connected.
      Also whether One UI shows the second line on the small tile or only on the big one.
- [ ] Snap a receipt (Nov 29) is built, not compiled or tried on the phone. Worth a look there: Review → Snap a
      receipt opens Samsung's camera; the sheet shows the photo the right way up and asks "Upload this receipt
      to FinTrack?"; Upload puts `Receipt - <date>, <time> am.jpg` in the FinTrack folder (check it's a JPEG, not
      HEIC, with the camera's high efficiency setting on and off); backing out of the camera leaves nothing (no
      sheet, nothing in Sign out's warning); offline, it waits and goes at the next sync; with Lock FinTrack on
      and over a minute in the camera, unlocking still shows the sheet; the demo's toast; and that the merged
      manifest has no CAMERA permission (a library adding it would stop the camera opening).
- [ ] Monthly recap (Nov 29): compile, then on the phone: *Send a sample recap* in Accounts locked and unlocked
      (with the phone's Hide content on and off, and Hide amounts), tapping it opens Compare on September vs
      October with September first, the "Monthly recap" channel in the phone's settings, the switch asking for
      notifications when turned back on, and the real one arriving on Dec 1 (once, not again at the next sync).
- [ ] New since you last looked and the sync tick (Nov 29) are core-tested, not compiled or tried on the phone.
      Worth a look there: leave the app for a minute, let a sync bring something (or wait for the next night),
      come back and check the New pills and Overview's line, and that Activity opened from it shows only those
      and its chip clears it; that rotating or a quick trip to Drive and back keeps the marks; that Sync now with
      something new gives one tick and the "6 new since last night" notice, which goes after about 8 seconds or
      on changing page; and that the first sync after signing in gives neither.
- [ ] The in-app update (Nov 29) is not compiled or tried on the phone. Install its first build by hand, then
      push once more so there is a newer release, and check: the notice appears on opening (and not again
      within 6 hours after Not now); the first Install opens "Install unknown apps" for FinTrack; the second
      shows the download's progress, then Android's "Update this app?" screen; Cancel there says "Install
      cancelled" and offers it again; Install goes through, FinTrack closes; it may open again by itself, and
      if not, the "FinTrack updated to build N" notification appears and opens it on a tap; a later update
      may skip the confirm screen. Also: Cancel mid-download leaves nothing in the cache; Accounts > About > App version shows the
      build and its Check answers; flight mode gives "Couldn't reach GitHub"; a PC build never checks by itself.
- [ ] CSV export (Nov 29, merged: the website's side in `public/`, the app's in `android/`, both on `main`). The Export
      sheet's PDF / CSV chips, Share and Download for both, and `core/export/TransactionsCsv.kt` checked
      whole-file against the website. Try a CSV through Share (Drive, Gmail) and Download on the phone, and
      open one in Sheets or Excel.

## Code review (Nov 24)

Two rounds of adversarial review (Sonnet agents, read-only) over everything added this round. Every
finding from both rounds is fixed, including:
- Editing: the sync's change-file listing, sends and undos share one lock; a change is re-checked
  before upload and keeps its local id after; settings are never uploaded over a file that couldn't be
  read; a sync can't bring back older settings or data after a send or a sign-out; drive.file counts as
  allowed only once Google grants it; Undo retries once with a fresh token; the 5 am sync falls back to
  read-only; Drive's 403 reason is read; a note's Undo decides on the note as it is now.
- Lock: survives rotation, turns itself off if the phone loses its screen lock, FLAG_SECURE for
  Recents below Android 13.
- Navigation: a link to Activity opens on top of the page it's on (Back returns there); tapping the tab
  you're on does nothing; each Ask question is its own Back step; Year and Ask have Hide amounts.
- Parity: Overview's subscription alerts, the 90-day weekday card, recurring pills and dimmed lapsed
  rows, the streak calendar's tap, the website's toasts and wording, and Hide amounts blurring only the
  amounts (SentenceWithAmounts in Amount.kt).

Not checked: whether Review's receipt summaries should blur under Hide amounts.

## Decided

- No Bixby capsule, and no Bixby integration at all: capsules are frozen and the new LLM Bixby has no
  way for apps to answer questions. Not to be built. (Owner agreed, Nov 17.)
- Lock-screen privacy: the owner will turn on the phone's "hide notification content" setting; the app
  already adapts to it.
- The app doesn't load the website's code; it's a Kotlin port checked by tests against it. The app
  keeps its own copies of the demo and the verse list (refreshed by `gradlew updateAppCopies`, checked
  by WebsiteCopiesTest), and the tests read the website from the same checkout.
- One branch: the app is in `android/` on `main`, next to the website. (Owner, Nov 29; from Nov 24 to 29 it had its own `android` branch.)
- Dark mode is a deep charcoal (#121211) with a softer gold (#BFA16C), not true black: gold on black
  was too stark. The tab bar's highlight is a soft glow, and swiping back shrinks the page toward the
  middle and fades it only at the end (backSwipeExit in AppFrame.kt). (Owner's request, Nov 24.)
- The demo runs Jul 20 to Nov 24 (tools/make_demo.py). The extension is added after the first stretch,
  so every earlier transaction keeps its id. (Owner's request, Nov 24.)
