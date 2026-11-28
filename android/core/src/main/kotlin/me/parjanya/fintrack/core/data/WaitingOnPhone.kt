// What is still on the phone and hasn't reached Drive: edits (a category, a budget…), notes and shared
// screenshots. It is counted for the "N changes waiting on this phone" notice, and for Sign out, which
// would delete them (Accounts asks first and offers to send them). Only the words and the counting are
// here; the queues themselves are kept by the app (data/EditQueues.kt, data/Notes.kt, data/ScreenshotQueue.kt).

package me.parjanya.fintrack.core.data

import me.parjanya.fintrack.core.format.countOf

data class WaitingOnPhone(
    /** Changes to transactions and changes to settings that haven't been sent. */
    val edits: Int = 0,
    /** Notes that haven't been sent. */
    val notes: Int = 0,
    /** Screenshots and receipts shared to FinTrack that haven't been uploaded (the website has no such queue). */
    val screenshots: Int = 0,
) {
    val total: Int get() = edits + notes + screenshots
    val isNothing: Boolean get() = total == 0

    /** "3 changes waiting on this phone", or "3 changes and 2 screenshots waiting on this phone". */
    fun noticeSentence(): String {
        val things = listOfNotNull(
            if (edits + notes > 0) countOf(edits + notes, "change") else null,
            if (screenshots > 0) countOf(screenshots, "screenshot") else null,
        ).joinToString(" and ")
        return "$things waiting on this phone"
    }

    /** "3 edits and 1 note haven't reached Drive yet. Signing out deletes them." */
    fun signOutWarning(): String {
        val things = listOfNotNull(
            if (edits > 0) countOf(edits, "edit") else null,
            if (notes > 0) countOf(notes, "note") else null,
            if (screenshots > 0) countOf(screenshots, "screenshot") else null,
        ).joinToString(" and ")
        return if (total == 1) {
            "$things hasn't reached Drive yet. Signing out deletes it."
        } else {
            "$things haven't reached Drive yet. Signing out deletes them."
        }
    }
}
