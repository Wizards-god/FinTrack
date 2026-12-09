// The records every screen works with. They are the database files (RawFiles.kt) with plain names:
// `amount` rather than `amt`, `counterpartyId` rather than `cp`. The same as public/js/data/records.js.
//
// One rule to keep in mind: an amount is always from its own account's point of view.
// −45.00 on Demo Checking means money left checking; +45.00 on the card means the card got paid.

package me.parjanya.fintrack.core.data

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth

/** Everything the app knows, ready to use. Built by [buildDatabase]. */
data class Database(
    val source: DataSource,
    /** When this device downloaded it (an ISO timestamp), or empty. */
    val fetchedAt: String,
    /** The Drive folder it came from; empty for the demo. */
    val folderId: String,
    val ownerName: String,
    /** When the nightly sync last wrote it: "2026-10-16T02:55:00-05:00". */
    val lastSyncAt: String,
    /** Accounts by id, in the order meta.json lists them. */
    val accounts: Map<String, Account>,
    /** Categories by name. */
    val categories: Map<String, Category>,
    /** Places money goes that aren't tracked accounts, e.g. a brokerage: id → name. */
    val externalAccounts: Map<String, String>,
    /** Every transaction, newest first. */
    val transactions: List<Transaction>,
    val transactionsById: Map<String, Transaction>,
    /** The months that have transactions, oldest first. */
    val months: List<YearMonth>,
    val card: CardDetails?,
    val rules: List<Rule>,
    val pendingReceipts: List<PendingReceipt>,
    val syncLog: List<SyncLogEntry>,
    /** Problems the nightly sync wants you to know about. */
    val alerts: List<String>,
    /** Changes you made in the app that the nightly sync hasn't applied yet, for the Review page (see Changes.kt). */
    val pendingChangeList: List<PendingChangeListEntry> = emptyList(),
    /** The inbox files the nightly sync has handled and how each went; the refused ones become "Couldn't apply" (FailedEdits.kt). */
    val processed: List<ProcessedFile> = emptyList(),
    /**
     * True when housing counts as regular spending (the "Count housing as regular spending" setting). Off, the
     * default: Housing purchases and refunds carry the kind HOUSING in memory and are kept apart from spending.
     */
    val housingIsRegular: Boolean = false,
) {
    /** An account's name, or the name of an outside place like a brokerage, or at worst its raw id. */
    fun accountName(accountId: String): String {
        return accounts[accountId]?.name ?: externalAccounts[accountId] ?: accountId
    }

    /** The group a category belongs to (Food, Living…), or "Other" for a category the database doesn't list or that has no group. */
    fun groupOf(category: String): String {
        return categories[category]?.group?.ifEmpty { null } ?: OTHER_GROUP
    }
}

/** The group for anything whose category isn't listed. */
const val OTHER_GROUP = "Other"

/** The group shown for transactions that count toward nothing (transfers, card payments…). */
const val EXCLUDED_GROUP = "Excluded"

/** What a transaction (or one part of a split) means for the totals. See finance/Kinds.kt. */
enum class Kind(val wireName: String) {
    SPEND("spend"),
    REFUND("refund"),
    FAMILY("family"),
    INCOME("income"),
    TUITION("tuition"),
    TRANSFER("transfer"),
    CARD_PAYMENT("card_payment"),
    INVEST("invest"),
    VOID("void"),

    /** A one-time purchase: real money out, kept apart from regular spending. See finance/Kinds.kt. */
    ONE_OFF("one_off"),

    /**
     * Housing set apart from regular spending, like ONE_OFF. Never stored: buildDatabase gives it, in memory only,
     * to the Housing parts that are saved as SPEND or REFUND. See finance/Kinds.kt.
     */
    HOUSING("housing"),

    /** A kind this version of the app doesn't know. It counts toward nothing. */
    UNKNOWN("");

    companion object {
        fun fromWireName(wireName: String): Kind = entries.firstOrNull { it.wireName == wireName } ?: UNKNOWN
    }
}

enum class AccountType {
    CHECKING,
    SAVINGS,
    CREDIT,
    OTHER;

    companion object {
        fun fromWireName(wireName: String): AccountType = when (wireName) {
            "checking" -> CHECKING
            "savings" -> SAVINGS
            "credit" -> CREDIT
            else -> OTHER
        }
    }
}

data class Account(
    val id: String,
    val name: String,
    val institution: String,
    val type: AccountType,
    /** Last four digits. */
    val mask: String,
    /** For a credit card this is negative: what you owe. */
    val balance: Double,
    /** Available balance, or available credit on a card. Null when the bank doesn't give one. */
    val available: Double?,
    val asOf: String,
    /** When Cashflow last refreshed it from the bank. */
    val syncedAt: String,
    /** Credit limit, cards only. */
    val limit: Double?,
) {
    val isCreditCard: Boolean get() = type == AccountType.CREDIT
}

data class Category(
    val name: String,
    val kind: Kind,
    /** The broader group it belongs to: Food, Living, Fun… */
    val group: String,
)

enum class TransactionStatus {
    SETTLED,
    PENDING,
    REVERSED,
}

data class Transaction(
    val id: String,
    val accountId: String,
    /** The calendar day, Central time. */
    val date: LocalDate,
    /** Only card screenshots have times. */
    val time: LocalTime?,
    val amount: Double,
    val merchant: String,
    /** The description exactly as the bank or card app wrote it. */
    val bankText: String,
    val kind: Kind,
    val category: String,
    /** The spending category it had before it became one-time ("Travel"), or empty. Only meaningful while kind is ONE_OFF. */
    val wasCategory: String,
    val status: TransactionStatus,
    val note: String,
    val receipt: Receipt?,
    val flag: Flag?,
    /** One transaction counted as two kinds, e.g. a wire that was mostly tuition plus some Family Support. */
    val split: List<SplitPart>?,
    /** The other account in a transfer, card payment or investment. */
    val counterpartyId: String,
    /** The other half: a transfer's second leg, a reversal's charge, a refund's purchase… */
    val pairedId: String,
    /** cashflow, zolve_screenshot, manual or override. */
    val source: String,
    /** Who sorted it into its category: rule, claude, override, receipt or user. */
    val sortedBy: String,
    /**
     * What the totals add up: the split if there is one, otherwise the whole transaction as one part.
     * Each part already carries the sign of the transaction.
     */
    val parts: List<Part>,
    /** True when no part of it counts as spending or money in (a transfer, a card payment…). */
    val isExcluded: Boolean,
    /** Its category's group, "Excluded" for an excluded kind, or "Other". */
    val group: String,
    val month: YearMonth,
    /** Date then time as text, for sorting. A transaction with no time sorts as the end of its day. */
    val sortKey: String,
    /** Everything searchable about it, lower-cased. */
    val searchText: String,
    /** Your changes to it that the nightly sync hasn't applied yet, already shown above (see Changes.kt). */
    val pendingChanges: List<PendingOnTransaction> = emptyList(),
)

/**
 * One slice of a transaction as the totals see it. [kind] may be the in-memory HOUSING; [storedKind] is what is
 * really saved (SPEND or REFUND then), for the CSV export.
 */
data class Part(
    val kind: Kind,
    val category: String,
    val amount: Double,
    val storedKind: Kind = kind,
)

/** One part of a split as the file stores it: `amount` is a plain size with no sign. */
data class SplitPart(
    val kind: Kind,
    val category: String,
    val amount: Double,
)

data class Receipt(
    val fileId: String,
    val fileName: String,
    /** What was bought, e.g. "Whey protein powder". */
    val summary: String,
)

data class Flag(
    val type: String,
    val message: String,
)

/** The credit card has no bank feed; this is what the screenshots have told us about it. */
data class CardDetails(
    val accountId: String,
    val limit: Double?,
    /** Owed before the first itemized charge. */
    val openingOwed: Double,
    /** The first day screenshots cover; before it the card's purchases aren't known. Empty when unknown. */
    val itemizedSince: String,
    /** Balance readings from the card-app screenshots, oldest first. */
    val snapshots: List<CardSnapshot>,
    /** Date ranges no transactions screenshot covers yet. */
    val gaps: List<CardGap>,
)

data class CardSnapshot(
    /** "2026-10-16T08:00" */
    val takenAt: String,
    val available: Double?,
    val owed: Double,
    val fileId: String,
)

data class CardGap(
    val from: String,
    val to: String,
    val note: String,
)

/** A standing rule, like "Walmart is always Groceries". */
data class Rule(
    val whenText: String,
    val thenText: String,
    /** True for a rule you gave; false for one that came built in. */
    val isYours: Boolean,
)

/** A receipt that hasn't found its transaction yet. */
data class PendingReceipt(
    val fileName: String,
    val merchant: String,
    val date: String,
    val amount: Double?,
    val summary: String,
    val waitingSince: String,
    /** Unmatched for 30 days. */
    val isStale: Boolean,
)

data class SyncLogEntry(
    val at: String,
    val by: String,
    val summary: String,
)

/**
 * One inbox file the nightly sync has handled (meta.json's "processed").
 * [result] is "applied" or "couldn't apply: <the line> (<why>)"; older entries may hold other free text.
 */
data class ProcessedFile(
    /** The file's Drive id. */
    val fileId: String,
    val name: String,
    /** "app_change", "override"… */
    val type: String,
    val at: String,
    val result: String,
)
