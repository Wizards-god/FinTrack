// What every page is handed: the data to show, and the few things any page can do (open a
// transaction, jump to another page, switch Hide amounts).

package me.parjanya.fintrack.ui.navigation

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import me.parjanya.fintrack.SyncStatus
import me.parjanya.fintrack.data.AppFont
import me.parjanya.fintrack.data.PendingNote
import me.parjanya.fintrack.data.WidgetColours
import me.parjanya.fintrack.core.data.AppSettings
import me.parjanya.fintrack.core.data.Database
import me.parjanya.fintrack.core.data.Edit
import me.parjanya.fintrack.core.data.FailedEdit
import me.parjanya.fintrack.core.data.WaitingOnPhone
import me.parjanya.fintrack.core.data.SettingsChange
import me.parjanya.fintrack.core.data.Transaction
import me.parjanya.fintrack.ui.components.BarIconButton
import me.parjanya.fintrack.ui.components.PeriodSelection
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.ThemeMode
import java.time.LocalDate

@Stable
class PageContext(
    val database: Database,
    val settings: AppSettings,
    /** The day the numbers are worked out for (in the demo, the day its history ends). */
    val today: LocalDate,
    /** Today on this phone's calendar. */
    val realToday: LocalDate,
    val periodSelection: PeriodSelection,
    /** How many things are waiting in Review. */
    val reviewCount: Int,
    val amountsHidden: Boolean,
    val themeMode: ThemeMode,
    val useWallpaperColors: Boolean,
    /** The typeface the app is set in. */
    val font: AppFont,
    /** Where the home-screen widgets take their colours from. */
    val widgetColours: WidgetColours,
    /** The morning summary is switched on. */
    val notificationsEnabled: Boolean,
    /** The monthly recap is switched on (it is to begin with). */
    val monthlyRecapEnabled: Boolean,
    /** "Lock FinTrack" is on. */
    val appLockEnabled: Boolean,
    /** What the connection to Google Drive is doing right now. */
    val syncStatus: SyncStatus,
    /** Notes for the nightly sync that haven't been applied yet. */
    val notes: List<PendingNote>,
    /** The Google account signed in to Drive, or "" when not known (yet). */
    val signedInEmail: String,
    /** FinTrack has been allowed to save changes to Drive (and not turned off since). */
    val savingAllowed: Boolean,
    /** Edits and notes on this phone that haven't reached Drive. */
    val waitingOnPhone: WaitingOnPhone,
    /** Google needs you to sign in again before anything can be sent or fetched. */
    val needsSignIn: Boolean,
    /** Changes and notes the nightly sync couldn't apply (Review's "Couldn't apply" card), newest first. */
    val failedEdits: List<FailedEdit>,
    /**
     * Review should open Write a note: null when nobody asked, otherwise the text to start it with ("" for
     * an empty note). Set by the "Note for tonight" shortcut and by text shared to FinTrack.
     */
    val noteRequest: String?,
    val actions: PageActions,
)

/** The things a page can ask the app to do. */
@Stable
class PageActions(
    val selectPeriod: (PeriodSelection) -> Unit,
    /** Opens the detail sheet for a transaction. */
    val openTransaction: (Transaction) -> Unit,
    /** Moves to another page. */
    val open: (Route) -> Unit,
    /** Goes back to the page before this one. */
    val goBack: () -> Unit,
    val setAmountsHidden: (Boolean) -> Unit,
    val setThemeMode: (ThemeMode) -> Unit,
    val setUseWallpaperColors: (Boolean) -> Unit,
    val setFont: (AppFont) -> Unit,
    val setWidgetColours: (WidgetColours) -> Unit,
    /** Switches the morning summary on or off (asking Android for permission the first time). */
    val setNotificationsEnabled: (Boolean) -> Unit,
    /** Switches "Lock FinTrack" on (after checking your fingerprint) or off. */
    val setAppLockEnabled: (Boolean) -> Unit,
    /** Posts the morning summary right now, to see what it looks like. */
    val sendSampleNotification: () -> Unit,
    /** Switches the monthly recap on (asking Android for permission first) or off. */
    val setMonthlyRecapEnabled: (Boolean) -> Unit,
    /** Posts last month's recap right now, to see what it looks like. */
    val sendSampleRecap: () -> Unit,
    /** Downloads the newest database from Google Drive (signing in first if needed). */
    val syncNow: () -> Unit,
    val signOut: () -> Unit,
    /** Sign out's "Send first": sends what's waiting on the phone, then signs out if it all went. */
    val sendThenSignOut: () -> Unit,
    /** Keeps a note for the nightly sync, and sends it to Drive when it can. */
    val addNote: (String) -> Unit,
    /** Takes a note back. */
    val undoNote: (PendingNote) -> Unit,
    /** Review's Snap a receipt: opens the phone's camera, then asks whether to upload the photo to the FinTrack folder. */
    val snapReceipt: () -> Unit,
    /** Review has opened Write a note for the request in [PageContext.noteRequest]; forget it so it doesn't open again. */
    val noteRequestHandled: () -> Unit,
    /** Saves edits to transactions; answers why they can't be saved, or "" when they were. */
    val saveEdits: (List<Edit>) -> String,
    /** Saves a change to settings: budgets, marked as fine, a subscription decision, a saved search. */
    val changeSettings: (SettingsChange) -> Unit,
    /**
     * A short message at the bottom of the screen ("Marked as fine", "Keeping StreamBox"), the
     * website's toasts. Android's own toast, so it looks like every other app's.
     */
    val showMessage: (String) -> Unit,
    /** "Redo" on a refused change: queues it again. Answers why it can't be saved, or "" when it was. */
    val redoFailedChange: (FailedEdit) -> String,
    /** "Dismiss" on a refused change or note (also what "Redo" does to a note, once its text is in Write a note). */
    val dismissFailed: (fileId: String) -> Unit,
    /** Takes back a change that the nightly sync hasn't applied yet. */
    val undoChange: (changeId: String, isUnsent: Boolean) -> Unit,
    val exitDemo: () -> Unit,
    /** Opens the "Export a PDF" sheet, set to the period on screen. */
    val openExport: () -> Unit,
    /** Asks Google for permission to save changes to Drive (Accounts' Saving changes). */
    val allowSaving: () -> Unit,
    /** Accounts' Check for updates: asks GitHub for a newer build, and hands back what it found, in a sentence. */
    val checkForUpdates: (onAnswer: (String) -> Unit) -> Unit,
)

/** The top bar's Export PDF button, for pages that don't use [StandardBarActions] (they have no Hide or Review buttons). */
@Composable
fun RowScope.ExportBarAction(page: PageContext) {
    BarIconButton(icon = FinTrackIcons.Download, label = "Export PDF", onClick = page.actions.openExport)
}

/**
 * The buttons every tab has at the right of its top bar: Export PDF (the website's sidebar offers it
 * on every page), Hide amounts, and the Review flag with its count of things waiting.
 *
 * @param showExport false on a page that has its own export button (Year in review, which exports its year)
 */
@Composable
fun RowScope.StandardBarActions(page: PageContext, showExport: Boolean = true) {
    if (showExport) ExportBarAction(page)
    // It works like a mute button: its name never changes, and the icon shows the current state.
    BarIconButton(
        icon = if (page.amountsHidden) FinTrackIcons.EyeOff else FinTrackIcons.Eye,
        label = if (page.amountsHidden) "Hide amounts, on" else "Hide amounts, off",
        isActive = page.amountsHidden,
        onClick = {
            val hidden = !page.amountsHidden
            page.actions.setAmountsHidden(hidden)
            page.actions.showMessage(if (hidden) "Amounts hidden" else "Amounts showing") // the website's words
        },
    )
    BarIconButton(
        icon = FinTrackIcons.Review,
        label = "Review",
        badgeCount = page.reviewCount,
        onClick = { page.actions.open(Route.Review) },
    )
}
