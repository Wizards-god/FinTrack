// "Next 30 days" on Spendable: where spendable money is heading if you spend like you usually do,
// with the bills and income it expects and a warning if money gets tight.
// The same card as the website's (forecastCard in public/js/views/spendable.js).

package me.parjanya.fintrack.ui.screens.spendable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.core.finance.SpendableForecast
import me.parjanya.fintrack.core.finance.WarningLevel
import me.parjanya.fintrack.core.format.countOf
import me.parjanya.fintrack.core.format.formatBalance
import me.parjanya.fintrack.core.format.formatMoney
import me.parjanya.fintrack.core.format.formatShortDate
import me.parjanya.fintrack.ui.charts.ChartBandPoint
import me.parjanya.fintrack.ui.charts.ChartLine
import me.parjanya.fintrack.ui.charts.ChartPoint
import me.parjanya.fintrack.ui.charts.LineChart
import me.parjanya.fintrack.ui.components.AmountText
import me.parjanya.fintrack.ui.components.Card
import me.parjanya.fintrack.ui.components.LabelValueRow
import me.parjanya.fintrack.ui.components.NoteBox
import me.parjanya.fintrack.ui.components.hiddenWhenPrivate
import me.parjanya.fintrack.ui.theme.FinTrackTheme

@Composable
fun ForecastCard(forecast: SpendableForecast) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Card(title = "Next ${forecast.days} days", subtitle = "Where spendable is heading if you spend like you usually do") {
        val warning = forecast.warning
        if (warning != null) {
            val isBelowZero = warning.level == WarningLevel.BELOW_ZERO
            val warningColor = if (isBelowZero) colors.negative else colors.warning
            NoteBox(color = warningColor.copy(alpha = 0.10f), modifier = Modifier.padding(bottom = 14.dp)) {
                Text(
                    text = if (isBelowZero) "Heads up." else "Keep an eye on it.",
                    style = type.secondary.copy(fontWeight = FontWeight.SemiBold),
                    color = warningColor,
                )
                Text(text = warning.message, style = type.secondary, color = colors.text, modifier = Modifier.hiddenWhenPrivate())
            }
        }

        // The chart counts days from 1: day 1 is today, day 31 is thirty days on.
        val path = forecast.path
        LineChart(
            lines = listOf(
                ChartLine(
                    name = "Spendable, expected",
                    color = colors.accent,
                    points = path.mapIndexed { index, point -> ChartPoint(index + 1, point.value) },
                    isDashed = true,
                ),
            ),
            band = path.mapIndexed { index, point -> ChartBandPoint(index + 1, point.low, point.high) },
            dayCount = path.size,
            dayLabel = { day -> formatShortDate(path[day - 1].date) },
            axisLabel = { day -> formatShortDate(path[day - 1].date) },
        )

        Spacer(Modifier.height(10.dp))
        val lowestDay = if (forecast.lowest.date == forecast.today) "today" else formatShortDate(forecast.lowest.date)
        LabelValueRow(
            label = "Lowest point",
            detail = lowestDay,
            value = formatBalance(forecast.lowest.value),
            isAmount = true,
            valueColor = if (forecast.lowest.value < 0) colors.negative else colors.text,
        )
        LabelValueRow(
            label = "In ${countOf(forecast.days, "day")}",
            detail = formatShortDate(path.last().date),
            value = formatBalance(forecast.endValue),
            isAmount = true,
            valueColor = if (forecast.endValue < 0) colors.negative else colors.text,
        )
        LabelValueRow(label = "Everyday spending", detail = "Not counting bills", value = "${formatMoney(forecast.dailySpend)} / day", isAmount = true)

        ExpectedList(
            heading = "Bills coming up",
            items = forecast.bills.map { bill -> Triple(bill.merchant, formatShortDate(bill.date), formatMoney(bill.amount)) },
            emptyMessage = "No recurring bills found in this stretch.",
        )
        ExpectedList(
            heading = "Money coming in",
            items = forecast.income.map { deposit -> Triple(deposit.label, formatShortDate(deposit.date), formatMoney(deposit.amount)) },
            emptyMessage = "No regular income found, so none is assumed.",
            amountsArePositive = true,
        )

        // One line saying how the numbers are made, so nobody mistakes a guess for a promise.
        val basis = if (forecast.historyDays > 0) {
            "Based on your spending over the last ${countOf(forecast.historyDays, "day")}"
        } else {
            "There isn't enough history yet to know your usual spending"
        }
        Text(
            text = "$basis, plus the recurring bills and regular income found in your history. " +
                "One-off purchases and bills aren't known ahead of time, so treat this as a guide, not a promise.",
            style = type.caption,
            color = colors.faint,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

/** A short list of what the forecast assumed: "Netflix · Nov 12 … $15.49". Each item is (name, day, amount). */
@Composable
private fun ExpectedList(heading: String, items: List<Triple<String, String, String>>, emptyMessage: String, amountsArePositive: Boolean = false) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Column(modifier = Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(text = heading, style = type.sectionHeader, color = colors.accent)
        if (items.isEmpty()) {
            Text(text = emptyMessage, style = type.secondary, color = colors.faint)
        }
        for ((name, day, amount) in items) {
            Row {
                Text(text = name, style = type.body, color = colors.text, modifier = Modifier.weight(1f))
                Text(text = "$day   ", style = type.secondary, color = colors.faint)
                AmountText(text = amount, color = if (amountsArePositive) colors.positive else colors.text)
            }
        }
    }
}
