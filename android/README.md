# FinTrack for Android

A native Android app for FinTrack, built for my Galaxy S26 Ultra on One UI 9. It reads the same
`Drive/FinTrack/Database` the website reads, and shows it with Samsung's look: big titles that sit low
enough to reach, rounded cards, a floating tab bar, a deep charcoal dark mode, and the phone's own font.

It has the same pages and features as the website (described in the [main README](../README.md)), and doesn't load any of the website's code: the money logic was translated to Kotlin, and
tests check that the two give the same answers (see *Tests*). This file is about what's particular to
the phone.

## How the pages differ on the phone

- Six tabs in a floating bar (Overview, Spendable, Activity, Insights, Flow, Accounts). Review is the
  flag button in the top bar, with the count of things waiting.
- Pages you open from a card or a link (Ask, Compare, a merchant, When you spend, Year in review,
  No-spend streaks, Subscription watch) slide in over the page you were on, and Back returns there.
- Filters, budgets, the transaction's details and Edit open as bottom sheets.
- Flow's money-in and money-out are two lists of bars rather than the website's diagram, and the
  calendar and time-of-day grid are on their own page (*When you spend*) instead of inside Insights.
- Hide amounts blurs only the amounts (names, dates and notes stay readable).
- Insights has the website's **By semester** card: regular spending each semester and summer (Spring
  January to May, Summer June and July on its own, Fall August to December, all whole months), per day
  (so far for the one under way) and any one-time purchases apart. Tapping a semester opens Compare
  against the semester before it (or, when that one has no data, the nearest earlier semester or summer
  that has some). Compare's period sheet lists the semesters with data under the months,
  and links such as `fintrack://compare?a=spring-2026&b=fall-2026` open straight on two semesters.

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
- **App shortcuts**: press and hold the icon for Note for tonight, Spendable, Review and Insights (a launcher shows
  at most four, so Activity, one tap away on the tab bar, has none). Each can be dragged onto the home screen, and
  Note for tonight can also be added in one tap: **Add to home screen** on Review's notes card, or *Note for tonight
  on the home screen* in Accounts (see *Quick capture*).
- **Widgets** (all stretchable, all hide their amounts with Hide amounts, all redraw after every sync):
  - *Spendable* (3×1): what you can spend, and this month's spending, with a quiet "+ $389.00 one-time" under
    it when there is any and the widget is stretched tall enough.
  - *Spent this month* (3×2): the total, "+ $389.00 one-time" under it when there is any (and the widget is
    tall enough), against last month by the same day, and a bar toward your total budget.
  - *Budgets* (3×2): each budget as a bar, the ones most at risk first; taller fits more. "+ $389.00 one-time,
    not counted" sits under the total budget when there is any and room for it.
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
- **Quick Settings tile**: *Spendable* in the pull-down shade, with what you can spend right now as its second
  line, written as the Spendable widget writes it (from the same data: what's on screen, else the saved copy,
  else the demo). The shade opens over the lock screen too, so while the phone is locked it says *Unlock to see*,
  and while Hide amounts is on it shows the same ••••• as the widgets. Tapping it opens Note for tonight (Review
  with *Write a note* open), asking you to unlock first when the phone is locked; with nothing connected it says
  *Not connected* and opens the app. **Accounts → Add to Quick Settings** shows Android's own "Add tile?" prompt
  (Android 13 and later; older, drag it in from the shade's Edit). It works its line out again every time the
  shade opens, and the app nudges it after every sync (`tile/SpendableTileService.kt`).
- **Recents**: while Hide amounts is on, the Recents screen shows a blank card instead of your balances.
- **Links into the app**: `fintrack://open/<page>` (overview, spendable, activity, insights, flow,
  accounts, review, subscriptions, year), and `fintrack://open/ask?q=how much on coffee this month` to
  ask straight away. Shortcuts, the widget and notifications use them; so can a Samsung Routine.
  Pages that take parameters open from `fintrack://<page>?...` with the website's own parameters:
  `fintrack://activity?cat=Groceries`, `fintrack://activity?q=uber`, `fintrack://merchant?name=Uber`,
  `fintrack://compare?a=2026-09&b=2026-10`, `fintrack://year?y=2025`, `fintrack://streaks?cat=Dining Out`.
- **Notices at the top of every page**, as on the website: *You're offline* (with how old the saved
  copy is), *Heads up.* for each problem the nightly sync reported, *The nightly sync last ran ...*
  when that was over 27 hours ago (with a *Nothing new, hide for a day* button), and *Showing your saved copy from ...* with a Refresh button until a
  sync works after the app opens. Amounts in a notice blur under Hide amounts. None in the demo.

## About, privacy and terms

**Accounts → About** has three rows, *About FinTrack*, *Privacy policy* and *Terms of service*, which open
the website's `/about`, `/privacy` and `/terms` pages in the browser (`AccountsScreen.kt`, `AboutCard`). The
pages live on `main`, in `public/`; when the app changes what it reads, keeps or sends, the privacy policy
there has to change with it.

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

**One-tap Looks right.** A flagged transaction has its own **Looks right** under its row on Review and on
Overview's *Needs a look*, and a Review list with two or more has **Mark all as right** (it asks "Mark 4
as right?" first). It is the same change as the sheet's button, so one Undo in the waiting notice takes
all of them back.

**When the nightly run can't apply something.** For every file it handles, the run notes in
`meta.json`'s `processed` whether it applied it. A change or note it refused shows on Review in a
**Couldn’t apply** card (and in Overview's *Needs a look* and the Review badge) with what it was, why, and
two buttons: **Redo** queues the same change again (for a note it opens *Write a note* with its text) and
**Dismiss** hides it on this phone. The phone remembers what it sent, by Drive file id
(`data/SentItems.kt`); a refusal for something it doesn't remember (sent from the website) can be
dismissed but not redone.

**Waiting on the phone.** When edits or notes can't go (Google needs you to sign in again, the last sync
failed, or the phone is offline), Overview and Review say "3 changes waiting on this phone" with **Sign
in** or **Sync now**. **Accounts → Sign out** asks first: with something waiting it says how many edits
and notes haven't reached Drive and offers **Send first** (runs the sync, signs out once they went),
**Sign out anyway** or **Cancel**.

## One-time purchases

A one-off spend (a plane ticket, say) would distort the month, so it lives in its own **One-time**
category with its own kind, `one_off`, and stays out of spent this month, per day, pace, projection,
budgets, the forecast, streaks and the unusual-activity baselines. It still shows beside them, in the
website's words: "+ $389.00 one-time" under Spent on Overview (a link to those purchases), a **One-time**
row under *Where it went* ("Not in the totals above"), a note on the Budgets card, Activity's
summary line, Flow, Compare, the merchant page, the year in review, the PDF and Ask ("how much one-time
this month"). It still counts as money that left your accounts, so the card check and Spendable's balance
stay right. Spendable's *How long it lasts* pace leaves one-time purchases out, and says how much, so one trip
doesn't look like money running out: a bank one is left out whole, and a card payment is reduced by the one-time
charges it paid off. A card payment pays the card's oldest unpaid charges first, regular and one-time alike, as a
statement does, so paying last month's bill isn't mistaken for paying this week's flight, and a one-time charge
still owed, or already paid before the window, takes nothing off. Charges the screenshots haven't itemized yet
can't be matched, so a payment bigger than the known charges counts as regular. The weekly *This week* card,
Compare and Ask mention them beside their totals.

- **Net counts it.** Net is money in minus spending minus one-time purchases: it is about all the money in
  and out. Overview's Net, Compare's Net, the year's Left over, the PDF's Net and Ask's "saved / left over"
  answer all follow, and the note under Net reads "Money in minus spending, one-time included" when the period
  has one-time spending. In *Money in vs spending* (Flow, and the year's month by month) the spending column
  is spending plus one-time ("Spending $X (incl. $Y one-time)"), so its difference agrees with Net.
- **The One-time row has no bar** (Overview, the PDF). The other categories' bars are scaled to the largest
  regular category only, so a huge one-time purchase never shrinks them.

- A one-time purchase remembers the category it came from (`was` in the database): "One-time · was Travel".
  **Edit** can move any purchase into One-time and back (it offers *Move back to Travel*), and an
  *Unusually large* item on Insights or Review has **Mark as one-time**. Either way it is the usual category
  change, so the change file is unchanged, and it shows at once (`core` applies the same rules as the website).
- If `meta.json` has no category of kind `one_off` yet, the app adds One-time itself when it builds the
  database, as the website does.
- Standing rules ("Also for every purchase at …") stay for spending categories only.

## Housing

Rent is set apart from regular spending the way a one-time purchase is, in the website's words (the website's
README has the full rules): "+ $1,200.00 housing" beside "+ $389.00 one-time" under Spent, a **Housing** row
without a bar under *Where it went*, and the same in Activity's summary line and `type:housing`, Budgets' note,
Flow, Compare, Insights' semesters, the merchant page (the landlord), the year in review, the PDF, the weekly card,
the monthly recap and Ask. Net, Flow's *Money in vs spending*, Spendable's balance and the card check still count
it, and recurring charges still see the rent. *How long it lasts* leaves rent out of the daily pace and takes it off
again as a dip on each rent day ("…if nothing new comes in, counting rent of $1,200.00 on the 1st of each month"),
worked out from the Housing history with nothing to set up (`core` Rent.kt).

- **One switch point.** `buildDatabase` gives Housing purchases and refunds the kind `HOUSING` in memory only, so
  every regular-spending check leaves them out. The saved kind stays on the part (`storedKind`) for the CSV; edits
  and change files only ever see `spend` and `refund`.
- **The switch** *Count housing as regular spending* (Accounts, Data and sync) is a settings change like a budget
  (`set-housing-regular`, `housingIsRegular` in `app-settings.json`). It is off by default, rebuilds the database
  at once, and turns every "+ housing" and every rent dip off. The morning summary reads the same setting.
- **Widgets.** Spendable, Spent and Budgets name housing beside the one-time line when the widget is wide enough,
  on a line of its own when it is only tall enough, and never in the one-row layout.

## Lock FinTrack

**Accounts → Lock FinTrack** asks for your fingerprint (or face, or the phone's PIN) when the app opens,
and again when you come back after more than a minute away, using Android's own prompt, the same one
Samsung's apps use. Turning it on asks for your fingerprint first, so it can't lock you out. While it's
on, the Recents screen shows a blank card. The widgets and the morning notification aren't covered by it:
they follow Hide amounts and the lock-screen notification setting.

## Export a PDF or a CSV

The download button in the top bar of every page (it opens on the period you are looking at), **Accounts → Export**,
**Insights → Spending report → Make a PDF report**, or the download button on Year in review. The same
report as the website's: the totals (with "+ $389.00 one-time" under Spent), spending by category (with its
hatched One-time row) and by merchant, the table of every merchant, a table of the one-time purchases,
and optionally the full transaction history (off by default; transfers, card payments and investing
moves between your own accounts are left out). Pick a month, a year, all time or any range of days, then
**Share** (Drive, Gmail, Samsung Notes…) or **Download** (to the phone's Downloads folder). It comes out
in the app's light or dark theme. As on the website's report, the "fintrack.parjanya.me" in each page's
footer is a real link: Android's PDF writer can't make one, so it is added to the finished file as a PDF
incremental update (`core/pdf/PdfLinks.kt`, tested on the computer).

Choose **CSV** instead of PDF (the Format chips; PDF is the first choice) and Share or Download make a
spreadsheet file of every transaction in the period, oldest first, the same file as the website's
**Download CSV**, byte for byte (`core/export/TransactionsCsv.kt`, tested against the website's own
code). Transfers, card payments, investing, tuition and cancelled items are all in it, with a Type column;
a split is one row per part. It's UTF-8 with a byte-order mark, so Excel shows ₹ and é correctly, and a text
cell that starts like a formula (`=`, `+`, `-`, `@`, a tab or a carriage return) gets an apostrophe in front so it's
never run as one.

A transaction with a receipt shows the picture in its detail sheet (downloaded from Drive when it is an
image) and an **Open receipt** button that opens the file in Drive.

## The 5 am sync and the morning summary

Once Google Drive is connected, the app downloads the database by itself every morning at about 5 am
(the nightly job finishes around 1 am), with the app closed. Android picks the exact minute to save
battery, and waits for a connection. Opening the app syncs again if the copy is more than 10 minutes old.

Android's "Allow FinTrack to send notifications?" is asked once, right after Google Drive is connected (or at the
next start-up, if Drive was connected before this was added), because the "nightly sync didn't run" heads-up
and the "sign in again" notice need it too. A "no" is remembered and not asked again; **Accounts → Morning
summary** asks on its own if you switch it on later.

Turn on **Accounts → Morning summary** and a notification follows each sync, with the same words as
the ntfy message from `sync/morning_notification.py` (a test checks they match).

**A missed night.** The nightly run is late when `meta.json`'s `updated` is more than 27 hours old (the
website uses the same number):

- A notice on every page says when it last ran, with **Nothing new, hide for a day**. That hides it for 24
  hours on this phone, for that sync only: a newer sync brings it back, and so does a day passing with the
  data still old.
- All four widgets end their label line with a small grey "as of Tue" ("as of 2:55 am" when it's today),
  which turns amber while the notice would show. (Not in the demo.)
- The morning summary starts "FinTrack's data is from Tue and may be out of date." in place of its usual
  first line.
- The 5 am sync posts one discreet heads-up, "FinTrack's nightly sync didn't run. Your numbers may be out
  of date.", once for each missed night, even when the morning summary is switched off.
- The "Open FinTrack to sign in again" notification is posted whenever Google needs you to sign in again,
  whatever the summary switch says.

**A bad download.** Before a download replaces the copy saved on the phone it is checked: each month file's
`n` matches how many transactions it holds, its `month` matches its name, every month in `meta.json` was
downloaded, and no transaction id appears twice. If anything is off, nothing is replaced: the saved copy
stays on screen with "Tonight's data looks incomplete, so FinTrack is showing your saved copy from …".
The copy before the newest one is kept as well (`database-previous`), and is used if the newest can't be read.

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

**Monthly recap.** On the 1st, one notification with last month in one line: "October in one line ·
Spent $1,234.56, 8% less than September, plus $389.00 one-time. Net +$420.00." Spent is regular spending,
compared with the whole month before in the morning summary's words (within 5% it is "about the same as");
one-time purchases are mentioned after it, and Net is money in minus spending, one-time included, as the app's
Net is. Tapping it opens Compare, September against October. It follows the lock-screen rule above: without
amounts it reads "October came in 8% less than September.", and that is all the lock screen ever shows.

- It comes with the first sync on or after the 1st once the nightly run has written the new month: the 5 am
  one, or, if that didn't happen, the first sync in the app. Each month's comes once (the month is remembered
  on the phone). After the 7th it is skipped: by then it isn't news.
- No recap for a month with no data, none in the demo, and no comparison with a month the history only
  starts partway through (after its 7th).
- Its own switch, **Accounts → Monthly recap**, on to begin with, and its own channel (Monthly recap). It only
  arrives when Android allows FinTrack's notifications; Accounts says so when they're off. *Send a sample
  recap* shows last month's straight away (in the demo, the month before the demo's last).

## New since you last looked

Transactions have no "added at" time, so the app keeps its own note of what you've seen: whenever FinTrack
leaves the screen, the ids of every transaction loaded then are saved on the phone (app storage, nothing but
ids; `data/SeenTransactionsFile.kt`). Next time, anything that wasn't in that list is new:

- Each new transaction has a small gold **New** pill on its row, on every page.
- Overview has one quiet line at the top, "12 new since you last looked", which opens Activity with only those
  (from every month, since yesterday's can be last month's on the 1st). Its **New since you last looked** chip
  goes back to everything. Nothing new, no line.
- The marks stay while the app is open, and a sync landing meanwhile adds to them. Coming back after a minute or
  more away clears them; stepping out for less (a receipt in Drive, the share sheet, Google's consent screen)
  keeps them, the same minute Lock FinTrack allows.
- The first run, and the first look at different data (the demo, then Drive), only start the list: nothing is
  marked. Signing out forgets it.

**When a sync lands.** If a sync you're watching (opening the app, Refresh, Sync now) brings transactions that
weren't on screen before it, the phone gives a light tick (One UI's "confirm" on Android 11 and newer) and
"6 new since last night" shows at the top of the page for about eight seconds, or until you move to another
page. It says "since last night" when the nightly run wrote the data between 6 pm yesterday and 6 am today on
the phone's clock, and "6 new from the latest sync" otherwise. No tick for the first download after signing in
(that's everything, not news), for a sync that lands while the app is out of sight, or for the 5 am sync: the
New marks cover those next time you open the app. The tick needs no permission and follows the phone's own
touch-feedback setting. The decisions and the words are in `core/data/NewSince.kt`, tested on the computer.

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
- **Quick capture.** Press and hold the app icon and choose **Note for tonight** to land on Review with
  *Write a note* already open. Or share text to FinTrack from any app (the share sheet's FinTrack entry)
  and the note box opens with that text in it.
- **Note for tonight on the home screen.** **Add to home screen** under *Write a note* (or the row in Accounts,
  under Widget colours) asks One UI to put the shortcut on the home screen, where one tap opens the note box.
  One UI shows its own sheet; tap **Add**, and FinTrack says "Added to your home screen" once the icon is really
  there (the launcher often puts it on the first page with room, not the one you're on). The button leaves
  Review once it's there, and Accounts reads *Added*. On a launcher that can't add shortcuts itself, FinTrack
  says how to do it by hand: press and hold the FinTrack icon, then drag Note for tonight onto the home screen.

The nightly runbook needs no change: a `.txt` whose name doesn't start with "FinTrack app" is already
treated as an override note.

## Share to FinTrack

Share screenshots (a card's activity, say) or a receipt PDF to FinTrack from the gallery, a banking app or
a browser, one or many, and they go into the FinTrack folder in Drive, the inbox tonight's sync reads. Text
shared to FinTrack still opens *Write a note*.

- A sheet asks **"Upload 5 screenshots to FinTrack?"**, with a small picture of each, and **Upload** or
  **Cancel**. Each file keeps its own name (a clash with a file already there becomes `Screenshot (2).png`)
  and its real type. Up to 50 at a time; anything that isn't an image or a PDF is left out.
- Nothing is lost: before the sheet even appears, every file is copied into the app's private storage
  (the gallery's `content://` addresses stop working later). **Cancel** deletes the copies.
- Uploading needs `drive.file`, the same permission as saving notes and edits: Google asks once.
- What can't go now (offline, sign-in needed) waits on the phone and goes at the next sync, the 5 am one
  included, like edits and notes. A notice at the top of every page shows the progress ("Uploading
  screenshots, 2 of 5 done."), then a toast says "Uploaded 5 screenshots. Tonight's sync reads them." and the
  copies are deleted from the phone. Sign out warns about screenshots that haven't gone, as it does for notes.
- Without Drive connected the app says "Connect Google Drive to upload screenshots." (in the demo, "In the
  demo, nothing is uploaded.") and keeps nothing.
- The website has the same thing as **Review → Add screenshots**, which uploads the files you choose
  straight away.

**Snap a receipt.** **Review → Notes for tonight's sync → Snap a receipt** opens the phone's own camera app.
Take the photo and the same sheet asks **"Upload this receipt to FinTrack?"**, with the photo, and **Upload** or
**Cancel**. It goes into the FinTrack folder as `Receipt - Nov 29, 9.35 am.jpg` (named like the notes; a HEIC if
the camera saved one), and from there it travels exactly like a shared screenshot: kept on the phone until it's
in Drive, waiting for the next sync if it can't go now, "Uploaded the receipt. Tonight's sync reads it." once it
has. Backing out of the camera keeps nothing. FinTrack doesn't ask for the camera permission: the camera app
takes the photo and writes it into one file FinTrack hands it, through the same FileProvider the PDF reports
use. In the demo it says "In the demo, nothing is uploaded." before the camera opens; a phone with no camera app
says so instead.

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
the phone, and for `drive.file` once you save a note or an edit. Google needs to know the app first: in the **FinTrack** project in Google Cloud:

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

**Move the consent screen to production.** While the OAuth app is in **Testing**, Google makes you sign in
again every 7 days. Under **Google Auth Platform → Audience**, press **Publish app** (move it to **In
production**). With one user nothing needs verifying: Google just shows an "unverified app" screen once
(*Advanced → Go to FinTrack*), and sign-ins stop expiring. The website uses the same project, so it
benefits too.

If Google does ask you to consent again, at 5 am the app posts "Open FinTrack to sign in again" instead of
syncing (always, whatever the morning summary switch says).

Sign-in, the sync and the fingerprint lock have been checked on the S26 Ultra with a real account.

## Build and install

Needs the Android SDK (Android Studio installs it). From `android/`:

```
gradlew.bat assembleRelease
```

It runs every test first (see *Tests*), and a failing test stops the build, so it needs what the tests
need: Node.js and Python. To build without the
tests, for example offline, add `-Pfintrack.skipReleaseTests=true`.

The APK is `app/build/outputs/apk/release/app-release.apk`. It's the one to put on the phone: shrunk
and optimized, noticeably smoother than a debug build. It's signed with the debug key so it installs
without any key set-up (it's sideloaded, never published).

To install over USB: turn on *Developer options → USB debugging* on the phone, connect it, then
```
adb install -r app/build/outputs/apk/release/app-release.apk
```
Or open the `android` folder in Android Studio and press Run.

## Releases from GitHub

Every push to `main` that changes the app runs `.github/workflows/release.yml`: it first runs every test
(`.github/workflows/android-tests.yml`: core, parity and the app's unit tests), and only if they all
pass builds the release APK and publishes it as a GitHub release named *FinTrack for Android, build N*
(tag `android-build-N`). A push that only changes the website code the parity tests read runs the tests
but builds nothing. Each build's number is one more than the newest `android-build-N` tag (version
0.1.N, versionCode N), so it always installs over the last one. (Until Nov 29 the app lived on its own
`android` branch and the number was the workflow's run number; counting from the tags carried on from
build 11.) The repository is public (since Nov 27), so the releases are too, and the app
can read them without a token.

**Updating from inside the app.** When FinTrack opens or comes back to the front, it asks GitHub for the
newest release (at most every 6 hours, and not again for 15 minutes after a try that got no answer). If that build is newer than the one on the phone, every page shows
*Build 9 is ready to install* with **Install** and **Not now** (Not now hides it until a newer build).
Install downloads `FinTrack-N.apk` with its progress in the notice, then checks it before Android sees it:
the size and sha256 must be the ones GitHub published, and the APK must be FinTrack, that build, and signed
with exactly the same key as the app on the phone; anything else is deleted with a plain message. Then
Android's own installer takes over: the first time it asks you to confirm (later updates may go straight
in), and FinTrack closes while Android puts the new build in place. FinTrack tries to open itself again,
but Android 10 and later often don't allow that, so a discreet notification, "FinTrack updated to build N",
is posted too: tap it to open the app (if notifications are allowed).
The very first Install opens Settings to allow FinTrack to install unknown apps; allow it and tap Install
again. A cancelled download or a cancelled install leaves nothing behind: the part that came down is deleted,
and nothing on the phone changes. **Accounts > About > App version** shows the build and checks GitHub when
tapped. A build made on the PC (versionCode 1) never asks GitHub by itself, since it was put there on
purpose, but tapping App version still works there and offers the newest release. You can still install
by hand: open the release on the phone, download `FinTrack-N.apk` and open it (the first build that has the
in-app update has to go on this way, once).

The APK has to be signed with the same key as the PC builds: Google sign-in only works with the key
registered in Google Cloud, and Android only updates an app with an APK signed by the same key. So
the workflow needs that key once, as the secret `ANDROID_DEBUG_KEYSTORE`. From PowerShell, with the
GitHub CLI signed in:

```
gh secret set ANDROID_DEBUG_KEYSTORE --repo Wizards-god/FinTrack --body ([Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\.android\debug.keystore")))
```

**Keep a copy of `%USERPROFILE%\.android\debug.keystore` somewhere safe and private**: a password
manager's file attachment, or an encrypted USB drive. Not in the repository, and not in plain cloud storage.
It is the only copy of the key. Losing it (a reinstalled Windows, a new PC) means a new key, and a new key has
a new SHA-1, so Google sign-in stops working until you add a new Android client for that SHA-1 in Google
Cloud (see *Connecting Google Drive*), and the phone needs FinTrack uninstalled once before a build signed
with the new key will install. Uninstalling clears the app's data, so anything still waiting on the phone
(notes, edits, screenshots) should be sent first.

Without it the workflow stops with a message saying so, and it also stops if the secret holds any key
but the one above (it compares the key's SHA-1 with `16:1A:6B:…:92:91` before building). The key is
handed to Gradle by its path (`-Pfintrack.keystore`), because Gradle on GitHub's servers would
otherwise make up a debug key of its own, and Google then refuses the sign-in ("code 8").

## Code style

```
gradlew.bat ktlintCheck
```

checks the Kotlin with [ktlint](https://pinterest.github.io/ktlint/) (Android Studio's style; the rules
are in `.editorconfig`), and `gradlew.bat ktlintFormat` fixes what it can by itself. GitHub runs the
check on every push (`.github/workflows/android-lint.yml`). A few rules the code didn't follow when it
was added are switched off in `.editorconfig`, with how to take each one on.

## Tests

```
gradlew.bat test
```

That's every module's tests: `:core:test` (below) and the app module's unit tests
(`:app:test`; it has none yet, so that part passes at once).
GitHub runs the same on every push and pull request that changes the app or the website code the
parity tests read (`.github/workflows/android-tests.yml`), and on `main` the release runs them before it builds.

`:core` holds the records and every money sum, with no Android in it, so its tests run in seconds.
Each test compares the Kotlin with **the website's own code**, which sits next to the app in this
repository: before the tests, Gradle copies `public/js`, `public/demo` and `sync/` into
`core/build/website`, exactly as they are in the checkout (`-Pfintrack.websiteRef=<branch or commit>`
takes them from another commit instead, with `git archive`), then runs
`tools/export-web-answers.mjs`, which loads the real modules from there, runs them on the demo
data (and on small made-up databases built to reach the edge cases) with the clock frozen, and saves
their answers in `core/build/web-answers/`. The tests recompute everything in Kotlin and check it
matches, field by field, to the cent. The answers aren't kept in git: they're made again whenever the
website's code, the demo data or the scripts change, so the tests always check against the website
as it is now. That step needs Node.js, and Python for the morning summary.

233 tests across 41 suites: the database, totals, spending, spendable (including how long it lasts with
one-time purchases left out), the card, formatting, the search language, recurring charges, the 30-day
forecast, patterns, the month-end projection, budgets, merchants, Compare (semesters included), spending by semester, Flow, moves between accounts,
changes and settings made in the app, unusual activity, marked as fine, this week, no-spend streaks,
subscriptions, the year in review, *What could that have been?*, Ask (about 10,700 questions over nine
databases), one-time purchases (the kind, moving in and out, totals, anomalies, Ask), the verse shuffle,
the PDF report's links (on a hand-written PDF read back the way a viewer reads it, and files they must
leave alone), the CSV export (whole files, against the website's), JavaScript-style rounding, the notices at the top of pages, and the morning
summary (against the Python script, including a missed night), the monthly recap (its words, and when it is
sent, waits or is skipped), the "Couldn't apply" card (which refusals
show, their words and titles), the download checks, the widgets' "as of" line, the words for what is
waiting on the phone (screenshots included), the rules for shared screenshots (which files, unique names), Snap a receipt (the photo's name,
JPEG or HEIC from its first bytes, and the sheet's words, which stay the same for shares), which
transactions are new since you last looked (and a sync's "6 new since last night"), and new builds from
GitHub (reading GitHub's real release JSON, which download addresses and redirects are accepted, the size,
sha256 and signing-key checks, every 6 hours but never by itself on a PC build, Not now, and the notice's
words). Those last suites don't compare with the website: it has no updates of its own.

The app keeps its own copies of the website's demo data (`app/src/main/assets/demo`) and verse list
(`app/src/main/assets/verses.json`), so it builds without the website. When either changes on `main`,
`gradlew updateAppCopies` refreshes them; until then `WebsiteCopiesTest` fails, so they can't drift apart.

## Layout

```
android/
  core/                      plain Kotlin: no Android, so it's quick to test
    data/                    the database files, the records with plain names, settings, the search language
    finance/                 the money logic, one file per website module (Totals.kt = totals.js…; ask/ = ask.js)
    verses/                  the verse shuffle bag, and the index of chants (which line is chanted when)
    format/                  money, dates and words, written exactly as the website writes them
    export/                  the periods an export covers, and the CSV of transactions
    notify/MorningSummary.kt the morning summary's words (the same as sync/morning_notification.py)
    notify/MonthlyRecap.kt   the monthly recap's words, and when it is due
    update/                  new builds from GitHub: reading the release, the checks on a download, the words
  app/                       the Android app
    data/                    loading: the demo, the copy saved on the phone, Google sign-in and Drive
    audio/                   the verse chants: fetching a recording once (kept in the app's files), and the one player
    sync/DailySync.kt        the 5 am sync
    notify/Notifier.kt       notifications, and the lock-screen check
    notify/HeadsUps.kt       which heads-ups are due after a sync (unusual activity, budgets, forecast)
    notify/MonthlyRecaps.kt  sends last month's recap after a sync, once, in the first week of a month
    data/Notes.kt            notes for the nightly sync: kept on the phone, sent to the FinTrack folder
    data/ScreenshotQueue.kt  images and PDFs shared to FinTrack: copied onto the phone, then uploaded to Drive
    data/EditQueues.kt       edits made in the app that haven't reached Drive yet
    export/                  the PDF spending report, and the sheet that makes and shares it (or the CSV)
    security/                Lock FinTrack: the fingerprint prompt and the lock screen
    widget/                  the four home-screen widgets, and their shared colours (WidgetStyle.kt)
    update/                  the new-build notice: asking GitHub, downloading, checking the APK, installing it
    ui/theme/                colors, text, fonts, sizes and motion: the One UI look, all in one place
    ui/components/           the pieces pages are built from: page frame, cards, rows, tab bar, buttons
    ui/charts/               bars and the line chart
    ui/screens/              one folder per page
  tools/                     the script that records the website's answers for the tests
```
