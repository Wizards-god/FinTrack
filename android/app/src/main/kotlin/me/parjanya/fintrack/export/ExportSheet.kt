// The Export sheet: pick a period and a format, then share the file (the system share sheet: Drive,
// Gmail, Samsung Notes…) or save it to Downloads. The format is the PDF spending report (drawn by
// SpendingReport.kt), with every transaction added if you like, or every transaction as a CSV file
// for a spreadsheet (core/export/TransactionsCsv.kt). The same choices as the website's sheet
// (public/js/ui/export-sheet.js), which has a Download PDF and a Download CSV button instead of the
// format chips, since a browser has only the one way to hand over a file.

@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package me.parjanya.fintrack.export

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.export.CSV_MIME_TYPE
import me.parjanya.fintrack.core.export.ReportPeriod
import me.parjanya.fintrack.core.export.csvFileName
import me.parjanya.fintrack.core.export.transactionsCsv
import me.parjanya.fintrack.core.finance.firstTransactionDate
import me.parjanya.fintrack.core.finance.yearsWithData
import me.parjanya.fintrack.core.format.formatDateRange
import me.parjanya.fintrack.core.format.formatMonthName
import me.parjanya.fintrack.ui.components.ButtonStyle
import me.parjanya.fintrack.ui.components.Chip
import me.parjanya.fintrack.ui.components.FinTrackButton
import me.parjanya.fintrack.ui.components.SwitchRow
import me.parjanya.fintrack.ui.components.pressable
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.navigation.PageContext
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics
import me.parjanya.fintrack.ui.theme.Shapes
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

/* -------------------------------------------------------------------------- */
/* The period choices                                                         */
/* -------------------------------------------------------------------------- */

/** What the sheet's period choice can be set to. */
private sealed interface Choice {
    data class Month(val month: YearMonth) : Choice

    data class WholeYear(val year: Int) : Choice

    data object AllTime : Choice

    /** The two dates chosen in the date picker. */
    data object CustomDates : Choice
}

/** What the sheet is busy doing, so its button can say "Preparing…" while the other one waits. */
private enum class ExportAction { SHARE, SAVE }

/** Which file Share and Download make: the PDF spending report (the first choice), or the CSV of every transaction. */
private enum class ExportFormat(val label: String, val mimeType: String) {
    PDF("PDF", PDF_MIME_TYPE),
    CSV("CSV", CSV_MIME_TYPE),
}

/**
 * What the choice starts on: the given year if it has data, otherwise the month on screen (or
 * all time, if that's what is on screen), otherwise the newest month.
 */
private fun startingChoice(page: PageContext, startYear: Int?): Choice {
    val database = page.database
    if (startYear != null && yearsWithData(database).any { year -> year.value == startYear }) return Choice.WholeYear(startYear)
    if (page.periodSelection.isAllTime) return Choice.AllTime
    if (page.periodSelection.month in database.months) return Choice.Month(page.periodSelection.month)
    val newestMonth = database.months.lastOrNull()
    return if (newestMonth != null) Choice.Month(newestMonth) else Choice.AllTime
}

/** The first and last day with any transactions: the limits for the custom dates. Null with no transactions. */
private fun dataDayRange(database: Database): ClosedRange<LocalDate>? {
    val firstDate = firstTransactionDate(database) ?: return null
    val lastDate = database.transactions.first().date // newest first, so [0] is the latest
    return firstDate..lastDate
}

/** The days a choice covers, kept inside the days that have data: what the custom dates show at first. */
private fun datesCoveredBy(choice: Choice, dataDays: ClosedRange<LocalDate>): Pair<LocalDate, LocalDate> {
    val (start, end) = when (choice) {
        is Choice.Month -> choice.month.atDay(1) to choice.month.atEndOfMonth()
        is Choice.WholeYear -> LocalDate.of(choice.year, 1, 1) to LocalDate.of(choice.year, 12, 31)
        Choice.AllTime, Choice.CustomDates -> dataDays.start to dataDays.endInclusive
    }
    return maxOf(start, dataDays.start) to minOf(end, dataDays.endInclusive)
}

/* -------------------------------------------------------------------------- */
/* The sheet                                                                  */
/* -------------------------------------------------------------------------- */

/**
 * The export options in a bottom sheet. The period you're looking at is chosen to begin with, or
 * the year the Year in review page is on when [startYear] is given.
 *
 * Making the file takes a moment, so it's done off the main thread while the button reads
 * "Preparing…". The sheet closes once the file is saved (a toast says where) or handed to the share sheet.
 */
@Composable
fun ExportSheet(
    page: PageContext,
    startYear: Int? = null,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val database = page.database
    val isDark = colors.isDark

    val dataDays = remember(database) { dataDayRange(database) }
    val monthsNewestFirstByYear = remember(database) { database.months.reversed().groupBy { month -> month.year } }
    val years = remember(database) { yearsWithData(database) }

    var choice by remember { mutableStateOf(startingChoice(page, startYear)) }
    var format by remember { mutableStateOf(ExportFormat.PDF) }
    var includeTransactions by remember { mutableStateOf(false) }
    var busyWith by remember { mutableStateOf<ExportAction?>(null) }

    // The custom dates start on the days the first choice covers; picking "Custom dates…" later
    // starts them on whatever was chosen then, until you've picked dates of your own.
    var customDates by remember { mutableStateOf(dataDays?.let { days -> datesCoveredBy(choice, days) }) }
    var hasPickedDates by remember { mutableStateOf(false) }
    var isPickingDates by remember { mutableStateOf(false) }

    /** The period the sheet is set to. */
    fun chosenPeriod(): ReportPeriod {
        val dates = customDates
        return when (val current = choice) {
            is Choice.Month -> ReportPeriod.Month(current.month)
            is Choice.WholeYear -> ReportPeriod.WholeYear(current.year)
            Choice.AllTime -> ReportPeriod.AllTime
            Choice.CustomDates -> if (dates != null) ReportPeriod.Range(minOf(dates.first, dates.second), maxOf(dates.first, dates.second)) else ReportPeriod.AllTime
        }
    }

    fun selectChoice(newChoice: Choice) {
        if (newChoice == Choice.CustomDates && !hasPickedDates && dataDays != null) customDates = datesCoveredBy(choice, dataDays)
        choice = newChoice
    }

    /** Makes the chosen file in the background, then shares it or saves it. */
    fun start(action: ExportAction) {
        if (busyWith != null) return
        busyWith = action

        val period = chosenPeriod()
        val chosenFormat = format
        val withTransactions = includeTransactions
        val fileName = when (chosenFormat) {
            ExportFormat.PDF -> reportFileName(period)
            ExportFormat.CSV -> csvFileName(period)
        }
        val writeReport: (OutputStream) -> Unit = { output ->
            when (chosenFormat) {
                ExportFormat.PDF -> createSpendingReport(database, period, withTransactions, isDark, page.today, page.realToday, output)
                // The text already starts with its byte-order mark, so these are the file's bytes exactly.
                ExportFormat.CSV -> output.write(transactionsCsv(database, period).toByteArray(Charsets.UTF_8))
            }
        }

        scope.launch {
            try {
                when (action) {
                    ExportAction.SHARE -> {
                        val file = withContext(Dispatchers.IO) { writeReportToCache(context, fileName, writeReport) }
                        shareReport(context, file, chosenFormat.mimeType)
                    }
                    ExportAction.SAVE -> {
                        withContext(Dispatchers.IO) { saveReportToDownloads(context, fileName, chosenFormat.mimeType, writeReport) }
                        Toast.makeText(context, "${chosenFormat.label} saved to Downloads", Toast.LENGTH_SHORT).show()
                    }
                }
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (problem: Exception) {
                Toast.makeText(context, "Couldn’t make the ${chosenFormat.label}", Toast.LENGTH_LONG).show()
            } finally {
                busyWith = null
            }
        }
    }

    // While a report is being made the sheet stays put: closing it would stop the work halfway, with
    // no file and no message.
    ModalBottomSheet(
        onDismissRequest = { if (busyWith == null) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { target -> busyWith == null || target != SheetValue.Hidden },
        ),
        shape = Shapes.sheet,
        containerColor = colors.surface,
        scrimColor = colors.scrim,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Metrics.textMargin)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = "Export", style = type.cardTitle, color = colors.text, modifier = Modifier.semantics { heading() })
            Text(
                text = "A tidy PDF spending report, or every transaction as a CSV for a spreadsheet.",
                style = type.secondary,
                color = colors.muted,
            )

            FieldLabel("Period")

            // The months with data, newest first, under a heading for each year.
            for ((year, months) in monthsNewestFirstByYear) {
                Text(text = year.toString(), style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.faint, modifier = Modifier.padding(top = 6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (month in months) {
                        Chip(text = formatMonthName(month), isSelected = choice == Choice.Month(month), onClick = { selectChoice(Choice.Month(month)) })
                    }
                }
            }

            // Whole years, all time and custom dates.
            Text(text = "More", style = type.caption.copy(fontWeight = FontWeight.SemiBold), color = colors.faint, modifier = Modifier.padding(top = 10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (year in years) {
                    Chip(text = "All of ${year.value}", isSelected = choice == Choice.WholeYear(year.value), onClick = { selectChoice(Choice.WholeYear(year.value)) })
                }
                Chip(text = "All time", isSelected = choice == Choice.AllTime, onClick = { selectChoice(Choice.AllTime) })
                if (dataDays != null) {
                    Chip(text = "Custom dates…", isSelected = choice == Choice.CustomDates, onClick = { selectChoice(Choice.CustomDates) })
                }
            }

            // The chosen dates, while "Custom dates…" is the choice. Tapping them opens the picker.
            val shownDates = customDates
            if (choice == Choice.CustomDates && shownDates != null) {
                Row(
                    modifier = Modifier
                        .padding(top = 10.dp)
                        .fillMaxWidth()
                        .clip(Shapes.inner)
                        .background(colors.surfaceRaised)
                        .pressable(onClickLabel = "Change the dates") { isPickingDates = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDateRange(minOf(shownDates.first, shownDates.second), maxOf(shownDates.first, shownDates.second)),
                        style = type.body.copy(fontWeight = FontWeight.Medium),
                        color = colors.text,
                        modifier = Modifier.weight(1f),
                    )
                    Text(text = "Change", style = type.secondary, color = colors.accent)
                }
            }

            // PDF first, and chosen to begin with. Share and Download below make whichever is chosen.
            FieldLabel("Format")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in ExportFormat.entries) {
                    Chip(text = option.label, isSelected = format == option, onClick = { format = option })
                }
            }

            // Only the PDF has a choice to make here: the CSV always has every transaction.
            if (format == ExportFormat.PDF) {
                SwitchRow(
                    title = "Include full transaction history",
                    detail = "Every purchase and money in for the period. Transfers, card payments and investing, which only move money between your own accounts, are left out.",
                    isOn = includeTransactions,
                    onChange = { isOn -> includeTransactions = isOn },
                    modifier = Modifier.padding(top = 14.dp),
                )
            } else {
                Text(
                    text = "Every transaction in the period, oldest first, including transfers, card payments and investing. The Type column says what each one is.",
                    style = type.secondary,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            Row(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FinTrackButton(
                    text = if (busyWith == ExportAction.SHARE) "Preparing…" else "Share",
                    style = ButtonStyle.PRIMARY,
                    enabled = busyWith == null,
                    onClick = { start(ExportAction.SHARE) },
                    modifier = Modifier.weight(1f),
                )
                FinTrackButton(
                    // "Download", as on the website; the file lands in the phone's Downloads folder.
                    text = if (busyWith == ExportAction.SAVE) "Preparing…" else "Download",
                    style = ButtonStyle.TONAL,
                    icon = FinTrackIcons.Download,
                    enabled = busyWith == null,
                    onClick = { start(ExportAction.SAVE) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    if (isPickingDates && dataDays != null) {
        DatesDialog(
            dataDays = dataDays,
            startDates = customDates,
            onPicked = { from, to ->
                customDates = from to to
                hasPickedDates = true
                isPickingDates = false
            },
            onDismiss = { isPickingDates = false },
        )
    }
}

/** A small accent heading above a group of choices, like the labels in the transaction form. */
@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = FinTrackTheme.type.sectionHeader,
        color = FinTrackTheme.colors.accent,
        modifier = Modifier.padding(top = 16.dp).semantics { heading() },
    )
}

/* -------------------------------------------------------------------------- */
/* The custom dates                                                           */
/* -------------------------------------------------------------------------- */

/** The date picker works in milliseconds at midnight UTC; this is a day as that. */
private fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun dayFromPickerMillis(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

/** The picker only lets you tap days from the first transaction to the last, like the website's date boxes' min and max. */
private class DaysWithData(private val days: ClosedRange<LocalDate>) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean = dayFromPickerMillis(utcTimeMillis) in days

    override fun isSelectableYear(year: Int): Boolean = year in days.start.year..days.endInclusive.year
}

/**
 * A range picker in a dialog: tap the first day, then the last (they can be the same day). OK is
 * only offered once both are chosen.
 */
@Composable
private fun DatesDialog(
    dataDays: ClosedRange<LocalDate>,
    startDates: Pair<LocalDate, LocalDate>?,
    onPicked: (from: LocalDate, to: LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = FinTrackTheme.colors

    val pickerState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = startDates?.first?.toPickerMillis(),
        initialSelectedEndDateMillis = startDates?.second?.toPickerMillis(),
        initialDisplayedMonthMillis = startDates?.first?.toPickerMillis(),
        selectableDates = DaysWithData(dataDays),
    )
    val pickedFrom = pickerState.selectedStartDateMillis
    val pickedTo = pickerState.selectedEndDateMillis

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = pickedFrom != null && pickedTo != null,
                onClick = {
                    if (pickedFrom != null && pickedTo != null) onPicked(dayFromPickerMillis(pickedFrom), dayFromPickerMillis(pickedTo))
                },
            ) { Text(text = "OK", color = colors.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(text = "Cancel", color = colors.muted) } },
        colors = DatePickerDefaults.colors(containerColor = colors.surface),
    ) {
        DateRangePicker(
            state = pickerState,
            modifier = Modifier.height(480.dp),
            title = { Text(text = "Custom dates", style = FinTrackTheme.type.cardTitle, color = colors.text, modifier = Modifier.padding(start = 24.dp, top = 16.dp)) },
            colors = DatePickerDefaults.colors(
                containerColor = colors.surface,
                titleContentColor = colors.text,
                headlineContentColor = colors.text,
                weekdayContentColor = colors.muted,
                subheadContentColor = colors.muted,
                dayContentColor = colors.text,
                selectedDayContainerColor = colors.accent,
                selectedDayContentColor = colors.onAccent,
                todayContentColor = colors.accent,
                todayDateBorderColor = colors.accent,
                dayInSelectionRangeContainerColor = colors.accentTint,
                dayInSelectionRangeContentColor = colors.text,
            ),
        )
    }
}
