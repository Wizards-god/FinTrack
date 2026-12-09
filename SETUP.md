# Setting up FinTrack

FinTrack is a static site. It has no server and stores nothing of yours. Once you sign in, it reads your database straight from Google Drive.

You need two things:
- a Google OAuth client ID, so the site may ask for Drive access (read-only, and optionally permission to save your edits: step 6);
- somewhere to host the files. The plan is Vercel at **fintrack.parjanya.me**.

## 1. The Google OAuth client

**Already done:** the client exists, and its ID is in `public/js/config.js`. What's still needed is to add the new addresses (6) and check that the app is locked to you (4–5).

Sign in to Google Cloud with the Google account that owns the FinTrack folder in Drive.

1. Open <https://console.cloud.google.com/>, select the **FinTrack** project, or create it.
2. Go to **APIs & Services → Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **Google Auth Platform** (in the older UI, *OAuth consent screen*) and click **Get started**:
   - App name: `FinTrack`.
   - Audience: **External**.
   - Support and contact email: your address.
4. Under **Audience**, click **Publish app** (**Google Auth Platform → Audience → Publish app**).

   Don't leave it in **Testing**: Google ends a Testing app's sign-ins every 7 days, so you'd be signing in again each week. You don't need Google's verification for personal use. A published one-person app just shows an "unverified app" screen once (see below).

   **Or keep it private:** create the project as a **Personal** one instead. Only the account that created it can sign in, with no 7-day expiry and no warning screen. It needs new client IDs (step 6), and the Android app's too.
5. Under **Data Access → Add or remove scopes**, tick `.../auth/drive.readonly`, then **Update → Save**. That's the only scope FinTrack asks for until you turn on saving (step 6).
6. Under **Clients**, open the **Web application** client (or create one), and add these addresses:

   | Authorized JavaScript origins | Authorized redirect URIs (with the trailing `/`) |
   |---|---|
   | `https://fintrack.parjanya.me` | `https://fintrack.parjanya.me/` |
   | `http://localhost:8383` | `http://localhost:8383/` |

   The redirect URIs are used by the home-screen app on iPhone, which can't use pop-ups. Remove any old GitHub Pages or `localhost:8080` entries you don't use anymore.
7. The client ID goes in `public/js/config.js` as `GOOGLE_CLIENT_ID`. It's safe to commit, because it only names the app.

**The client secret:** FinTrack doesn't use it. Sign-in happens in the browser, so there's nothing to keep a secret. Don't keep it anywhere in this folder. If it ever ended up in a file here, delete that file. You can also reset the secret in the console; FinTrack keeps working.

The first time you connect, Google says **"Google hasn't verified this app"**. That's expected for a personal app that isn't verified: click **Advanced → Go to FinTrack**. You only see it once.

## 2. Host it on Vercel (free)

The repo can stay **private**.

1. Push the code to GitHub (commands below).
2. Sign in at <https://vercel.com> with your GitHub account.
3. Click **Add New → Project**, then **Import** `Wizards-god/FinTrack`. You may need to let Vercel see the private repo.
4. Set:
   - **Framework Preset:** Other
   - **Root Directory:** `./`
   - **Build Command:** none (leave the override off)
   - **Output Directory:** `public`

   `vercel.json` already says `public`, and adds the security headers.
5. Click **Deploy**. From now on, every push to `main` redeploys on its own.
6. Add the domain:
   1. Go to **Settings → Domains** and add `fintrack.parjanya.me`.
   2. If parjanya.me's DNS is managed somewhere else, add the record Vercel shows. Usually that's a **CNAME** with name `fintrack` and value `cname.vercel-dns.com`.
   3. Vercel issues the HTTPS certificate on its own, once the record is live.

**Optional lock:** go to **Settings → Deployment Protection**, choose **Vercel Authentication**, and set the scope to **All Deployments**.
- Then the site itself only opens for you, logged in to Vercel.
- It's free on the Hobby plan.
- The cost: you sign in to Vercel once in each browser, and once in the home-screen app.
- Your data is already safe without this, because it's in your Drive, not on the site. This hides even the welcome screen.

**Why Vercel and not GitHub Pages:**
- Pages from a private repo needs a paid GitHub plan.
- Even then, the published site is public (only Enterprise Cloud can restrict it).
- Vercel serves a private repo for free, sends the security headers in `vercel.json`, and can lock the site.

```bash
git add .
git status        # make sure "New Text Document.txt", sync/NIGHTLY_SYNC.md and _to_delete/ are NOT listed
git commit -m "Restructure FinTrack: public/ + tools/, Vercel hosting"
git push
```

## 3. Put it on your phone

1. Open <https://fintrack.parjanya.me> in Safari (iPhone) or Chrome (Android).
2. Add it to your home screen:
   - Safari: **Share → Add to Home Screen**.
   - Chrome: **⋮ → Add to Home screen**.

It opens full-screen like an app, and it keeps your last-synced data for instant start-up.

## 4. A notification every morning (optional)

After the nightly sync, a short summary arrives on your phone at 6 am, through the free **ntfy** app. You don't need to open FinTrack, sign in, or use email. It looks like this:

> **FinTrack · Friday, Oct 17**
> October is running 15% ahead of September · 2 things need a look

Mondays add how last week compared with the week before. Tapping it opens FinTrack.

1. Install **ntfy** on your phone: App Store (iPhone) or Play Store (Android). No account needed.
2. Make up a private topic name. Anyone who knows it can read the messages, so make it long and random. This prints one:
   ```
   python3 -c "import secrets; print('fintrack-' + secrets.token_urlsafe(16))"
   ```
3. In the ntfy app, tap **+** and subscribe to that topic (server: ntfy.sh).
4. In `sync/NIGHTLY_SYNC.md`, add this as a new step between "### 8. Tidy the inbox" and "### 9. Finish", and renumber "Finish" to "### 10. Finish" (nothing else in the runbook refers to its number). Put your topic in it:

   > ### 9. Morning notification
   > Every night, unless the upload in step 7 failed: write the script under "Morning notification script" (at the end of this file) to `/tmp/fintrack/morning_notification.py`, word for word. If `app-settings.json` exists in the Database folder, read it into `/tmp/fintrack/db/app-settings.json` (undo the markdown escaping the same way as for the database files; it is only read, never uploaded), so the message can mention budgets and know whether housing counts as regular spending. Then run
   > `python3 /tmp/fintrack/morning_notification.py /tmp/fintrack/db <your topic>`.
   > It asks ntfy to deliver the summary at 6:00 am Chicago time. If it prints "Could not reach ntfy" and a link, open that link once with the web fetch tool instead; that sends the same message. A failure here never affects the sync, but mention it in the step 10 summary.

   Then add a `## Morning notification script (/tmp/fintrack/morning_notification.py)` section at the very end, after the Validator, holding the whole of `sync/morning_notification.py`, the same way the runbook carries `validate.py`. In the "## Tools" section, add the web fetch tool to the tools it loads, for the fallback link. Then update the scheduled task with the file (as below).

5. Keep the rest of the runbook in step with the app: in step 1 the sync must **ignore** `app-settings.json` (it is the app's file, not a database file: don't restore, validate, replace or trash it), and in step 3 it needs a handler for the app's change files (`FinTrack app - … .txt`, see section 6), or those edits never get applied. The runbook's own steps 1.1, 3e and 9.2 are the source of truth; copy them from there.
6. To try it straight away on your computer: `python3 sync/morning_notification.py public/demo <your topic> --now` sends a demo message.

The message is **discreet** by default: percentages and counts, no dollar amounts or merchant names, because it shows on your lock screen and passes through ntfy's server. Add `--details` to the command in step 4 if you'd rather see amounts ("Spent $23.40 yesterday · $745.74 so far in October…").

If a budget is over or *on pace to go over*, one more line says so. That pace is a simple estimate (the month so far, carried forward), so it can differ from the budget bars in the app, which also weigh in what you usually spend.

## 5. Run it on your computer or phone (optional)

| Where | How |
|---|---|
| Windows | Double-click `serve.cmd` (it opens the browser too) |
| Mac or Linux | `./serve.sh` |
| Android (Termux) | `pkg install python git`, clone the repo, then `./serve.sh`, and open <http://localhost:8383> in Chrome |

It runs at <http://localhost:8383>, and only this device can reach it. **Try with demo data** works without signing in.

## 6. Let FinTrack save changes (optional)

FinTrack signs in read-only. With one more permission it can save what you change in the app: a category, a note, *Looks right*, budgets, saved searches. Without it, the app still works; it just can't save.

The permission is `drive.file`. It lets FinTrack **create files in your Drive, and change or delete only the files it created itself**. It can't see your other files, and it can't change the database, receipts or screenshots.

**Add the scope in Google Cloud (once):**
1. Open <https://console.cloud.google.com/>, select the **FinTrack** project.
2. Go to **Google Auth Platform → Data Access**, then **Add or remove scopes**.
3. Tick `.../auth/drive.file` ("See, edit, create, and delete only the specific Google Drive files you use with this app"). Keep `.../auth/drive.readonly` ticked.
4. Click **Update**, then **Save**.

The app is published but unverified, so no Google verification is needed. You're the only user, so you can grant it.

**Turn it on in FinTrack:** open **Accounts → Saving changes → Allow**, or just try to save something and the app asks. Google shows a short consent screen once. If an old sign-in doesn't have the new permission yet, you're sent through it once and come straight back.

**What gets written:**
- `FinTrack/Database/app-settings.json`: budgets, items marked as fine, saved searches, the housing switch.
- A small text file in `FinTrack` for each edit (`FinTrack app - Oct 16 Campus Burrito.txt`). The nightly sync applies it (step 3e of the runbook) and moves it to `Processed`. Until then the app shows the edit as waiting, and **Undo** moves the file to Drive's trash.

**If something goes wrong:** with no permission, the edit is applied on your device and sent after you allow saving. If the consent screen says the app isn't allowed that scope, the scope in step 3 wasn't saved; repeat it.

**To take the permission back:** go to <https://myaccount.google.com/permissions>, choose **FinTrack**, and remove its access (this also removes read access; sign in again to read). Files it already made stay in your Drive; delete them yourself if you like. Signing out of FinTrack also forgets that you allowed saving on that device.

## How data gets in

| You do | The nightly sync (12:55 am Chicago time) does |
|---|---|
| Nothing (banks) | Reads new bank transactions and balances from Cashflow, sorts them, and flags anything ambiguous |
| Your phone macro drops the card screenshots into `FinTrack` | Reads the available credit (card owed = $3,000 − available), adds new card transactions, handles reversals, refunds and payments, and checks that the card adds up to the cent |
| Drop a receipt or order page (photo, screenshot, PDF) into `FinTrack` | Matches it to its transaction by amount and date, and writes what you bought onto it (e.g. "Whey protein powder") |
| Drop a `.txt` note into `FinTrack` | Applies each line ("the cash deposit on Aug 17 was from home", "always put Walmart under Groceries") |
| Change something in the app (category, note, *Looks right*, "also for every purchase here") | Reads the small `FinTrack app - …` file the app saved, applies each line by transaction id, and moves it to `Processed`. Until then the app shows the change as waiting |

Each processed file moves to `FinTrack/Processed`, so it's never read twice. The nightly job leaves `Database/app-settings.json` (budgets, saved searches) alone; the app owns it, and the job only reads it for the morning notification's budget line and the housing switch. Tap **Sync** in the app to load the newest database.

The nightly job is a Claude scheduled task that runs in Anthropic's cloud, so **your PC can be off**.
- Its instructions are `sync/NIGHTLY_SYNC.md`. That file names your accounts, family and Drive folders, so `.gitignore` keeps it off GitHub.
- To change what the job does, edit that file, build the prompt (next point) and paste it into the "FinTrack nightly sync" routine yourself. Updating the routine any other way replaces its whole setup.
- `sync/validate.py` checks the database before every upload. The runbook carries an exact copy of it. Given `--previous <folder>` (last night's untouched copy) it also stops a run that quietly lost data: a month that shrank by more than 3, a note or receipt that vanished, a balance that moved with nothing to explain it. `python sync/test_validate.py` tests it.
- After editing the runbook or any script in `sync/`, run `python tools/build_nightly_prompt.py`. It pastes the current `restore.py`, `validate.py` and `morning_notification.py` into the runbook's code blocks, fills in their sha256 lines, stamps a `Runbook version` line, and writes `.claude/nightly-sync-prompt.md` for you to paste into the routine (the runbook itself is left alone). The runbook asks the routine to put that version in its log entry.
- If the nightly sync didn't run, the morning summary says so ("FinTrack's data is from Tue and may be out of date.") once the data is more than 27 hours old.

## Restoring from a backup

The nightly job no longer sends the database files it replaces to Drive's trash. It moves them into `FinTrack/Database/Backups/<date>/` (one folder per night), keeps 60 days of them, and on Sundays also copies `app-settings.json` there.

To go back to an earlier copy:
1. Open `FinTrack/Database/Backups/` and the date you want.
2. Move the files you want back (`meta.json`, `txns-2026-10.json`…) into `FinTrack/Database`.
3. Delete, or move away, the newer bad copy of each one. The app reads the **newest** copy of each file name, so a bad copy that is newer than the one you restored would still win.

Then tap **Sync** in the app. If a download ever fails its checks (a month file cut short or missing, or the same transaction twice), the app keeps showing its saved copy and says so, instead of showing numbers that may be wrong.
