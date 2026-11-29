// "Note for tonight" on the home screen: one tap there opens Review with Write a note already open.
//
// The shortcut is the static one in res/xml/shortcuts.xml (id "note", fintrack://open/note), the same one you get
// by pressing and holding the FinTrack icon. Asking the launcher to pin that id puts that very shortcut on the home
// screen, with its own label and icon, so there is only ever one "note" shortcut to keep right. Android only needs
// the id for a shortcut that already exists; the label, icon and link are set here anyway, in case a launcher
// treats the request as a new shortcut.
//
// One UI's home screen answers with its own "Add to Home screen" sheet. Tapping Add there puts the icon on the
// first page with room, often not the page you'd look at, and the sheet closes without a word. So FinTrack says
// "Added to your home screen" then, and only then: the launcher calls NoteShortcutAddedReceiver back once the icon
// is really there. Closing the sheet says nothing, as with any sheet you close.
//
// Only android.* here, so the file type-checks on its own against Android's real API.

package me.parjanya.fintrack.shortcuts

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.widget.Toast

/** The id of the "Note for tonight" shortcut in res/xml/shortcuts.xml. */
const val NOTE_SHORTCUT_ID = "note"

/** What the shortcut opens: Review with Write a note (MainActivity.askedFor). */
private const val NOTE_LINK = "fintrack://open/note"

/** The activity the shortcut opens, by name (this file can't see the app's classes). */
private const val MAIN_ACTIVITY = "me.parjanya.fintrack.MainActivity"

/** Said when the launcher can't add an app's shortcut by itself: the way to do it by hand. */
const val HOW_TO_ADD_BY_HAND = "Press and hold the FinTrack icon, then drag Note for tonight onto your home screen"

/** Said when the shortcut is already on the home screen, instead of adding a second one. */
const val ALREADY_ON_HOME_SCREEN = "Note for tonight is already on your home screen"

/** Said once the launcher confirms the icon is there. */
const val ADDED_TO_HOME_SCREEN = "Added to your home screen"

/** What became of a tap on Add to home screen. */
enum class NoteShortcutRequest {
    /** The launcher's own sheet is up. If you tap Add, NoteShortcutAddedReceiver says so. */
    ASKED,

    /** The shortcut is already on the home screen (or in a folder there), so nothing was asked. */
    ALREADY_THERE,

    /** This launcher can't add an app's shortcut by itself: say [HOW_TO_ADD_BY_HAND]. */
    NOT_SUPPORTED,
}

/**
 * Whether "Note for tonight" is on the home screen already. One UI's launcher unpins a shortcut when you remove
 * its icon, so this goes back to false then. False when Android won't say (the phone not unlocked yet since it
 * started, say).
 */
fun isNoteShortcutOnHomeScreen(context: Context): Boolean {
    val shortcuts = context.getSystemService(ShortcutManager::class.java) ?: return false
    return runCatching { shortcuts.pinnedShortcuts.any { shortcut -> shortcut.id == NOTE_SHORTCUT_ID } }.getOrDefault(false)
}

/**
 * Asks the launcher to put "Note for tonight" on the home screen. Call it from a tap: Android only takes the
 * request while FinTrack is on screen.
 *
 * @param shortLabel and [longLabel] are the shortcut's own labels (res/values/strings.xml), and [iconResource]
 *   its icon (R.drawable.ic_shortcut_note), passed in because this file can't see the app's resources.
 */
fun requestNoteShortcut(context: Context, shortLabel: String, longLabel: String, iconResource: Int): NoteShortcutRequest {
    val shortcuts = context.getSystemService(ShortcutManager::class.java) ?: return NoteShortcutRequest.NOT_SUPPORTED
    if (!shortcuts.isRequestPinShortcutSupported) return NoteShortcutRequest.NOT_SUPPORTED
    // Pinning a shortcut that is already pinned makes Android confirm at once, with no sheet, so the
    // "Added" message would be wrong: say it's there already instead.
    if (isNoteShortcutOnHomeScreen(context)) return NoteShortcutRequest.ALREADY_THERE

    val open = Intent(Intent.ACTION_VIEW, Uri.parse(NOTE_LINK))
        .setComponent(ComponentName(context.packageName, MAIN_ACTIVITY))
    val shortcut = ShortcutInfo.Builder(context, NOTE_SHORTCUT_ID)
        .setShortLabel(shortLabel)
        .setLongLabel(longLabel)
        .setIcon(Icon.createWithResource(context, iconResource))
        .setIntent(open)
        .build()

    // Sent by Android, as FinTrack, only when the launcher has added the icon. Immutable: nothing needs filling in.
    val whenAdded = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, NoteShortcutAddedReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // It throws when FinTrack isn't in front or the phone is still locked after a restart; either way, nothing was asked.
    val asked = runCatching { shortcuts.requestPinShortcut(shortcut, whenAdded.intentSender) }.getOrDefault(false)
    return if (asked) NoteShortcutRequest.ASKED else NoteShortcutRequest.NOT_SUPPORTED
}

/**
 * Says "Added to your home screen" when the launcher confirms it added "Note for tonight". Not exported: only
 * FinTrack's own request above can reach it.
 */
class NoteShortcutAddedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Toast.makeText(context, ADDED_TO_HOME_SCREEN, Toast.LENGTH_SHORT).show()
    }
}
