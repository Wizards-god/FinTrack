// The Spendable tile in the pull-down shade (Quick Settings): what you can spend right now as its second line,
// and a tap that opens Note for tonight, so a thought for tonight's sync is two swipes and a tap away.
//
// The tile isn't in "active" mode: Android binds it and calls onStartListening every time the shade opens
// with the tile on screen, and that is when it works out its line again. The figure comes from the same place
// the Spendable widget's does (loadSpendableTileInput: the data on screen, else the saved copy, else the demo),
// loaded off the main thread for as long as the shade is open. What the line says, locked or not, with Hide
// amounts or not, is decided in :core (spendableTileText), where it is tested.
//
// This file uses only Android's own classes and :core, so it can be type-checked on its own; the one thing it
// needs from the app, the figure, is in SpendableTileInput.kt.

package me.parjanya.fintrack.tile

import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import me.parjanya.fintrack.core.format.AddTileOutcome
import me.parjanya.fintrack.core.format.SPENDABLE_TILE_LABEL
import me.parjanya.fintrack.core.format.SpendableTileText
import me.parjanya.fintrack.core.format.lockedSpendableTileText
import me.parjanya.fintrack.core.format.spendableTileText

/** Opens Review with Write a note open: the "Note for tonight" shortcut's link, which MainActivity handles. */
private const val NOTE_LINK = "fintrack://open/note"

/** The app's one window. Named as text so this file needs nothing from the app to be checked. */
private const val MAIN_ACTIVITY = "me.parjanya.fintrack.MainActivity"

/** Tells Android about the tile. Registered in AndroidManifest.xml. */
class SpendableTileService : TileService() {
    /** Lives while the shade is open (onStartListening to onStopListening), so a slow load stops when it closes. */
    private var listeningScope: CoroutineScope? = null

    /** What a tap should do, from the last time the tile was worked out. */
    private var tapOpensNote = true

    override fun onStartListening() {
        super.onStartListening()
        listeningScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        listeningScope = scope

        // Android keeps the last tile it was given, amount and all, and shows it until this one is updated.
        // The load below takes a moment, so on a locked phone the amount is taken off first, before it starts.
        if (isPhoneLocked()) showNeutralLockedTile()

        scope.launch {
            val input = try {
                loadSpendableTileInput(applicationContext)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep showing what it showed, unless the phone is locked: then never leave an amount up.
                if (isPhoneLocked()) showNeutralLockedTile()
                return@launch // the next time the shade opens tries again
            }
            val text = spendableTileText(
                spendable = input.spendable,
                isPhoneLocked = isPhoneLocked(),
                amountsHidden = input.amountsHidden,
                hiddenAmount = input.hiddenAmount,
            )
            tapOpensNote = text.opensNote

            val tile = qsTile ?: return@launch // the shade closed meanwhile
            tile.label = SPENDABLE_TILE_LABEL
            tile.subtitle = text.subtitle
            tile.state = if (text.isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            tile.updateTile()
        }
    }

    /** True when the lock screen is showing. Unsure counts as locked. */
    private fun isPhoneLocked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true

    /** Puts the "Unlock to see" line on the tile, with no figure, and what a tap does with it. */
    private fun showNeutralLockedTile() {
        val text: SpendableTileText = lockedSpendableTileText()
        tapOpensNote = text.opensNote
        val tile = qsTile ?: return
        tile.label = SPENDABLE_TILE_LABEL
        tile.subtitle = text.subtitle
        tile.state = if (text.isActive) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onStopListening() {
        listeningScope?.cancel()
        listeningScope = null
        super.onStopListening()
    }

    override fun onDestroy() {
        listeningScope?.cancel()
        listeningScope = null
        super.onDestroy()
    }

    /** Opens Note for tonight; on the lock screen, the phone asks to be unlocked first. */
    override fun onClick() {
        super.onClick()
        if (isLocked) {
            unlockAndRun { openApp() }
        } else {
            openApp()
        }
    }

    /**
     * Opens FinTrack on Note for tonight, or at its start when nothing is connected yet (there is no Review to
     * write a note on), and closes the shade.
     */
    private fun openApp() {
        val intent = if (tapOpensNote) {
            Intent(Intent.ACTION_VIEW, Uri.parse(NOTE_LINK))
        } else {
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        }
        intent.setClassName(this, MAIN_ACTIVITY)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14 and later take only a PendingIntent here (the Intent one throws for apps targeting 14).
            val pending = PendingIntent.getActivity(
                this,
                if (tapOpensNote) 1 else 0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/**
 * Asks Android to work the tile out again, after a sync or when Hide amounts changes (called with the widgets,
 * from refreshAllWidgets). Cheap, and Android may well ignore it for a tile that isn't in active mode; the tile
 * works itself out again every time the shade opens anyway. Never throws.
 */
fun refreshSpendableTile(context: Context) {
    try {
        TileService.requestListeningState(context, ComponentName(context, SpendableTileService::class.java))
    } catch (_: Exception) {
        // Not added to the shade, or the shade isn't there to ask: nothing to refresh.
    }
}

/** True when this Android can ask to add the tile itself (Android 13 and later); older, you edit the shade by hand. */
fun canAskToAddTile(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * Android's own "Add Spendable to Quick Settings?" prompt (Android 13 and later), then [onOutcome] with how it
 * was answered, on the main thread. It only works while FinTrack is on screen.
 *
 * @param iconResource the tile's icon (R.drawable.ic_tile_spendable), shown in the prompt
 */
fun askToAddSpendableTile(context: Context, iconResource: Int, onOutcome: (AddTileOutcome) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        onOutcome(AddTileOutcome.FAILED)
        return
    }
    val statusBar = context.getSystemService(StatusBarManager::class.java)
    if (statusBar == null) {
        onOutcome(AddTileOutcome.FAILED)
        return
    }
    try {
        statusBar.requestAddTileService(
            ComponentName(context, SpendableTileService::class.java),
            SPENDABLE_TILE_LABEL,
            Icon.createWithResource(context, iconResource),
            context.mainExecutor,
        ) { result: Int ->
            onOutcome(
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> AddTileOutcome.ADDED
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> AddTileOutcome.ALREADY_ADDED
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> AddTileOutcome.NOT_ADDED
                    else -> AddTileOutcome.FAILED // one of the TILE_ADD_REQUEST_ERROR_ codes
                },
            )
        }
    } catch (_: Exception) {
        onOutcome(AddTileOutcome.FAILED)
    }
}
