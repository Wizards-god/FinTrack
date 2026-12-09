# FinTrack

My personal finance tracker for college. It works on my phone and my laptop.

Every night, a scheduled Claude task does this:

1. Pulls bank transactions and balances from Cashflow.
2. Reads my credit-card screenshots, receipts and override notes from Google Drive.
3. Sorts everything into categories and writes a small JSON database to `Drive/FinTrack/Database`.

This web app signs in with Google Drive access and turns that database into charts. It reads Drive by default. If I allow it, it can also save my edits and budgets (see *Saving changes*).

- **Setup and hosting:** [SETUP.md](SETUP.md).
- **Try it without any setup:** run it locally and choose *Try with demo data*, or open `/?demo`.
- **About, privacy and terms:** `/about`, `/privacy` and `/terms` on the site (`public/about.html`, `privacy.html`, `terms.html`).

## What it shows

| Page | What's on it |
|---|---|
| **Overview** | Spent this month, pace against last month and where the month is heading, money in (Family Support and other), net, card owed, the **Ask** box, my no-spend streak, **budgets** (how far through each one I am, against the pace of the month), spending by category, recent activity, and anything that needs a look |
| **Spendable** | Cash across my bank accounts minus what I owe on the card, how long it lasts at my recent pace, and **"Next 30 days"**: a forecast of spendable money day by day, with the bills and income it expects and a warning if money gets tight |
| **Activity** | Every transaction, with search, filters and saved searches. A detail sheet shows the receipt, note, split and linked transaction, and links to everything bought at that place |
| **Insights** | This week in a few lines, where the month is heading (with a likely range), unusual activity (possible duplicates, unusually large purchases, categories running high), recurring charges and subscriptions (with price changes), top merchants, when I spend (a calendar, by day of the week, by time of day), and **By semester**: regular spending each semester, per day (so far, for the one under way) and any one-time purchases apart, each linking to Compare against the semester before it (Fall against that year's Spring, Spring against the Fall before), or, when that one has no data, the nearest earlier semester or summer that has some. It also has **What could that have been?**, and links to **Subscription watch**, **No-spend streaks** and the **year in review** |
| **Flow** | Where money came from and went (Sankey), monthly spending by group, moves between accounts, money in vs spending |
| **Accounts** | Balances, the credit card (owed, limit used, how much is itemized), and data and sync settings: notifications, the housing switch, Export (PDF or CSV), Hide amounts and Sign out |
| **Ask** | Plain questions about my money, answered on this device (see below). In the sidebar on a laptop, and from the box on Overview on a phone |
| **Review** | Flagged transactions (fix them right there, or tap *Looks right*), changes waiting for tonight's sync, unusual activity to check or mark as fine, receipts waiting for a match, card stretches no screenshot covers, standing rules, and the sync log |
| **A merchant's page** | Everything at one place: total spent, visits, how often, its share of my spending, month by month, and every purchase. Opens from Insights, Compare, or *All purchases at…* in a transaction's detail sheet |
| **Year in review** | A whole year at a glance: spent and money in, month by month, top categories and places, the biggest purchase, the busiest and quietest month, subscriptions that started or lapsed, fun facts, a comparison with the year before, and a PDF of it all (or a CSV of the year's transactions). Opens from Insights (`/year`) |
| **Compare** | Any two periods side by side, each a month, a semester (`/compare?a=spring-2026&b=fall-2026`) or any range of days (the first half of September against the first half of October, say): the totals (with spending per day when the two aren't the same length), every category, the places that changed the most, and places that are new or gone. Opens from Insights |
| **No-spend streaks** | My current and best run of days without a purchase, a calendar of the past year, and the same for each category ("days since Dining Out"). Opens from Overview and Insights (`/streaks`) |
| **Subscription watch** | Everything that renews and what it costs a year, price rises, trials that turned into charges, new subscriptions, and what I plan to cancel. Opens from Insights (`/subscriptions`) |

Semesters are whole calendar months: Spring is January to May, Summer (its own short period, never folded into a semester) June and July, and Fall August to December. So a semester's total is always exactly the sum of its months anywhere else in the app. One-time purchases follow the usual rule: shown on their own, not in spending or per day.

Merchant, year, Compare, streaks and Subscription watch aren't in the tab bar; while one is open, Insights stays highlighted.

At the foot of every page there's a short verse from Indian scripture, in Sanskrit with an English translation and what it can teach about money or life. A new one comes with each page, and each comes round before any repeats. The list is in `public/js/data/verses.js`, with the page each one's text was checked against.

On a phone the tab bar has six tabs: Review is the flag button in the top bar, next to the theme button, with the same count of things waiting. The theme button goes round Same as device (the default), Light and Dark.

On Review, **Add screenshots** uploads card screenshots, receipts or PDFs you choose straight to the FinTrack folder in Drive (it asks once for permission to save, like edits do, and then you press the button again to choose the files; a file whose name is already in the folder gets a "(2)" added; in the demo nothing is uploaded). **Write a note** saves a few plain-English lines for tonight's sync (a .txt file in the FinTrack folder in Drive, the same as a note from the Android app). In the demo notes just stay on this device. A merchant's page also shows a "Comes back on a schedule" card when it charges you regularly, and the month chart says which month cost most.

## About, Privacy and Terms, and the error pages

`/about` says what FinTrack is and how it works, `/privacy` is the privacy policy and `/terms` the terms of service. They're plain pages in the app's own look (`public/css/pages.css`), linked from the welcome screen, the bottom of Accounts, and the About section of the Android app's Accounts. If the code changes what FinTrack reads, keeps or sends, the privacy policy has to change with it.

Any address that doesn't exist gets `404.html` with a 404 status, and `/429` is an easter egg. Each shows a different line on every visit (`public/js/error-quips.js`). `tools/serve.py` answers missing addresses the same way Vercel does.

## Searching Activity

Type words to find them anywhere in a transaction (merchant, bank text, note, category, receipt, account), or add filters. Mix them freely: every piece has to match. *Search tips* under the search box has the same cheat-sheet.

| Type | Finds |
|---|---|
| `coffee` | the word, anywhere in the transaction |
| `"gas station"` | the whole phrase. Quotes keep spaces together in filters too: `cat:"dining out"` |
| `12.50` | that amount |
| `-starbucks`, `-cat:food` | leaves out whatever the piece after the minus would find. Works with any filter |
| `>50`, `>=50`, `<20`, `<=20`, `=12.50` | by size of the amount, whether money went out or came in |
| `10..50` | between $10 and $50, both included (`50..` and `..50` leave one end open) |
| `cat:food` | a category, or a whole group: `cat:food` finds Dining Out and Groceries |
| `m:target` or `merchant:target` | a merchant |
| `acct:card` | an account |
| `type:refund` | a kind: spend, refund, in, family, income, transfer, card, tuition, invest, void, onetime, housing (`type:spend` doesn't include one-time purchases, or housing while it is set apart; likewise a returned housing deposit is found by `type:housing`, not `type:refund`, while it is set apart) |
| `is:flagged` | also `is:pending`, `is:excluded`, `is:in` (money arrived) and `is:out` (money left) |
| `has:receipt` | also `has:note` and `has:time` |
| `on:2026-09-05` | that day (`on:2026-09` is the whole month) |
| `month:2026-09` | that month |
| `from:2026-09-01 to:2026-09-30` | a date range, both ends included |
| `day:sat` | a day of the week |

A search with a date in it (`on:`, `from:`, `to:`, `month:`) looks through every month, whatever month is picked at the top. Anything the search can't read, like `colour:red`, is named under the search box and skipped; the rest still works. A split transaction matches `cat:` and `type:` when any of its parts does.

Other pages link into Activity with these filters: a day on the Insights calendar opens `on:2026-10-16`, and a category running high opens that category (in the Category dropdown) with `month:2026-10`.

## Saved searches

Once any filter is on, **Save search** keeps the whole set (the search box, the dropdowns and the toggles) under a name, as a chip above the list. Tap a chip to bring those filters back; × deletes it. The chip for the filters on screen is highlighted. Saved searches are kept with the app's settings, so once saving is allowed they follow me to my other devices (see *Saving changes*).

## Saving changes

The app signs in read-only. The first time I try to save something, it asks once for one more permission, `drive.file`: it can create files in my `FinTrack` folder and change **only the files it created itself**. It still can't see anything new in my Drive, and it can't touch the database. Setup is in SETUP.md (step 6).

What it saves:
- **Edits to a transaction:** its category, a note, *Looks right* on a flagged item, and *Also for every purchase at this place* (a standing rule). Each save becomes a small text file in `FinTrack` (`FinTrack app - Oct 16 Campus Burrito.txt`). The change shows at once, marked "applies at tonight's sync", and the nightly job applies it and moves the file to `Processed`. **Undo** moves the file to Drive's trash before then.
- **Settings:** budgets, items marked as fine, saved searches and the housing switch, in one file, `FinTrack/Database/app-settings.json`. The nightly job never edits it.

If I'm offline, haven't allowed saving yet, or I'm in the demo, the change is still applied on this device and sent the next time it can be. In the demo nothing is ever sent.

If the nightly job reads a change or note but can't apply it, Review shows a **Couldn't apply** card with what it was and why, and **Redo** (sends it again; for a note, opens *Write a note* with its text) or **Dismiss** (remembered on this device). Overview's *Needs a look* counts them. On Review, a flagged item has its own **Looks right**, and a list with two or more has **Mark all as right** (it asks first); Overview's flagged rows have **Looks right** too.

## A missed sync, and a bad download

If the nightly sync last wrote the data more than 27 hours ago, a notice says so. **Nothing new, hide for a day** hides it on this device for 24 hours (a newer sync brings it back). Before a download replaces the copy saved on this device it is checked (each month file's count and month match, every month in `meta.json` is there, no transaction id twice). If it fails, the saved copy stays on screen with a notice, and nothing is replaced.

## One-time purchases

A one-off spend (a plane ticket, say) would distort the month, so it goes in its own **One-time** category with its own kind, `one_off`. It stays out of spent this month, per day, pace, projection, budgets, the forecast, streaks and the unusual-activity baselines, but it still shows beside them wherever totals appear: "$851.18 + $389.00 one-time" on Overview, the One-time row ("Not in the totals above", with no bar, so it never shrinks the other bars) under spending by category, Flow, Compare, the year in review, a merchant's page, the PDF, the weekly digest ("Plus $389.00 one-time, not counted.") and Ask ("how much one-time this month", and a "Plus … one-time, not counted" sentence after a spending total). It still counts as money that left my accounts, so Net (money in minus spending) takes it off too, the "Money in vs spending" columns include it, and the card check and Spendable's balance stay right (its "how long it lasts" pace leaves one-time purchases out, and says how much, so one trip doesn't look like money running out; a card payment pays the card's oldest charges first, as a statement does, and only the one-time money it reaches is taken off), and a flight charged twice is still flagged as a possible duplicate.

A one-time purchase remembers the category it came from ("One-time · was Travel", stored as `was` in the database), and moving it back to a spending category restores it. **Edit** can move any purchase in or out, and an *Unusually large* item has a one-tap **Mark as one-time**. Either way it is the usual category change, so nothing new is sent to Drive.

## Housing

Rent would swamp my everyday habits the same way a flight does, so **Housing** (the category of that exact name, not Bills & Subscriptions) is set apart from regular spending like a one-time purchase: "$851.18 + $389.00 one-time + $1,200.00 housing" on Overview, a Housing row ("Not in the totals above", no bar) under spending by category, Flow, Compare, the year in review, a merchant's page (the landlord), the PDF, the weekly digest and Ask ("Plus $389.00 one-time and $1,200.00 housing, not counted."), and Search (`type:housing`). A deposit returned counts as negative housing, and the Housing part of a split is set apart too. It stays out of spent this month, per day, pace, projection, "All spending" budgets, streaks (rent day doesn't break one), the unusual-activity baselines and the morning summary.

What still counts, because the money really left: Net (money in minus spending), Flow, the "Money in vs spending" columns, Spendable's balance, the card check, duplicate-charge detection, and recurring charges (rent is the most regular bill there is, so it still shows under subscriptions, in the weekly "coming up" and as a bill in the 30-day forecast). A budget on the Housing category itself still tracks housing. Asking about the Housing category ("how much on rent") or the landlord by name counts it, since that is what was asked for.

**How long it lasts** leaves rent out of the daily pace (card payments are reduced by the housing charges they paid, oldest charges first, as for one-time), then adds it back as a dip on each rent day: the runway walks forward day by day, taking off the pace each day and the rent on its due day, so "Spendable runs out around Mar 2 if nothing new comes in, counting rent of $1,200.00 on the 1st of each month." Nothing is set up for this. Rent's amount and due days come from the recurring charge found in Housing (its latest amount and next date); with none found, the newest Housing payment of the last two months is assumed to repeat on the same day each month. A split payment is never taken for the rent, only a payment that is wholly Housing. No Housing history means no dips. (The 30-day forecast also no longer lists a late weekly bill twice on the day it is moved to, for every bill, with the setting on or off.) Past three years it says "More than 3 years".

The switch **Count housing as regular spending** (Accounts, saved like budgets in `app-settings.json` as `housingIsRegular`) turns all this off: every number is what it was before housing was set apart, with no "+ housing" anywhere and no rent dips (that would count rent twice). It is off by default. One place does the work: when housing is set apart, the app marks Housing purchases and refunds with a kind of their own, `housing`, in memory only, so every "regular spending" check leaves them out. The database, the changes sent to Drive and the CSV only ever hold `spend` and `refund`, and moving a purchase into or out of Housing is the usual category change. The morning summary reads the same setting from `app-settings.json`.

## Budgets

**Set budgets** on the Overview opens a sheet with every spending category (and a total), each showing what I usually spend; *Use suggestions* fills them in from the last few months. The Overview card then shows each budget as a bar against the pace of the month, with what's left, or what it's on track to reach. The morning notification mentions it when a budget is over or on pace to go over (a simpler estimate than the Overview's bars, so the two can differ).

## Next 30 days

On Spendable, a forecast starts from today's spendable money, takes off my usual everyday spending and each bill on its expected date, and adds income that arrives on a schedule (none is assumed if there isn't any). The band is the likely range. If money would run out or get tight, it says when.

## Asking questions

The **Ask** box takes plain English: "how much did I spend on Uber in March vs April?", "biggest purchase this year", "how many times did I go to Campus Burrito?", "how much is left on dining out?", "coffee this semester", "fall 2026 vs summer 2026", "this fall vs last fall". It works by recognising patterns in the question and running the app's own sums, so it uses no AI service and the question never leaves the device.

Every answer lists exactly what it understood (the subject, the dates), so a wrong reading is easy to spot. If a word can't be placed, it says so rather than answering a different question, and if the dates come before my history starts, it says that rather than reporting $0.

## No-spend streaks

A no-spend day is a finished day with no purchases. Refunds, transfers, tuition and bills that charge on their own don't break a streak (a day with only a bill is drawn differently). Card purchases only arrive through screenshots, so a quiet recent day may just be one the app hasn't been told about: those days show as *not known*, a streak counts only up to where the data reaches, and the page says how far that is.

## Subscription watch

Built on the same detection as Insights' recurring charges. It points out a price rise, a trial that turned into a full-price charge, and anything new. My bank can't show whether I still use something, so it asks "Still using it?", and I answer **Keep** or **Plan to cancel**. A planned cancellation is tracked: if it charges again the page says so, and once it has stopped, and the data reaches far enough to be sure, it counts toward what cancelling has saved. These decisions are saved in `app-settings.json` with my budgets.

## What could that have been?

Turns a total into something to picture: "Dining Out since Jan 1: $412.33. That's about 29 movie tickets." It only looks at spending that's a choice, not rent, bills or groceries. The prices are rough, and I can change the list under **Your comparisons**. **Another one** picks a different comparison.

## Exporting a PDF or a CSV

**Export** (the download button in the laptop sidebar, or the buttons on Accounts, Insights and the year in review) offers two files for the same choice of period. **Download PDF** makes a spending report for a month, a whole year, all time, or any range of dates: the totals, a chart of spending by category, the top merchants, and a table of every merchant. The PDF is made in the browser; nothing is uploaded anywhere. It comes out in whichever theme the app is in when I press Download: white pages in light mode, charcoal pages in dark mode.

**Include full transaction history** adds every transaction in the period, month by month. It's off by default. Even when it's on, transfers, card payments and moves into investments are left out: they only move my own money between my own accounts. Tuition pass-through and cancelled charges are listed, marked as such.

The PDF uses the standard PDF fonts, so characters they don't have (emoji, most non-Latin scripts) print as `?`.

**Download CSV** saves every transaction in the period as a spreadsheet file, oldest first: date, time, merchant, amount, category, the category a one-time purchase came from, type, one-time, account, status, note and the bank's description. Unlike the PDF's history, transfers, card payments, investing, tuition pass-through and cancelled items are all included, and the Type column says what each one is, so a spreadsheet can filter them. A split transaction is one row per part, so sums by category come out right. Amounts are signed from their own account's point of view, with two decimals and no currency sign. The file is UTF-8 with a byte-order mark, so Excel shows ₹ and é correctly, and a text cell that starts with `=`, `+`, `-`, `@`, a tab or a carriage return gets an apostrophe in front so a spreadsheet never runs it as a formula. Like the PDF, it's made in the browser and nothing is uploaded.

## Hiding amounts

The eye button (sidebar, phone top bar, and Accounts) blurs every amount in the app, chart labels and tooltips included, for checking FinTrack on the bus or while sharing my screen. It's remembered on this device and applied before the page draws, so a reload never flashes the real numbers. Press it again to show them. While amounts are hidden, notifications are always discreet (see below).

## The verses, chanted

The verse at the foot of every page has a small play button beside "another verse". Nothing plays or downloads until it is pressed. While a verse is chanted, the line being chanted turns gold and the others dim; stopping it, choosing another verse or leaving the page ends it.

The chants were made with [Vāgdhenu](https://github.com/sharadcodes/vagdhenu), an open-source Sanskrit chanting model from IISc Bengaluru (Prof. Prathosh A. P.; [model card](https://huggingface.co/prathoshap/vagdhenu)). The voice is its author's. Each verse was chanted one line at a time, with a short pause between lines, to the tune Vāgdhenu keeps for its metre: the śloka (anuṣṭubh) for 34 of the 44, the upajāti tune for the triṣṭubh verses (Gita 2.70, Katha 1.2.2 and 1.3.14, Mundaka 3.1.6, Rigveda 10.117.5), vaṃśastha for the jagatī of Rigveda 1.89.1, its prose style for the Taittiriya and Brihadaranyaka passages and Yoga Sutra 2.42, and vasantatilakā for Bhartrihari's āryā, which it has no tune of its own for. It is pārāyaṇa chanting: the Vedic accents (svaras) of the Rigveda and Upanishad verses are not reproduced.

- The recordings are `public/audio/verses/<verse id>.wav` (16-bit mono, 24 kHz), one per verse in `public/js/data/verses.js`.
- `public/audio/verses/index.json` says how long each chant is and when each line starts. `tools/verse_chant_timings.py` writes it by finding the pauses between lines, and tells you if a verse's lines can't be told apart.
- To add a chant for a new verse: add the verse to `verses.js` (and refresh the app's copy with `gradlew updateAppCopies`), chant it a line at a time with Vāgdhenu (seed 60, the verse's lines as separate pieces), save the file as `<verse id>.wav` in that folder, then run `python tools/verse_chant_timings.py` from the top of the repository.
- The page fetches the file with `fetch()` and plays it from a blob address, so the service worker keeps a copy and a chant that has played once plays again offline. A verse with no chant says so quietly instead of failing.
- The Android app plays these same files from the website, so a new chant needs no app update.

## Offline use

The installed app opens without a connection. A small service worker (`public/sw.js`) saves the app's own files once a page has loaded, so offline works from the first visit on, and again straight after an update. Offline, FinTrack shows the copy of the database kept on this device, with a banner saying how old it is. Syncing needs the connection; when it comes back, FinTrack syncs quietly by itself if I'm signed in. Google Fonts can't load offline, so the text falls back to the system font.

## Notifications

Turn them on in **Accounts → Data & sync**, or at the bottom of *This week* on Insights. FinTrack then sends:

- a note when there's something new and unusual from the past 7 days. An item is never sent twice, and never once I've marked it as fine;
- the weekly summary, once a week, on the first sync on or after Monday.

They're **discreet** by default, because notifications can show on a lock screen: "2 new things to look at", "Your weekly summary is ready", never a merchant or an amount. **Show details** (under Notifications in Accounts) switches to detailed ones: one per unusual item with what and how much (up to 3, then an "N more things" summary), and the summary's actual numbers. Hide amounts always makes them discreet again.

A native Android app could show a safe version on the lock screen and the details once the phone is unlocked (Android's `VISIBILITY_PRIVATE`), but a web app can't: the browser's notification API has no such setting. Android itself can hide what notifications say on the lock screen, in its notification settings.

To be honest about when they arrive: FinTrack has no server, so nothing can wake it up. The notifications come from the app itself: as soon as I open it (from the copy of last night's data saved on this device, no sign-in needed), and again after each sync with Drive (coming back to it after 10 minutes, the connection coming back, or pressing Sync). So they arrive while FinTrack is open or sitting in a background tab, never while it's fully closed. On an iPhone, notifications only work once FinTrack is added to the home screen. They're never sent for the demo. Tapping one opens Insights.

**Every morning, without opening FinTrack:** the nightly sync can also send a short summary to the free ntfy app at 6 am ("October is running 15% ahead of September · 2 things need a look"; Mondays add last week). It's `sync/morning_notification.py`, and SETUP.md (step 4) says how to turn it on.

## How money is counted

| kind | counts as | examples |
|---|---|---|
| `spend` / `refund` | spending (refunds lower it) | Mama Z's, Amazon, Campus Housing |
| `family` | **Family Support** (money in) | transfers from Dad or Mom, cash from home |
| `income` | other money in | Zelle paybacks, interest, bonuses, rewards |
| `tuition` | left out (pass-through) | the tuition part of a wire, and the payment to the university |
| `transfer`, `card_payment` | left out | moves between my own accounts, paying the card |
| `invest` | left out, shown as *invested* | a brokerage |
| `void` | left out | reversals, account-verification micro-deposits |
| `one_off` | its own **One-time** total, outside regular spending | a plane ticket |
| `housing` (in memory only; saved as `spend` or `refund` in the category Housing) | its own **Housing** total, outside regular spending unless the setting counts it | rent, a returned deposit |

A wire that's partly tuition gets split. Say $27,000 arrives and $26,491 goes to the university. The $26,491 is tuition pass-through, and only the $509 left over counts as Family Support.

**Spendable** = cash in my bank accounts − what I owe on the card.
- Cash uses each account's available balance, when the bank gives one.
- The card balance comes from my newest card screenshot.
- Money already moved to a brokerage isn't in any of these accounts, so it never counts.

## Android app

`android/` is a native Android app for the same data, built for a Galaxy on One UI 9. It has every page
and feature the website has (editing included: its changes go through the same change files and
app-settings.json, so the two never disagree), plus four home-screen widgets, app shortcuts, a
fingerprint lock, a sync by itself at about 5 am, and a morning summary notification that keeps amounts
off the lock screen. It doesn't load the website's code: the money logic is translated to Kotlin, and
tests check it against the website's own answers. How to build, install and connect it:
[android/README.md](android/README.md).

## Run it on this computer

| Where | How |
|---|---|
| Windows | Double-click `serve.cmd` |
| Mac, Linux, Termux | `./serve.sh` |
| Anywhere | `python3 tools/serve.py` |

Either way it runs at <http://localhost:8383>. It only listens on this device and sends the same security headers as the live site.

## Project layout

```
public/                    everything the browser loads (this folder is what Vercel serves)
  index.html               the page shell
  about.html, privacy.html, terms.html  the About page, privacy policy and terms (served at /about, /privacy, /terms)
  404.html, 429.html       the not-found page and the /429 easter egg
  sw.js                    the service worker: opens the installed app offline, and opens FinTrack from a notification
  css/app.css              all styles: theme colours, layout, components (from parjanya.me: Poppins, warm paper / charcoal, gold)
  css/pages.css            the extra styles for the About, Privacy, Terms and error pages
  manifest.webmanifest     makes it installable on the home screen
  icons/                   app icons
  demo/                    made-up demo data (tools/make_demo.py rebuilds it)
  audio/verses/            the chanted verses (.wav) and index.json, their line timings
  js/
    app.js                 start-up, page routing, syncing, and every button and click
    config.js              Google client ID and where the database lives (nothing secret)
    theme.js               picks light or dark (the saved choice, else the device's setting) and Hide amounts before the page paints
    fonts.js               loads the Poppins and Sanskrit fonts without making the page wait for them
    icons.js               the SVG icons
    error-quips.js         picks the line shown on the 404 and 429 pages
    core/                  small helpers: number and date formatting, math, DOM, local storage, registering sw.js
    google/                Google sign-in (popup, or redirect on iPhone), Drive reads, and the saving of changes
    data/                  loading the database, and turning its compact JSON into readable records
      offline-store.js     the copy of the database kept on this device (IndexedDB)
      search-query.js      the Activity search language: cat:, >50, on:…
      changes.js           edits made in the app: queue, apply on screen, send to Drive, undo
      notes.js             notes for tonight's sync, written on Review: kept on this device, sent to the FinTrack folder in Drive, undone
      screenshots.js       Add screenshots on Review: images and PDFs uploaded to the FinTrack folder in Drive
      failed-edits.js      changes and notes the nightly sync couldn't apply: the Couldn't apply card, Redo and Dismiss
      download-check.js    the checks a download from Drive must pass before it replaces the saved copy
      settings.js          budgets, items marked as fine, saved searches, subscription decisions, comparisons and the housing switch, kept in app-settings.json
      verses.js            the verses shown at the foot of each page
    finance/               the money logic: totals, spendable, card coverage, moves, money flow
      spending.js          what counts as spending, totals per merchant, and "today" for the numbers
      recurring.js         bills and subscriptions that come back on a schedule
      rent.js              rent and other housing payments to expect, worked out from history (for the runway and the forecast)
      set-apart.js         the words for money kept apart from regular spending ("$389.00 one-time and $1,200.00 housing")
      anomalies.js         unusual activity: big purchases, doubled charges, categories running high
      digest.js            the week in a few sentences
      projection.js        where this month is heading, with a likely range
      patterns.js          when I spend: by day of the week, by time of day, day by day
      merchants.js         everything about one merchant
      budgets.js           how far through each budget I am, suggestions, alerts
      forecast.js          the "Next 30 days" spendable forecast
      year.js              the year in review
      compare.js           two periods side by side (months, semesters or any ranges of days)
      semesters.js         spending by semester: Spring, Summer and Fall as whole months
      streaks.js           no-spend days and streaks, and which days the data can vouch for
      subscriptions.js     Subscription watch: alerts, what to review, what's cancelling
      comparisons.js       "What could that have been?": the list, and what's worth comparing
      ask.js               the Ask box: reading a question, and answering it
    export/                the PDF spending report (a small PDF writer, and the report drawn with it), the CSV of transactions, and the periods both cover
    ui/                    shared pieces: the app frame, period picker, transaction rows and sheet, charts
      charts/heatmap.js    the weekday × time-of-day grid and the calendar
      charts/streak-calendar.js  the no-spend calendar
      export-sheet.js      the Export sheet: the period, and Download PDF or Download CSV
      select-menu.js       the app's own dropdown (the export's period)
      privacy.js           Hide amounts
      notifications.js     what to send after a sync, and sending it
      dismissals.js        unusual items marked as fine
      late-sync-notice.js  "Nothing new, hide for a day" on the late-sync notice
      budgets.js           the budgets card and the budgets sheet
      comparisons.js       the comparison sentences, and the sheet for changing the list
      verse.js             the verse at the foot of each page
      verse-chant.js       fetching and playing a verse's chant, and where it has got to
    views/                 one file per page, including insights.js, merchant.js, compare.js, year.js, streaks.js, subscriptions.js and ask.js
tools/
  serve.py                 the local server behind serve.cmd / serve.sh
  make_demo.py             regenerates public/demo
  verse_chant_timings.py   writes public/audio/verses/index.json: when each line of each chanted verse starts
  build_nightly_prompt.py  builds the prompt to paste into the nightly routine (see SETUP.md)
  test_build_nightly_prompt.py  tests for it; run with `python tools/test_build_nightly_prompt.py`
  lint/                    ESLint for public/ (its own package.json, so Vercel is unaffected); `npm ci` then `npm run lint` there
tests/
  smoke/                   the website smoke test: opens every demo page in a headless browser (its own package.json)
    smoke.spec.js          the checks; the list of pages comes from vercel.json
    a11y-known.json        accessibility problems left as they are for now, each one a rule on one element of one page
    a11y-filter.js         matches axe's findings against that list; tested by a11y-filter.test.js
sync/
  validate.py              checks the database before the nightly job uploads it (--previous also compares with last night's copy)
  test_validate.py         tests for validate.py; run with `python sync/test_validate.py`
  morning_notification.py  the 6 am summary the nightly job sends to the ntfy app
  restore.py               undoes the escaping Drive adds when the nightly job reads a file
  NIGHTLY_SYNC.md          the nightly job's instructions (git-ignored: it names my accounts, family and Drive folders)
SETUP.md                   setting it up, the nightly routine, the morning notification, and restoring from a backup
.github/workflows/         the website's: check.yml (its tests, the demo check, a syntax check of public/js and ESLint) and smoke.yml (the smoke test), on every push and pull request that touches it;
                           the app's: android-tests.yml and android-lint.yml on changes to it, and release.yml, which builds and publishes the APK when main's app changes
.github/scripts/           newest-release.sh: the newest android-build-N tag and its commit, for release.yml
.github/dependabot.yml     weekly update pull requests for the lint and test tools, the workflows, and the app's libraries
.gitattributes             keeps the Gradle start scripts and the app's copies of the demo in the line endings they need
vercel.json                hosting settings: serve public/, page addresses (/about, /privacy, /terms, /429), security headers, and no new deployment when only the app changed
android/                   the native Android app (its own README explains it)
```

There's no build step, and the site itself has no dependencies: nothing is installed to run it. Only the developer tools (`tools/lint` and `tests/smoke`) have their own `package.json`. The only third parties the app loads are Google Fonts (Poppins, and Tiro Devanagari Sanskrit for the verses) and Google Identity Services (sign-in). Its Content Security Policy blocks everything else.

### The smoke test

`tests/smoke` opens every page of the demo (`/<page>?demo`) and the site's own pages (About, Privacy, Terms, 404, 429) in a headless browser, in the computer layout (dark) and the phone layout (light), and fails if:

- a page throws an error, logs one to the console, or asks this site for a file that is missing;
- the app shows "Something went wrong drawing this page", or never draws the page;
- axe finds an accessibility problem (WCAG 2.1 A and AA) that isn't listed in `a11y-known.json`.

It runs on every push and pull request (`.github/workflows/smoke.yml`), needs no accounts, and never contacts another site. To run it on your computer (needs Node and Python):

```
cd tests/smoke
npm ci
npx playwright install chromium
npx playwright test
```

`a11y-known.json` lists the accessibility problems that are left as they are for now, because fixing them would change how the site looks. Each entry is one rule on one element of one page, so a new element breaking the same rule still fails the test. An entry that axe no longer finds fails the test too, which is the reminder to delete it once the problem is fixed. `node --test a11y-filter.test.js` (in `tests/smoke`) tests the matching on its own, with no browser.

## Privacy and security

- **No financial data in this repo.** The only data here is the made-up demo. My real data lives in my own Google Drive.
- **No secrets in this repo.** The Google client ID in `config.js` is public by design: every web app that uses Google sign-in shows it to the browser. The OAuth client *secret* isn't used by FinTrack at all, and `.gitignore` keeps likely secret files out.
- **Limited access.** The app reads Drive with `drive.readonly`. Only if I allow saving does it also get `drive.file`, which lets it create files and change only the files it created itself (my edit notes and `app-settings.json`). It can never change the database or any other file of mine. Only the nightly job writes to the database.
- **Who can sign in.** The Google OAuth app is published (a Testing app's sign-ins expire every 7 days), so anyone with a Google account can sign in, after Google's "unverified app" screen. FinTrack only ever reads that person's own Drive, so they'd find no data of mine (and no `FinTrack` folder of their own unless they set one up). A Personal-mode Google Cloud project is the stricter choice: only its creator's account can sign in, with no expiry and no warning (SETUP.md has the steps).
- **On the device.** The browser keeps a copy of the database in IndexedDB (local storage, where IndexedDB doesn't work), for instant start-up and offline use. **Sign out** (Accounts page) deletes it. The service worker's cache holds only FinTrack's own files, never anything from Google Drive. Changes and settings that haven't been sent yet wait here too. The Hide amounts setting stays in this browser only.
- **Optional extra lock.** Vercel can put the whole site behind a Vercel login (SETUP.md, step 2).
