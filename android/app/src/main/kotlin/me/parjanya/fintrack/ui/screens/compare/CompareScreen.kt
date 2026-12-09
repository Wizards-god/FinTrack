// Compare two periods: two months, two semesters, or any two ranges of days. The totals side by side,
// which categories and places went up or down, and where you spent in one period but not the other.
// The same page as the website's (public/js/views/compare.js).
//
// The website has two dropdowns; here each period is a tappable pill that opens a bottom sheet of
// choices (the months that have data, the semesters that have data, then "Custom dates..." with a From
// and a To day), like One UI's pickers.

package me.parjanya.fintrack.ui.screens.compare

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.finance.CategoryChange
import me.parjanya.fintrack.core.finance.ComparePeriod
import me.parjanya.fintrack.core.finance.ComparedPeriod
import me.parjanya.fintrack.core.finance.MerchantChange
import me.parjanya.fintrack.core.finance.HOUSING_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_GROUP
import me.parjanya.fintrack.core.finance.MerchantSpending
import me.parjanya.fintrack.core.finance.PeriodComparison
import me.parjanya.fintrack.core.finance.Semester
import me.parjanya.fintrack.core.finance.comparePeriods
import me.parjanya.fintrack.core.finance.groupPaletteSlot
import me.parjanya.fintrack.core.finance.netNote
import me.parjanya.fintrack.core.finance.percentChange
import me.parjanya.fintrack.core.finance.periodFromText
import me.parjanya.fintrack.core.finance.rangeText
import me.parjanya.fintrack.core.finance.semesterFromKey
import me.parjanya.fintrack.core.finance.semesterSummaries
import me.parjanya.fintrack.core.format.MINUS_SIGN
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatMonthAndYear
import me.parjanya.fintrack.core.format.formatSignedMoney
import me.parjanya.fintrack.core.format.formatDateWithYear
import me.parjanya.fintrack.core.roundToCents
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.ColorDot
import me.parjanya.fintrack.ui.components.EmptyState
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.FinTrackScreen
import me.parjanya.fintrack.ui.components.HatchedDot
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.RowDivider
import me.parjanya.fintrack.ui.components.SentencePart
import me.parjanya.fintrack.ui.components.SentenceWithAmounts
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.navigation.StandardBarActions
import me.parjanya.fintrack.ui.navigation.Route
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/** Each "Only in ..." list shows this many places, then "and N more". */
private const val ONLY_IN_ONE_PERIOD_SHOWN = 8

/** How little a change can be before it reads as "No change" (floating-point dust, not money). */
private const val LESS_THAN_HALF_A_CENT = 0.005

/** The amount a spending bar can be before it is drawn as empty. */
private const val EMPTY_BAR_AMOUNT = 0.004

/** Which of the two pills opened the sheet. */
private enum class Side { FIRST, SECOND }

/** Which way a change is good news: less spending is good, more money in is good, a count is neither. */
private enum class GoodDirection { DOWN, UP, NEITHER }

/**
 * Compare two periods.
 *
 * @param startFirst the first period a link asked for ("2026-09"), or null for the usual start
 * @param startSecond the second one, the same way
 */
@Composable
fun CompareScreen(page: PageContext, startFirst: String? = null, startSecond: String? = null) {
    val database = page.database

    if (database.transactions.isEmpty()) {
        FinTrackScreen(
            title = "Compare",
            subtitle = "Two periods side by side",
            onBack = page.actions.goBack,
            actions = { StandardBarActions(page) },
        ) {
            item(key = "nothing") {
                Card {
                    EmptyState(
                        title = "Nothing to compare yet",
                        message = "Comparing needs some spending history. Check back once the nightly sync has added some.",
                    )
                }
            }
        }
        return
    }

    // The periods to start with: the ones a link asked for when both can be read (the website's
    // /compare?a=…&b=…), otherwise this month against the month before it (see startingPeriods).
    val startingTexts = remember(database, page.periodSelection.month, startFirst, startSecond) {
        val asked = if (startFirst != null && startSecond != null && periodFromText(startFirst) != null && periodFromText(startSecond) != null) {
            startFirst to startSecond
        } else {
            null
        }
        asked ?: startingPeriods(database, page.periodSelection.month)
    }
    var firstText by rememberSaveable { mutableStateOf(startingTexts.first) }
    var secondText by rememberSaveable { mutableStateOf(startingTexts.second) }
    var sheetSide by remember { mutableStateOf<Side?>(null) }

    // The texts are always ones periodFromText accepts (they come from the sheet), but a fallback keeps this safe.
    val periodA = remember(firstText, startingTexts) { periodFromText(firstText) ?: periodFromText(startingTexts.first)!! }
    val periodB = remember(secondText, startingTexts) { periodFromText(secondText) ?: periodFromText(startingTexts.second)!! }
    val comparison = remember(database, periodA, periodB, page.today) { comparePeriods(database, periodA, periodB, page.today) }
    // The semesters that have any transaction, newest first, for the sheet's Semesters choices.
    val semesters = remember(database, page.today) {
        semesterSummaries(database, page.today).mapNotNull { row -> semesterFromKey(row.key) }
    }

    FinTrackScreen(
        title = "Compare",
        subtitle = "How ${comparison.b.label} compares with ${comparison.a.label}",
        onBack = page.actions.goBack,
        actions = { StandardBarActions(page) },
    ) {
        item(key = "pickers") {
            PeriodPills(
                periodA = periodA,
                periodB = periodB,
                onPickFirst = { sheetSide = Side.FIRST },
                onPickSecond = { sheetSide = Side.SECOND },
            )
        }

        if (periodA.text == periodB.text) {
            item(key = "same-period") {
                NoteBox {
                    Text(
                        text = "That's the same period twice. Pick two different ones to see what changed.",
                        style = FinTrackTheme.type.secondary,
                        color = FinTrackTheme.colors.muted,
                    )
                }
            }
        }

        item(key = "totals") { TotalsTiles(comparison) }
        item(key = "categories") { CategoriesCard(comparison) }
        item(key = "merchants") { MerchantChangesCard(comparison, onOpenMerchant = { key -> page.actions.open(Route.Merchant(key)) }) }
        item(key = "only-in-one") { OnlyInOnePeriodCard(comparison, onOpenMerchant = { key -> page.actions.open(Route.Merchant(key)) }) }
    }

    val openSide = sheetSide
    if (openSide != null) {
        val current = if (openSide == Side.FIRST) periodA else periodB
        PeriodChoiceSheet(
            title = if (openSide == Side.FIRST) "First period" else "Second period",
            months = database.months,
            semesters = semesters,
            current = current,
            onChoose = { newText ->
                if (openSide == Side.FIRST) firstText = newText else secondText = newText
                sheetSide = null
            },
            onDismiss = { sheetSide = null },
        )
    }
}

/**
 * Which two periods to start with, as texts. B is the month you're looking at elsewhere in the app (or
 * the newest month with data), and A is the month with data just before it (or after it, when B is the
 * oldest). With only one month of data there's nothing before it, so its first half is compared with
 * its second half.
 */
private fun startingPeriods(database: Database, selectedMonth: YearMonth): Pair<String, String> {
    val months = database.months

    if (months.size < 2) {
        val onlyMonth = months.firstOrNull() ?: selectedMonth
        val middle = onlyMonth.atDay(15)
        return Pair(rangeText(onlyMonth.atDay(1), middle), rangeText(middle.plusDays(1), onlyMonth.atEndOfMonth()))
    }

    val monthB = if (selectedMonth in months) selectedMonth else months.last()
    val positionOfB = months.indexOf(monthB)
    val monthA = if (positionOfB > 0) months[positionOfB - 1] else months[1]
    return Pair(monthA.toString(), monthB.toString())
}

/* -------------------------------------------------------------------------- */
/* Choosing the periods                                                       */
/* -------------------------------------------------------------------------- */

/** The two pills: [September 2026] → [October 2026]. Tapping one opens its sheet of choices. */
@Composable
private fun PeriodPills(periodA: ComparePeriod, periodB: ComparePeriod, onPickFirst: () -> Unit, onPickSecond: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PeriodPill(label = "First period", period = periodA, onClick = onPickFirst, modifier = Modifier.weight(1f))
        Icon(
            imageVector = FinTrackIcons.ArrowRight,
            contentDescription = "compared with",
            tint = FinTrackTheme.colors.faint,
            modifier = Modifier.size(18.dp),
        )
        PeriodPill(label = "Second period", period = periodB, onClick = onPickSecond, modifier = Modifier.weight(1f))
    }
}

/** One pill: its small label, the period's name, and a chevron that says it opens a list. */
@Composable
private fun PeriodPill(label: String, period: ComparePeriod, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 56.dp)
            .clip(Shapes.inner)
            .background(colors.surface)
            .pressable(onClickLabel = "Choose the ${label.lowercase()}", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = type.caption, color = colors.faint)
            // One line, shrinking a little for a long name ("September 2026", a custom range) rather than wrapping.
            BasicText(
                text = period.label,
                style = type.body.copy(fontWeight = FontWeight.SemiBold, color = colors.text),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = type.body.fontSize, stepSize = 0.5.sp),
            )
        }
        Icon(imageVector = FinTrackIcons.ChevronDown, contentDescription = null, tint = colors.faint, modifier = Modifier.size(18.dp))
    }
}

/**
 * The sheet of choices for one period: each month that has data (newest first, a heading for each
 * year), each semester that has data (newest first), then "Custom dates..." which shows a From and a
 * To day for any range.
 *
 * @param semesters the semesters that have data, newest first
 * @param onChoose gets the period as text: "2026-09", "fall-2026" or "2026-09-01..2026-09-15"
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PeriodChoiceSheet(
    title: String,
    months: List<YearMonth>,
    semesters: List<Semester>,
    current: ComparePeriod,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    // A month the list doesn't have (one with no data, or a range of days) counts as custom dates.
    // A semester never does: it always has its own choice (see semesterChoices).
    val currentIsCustom = current.semester == null && (current.month == null || current.month !in months)
    var isCustomOpen by remember { mutableStateOf(currentIsCustom) }
    var fromDate by remember { mutableStateOf(current.from) }
    var toDate by remember { mutableStateOf(current.to) }
    var dateBeingPicked by remember { mutableStateOf<Side?>(null) }

    // Newest first, the way the sheet is read, grouped under the year.
    val monthsByYear = remember(months) { months.sortedDescending().groupBy { month -> month.year } }

    // The semesters with data. A semester a link asked for that has no data is listed too, in its place
    // by date, so the sheet can show it as chosen (as the website's dropdown does).
    val semesterChoices = remember(semesters, current.semester) {
        val chosen = semesterFromKey(current.semester)
        if (chosen == null || semesters.any { semester -> semester.key == chosen.key }) {
            semesters
        } else {
            (semesters + chosen).sortedByDescending { semester -> semester.from }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 20.dp),
        ) {
            Text(text = title, style = type.cardTitle, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(text = "Pick a month, a semester, or any range of days.", style = type.secondary, color = colors.muted, modifier = Modifier.padding(bottom = 8.dp))

            for ((year, monthsThatYear) in monthsByYear) {
                Text(
                    text = year.toString(),
                    style = type.sectionHeader,
                    color = colors.accent,
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp).semantics { heading() },
                )
                for (month in monthsThatYear) {
                    ChoiceRow(
                        text = formatMonthAndYear(month),
                        isSelected = current.month == month,
                        onClick = { onChoose(month.toString()) },
                    )
                }
            }

            if (semesterChoices.isNotEmpty()) {
                Text(
                    text = "Semesters",
                    style = type.sectionHeader,
                    color = colors.accent,
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp).semantics { heading() },
                )
                for (semester in semesterChoices) {
                    ChoiceRow(
                        text = semester.label,
                        isSelected = current.semester == semester.key,
                        onClick = { onChoose(semester.key) },
                    )
                }
            }

            Text(
                text = "Other",
                style = type.sectionHeader,
                color = colors.accent,
                modifier = Modifier.padding(top = 14.dp, bottom = 2.dp).semantics { heading() },
            )
            ChoiceRow(
                text = if (currentIsCustom) "Custom dates (${current.label})" else "Custom dates…",
                isSelected = currentIsCustom,
                onClick = { isCustomOpen = !isCustomOpen },
            )

            if (isCustomOpen) {
                // From and To start at the period on screen. Both are needed for a range.
                Row(modifier = Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DateField(label = "From", date = fromDate, onClick = { dateBeingPicked = Side.FIRST }, modifier = Modifier.weight(1f))
                    DateField(label = "To", date = toDate, onClick = { dateBeingPicked = Side.SECOND }, modifier = Modifier.weight(1f))
                }
                // Written the other way round, the two days are swapped by periodFromText, so any order works.
                FinTrackButton(
                    text = "Compare these days",
                    style = ButtonStyle.PRIMARY,
                    onClick = { onChoose(rangeText(fromDate, toDate)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                )
            }
        }
    }

    val pickingSide = dateBeingPicked
    if (pickingSide != null) {
        DayPickerDialog(
            initialDate = if (pickingSide == Side.FIRST) fromDate else toDate,
            onPicked = { picked ->
                if (pickingSide == Side.FIRST) fromDate = picked else toDate = picked
                dateBeingPicked = null
            },
            onDismiss = { dateBeingPicked = null },
        )
    }
}

/** One row of the sheet: the choice's name, with a check when it is the one in use. */
@Composable
private fun ChoiceRow(text: String, isSelected: Boolean, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = FinTrackTheme.type.body.copy(fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal),
            color = colors.text,
            modifier = Modifier.weight(1f),
        )
        if (isSelected) {
            Icon(imageVector = FinTrackIcons.Check, contentDescription = "Selected", tint = colors.accent, modifier = Modifier.size(20.dp))
        }
    }
}

/** A box showing a day, with its small label; tapping it opens the day picker. */
@Composable
private fun DateField(label: String, date: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    Column(
        modifier = modifier
            .clip(Shapes.inner)
            .background(colors.surfaceRaised)
            .pressable(onClickLabel = "Choose the $label day", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(text = label, style = type.caption, color = colors.faint)
        Text(text = formatDateWithYear(date), style = type.body.copy(fontWeight = FontWeight.Medium), color = colors.text)
    }
}

/** The calendar a day is picked from. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPickerDialog(initialDate: LocalDate, onPicked: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val colors = FinTrackTheme.colors

    // The picker works in milliseconds at midnight UTC.
    val pickerState = rememberDatePickerState(initialSelectedDateMillis = initialDate.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val millis = pickerState.selectedDateMillis
                    if (millis != null) onPicked(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()) else onDismiss()
                },
            ) { Text(text = "OK", color = colors.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(text = "Cancel", color = colors.muted) } },
        colors = DatePickerDefaults.colors(containerColor = colors.surface),
    ) {
        DatePicker(
            state = pickerState,
            colors = DatePickerDefaults.colors(
                containerColor = colors.surface,
                titleContentColor = colors.muted,
                headlineContentColor = colors.text,
                weekdayContentColor = colors.faint,
                subheadContentColor = colors.muted,
                navigationContentColor = colors.text,
                yearContentColor = colors.text,
                currentYearContentColor = colors.accent,
                selectedYearContentColor = colors.onAccent,
                selectedYearContainerColor = colors.accent,
                dayContentColor = colors.text,
                selectedDayContentColor = colors.onAccent,
                selectedDayContainerColor = colors.accent,
                todayContentColor = colors.accent,
                todayDateBorderColor = colors.accent,
            ),
        )
    }
}

/* -------------------------------------------------------------------------- */
/* Totals                                                                     */
/* -------------------------------------------------------------------------- */

/** The four totals, two to a row: Spent, Money in, Net, Purchases. */
@Composable
private fun TotalsTiles(comparison: PeriodComparison) {
    val a = comparison.a
    val b = comparison.b

    // Spent: when the two periods aren't the same length (a range of 10 days against a whole month, or
    // this month so far), the totals alone mislead, so spending per day is shown for both too.
    var perDayNote: String? = null
    if (a.dayCount != b.dayCount && a.dayCount > 0 && b.dayCount > 0) {
        perDayNote = "${formatMoney(b.spentPerDay)} a day over ${b.dayCount} days, vs ${formatMoney(a.spentPerDay)} over ${a.dayCount}"
    }

    // One-time purchases and housing are not in "Spent", so when either period has any, each period's total is shown under it.
    val hasOneTime = a.totals.oneTime > 0.004 || b.totals.oneTime > 0.004
    val hasHousing = a.totals.housing > 0.004 || b.totals.housing > 0.004
    val apartNotes = mutableListOf<List<SentencePart>>()
    if (hasOneTime) {
        apartNotes.add(
            listOf(
                SentencePart("+ "),
                SentencePart(formatMoney(b.totals.oneTime), isAmount = true),
                SentencePart(" one-time, vs + "),
                SentencePart(formatMoney(a.totals.oneTime), isAmount = true),
                SentencePart(" in ${a.shortLabel}"),
            ),
        )
    }
    if (hasHousing) {
        apartNotes.add(
            listOf(
                SentencePart("+ "),
                SentencePart(formatMoney(b.totals.housing), isAmount = true),
                SentencePart(" housing, vs + "),
                SentencePart(formatMoney(a.totals.housing), isAmount = true),
                SentencePart(" in ${a.shortLabel}"),
            ),
        )
    }

    val spentChange = b.totals.spent - a.totals.spent
    val moneyInChange = b.totals.moneyIn - a.totals.moneyIn

    Column(verticalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            TotalTile(
                label = "Spent",
                valueB = formatMoney(b.totals.spent),
                valueA = formatMoney(a.totals.spent),
                periodA = a,
                change = spentChange,
                goodDirection = GoodDirection.DOWN,
                percent = percentChange(a.totals.spent, spentChange),
                extraNote = perDayNote,
                apartNotes = apartNotes,
                isAmount = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TotalTile(
                label = "Money in",
                valueB = formatMoney(b.totals.moneyIn),
                valueA = formatMoney(a.totals.moneyIn),
                periodA = a,
                change = moneyInChange,
                goodDirection = GoodDirection.UP,
                percent = percentChange(a.totals.moneyIn, moneyInChange),
                isAmount = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
        Row(modifier = Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Metrics.cardGap)) {
            // Net can be below zero, so it shows its sign, and its change has no percent:
            // a percent of a negative number misleads.
            TotalTile(
                label = "Net",
                valueB = formatSignedMoney(b.totals.net),
                valueA = formatSignedMoney(a.totals.net),
                periodA = a,
                change = b.totals.net - a.totals.net,
                goodDirection = GoodDirection.UP,
                percent = null,
                // One-time purchases and housing are in net but not in "Spent", so say so when either period has any (as Overview does).
                apartNotes = if (hasOneTime || hasHousing) {
                    listOf(listOf(SentencePart(netNote(maxOf(a.totals.oneTime, b.totals.oneTime), maxOf(a.totals.housing, b.totals.housing)))))
                } else {
                    emptyList()
                },
                isAmount = true,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
            TotalTile(
                label = "Purchases",
                valueB = b.totals.purchaseCount.toString(),
                valueA = a.totals.purchaseCount.toString(),
                periodA = a,
                change = (b.totals.purchaseCount - a.totals.purchaseCount).toDouble(),
                goodDirection = GoodDirection.NEITHER,
                percent = null,
                isAmount = false,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/**
 * One total for both periods: period B's figure big, then the change and period A's figure underneath.
 *
 * @param isAmount the figures are money (so Hide amounts blurs them) rather than a count
 * @param extraNote an optional second line of small print
 * @param apartNotes optional lines about one-time purchases and housing, each written as parts so only its amounts blur
 */
@Composable
private fun TotalTile(
    label: String,
    valueB: String,
    valueA: String,
    periodA: ComparedPeriod,
    change: Double,
    goodDirection: GoodDirection,
    percent: Int?,
    isAmount: Boolean,
    modifier: Modifier = Modifier,
    extraNote: String? = null,
    apartNotes: List<List<SentencePart>> = emptyList(),
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(modifier = modifier, contentPadding = PaddingValues(Metrics.cardPadding - 4.dp)) {
        Text(text = label, style = type.secondary, color = colors.muted)
        if (isAmount) {
            AmountText(text = valueB, style = type.statNumber, modifier = Modifier.padding(top = 4.dp))
        } else {
            Text(text = valueB, style = type.statNumber, color = colors.text, modifier = Modifier.padding(top = 4.dp))
        }
        ChangeLabel(change = change, goodDirection = goodDirection, percent = percent, isAmount = isAmount)
        Text(
            text = "vs $valueA in ${periodA.shortLabel}",
            style = type.caption,
            color = colors.faint,
            modifier = if (isAmount) Modifier.hiddenWhenPrivate() else Modifier,
        )
        if (extraNote != null) {
            Text(text = extraNote, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 2.dp).hiddenWhenPrivate())
        }
        for (note in apartNotes) {
            SentenceWithAmounts(parts = note, style = type.caption, color = colors.faint, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * "↓ $42.10 (6%)": how far a total moved from period A to period B, green when the move is good
 * news and red when it isn't. "No change" when it hardly moved.
 */
@Composable
private fun ChangeLabel(change: Double, goodDirection: GoodDirection, percent: Int?, isAmount: Boolean) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    if (Math.abs(change) < LESS_THAN_HALF_A_CENT) {
        Text(text = "No change", style = type.caption, color = colors.muted, modifier = Modifier.padding(top = 2.dp))
        return
    }

    val wentDown = change < 0
    val tone = when (goodDirection) {
        GoodDirection.DOWN -> if (wentDown) colors.positive else colors.negative
        GoodDirection.UP -> if (wentDown) colors.negative else colors.positive
        GoodDirection.NEITHER -> colors.muted
    }
    val size = Math.abs(change)
    val sizeText = if (isAmount) formatMoney(size) else size.toInt().toString()
    val percentText = if (percent != null) " (${Math.abs(percent)}%)" else ""

    Row(
        modifier = Modifier
            .padding(top = 2.dp)
            .then(if (isAmount) Modifier.hiddenWhenPrivate() else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = if (wentDown) FinTrackIcons.ArrowDown else FinTrackIcons.ArrowUp,
            contentDescription = if (wentDown) "Down" else "Up",
            tint = tone,
            modifier = Modifier.size(14.dp),
        )
        Text(text = sizeText + percentText, style = type.secondary.copy(fontWeight = FontWeight.Medium), color = tone)
    }
}

/* -------------------------------------------------------------------------- */
/* Categories                                                                 */
/* -------------------------------------------------------------------------- */

/** One row per category: two thin bars (A gray, B in the group's color) and the change, biggest change first. */
@Composable
private fun CategoriesCard(comparison: PeriodComparison) {
    val categories = comparison.categories

    Card(
        title = "By category",
        subtitle = "Gray bar ${comparison.a.shortLabel}, colored bar ${comparison.b.shortLabel} · biggest change first",
    ) {
        // The empty state is for when there is no spending of any kind; one-time purchases and housing alone still get their rows.
        val apart = listOf(
            ApartAmounts(ONE_TIME_CATEGORY, ONE_TIME_GROUP, comparison.a.totals.oneTime, comparison.b.totals.oneTime),
            ApartAmounts(HOUSING_CATEGORY, HOUSING_CATEGORY, comparison.a.totals.housing, comparison.b.totals.housing),
        ).filter { row -> row.a > 0.004 || row.b > 0.004 }
        if (categories.isEmpty() && apart.isEmpty()) {
            EmptyState(title = "No spending in either period", message = "Nothing to compare yet.")
            return@Card
        }

        // Every bar is measured against the biggest amount in either period, so the rows can be compared with each other.
        val largestAmount = maxOf(categories.maxOfOrNull { row -> maxOf(row.a, row.b) } ?: 0.0, 0.01)
        categories.forEachIndexed { index, row ->
            if (index > 0) RowDivider(Modifier.padding(vertical = 10.dp))
            CategoryRow(row, largestAmount)
        }
        if (apart.isNotEmpty()) {
            if (categories.isNotEmpty()) RowDivider(Modifier.padding(vertical = 10.dp))
            ApartRows(apart)
        }
    }
}

/** What one set-apart row (One-time or Housing) holds in each period: [group] picks its color. */
private class ApartAmounts(val label: String, val group: String, val a: Double, val b: Double)

/**
 * The One-time and Housing rows under the categories: no bars (they aren't regular spending), just both amounts
 * and the change, with one note under them.
 */
@Composable
private fun ApartRows(rows: List<ApartAmounts>) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (apartRow in rows) {
            val change = roundToCents(apartRow.b - apartRow.a)
            val row = CategoryChange(
                category = apartRow.label,
                group = apartRow.group,
                a = apartRow.a,
                b = apartRow.b,
                change = change,
                percentChange = percentChange(apartRow.a, change),
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    HatchedDot(colors.paletteColor(groupPaletteSlot(apartRow.group)))
                    Text(
                        text = apartRow.label,
                        style = type.body.copy(fontWeight = FontWeight.Medium),
                        color = colors.text,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${formatMoney(apartRow.a)} → ${formatMoney(apartRow.b)}",
                        style = type.secondary.copy(fontFeatureSettings = "tnum"),
                        color = colors.muted,
                        modifier = Modifier.hiddenWhenPrivate(),
                    )
                }
                CategoryChangeText(row)
            }
        }
        Text(text = "Not in the totals above", style = type.caption, color = colors.faint)
    }
}

/** One category: its name, the two bars, and "$180.00 → $202.20" with the change under it. */
@Composable
private fun CategoryRow(row: CategoryChange, largestAmount: Double) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val groupColor = colors.paletteColor(groupPaletteSlot(row.group))

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            ColorDot(groupColor)
            Text(
                text = row.category,
                style = type.body.copy(fontWeight = FontWeight.Medium),
                color = colors.text,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${formatMoney(row.a)} → ${formatMoney(row.b)}",
                style = type.secondary.copy(fontFeatureSettings = "tnum"),
                color = colors.muted,
                modifier = Modifier.hiddenWhenPrivate(),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.hiddenWhenPrivate()) {
            ThinBar(amount = row.a, largestAmount = largestAmount, color = colors.paletteColor(0))
            ThinBar(amount = row.b, largestAmount = largestAmount, color = groupColor)
        }

        CategoryChangeText(row)
    }
}

/** A bar as long as `amount` is compared with the largest amount. Nothing (or a net refund) draws no bar at all. */
@Composable
private fun ThinBar(amount: Double, largestAmount: Double, color: Color) {
    val fraction = if (amount <= EMPTY_BAR_AMOUNT) 0f else (amount / largestAmount).toFloat().coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(Shapes.pill)
            .background(FinTrackTheme.colors.track),
    ) {
        Box(modifier = Modifier.fillMaxWidth(fraction).fillMaxHeight().background(color))
    }
}

/** "+$22.20 · +41%", green when spending went down. A category new in period B says "new" instead of a percent. */
@Composable
private fun CategoryChangeText(row: CategoryChange) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    if (Math.abs(row.change) < LESS_THAN_HALF_A_CENT) {
        Text(text = "No change", style = type.caption, color = colors.faint)
        return
    }

    // With no spending in period A there's no percent to show: the category is "new" if period B has
    // spending, and a refund on its own gets no label at all.
    var percentText = ""
    if (row.percentChange != null) {
        percentText = " · ${formatSignedPercent(row.percentChange!!)}"
    } else if (row.b > EMPTY_BAR_AMOUNT) {
        percentText = " · new"
    }

    val spentLess = row.change < 0
    Text(
        text = formatSignedMoney(row.change) + percentText,
        style = type.secondary.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
        color = if (spentLess) colors.positive else colors.muted,
        modifier = Modifier.hiddenWhenPrivate(),
    )
}

/** 41 → "+41%", −12 → "−12%" (with a real minus sign). */
private fun formatSignedPercent(percent: Int): String {
    if (percent > 0) return "+$percent%"
    if (percent < 0) return "$MINUS_SIGN${Math.abs(percent)}%"
    return "0%"
}

/* -------------------------------------------------------------------------- */
/* Merchants                                                                  */
/* -------------------------------------------------------------------------- */

/** The places whose spending moved the most, each opening its merchant page. */
@Composable
private fun MerchantChangesCard(comparison: PeriodComparison, onOpenMerchant: (String) -> Unit) {
    Card(
        title = "Biggest changes by merchant",
        subtitle = "${comparison.a.shortLabel} → ${comparison.b.shortLabel} · green means you spent less",
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        if (comparison.merchants.isEmpty()) {
            EmptyState(title = "No changes", message = "You spent the same at every place in both periods.")
            return@Card
        }
        for (merchant in comparison.merchants) {
            MerchantChangeRow(merchant, onClick = { onOpenMerchant(merchant.key) })
        }
    }
}

/** One place: its name, "$40.00 → $62.20" under it, and the change at the right. */
@Composable
private fun MerchantChangeRow(merchant: MerchantChange, onClick: () -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val spentLess = merchant.change < 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Shapes.inner)
            .pressable(onClickLabel = "Open ${merchant.merchant}", onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = merchant.merchant, style = type.rowTitle, color = colors.text, maxLines = 1)
            Text(
                text = "${formatMoney(merchant.a)} → ${formatMoney(merchant.b)}",
                style = type.secondary.copy(fontFeatureSettings = "tnum"),
                color = colors.faint,
                modifier = Modifier.hiddenWhenPrivate(),
            )
        }
        AmountText(text = formatSignedMoney(merchant.change), color = if (spentLess) colors.positive else colors.text)
    }
}

/** Places you spent at in one period but not the other. */
@Composable
private fun OnlyInOnePeriodCard(comparison: PeriodComparison, onOpenMerchant: (String) -> Unit) {
    Card(
        title = "New and gone",
        subtitle = "Places you spent at in one period but not the other",
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = Metrics.cardPadding, bottom = 12.dp),
    ) {
        MerchantListSection("Only in ${comparison.b.shortLabel}", comparison.newMerchants, onOpenMerchant)
        Spacer(Modifier.height(10.dp))
        MerchantListSection("Only in ${comparison.a.shortLabel}", comparison.goneMerchants, onOpenMerchant)
    }
}

/** A short list of merchants with what you spent at each, opening their pages. Long lists end with "and N more". */
@Composable
private fun MerchantListSection(title: String, merchants: List<MerchantSpending>, onOpenMerchant: (String) -> Unit) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Text(
        text = title,
        style = type.sectionHeader,
        color = colors.accent,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp).semantics { heading() },
    )
    if (merchants.isEmpty()) {
        Text(text = "None", style = type.secondary, color = colors.faint, modifier = Modifier.padding(horizontal = 8.dp))
        return
    }

    val shown = merchants.take(ONLY_IN_ONE_PERIOD_SHOWN)
    for (merchant in shown) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(Shapes.inner)
                .pressable(onClickLabel = "Open ${merchant.merchant}", onClick = { onOpenMerchant(merchant.key) })
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(text = merchant.merchant, style = type.body, color = colors.text, maxLines = 1, modifier = Modifier.weight(1f))
            AmountText(text = formatMoney(merchant.total))
        }
    }
    val hiddenCount = merchants.size - shown.size
    if (hiddenCount > 0) {
        Text(text = "and $hiddenCount more", style = type.secondary, color = colors.faint, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
    }
}
