# Android app: where the work stands

This file is for picking the work up again, in a new session or after a break. Keep it current: update
it at the end of each step, not only at the end of a session. What the app is and how to build it is in
[README.md](README.md); this file is only about progress.

## How to resume

1. The work is on branch `claude/fintrack-android-native-80d82f`, in the worktree
   `P:\Coding\GitHub\FinTrack\.claude\worktrees\fintrack-android-native-80d82f`. Open that folder.
2. Read this file, then `git status` and `git log --oneline -5` to see what changed since.
3. Build and test from `android/` with `JAVA_HOME` set to Android Studio's JDK:
   `JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :core:test :app:assembleRelease`
4. The phone (S26 Ultra, `R3GL709DSDF`) installs with
   `adb -s R3GL709DSDF install -r app/build/outputs/apk/release/app-release.apk`.
   It runs FHD+ at density 450 (about 384dp wide). The emulator AVD `fintrack_s26u` mimics QHD+ at 560.
5. Pick up from **In progress** below.

## Done

- `:core`: records, totals, spending, spendable, card, formatting, search language, recurring, 30-day
  forecast, patterns, month-end projection, budgets, merchants, Compare, Flow, moves, "What could that
  have been?" (ported, not yet tested), morning summary. 52 tests against the website's own answers.
- Screens: Overview (budgets, projection), Spendable (Next 30 days), Activity (search language),
  Insights, Flow, Accounts, Review, transaction sheet, welcome.
- One UI styling, theme with wallpaper colours option, Hide amounts (also blanks Recents).
- Google Drive read-only sign-in and sync (written, NOT tested: needs an Android OAuth client in Google
  Cloud, see README), saved copy on the phone, daily 5 am sync (WorkManager), morning summary
  notification that only shows amounts when the phone hides lock-screen content (tested on the emulator).
- Spendable widget, app shortcuts, `fintrack://open/<page>` links.
- Release build tested on the emulator (every page opens).

## In progress (request of Nov 17, 2026)

- [x] Less space above page titles: the title now sits on the bar's line, under the status bar
      (Screen.kt). Inner pages (Review) show the title in the bar with One UI 9's round back button.
- [x] Font choice in Accounts (Same as phone, Poppins, Inter, DM Sans, Nunito), fetched by Play
      services (ui/theme/Fonts.kt, res/values/font_certs.xml). Poppins confirmed loading on the phone.
      Tab labels shrink to fit a wider font.
- [x] Widgets: four kinds (Spendable, Spent this month, Budgets, Coming up), and a Widget colours choice
      (Phone theme = One UI palette via GlanceTheme, or FinTrack). widget/*.kt, res/xml/widget_*_info.xml.
- [x] Notes to Drive: Review > Notes for tonight's sync. Kept on the phone (data/Notes.kt), sent as
      "Note from phone - <date>.txt" to the FinTrack folder (runbook step 3d applies it), retried after
      every sync including 5 am, Undo trashes it. Needs drive.file (asked once, on the first note).
- [x] Tested on the phone (Nov 17): titles, round back button, Poppins (loads via Play services; tab
      labels shrink to fit), notes in the demo (write, save, Undo; Save sits beside the title so the
      keyboard can't hide it), Spendable widget in both colour modes on the One UI home screen.
- [x] Glass widgets (request of Nov 23): res/drawable/widget_glass_*.xml and res/color*/widget_*.xml,
      tuned on the phone (One UI 9.5) against Samsung's Screen time widget. Lists size themselves from
      the widget's portrait height x One UI's hsResizeRatio (portraitHeightDp in WidgetStyle.kt), and each
      list line is one container because a Glance column shows at most 10 children.
      Seen on the phone: Spendable (one row), Spent this month, Budgets. Coming up is NOT yet seen on a
      home screen.
- [ ] Drive itself (sync and notes) is still untested: needs the Android OAuth client (README).

## Decided

- No Bixby capsule, and no Bixby integration at all: capsules are frozen and the new LLM Bixby has no
  way for apps to answer questions. Not to be built. (Owner agreed, Nov 17.)
- Lock-screen privacy: the owner will turn on the phone's "hide notification content" setting; the app
  already adapts to it.
- The app doesn't load the website's code; it's a Kotlin port checked by tests against it.

## Not started

- Editing (category, note, Looks right, budgets) from the app.
- Pages: Ask, Compare, merchant, Year in review, streaks, Subscription watch, unusual activity, Export PDF, verses.
- Fingerprint lock.
