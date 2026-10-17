# FinTrack

My personal finance tracker for college. It works on my phone and my laptop.

Every night, a scheduled Claude task does this:

1. Pulls bank transactions and balances from Cashflow.
2. Reads my credit-card screenshots, receipts and override notes from Google Drive.
3. Sorts everything into categories and writes a small JSON database to `Drive/FinTrack/Database`.

This web app signs in with **read-only** Google Drive access and turns that database into charts.

- **Setup and hosting:** [SETUP.md](SETUP.md).
- **Try it without any setup:** run it locally and choose *Try with demo data*, or open `/?demo`.

## What it shows

| Page | What's on it |
|---|---|
| **Overview** | Spent this month, pace against last month, money in (Family Support and other), net, card owed, spending by category, recent activity, and anything that needs a look |
| **Spendable** | Cash across my bank accounts minus what I owe on the card, and how long it lasts at my recent pace |
| **Activity** | Every transaction, with search and filters. A detail sheet shows the receipt, note, split and linked transaction |
| **Flow** | Where money came from and went (Sankey), monthly spending by group, moves between accounts, money in vs spending |
| **Accounts** | Balances, the credit card (owed, limit used, how much is itemized), and data and sync settings, including Sign out |
| **Review** | Flagged transactions with ready-made override lines, receipts waiting for a match, card stretches no screenshot covers, standing rules, and the sync log |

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

A wire that's partly tuition gets split. Say $27,000 arrives and $26,491 goes to the university. The $26,491 is tuition pass-through, and only the $509 left over counts as Family Support.

**Spendable** = cash in my bank accounts − what I owe on the card.
- Cash uses each account's available balance, when the bank gives one.
- The card balance comes from my newest card screenshot.
- Money already moved to a brokerage isn't in any of these accounts, so it never counts.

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
  css/app.css              all styles: theme colours, layout, components (from parjanya.me: Poppins, warm paper / charcoal, gold)
  manifest.webmanifest     makes it installable on the home screen
  icons/                   app icons
  demo/                    made-up demo data (tools/make_demo.py rebuilds it)
  js/
    app.js                 start-up, page routing, syncing, and every button and click
    config.js              Google client ID and where the database lives (nothing secret)
    theme.js               picks light or dark before the page paints
    icons.js               the SVG icons
    core/                  small helpers: number and date formatting, math, DOM, local storage
    google/                Google sign-in (popup, or redirect on iPhone) and Drive reads
    data/                  loading the database, and turning its compact JSON into readable records
    finance/               the money logic: totals, spendable, card coverage, moves, money flow
    ui/                    shared pieces: the app frame, period picker, transaction rows and sheet, charts
    views/                 one file per page
tools/
  serve.py                 the local server behind serve.cmd / serve.sh
  make_demo.py             regenerates public/demo
sync/
  validate.py              checks the database before the nightly job uploads it
  NIGHTLY_SYNC.md          the nightly job's instructions (git-ignored: it names my accounts, family and Drive folders)
vercel.json                hosting settings: serve public/, security headers
```

There's no build step and there are no dependencies. The only third parties the app loads are Google Fonts (Poppins) and Google Identity Services (sign-in). Its Content Security Policy blocks everything else.

## Privacy and security

- **No financial data in this repo.** The only data here is the made-up demo. My real data lives in my own Google Drive.
- **No secrets in this repo.** The Google client ID in `config.js` is public by design: every web app that uses Google sign-in shows it to the browser. The OAuth client *secret* isn't used by FinTrack at all, and `.gitignore` keeps likely secret files out.
- **Read-only access.** The app can only *read* Drive (`drive.readonly`). Only the nightly job writes to the database.
- **Nobody else can sign in.** The Google OAuth app stays in Testing mode with only my account as a test user, so Google refuses everyone else. Anyone who opens the site sees the welcome screen and nothing more.
- **On the device.** The browser keeps a copy of the database in local storage, for instant start-up. **Sign out** (Accounts page) deletes it.
- **Optional extra lock.** Vercel can put the whole site behind a Vercel login (SETUP.md, step 2).
