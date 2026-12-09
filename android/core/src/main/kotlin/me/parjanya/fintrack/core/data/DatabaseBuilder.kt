// Turns the raw files into the database every screen works with: each record is translated once,
// right after loading, into one with plain names. The same job as public/js/data/records.js.
//
// The file format itself is unchanged (the nightly sync writes it), so nothing in Drive needs migrating.

package me.parjanya.fintrack.core.data

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import me.parjanya.fintrack.core.finance.EXCLUDED_KINDS
import me.parjanya.fintrack.core.finance.HOUSING_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_CATEGORY
import me.parjanya.fintrack.core.finance.ONE_TIME_GROUP
import me.parjanya.fintrack.core.finance.isSpending
import me.parjanya.fintrack.core.roundToCents
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeParseException
import kotlin.math.abs

/** A transaction with no time sorts as the very end of its day, after any that have one. */
private const val SORT_TIME_WHEN_UNKNOWN = "99:99"

/**
 * Builds the database from the raw files joined by [assembleRawDatabase].
 *
 * @param pendingChanges changes made in the app that the nightly sync hasn't applied yet: they're laid
 *   over the data, so a new category or note shows straight away (see Changes.kt)
 * @param housingIsRegular the "count housing as regular spending" setting (AppSettings). Off (the default):
 *   housing purchases and refunds are set apart from regular spending, see [withHousingKind]
 */
fun buildDatabase(raw: RawDatabase, pendingChanges: List<PendingChange> = emptyList(), housingIsRegular: Boolean = false): Database {
    val meta = raw.meta
    val pending = withPendingChanges(raw.transactions, meta.categories, pendingChanges)

    // LinkedHashMaps, so accounts and categories keep the order meta.json lists them in.
    val categories = LinkedHashMap<String, Category>()
    for (rawCategory in categoriesWithOneTime(meta.categories)) {
        categories[rawCategory.name] = Category(rawCategory.name, Kind.fromWireName(rawCategory.kind), rawCategory.group)
    }

    val accounts = LinkedHashMap<String, Account>()
    for (rawAccount in meta.accounts) {
        accounts[rawAccount.id] = toAccount(rawAccount)
    }

    val transactions = pending.transactions
        .mapNotNull { rawTransaction -> toTransaction(rawTransaction, categories, accounts, housingIsRegular) }
        .map { transaction ->
            val pendingOnIt = pending.pendingByTransaction[transaction.id]
            if (pendingOnIt == null) transaction else transaction.copy(pendingChanges = pendingOnIt)
        }
        .sortedByDescending { transaction -> transaction.sortKey } // newest first; ties keep the file's order

    return Database(
        source = raw.source,
        fetchedAt = raw.fetchedAt,
        folderId = raw.folderId,
        ownerName = meta.owner,
        lastSyncAt = meta.updated,
        accounts = accounts,
        categories = categories,
        externalAccounts = meta.external,
        transactions = transactions,
        transactionsById = transactions.associateBy { transaction -> transaction.id },
        months = transactions.map { transaction -> transaction.month }.distinct().sorted(),
        card = meta.card?.let(::toCardDetails),
        rules = meta.rules.map { rawRule -> Rule(rawRule.whenText, rawRule.thenText, isYours = rawRule.src != "default") },
        pendingReceipts = meta.receiptsPending.map(::toPendingReceipt),
        syncLog = meta.log.map { rawEntry -> SyncLogEntry(rawEntry.at, rawEntry.by.ifEmpty { "nightly" }, rawEntry.summary) },
        alerts = meta.alerts.map { rawAlert -> rawAlert.msg },
        pendingChangeList = pending.pendingChangeList,
        processed = meta.processed.map(::toProcessedFile),
        housingIsRegular = housingIsRegular,
    )
}

/**
 * The category list with a "One-time" category in it. The nightly sync adds that category itself once it
 * knows about one-time purchases; until then (or if a list never had it) this adds it, so it can still be
 * chosen and shown. A list that already has a category of kind one_off is returned as it is.
 * The same as categoriesWithOneTime in public/js/data/records.js.
 */
fun categoriesWithOneTime(categories: List<RawCategory>): List<RawCategory> {
    if (categories.any { category -> Kind.fromWireName(category.kind) == Kind.ONE_OFF }) return categories
    return categories + RawCategory(name = ONE_TIME_CATEGORY, kind = Kind.ONE_OFF.wireName, group = ONE_TIME_GROUP)
}

/**
 * Translates one transaction. Answers null for one whose date can't be read: the nightly sync's
 * validator never lets one through, and a single damaged row shouldn't stop the whole app from opening.
 */
private fun toTransaction(
    raw: RawTransaction,
    categories: Map<String, Category>,
    accounts: Map<String, Account>,
    housingIsRegular: Boolean,
): Transaction? {
    val date = parseDateOrNull(raw.date) ?: return null
    val time = parseTimeOrNull(raw.time)
    val kind = Kind.fromWireName(raw.kind)

    val split: List<SplitPart>? = raw.split
        ?.takeIf { parts -> parts.isNotEmpty() }
        ?.map { part -> SplitPart(Kind.fromWireName(part.kind), part.cat, part.amt) }

    // Totals work on "parts": the split if there is one, otherwise the whole transaction as one part.
    // Split amounts are stored as plain sizes, so each part takes the sign of the transaction.
    val sign = if (raw.amt < 0) -1.0 else 1.0
    val parts: List<Part> = if (split != null) {
        split.map { part -> Part(part.kind, part.category, roundToCents(abs(part.amount) * sign)) }
    } else {
        listOf(Part(kind, raw.cat, raw.amt))
    }.map { part -> withHousingKind(part, housingIsRegular) }

    val receipt = raw.receipt?.let { rawReceipt -> Receipt(rawReceipt.file, rawReceipt.name, rawReceipt.summary) }

    // A category listed with an empty group counts as having none, as on the website.
    val group = categories[raw.cat]?.group?.ifEmpty { null }
        ?: if (kind in EXCLUDED_KINDS) EXCLUDED_GROUP else OTHER_GROUP

    val searchText = listOf(raw.merchant, raw.desc, raw.note, raw.cat, raw.was, receipt?.summary.orEmpty(), accounts[raw.acct]?.name.orEmpty())
        .filter { text -> text.isNotEmpty() }
        .joinToString(" ")
        .lowercase()

    return Transaction(
        id = raw.id,
        accountId = raw.acct,
        date = date,
        time = time,
        amount = raw.amt,
        merchant = raw.merchant,
        bankText = raw.desc,
        kind = kind,
        category = raw.cat,
        wasCategory = raw.was,
        status = toStatus(raw.status),
        note = raw.note,
        receipt = receipt,
        flag = raw.flag?.let { rawFlag -> Flag(rawFlag.type, rawFlag.msg) },
        split = split,
        counterpartyId = raw.cp,
        pairedId = raw.pair,
        source = raw.src,
        sortedBy = raw.by,
        parts = parts,
        isExcluded = parts.all { part -> part.kind in EXCLUDED_KINDS },
        group = group,
        month = YearMonth.from(date),
        sortKey = raw.date + raw.time.ifEmpty { SORT_TIME_WHEN_UNKNOWN },
        searchText = searchText,
    )
}

/**
 * The one place that sets housing apart. A Housing purchase or refund part (stored as SPEND or REFUND) gets the kind
 * HOUSING in memory unless housing counts as regular spending, so every check for regular spending leaves it out on
 * its own. `storedKind` keeps what is really saved, for the CSV export; the transaction's own `kind` is never
 * changed, so edits (moving it to another category, splitting, one-time) always see the saved kind.
 * This runs again on every rebuild, so a new category or a flipped setting takes effect straight away.
 * The same as withHousingKind in public/js/data/records.js.
 */
private fun withHousingKind(part: Part, housingIsRegular: Boolean): Part {
    val isHousing = !housingIsRegular && part.category == HOUSING_CATEGORY && part.kind.isSpending
    return part.copy(kind = if (isHousing) Kind.HOUSING else part.kind, storedKind = part.kind)
}

private fun toStatus(wireName: String): TransactionStatus = when (wireName) {
    "pending" -> TransactionStatus.PENDING
    "reversed" -> TransactionStatus.REVERSED
    else -> TransactionStatus.SETTLED
}

private fun toAccount(raw: RawAccount): Account {
    return Account(
        id = raw.id,
        name = raw.name,
        institution = raw.inst,
        type = AccountType.fromWireName(raw.type),
        mask = raw.mask,
        balance = raw.bal ?: 0.0,
        available = raw.avail?.takeIf { it.isFinite() },
        asOf = raw.asOf,
        syncedAt = raw.synced,
        limit = raw.limit?.takeIf { it != 0.0 },
    )
}

private fun toCardDetails(raw: RawCard): CardDetails {
    return CardDetails(
        accountId = raw.acct,
        limit = raw.limit?.takeIf { it != 0.0 },
        openingOwed = raw.openingOwed ?: 0.0,
        itemizedSince = raw.itemizedSince,
        snapshots = raw.snapshots.map { snapshot -> CardSnapshot(snapshot.at, snapshot.avail, snapshot.owed, snapshot.file) },
        gaps = raw.gaps
            .filterNotNull()
            .filter { gap -> gap.from.isNotEmpty() && gap.to.isNotEmpty() }
            .map { gap -> CardGap(gap.from, gap.to, gap.note) },
    )
}

private fun toPendingReceipt(raw: RawPendingReceipt): PendingReceipt {
    return PendingReceipt(
        fileName = raw.name,
        merchant = raw.merchant,
        date = raw.date,
        amount = raw.amt,
        summary = raw.summary,
        waitingSince = raw.since,
        isStale = raw.stale,
    )
}

private fun toProcessedFile(raw: RawProcessed): ProcessedFile {
    // Anything that isn't plain text (a number, a list) is kept as its JSON text, so it still reads as "applied".
    val result = when (val value = raw.result) {
        null, is JsonNull -> ""
        is JsonPrimitive -> value.content
        else -> value.toString()
    }
    return ProcessedFile(fileId = raw.file, name = raw.name, type = raw.type, at = raw.at, result = result)
}

/** "2026-10-16" → that day, or null when the text isn't a calendar day. */
fun parseDateOrNull(text: String): LocalDate? {
    return try {
        LocalDate.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}

/** "13:39" → that time, or null when there is none. */
private fun parseTimeOrNull(text: String): LocalTime? {
    if (text.isEmpty()) return null
    return try {
        LocalTime.parse(text)
    } catch (_: DateTimeParseException) {
        null
    }
}
