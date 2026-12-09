// Accounts: balances, the credit card (owed, limit used, how much is itemized), and the app's own
// settings: appearance (with the home screen's Note for tonight shortcut), Hide amounts, data and sync.
// The same page as the website's (public/js/views/accounts.js), plus the settings a phone app needs.

package me.parjanya.fintrack.ui.screens.accounts

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import me.parjanya.fintrack.core.finance.AccountMove
import me.parjanya.fintrack.core.finance.movesBetweenAccounts
import me.parjanya.fintrack.data.drive.driveFolderLink
import me.parjanya.fintrack.ui.charts.Sparkline
import me.parjanya.fintrack.ui.components.CardLink
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import me.parjanya.fintrack.BuildConfig
import me.parjanya.fintrack.FinTrackApplication
import me.parjanya.fintrack.R
import me.parjanya.fintrack.core.format.addTileMessage
import me.parjanya.fintrack.tile.askToAddSpendableTile
import me.parjanya.fintrack.tile.canAskToAddTile
import me.parjanya.fintrack.core.update.CHECKING_FOR_UPDATES
import me.parjanya.fintrack.core.update.appVersionDetail
import me.parjanya.fintrack.core.update.appVersionTitle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.data.WidgetColours
import me.parjanya.fintrack.shortcuts.addNoteToHomeScreen
import me.parjanya.fintrack.shortcuts.rememberNoteOnHomeScreen
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.theme.FONT_CHOICES
import me.parjanya.fintrack.ui.theme.FontChoice
import me.parjanya.fintrack.ui.theme.Shapes
import me.parjanya.fintrack.ui.theme.fontFamilyFor
import me.parjanya.fintrack.core.data.Account
import me.parjanya.fintrack.core.data.DataSource
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.setHousingRegularChange
import me.parjanya.fintrack.core.finance.CardCoverage
import me.parjanya.fintrack.core.finance.Period
import me.parjanya.fintrack.core.finance.amountOwed
import me.parjanya.fintrack.core.finance.cardCoverage
import me.parjanya.fintrack.core.finance.cashIn
import me.parjanya.fintrack.core.finance.isInPeriod
import me.parjanya.fintrack.core.finance.spendableMoney
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.core.format.formatTimeAgo
import me.parjanya.fintrack.core.format.formatTimestamp
import me.parjanya.fintrack.ui.components.ActionRow
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.Meter
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.SectionHeader
import me.parjanya.fintrack.ui.components.SwitchRow
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.screens.spendable.gapText
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.ThemeMode
import java.time.Instant
import java.util.Locale

/** Money in and out of one account over a period. */
private data class AccountFlow(
    val moneyIn: Double = 0.0,
    val moneyOut: Double = 0.0,
    val count: Int = 0,
)

/** Money in and out of each account in the period, counting every kind of transaction (transfers too). */
private fun moneyInAndOutByAccount(database: Database, period: Period): Map<String, AccountFlow> {
    val flows = HashMap<String, AccountFlow>()
    for (transaction in database.transactions) {
        if (!isInPeriod(transaction, period)) continue
        val flow = flows[transaction.accountId] ?: AccountFlow()
        flows[transaction.accountId] = if (transaction.amount > 0) {
            flow.copy(moneyIn = flow.moneyIn + transaction.amount, count = flow.count + 1)
        } else {
            flow.copy(moneyOut = flow.moneyOut - transaction.amount, count = flow.count + 1)
        }
    }
    return flows
}

/** A plain-words verdict on how much of the limit is in use. */
private fun utilizationVerdict(percentUsed: Double): String = when {
    percentUsed < 10 -> "Great"
    percentUsed < 30 -> "Healthy"
    percentUsed < 50 -> "Getting high"
    else -> "High"
}

@Composable
fun AccountsScreen(page: PageContext) {
    val database = page.database
    val period = page.periodSelection.period
    val money = remember(database) { spendableMoney(database) }
    val flowsByAccount = remember(database, period) { moneyInAndOutByAccount(database, period) }
    val periodName = when (period) {
        is Period.Month -> formatMonthName(period.month)
        is Period.AllTime -> "all time"
    }

    FinTrackScreen(
        title = "Accounts",
        subtitle = "Bank balances sync nightly; the card balance comes from your screenshots",
        actions = { StandardBarActions(page) },
    ) {
        item(key = "cash") {
            Card(contentPadding = PaddingValues(24.dp)) {
                Text(
                    text = "Cash across your accounts",
                    style = FinTrackTheme.type.secondary.copy(fontWeight = FontWeight.Medium),
                    color = FinTrackTheme.colors.muted,
                )
                AmountText(text = formatMoney(money.cash), style = FinTrackTheme.type.heroNumber, modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(12.dp))
                if (money.creditCards.isNotEmpty()) {
                    LabelValueRow(label = "Card owed", value = formatMoney(money.owed), isAmount = true)
                }
                // Like the website's "Spendable $X →": the whole row opens the Spendable tab.
                LabelValueRow(
                    label = "Spendable →",
                    value = formatBalance(money.spendable),
                    isAmount = true,
                    modifier = Modifier.pressable(onClick = { page.actions.open(Route.Spendable) }),
                )
            }
        }

        for (account in money.bankAccounts) {
            item(key = "bank-${account.id}") {
                BankAccountCard(
                    account = account,
                    flow = flowsByAccount[account.id] ?: AccountFlow(),
                    periodName = periodName,
                    // Activity opens already filtered to this account, as the website's link does.
                    onOpenTransactions = { page.actions.open(Route.Activity(query = "acct=${Uri.encode(account.id)}")) },
                )
            }
        }
        for (card in money.creditCards) {
            item(key = "card-${card.id}") { CreditCardCard(database, card) }
        }

        item(key = "appearance-header") { SectionHeader("Appearance and privacy") }
        item(key = "appearance") { AppearanceCard(page) }

        item(key = "data-header") { SectionHeader("Data and sync") }
        item(key = "data") { DataAndSyncCard(page) }

        item(key = "about-header") { SectionHeader("About") }
        item(key = "about") { AboutCard(page) }
    }
}

/** The website's About, Privacy and Terms pages, the same ones its welcome screen and Accounts link to. */
private const val WEBSITE = "https://fintrack.parjanya.me"

/** What FinTrack is, its privacy policy and its terms, each opened in the browser, and which build this is. */
@Composable
private fun AboutCard(page: PageContext) {
    val context = LocalContext.current
    val openPage = { path: String ->
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$WEBSITE$path")))
        } catch (_: ActivityNotFoundException) {
            page.actions.showMessage("No app can open web pages")
        }
    }

    Card(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        ActionRow(
            title = "About FinTrack",
            detail = "What it does and how it works",
            icon = FinTrackIcons.BrandMark,
            onClick = { openPage("/about") },
            showChevron = false,
        )
        ActionRow(
            title = "Privacy policy",
            detail = "Your data stays in your Drive and on your devices",
            icon = FinTrackIcons.Lock,
            onClick = { openPage("/privacy") },
            showChevron = false,
        )
        ActionRow(
            title = "Terms of service",
            detail = "The terms for using FinTrack",
            icon = FinTrackIcons.ExternalLink,
            onClick = { openPage("/terms") },
            showChevron = false,
        )
        AppVersionRow(page)
        // Credit for the voice on the verses (the website's About says the same).
        Text(
            text = "The verses are chanted with Vāgdhenu, an open-source Sanskrit chant model from IISc Bengaluru. The voice is its author's.",
            style = FinTrackTheme.type.caption,
            color = FinTrackTheme.colors.faint,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
        )
    }
}

/**
 * "App version · build 9", which asks GitHub for a newer build when tapped, on any build (a PC build never
 * asks by itself). The answer replaces the line under it; a newer build also shows the notice at the top.
 */
@Composable
private fun AppVersionRow(page: PageContext) {
    val versionCode = BuildConfig.VERSION_CODE.toLong()
    var isChecking by remember { mutableStateOf(false) }
    var answer by remember { mutableStateOf<String?>(null) }

    ActionRow(
        title = appVersionTitle(versionCode),
        detail = if (isChecking) CHECKING_FOR_UPDATES else answer ?: appVersionDetail(versionCode, BuildConfig.VERSION_NAME),
        icon = FinTrackIcons.Sync,
        onClick = {
            if (!isChecking) {
                isChecking = true
                page.actions.checkForUpdates { sentence ->
                    answer = sentence
                    isChecking = false
                }
            }
        },
        showChevron = false,
    )
}

@Composable
private fun BankAccountCard(account: Account, flow: AccountFlow, periodName: String, onOpenTransactions: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val maskPart = if (account.mask.isNotEmpty()) " ··${account.mask}" else ""

    Card(title = account.name, subtitle = "${account.institution}$maskPart · ${account.type.name.lowercase()}") {
        AmountText(text = formatMoney(cashIn(account)), style = type.statNumber.copy(fontSize = type.statNumber.fontSize * 1.25f))
        if (account.syncedAt.isNotEmpty()) {
            Text(text = "Bank data as of ${formatTimestamp(account.syncedAt)}", style = type.secondary, color = colors.faint)
        }
        Spacer(Modifier.height(10.dp))
        LabelValueRow(label = "In ($periodName)", value = formatMoney(flow.moneyIn), isAmount = true)
        LabelValueRow(label = "Out", value = formatMoney(flow.moneyOut), isAmount = true)
        CardLink(text = countOf(flow.count, "transaction"), onClick = onOpenTransactions, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun CreditCardCard(database: Database, card: Account) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val owed = amountOwed(card)
    val limit = card.limit ?: database.card?.limit
    val percentUsed = if (limit != null && limit > 0) minOf(100.0, owed / limit * 100) else null
    val coverage = remember(database) { cardCoverage(database) }
    val readAgo = coverage?.latestSnapshot?.let { snapshot -> formatTimeAgo(snapshot.takenAt, Instant.now()) }.orEmpty()

    // What you owed at each screenshot, oldest first; the trend only shows with two or more readings.
    val owedAtEachScreenshot = database.card?.snapshots.orEmpty().map { snapshot -> snapshot.owed }
    // Money that went into this card, grouped by where it came from.
    val paidFrom = remember(database) {
        movesBetweenAccounts(database, database.transactions).filter { move -> move.to == card.id }
    }

    Card(
        title = card.name,
        subtitle = "Balance read from your card screenshot $readAgo".trim(),
        action = if (owedAtEachScreenshot.size > 1) ({ Sparkline(owedAtEachScreenshot) }) else null,
    ) {
        Text(text = "You owe", style = type.secondary.copy(fontWeight = FontWeight.Medium), color = colors.muted)
        AmountText(text = formatMoney(owed), style = type.statNumber.copy(fontSize = type.statNumber.fontSize * 1.25f))

        if (limit != null) {
            Spacer(Modifier.height(8.dp))
            LabelValueRow(label = "Available credit", value = formatMoney(limit - owed), isAmount = true)
            LabelValueRow(label = "Limit", value = formatMoney(limit), isAmount = true)
        }
        if (percentUsed != null) {
            Spacer(Modifier.height(8.dp))
            Meter(fraction = (percentUsed / 100).toFloat(), color = colors.paletteColor(1))
            LabelValueRow(
                label = "${String.format(Locale.US, "%.1f", percentUsed)}% of your limit used",
                value = utilizationVerdict(percentUsed),
                isStrong = false,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (coverage != null) NotItemizedNote(database, coverage, owed)
        if (paidFrom.isNotEmpty()) PaidFromList(database, paidFrom)
    }
}

/** "Paid from": which accounts the card's payments came out of, how many times, and the total. */
@Composable
private fun PaidFromList(database: Database, paidFrom: List<AccountMove>) {
    SectionTitle("Paid from")
    for (move in paidFrom) {
        LabelValueRow(
            label = "${database.accountName(move.from)} · ${move.count}×",
            value = formatMoney(move.total),
            isAmount = true,
        )
    }
}

/** The small colored heading over a part of a card, like the one in the transaction sheet. */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp).semantics { heading() },
    )
}

/**
 * When payments plus what you owe add up to more than the screenshots have itemized, some card
 * charges haven't been seen yet. Says how much, and which dates still need screenshots.
 */
@Composable
private fun NotItemizedNote(database: Database, coverage: CardCoverage, owed: Double) {
    if (coverage.notItemizedYet <= 1) return
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    val gaps = database.card?.gaps.orEmpty()
    val whatToDo = if (gaps.isNotEmpty()) {
        " No screenshot covers ${gaps.joinToString(" or ") { gap -> gapText(gap.from, gap.to) }} yet; upload screenshots of that stretch and the next sync fills it in."
    } else {
        " Upload screenshots of older card transactions and the next sync fills it in."
    }
    val credits = if (coverage.otherCredits > 0.004) " and ${formatMoney(coverage.otherCredits)} in other credits" else ""

    NoteBox(modifier = Modifier.padding(top = 16.dp)) {
        Text(
            text = "${formatMoney(coverage.notItemizedYet)} of card spending isn't itemized yet.",
            style = type.secondary.copy(fontWeight = FontWeight.SemiBold),
            color = colors.text,
            modifier = Modifier.hiddenWhenPrivate(),
        )
        Text(
            text = "Your payments to the card (${formatMoney(coverage.paid)})$credits plus what you owe now (${formatMoney(owed)}) " +
                "mean about ${formatMoney(coverage.mustHaveBeenCharged)} has gone on this card, but screenshots only show ${formatMoney(coverage.itemized)}.$whatToDo",
            style = type.secondary,
            color = colors.muted,
            modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate(),
        )
    }
}

/** Where the phone's lock-screen notification settings live. Not a public constant, but Samsung and stock Android both answer it. */
private const val NOTIFICATION_SETTINGS_ACTION = "android.settings.NOTIFICATION_SETTINGS"

/**
 * Whether the summary can include amounts. It can only when the phone hides notification content on
 * the lock screen (see Notifier.lockScreenHidesContent); otherwise this row says how to turn that on.
 * It checks again each time you come back to the app, so it updates right after you change the setting.
 */
@Composable
private fun LockScreenPrivacyRow() {
    val context = LocalContext.current
    val notifier = (context.applicationContext as FinTrackApplication).notifier
    var hidesContent by remember { mutableStateOf(notifier.lockScreenHidesContent()) }
    LifecycleResumeEffect(Unit) {
        hidesContent = notifier.lockScreenHidesContent()
        onPauseOrDispose {}
    }

    if (hidesContent == true) {
        ActionRow(
            title = "Amounts only when unlocked",
            detail = "Your lock screen hides notification content, so the summary shows amounts once the phone is unlocked.",
            icon = FinTrackIcons.Lock,
            onClick = {},
            showChevron = false,
        )
    } else {
        ActionRow(
            title = "Amounts are left out",
            detail = "Your phone shows full notification content on the lock screen, so the summary sticks to percentages and counts. " +
                "To see amounts once unlocked, turn on Notifications > Lock screen notifications > Hide content.",
            icon = FinTrackIcons.Lock,
            value = "Settings",
            onClick = {
                val intent = Intent(NOTIFICATION_SETTINGS_ACTION)
                try {
                    context.startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                }
            },
        )
    }
}

/**
 * "Monthly recap": its switch, and a sample while it is on. It is on to begin with, but only arrives when Android
 * allows FinTrack's notifications, so the row says so when they're off. That is checked again each time you come
 * back to the app, as LockScreenPrivacyRow does.
 */
@Composable
private fun MonthlyRecapRows(page: PageContext, isDemo: Boolean) {
    val context = LocalContext.current
    val notifier = (context.applicationContext as FinTrackApplication).notifier
    var canNotify by remember { mutableStateOf(notifier.canNotify()) }
    LifecycleResumeEffect(Unit) {
        canNotify = notifier.canNotify()
        onPauseOrDispose {}
    }

    SwitchRow(
        title = "Monthly recap",
        detail = when {
            isDemo -> "Last month in one line, on the 1st. In the demo, use the sample below."
            page.monthlyRecapEnabled && !canNotify -> "Last month in one line, on the 1st. Notifications are off for FinTrack, so it can't arrive."
            else -> "Last month in one line, on the 1st"
        },
        icon = FinTrackIcons.Calendar,
        isOn = page.monthlyRecapEnabled,
        onChange = page.actions.setMonthlyRecapEnabled,
    )
    if (page.monthlyRecapEnabled) {
        ActionRow(
            title = "Send a sample recap",
            detail = "Last month, as it would arrive on the 1st",
            icon = FinTrackIcons.ArrowRight,
            onClick = page.actions.sendSampleRecap,
            showChevron = false,
        )
    }
}

/** One font choice, its name written in that font. */
@Composable
private fun FontChip(choice: FontChoice, isSelected: Boolean, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    val family = remember(choice.font) { fontFamilyFor(choice.font) }
    Text(
        text = choice.name,
        style = FinTrackTheme.type.secondary.copy(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 14.sp),
        color = if (isSelected) colors.text else colors.muted,
        modifier = Modifier
            .clip(Shapes.pill)
            .background(if (isSelected) colors.accentTint else colors.surface)
            .border(1.dp, if (isSelected) colors.accent else colors.border, Shapes.pill)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    )
}

/** Theme, wallpaper colors, font, widget colours and Hide amounts. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceCard(page: PageContext) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "Theme", style = type.rowTitle, color = colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Same as phone", isSelected = page.themeMode == ThemeMode.SYSTEM, onClick = { page.actions.setThemeMode(ThemeMode.SYSTEM) })
                Chip("Light", icon = FinTrackIcons.Sun, isSelected = page.themeMode == ThemeMode.LIGHT, onClick = { page.actions.setThemeMode(ThemeMode.LIGHT) })
                Chip("Dark", icon = FinTrackIcons.Moon, isSelected = page.themeMode == ThemeMode.DARK, onClick = { page.actions.setThemeMode(ThemeMode.DARK) })
            }
        }

        // The wallpaper's colors only exist from Android 12 on.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SwitchRow(
                title = "Match wallpaper colors",
                detail = "Use your phone's color palette instead of FinTrack gold",
                icon = FinTrackIcons.Palette,
                isOn = page.useWallpaperColors,
                onChange = page.actions.setUseWallpaperColors,
            )
        }
        // The typeface: each choice is shown in its own font, so you can see what you're picking.
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "Font", style = type.rowTitle, color = colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in FONT_CHOICES) {
                    FontChip(choice = choice, isSelected = page.font == choice.font, onClick = { page.actions.setFont(choice.font) })
                }
            }
            val chosen = FONT_CHOICES.firstOrNull { choice -> choice.font == page.font }
            if (chosen != null) Text(text = chosen.description, style = type.secondary, color = colors.faint)
        }

        // The home-screen widgets: the phone's colour palette, or FinTrack's own colours.
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(text = "Widget colours", style = type.rowTitle, color = colors.text)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip(
                    "Phone theme",
                    icon = FinTrackIcons.Palette,
                    isSelected = page.widgetColours == WidgetColours.PHONE_THEME,
                    onClick = { page.actions.setWidgetColours(WidgetColours.PHONE_THEME) },
                )
                Chip(
                    "FinTrack",
                    isSelected = page.widgetColours == WidgetColours.FINTRACK,
                    onClick = { page.actions.setWidgetColours(WidgetColours.FINTRACK) },
                )
            }
            Text(
                text = if (page.widgetColours == WidgetColours.PHONE_THEME) {
                    "Widgets follow your phone's colour palette (Wallpaper and style), like the rest of your home screen"
                } else {
                    "Widgets use FinTrack's gold and charcoal"
                },
                style = type.secondary,
                color = colors.faint,
            )
        }

        // Beside the widgets, the other thing for the home screen: the Note for tonight shortcut (shortcuts/NoteShortcut.kt).
        NoteShortcutRow(page)
        // The Spendable tile in the pull-down shade. Only Android 13 and later can add it from here.
        if (canAskToAddTile()) QuickSettingsTileRow(page)

        SwitchRow(
            title = "Hide amounts",
            detail = "Blur every amount, for the bus or a shared screen",
            icon = if (page.amountsHidden) FinTrackIcons.EyeOff else FinTrackIcons.Eye,
            isOn = page.amountsHidden,
            onChange = page.actions.setAmountsHidden,
        )
        SwitchRow(
            title = "Lock FinTrack",
            detail = "Ask for your fingerprint, face or screen lock when FinTrack opens",
            icon = FinTrackIcons.Lock,
            isOn = page.appLockEnabled,
            onChange = page.actions.setAppLockEnabled,
        )
    }
}

/**
 * "Note for tonight" on the home screen: Add asks One UI's launcher, which shows its own sheet. Once the shortcut
 * is there the row reads Added, and a tap says so rather than adding a second one.
 */
@Composable
private fun NoteShortcutRow(page: PageContext) {
    val context = LocalContext.current
    val isOnHomeScreen = rememberNoteOnHomeScreen()
    ActionRow(
        title = "Note for tonight on the home screen",
        detail = "One tap there opens Write a note",
        icon = FinTrackIcons.Edit,
        value = if (isOnHomeScreen) "Added" else "Add",
        onClick = { addNoteToHomeScreen(context, page.actions.showMessage) },
        showChevron = false,
    )
}

/**
 * "Add to Quick Settings": Android's own prompt to put the Spendable tile in the pull-down shade
 * (tile/SpendableTileService.kt), then a short message with the answer. Android can't say whether the tile is
 * already there, so the row always shows; asking again just says it is.
 */
@Composable
private fun QuickSettingsTileRow(page: PageContext) {
    val context = LocalContext.current
    ActionRow(
        title = "Add to Quick Settings",
        detail = "Spendable in the pull-down shade, hidden while the phone is locked. Tap it for Note for tonight",
        icon = FinTrackIcons.Spendable,
        onClick = {
            askToAddSpendableTile(context, R.drawable.ic_tile_spendable) { outcome ->
                page.actions.showMessage(addTileMessage(outcome))
            }
        },
        showChevron = false,
    )
}

/**
 * Saving changes: whether FinTrack may save what you change here (a category, a budget…) to your
 * Drive, with the website's plain explanation. "Allow" explains the permission first, then asks
 * Google; once allowed there is nothing to press, as on the website. The demo never saves anywhere.
 */
@Composable
private fun SavingChangesRow(page: PageContext, isDemo: Boolean) {
    var isExplaining by remember { mutableStateOf(false) }

    if (isDemo) {
        // Nothing to press in the demo, so a plain row (not an ActionRow) with the website's note.
        LabelValueRow(
            label = "Saving changes",
            detail = "In the demo, changes stay on this phone.",
            value = "Demo: stays on this phone",
        )
        return
    }

    if (page.savingAllowed) {
        LabelValueRow(
            label = "Saving changes",
            detail = "Changes you make are saved to your FinTrack folder in Drive, and the nightly sync applies them.",
            value = "On",
        )
    } else {
        ActionRow(
            title = "Saving changes: Off",
            detail = "Changes you make still show here, and are saved to your Drive once you allow it. " +
                "FinTrack can only add files to its own folder and change those files; it can’t see anything new or touch your database.",
            icon = FinTrackIcons.Edit,
            value = "Allow",
            onClick = { isExplaining = true },
            showChevron = false,
        )
    }

    if (isExplaining) {
        AllowSavingSheet(onAllow = page.actions.allowSaving, onDismiss = { isExplaining = false })
    }
}

/**
 * Housing: whether rent and other housing costs count as regular spending. Off (the default) shows them beside your
 * spending, so one big rent payment doesn't swamp your everyday habits. The switch is a settings change, sent the same
 * way budgets are, and every screen follows it at once (the database is built again, see DatabaseRepository.rebuild).
 */
@Composable
private fun HousingSwitchRow(page: PageContext) {
    val countsAsRegular = page.settings.countsHousingAsRegular
    SwitchRow(
        title = "Count housing as regular spending",
        detail = if (countsAsRegular) {
            "On: housing counts like any other spending."
        } else {
            "Off: rent and other housing costs are shown beside your spending, not in it, so they don’t swamp your everyday habits."
        },
        icon = FinTrackIcons.Spendable,
        isOn = countsAsRegular,
        onChange = { isOn ->
            page.actions.changeSettings(setHousingRegularChange(isOn))
            page.actions.showMessage(if (isOn) "Housing now counts as regular spending" else "Housing is shown beside your spending")
        },
    )
}

@Composable
private fun DataAndSyncCard(page: PageContext) {
    val database = page.database
    val isDemo = database.source == DataSource.DEMO
    val now = Instant.now()
    var isConfirmingSignOut by remember { mutableStateOf(false) }
    val onSignOut = { isConfirmingSignOut = true }

    Card(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)) {
        Column(modifier = Modifier.padding(horizontal = 8.dp)) {
            LabelValueRow(label = "Source", value = if (isDemo) "Demo data" else "Google Drive · FinTrack/Database")
            LabelValueRow(
                label = "Nightly sync",
                detail = formatTimestamp(database.lastSyncAt).ifEmpty { null },
                value = formatTimeAgo(database.lastSyncAt, now),
            )
            LabelValueRow(label = "Loaded here", value = formatTimeAgo(database.fetchedAt, now))
            // The email is remembered from Drive's answer at a sync. Without it, a failed last sync means
            // the sign-in needs renewing (the website's wording); otherwise signed in is all we know.
            val signedIn = when {
                isDemo -> "—"
                page.signedInEmail.isNotEmpty() -> page.signedInEmail
                page.syncStatus is SyncStatus.Failed -> "Session expired; tap Sync"
                else -> "Yes"
            }
            LabelValueRow(label = "Signed in", value = signedIn)
            LabelValueRow(label = "Transactions", value = "${database.transactions.size} across ${countOf(database.months.size, "month")}")
        }

        if (!isDemo) {
            val syncStatus = page.syncStatus
            ActionRow(
                title = if (syncStatus is SyncStatus.Syncing) "Syncing…" else "Sync now",
                detail = when (syncStatus) {
                    is SyncStatus.Failed -> syncStatus.message
                    else -> "Also runs by itself every morning at about 5 am"
                },
                icon = FinTrackIcons.Sync,
                onClick = page.actions.syncNow,
                showChevron = false,
            )
        }

        SavingChangesRow(page, isDemo)
        HousingSwitchRow(page)

        ActionRow(
            title = "Export",
            detail = "A PDF spending report, or a CSV of every transaction",
            icon = FinTrackIcons.Download,
            onClick = page.actions.openExport,
            showChevron = false,
        )
        // The Drive folder the nightly sync reads, opened in the Drive app or the browser.
        if (database.folderId.isNotEmpty()) {
            val context = LocalContext.current
            ActionRow(
                title = "Open database",
                detail = "Your FinTrack/Database folder in Google Drive",
                icon = FinTrackIcons.GoogleDrive,
                onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(driveFolderLink(database.folderId))))
                    } catch (_: ActivityNotFoundException) {
                        page.actions.showMessage("No app can open Drive")
                    }
                },
                showChevron = false,
            )
        }

        SwitchRow(
            title = "Morning summary",
            detail = if (isDemo) {
                "A notification after the daily sync. In the demo, use the sample below."
            } else {
                "A notification after the daily sync, at about 5 am"
            },
            icon = FinTrackIcons.Bell,
            isOn = page.notificationsEnabled,
            onChange = page.actions.setNotificationsEnabled,
        )
        if (page.notificationsEnabled) {
            LockScreenPrivacyRow()
            ActionRow(
                title = "Send a sample now",
                detail = "Lock the phone to see the version without amounts",
                icon = FinTrackIcons.ArrowRight,
                onClick = page.actions.sendSampleNotification,
                showChevron = false,
            )
        }

        MonthlyRecapRows(page, isDemo)

        ActionRow(
            title = "Review",
            detail = if (page.reviewCount > 0) "${countOf(page.reviewCount, "thing")} waiting" else "Nothing waiting on you",
            icon = FinTrackIcons.Review,
            onClick = { page.actions.open(Route.Review) },
        )
        if (isDemo) {
            ActionRow(
                title = "Exit demo",
                detail = "Back to the welcome screen",
                icon = FinTrackIcons.Logout,
                onClick = page.actions.exitDemo,
                showChevron = false,
            )
        } else {
            ActionRow(
                title = "Sign out",
                detail = "Deletes the copy of your data on this phone",
                icon = FinTrackIcons.Logout,
                titleColor = FinTrackTheme.colors.negative,
                onClick = onSignOut, // asks first: anything not sent yet would be deleted
                showChevron = false,
            )
        }
    }
    Spacer(Modifier.height(Metrics.cardGap))

    if (isConfirmingSignOut) {
        SignOutSheet(waiting = page.waitingOnPhone, actions = page.actions, onDismiss = { isConfirmingSignOut = false })
    }
}
