// The frame every page is built in, laid out the way One UI 9's own apps are.
//
// A tab's page puts its title right under the status bar, on the same line as the page's buttons, with
// a short line under it. As you scroll, the title scrolls away and a smaller copy fades into the bar,
// which turns solid and stays put with the buttons.
//
// A page you go into (Review) has its title in the bar from the start, next to a round back button,
// like Samsung's Settings pages.
//
// The title is simply the first item of the list. That keeps scrolling as smooth as a plain list
// (nothing is re-measured while a finger is moving) and lets Android's own stretch-at-the-edge effect
// work as usual.

package me.parjanya.fintrack.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import me.parjanya.fintrack.ui.icons.FinTrackIcons
import me.parjanya.fintrack.ui.theme.FinTrackTheme
import me.parjanya.fintrack.ui.theme.Metrics

/**
 * How much room a page must leave at its bottom so its last card can scroll clear of whatever floats
 * there (the tab bar). The app's frame sets it; pages just read it.
 */
val LocalBottomClearance = compositionLocalOf { 0.dp }

/** The room the bar's buttons take at the right, which the title on the same line must leave free. */
private val ROOM_FOR_BAR_BUTTONS = Metrics.touchTarget * 2 + 12.dp

/** The bar's small title starts fading in once the big one is this far gone, and finishes as it leaves. */
private const val BAR_TITLE_FADE_STARTS_AT = 0.55f

/**
 * One page.
 *
 * @param title the page's name: shown big at the top, then in the bar once you scroll
 * @param subtitle a short line under the title
 * @param onBack when given, this is a page you went into: the bar shows a back button and the title
 * @param actions the buttons at the right of the bar; use [BarIconButton]
 * @param content the page's cards, as items of one scrolling list
 */
@Composable
fun FinTrackScreen(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    /** The verse at the foot of the page (VerseFooter.kt). Every page has one, as on the website. */
    showVerse: Boolean = true,
    content: LazyListScope.() -> Unit,
) {
    val colors = FinTrackTheme.colors
    val isInnerPage = onBack != null
    val banners = LocalBanners.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background),
    ) {
        // On a wide screen (a tablet, DeX, a phone held sideways) the content stays in a centered column.
        val extraSideSpace = ((maxWidth - Metrics.maxContentWidth) / 2).coerceAtLeast(0.dp)

        // Room for the status bar, the cut-out camera and the gesture bar, so nothing hides under them.
        val layoutDirection = LocalLayoutDirection.current
        val safeArea = WindowInsets.safeDrawing.asPaddingValues()
        val statusBarHeight = safeArea.calculateTopPadding()

        // How tall the big title turned out, in pixels. The bar's fade is worked out from it.
        var titlePixels by remember { mutableIntStateOf(1) }

        /** 0 while the big title is fully in view, 1 once it has scrolled away. Always 1 on an inner page. */
        fun collapsedFraction(): Float {
            if (isInnerPage) return 1f
            if (listState.firstVisibleItemIndex > 0) return 1f
            return (listState.firstVisibleItemScrollOffset.toFloat() / titlePixels).coerceIn(0f, 1f)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = safeArea.calculateStartPadding(layoutDirection) + extraSideSpace + Metrics.screenMargin,
                end = safeArea.calculateEndPadding(layoutDirection) + extraSideSpace + Metrics.screenMargin,
                // A tab's big title shares the bar's line, so its list starts right under the status bar.
                top = statusBarHeight + if (isInnerPage) Metrics.topBarHeight else 0.dp,
                bottom = safeArea.calculateBottomPadding() + LocalBottomClearance.current + Metrics.cardGap,
            ),
            verticalArrangement = Arrangement.spacedBy(Metrics.cardGap),
        ) {
            item(key = "page-title", contentType = "page-title") {
                if (isInnerPage) {
                    // The title is already in the bar; only the short line under it goes here.
                    if (subtitle != null) InnerPageSubtitle(subtitle)
                } else {
                    PageTitle(
                        title = title,
                        subtitle = subtitle,
                        modifier = Modifier
                            .onSizeChanged { size -> titlePixels = size.height.coerceAtLeast(1) }
                            // Fades as it leaves, so it never sits half-cut under the bar.
                            .graphicsLayer { alpha = 1f - collapsedFraction() },
                    )
                }
            }
            // The notices (offline, a late sync...) sit under the title, as on the website.
            if (banners.isNotEmpty()) {
                item(key = "banners", contentType = "banners") { BannerStack(banners) }
            }
            content()
            if (showVerse) {
                item(key = "verse", contentType = "verse") { VerseFooter() }
            }
            // At the very bottom of every page, as on the website: About, Privacy, Terms, Source, and who made it.
            item(key = "site-footer", contentType = "site-footer") { SiteFooter() }
        }

        TopBar(
            title = title,
            onBack = onBack,
            actions = actions,
            statusBarHeight = statusBarHeight,
            sidePadding = extraSideSpace,
            collapsedFraction = ::collapsedFraction,
        )
    }
}

/** A tab's title, big, on the bar's line (leaving the buttons room), with the short line under it. */
@Composable
private fun PageTitle(title: String, subtitle: String?, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Column(
        modifier = modifier
            .fillMaxWidth()
            // Text sits further in than the cards do, as in One UI.
            .padding(start = Metrics.textMargin - Metrics.screenMargin)
            .padding(bottom = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = Metrics.topBarHeight)
                .padding(end = ROOM_FOR_BAR_BUTTONS),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = title,
                style = type.largeTitle,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = type.secondary,
                color = colors.faint,
                modifier = Modifier.padding(end = Metrics.textMargin - Metrics.screenMargin),
            )
        }
    }
}

/** The short line under an inner page's title. */
@Composable
private fun InnerPageSubtitle(subtitle: String) {
    Text(
        text = subtitle,
        style = FinTrackTheme.type.secondary,
        color = FinTrackTheme.colors.faint,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Metrics.textMargin - Metrics.screenMargin)
            .padding(bottom = 2.dp),
    )
}

/**
 * The bar pinned to the top of a page. On a tab it is see-through while the big title shows, and turns
 * solid, with its own small title and a hairline under it, as the page scrolls. On an inner page it is
 * solid from the start.
 */
@Composable
private fun TopBar(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit,
    statusBarHeight: Dp,
    sidePadding: Dp,
    collapsedFraction: () -> Float,
) {
    val colors = FinTrackTheme.colors
    val type = FinTrackTheme.type

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(statusBarHeight + Metrics.topBarHeight)
            // Drawn directly, reading the scroll position at draw time: scrolling repaints the bar
            // without recomposing anything.
            .drawBehind {
                val fraction = collapsedFraction()
                // The status bar's strip is always covered, so content never shows through the clock.
                drawRect(colors.background, size = size.copy(height = statusBarHeight.toPx()))
                drawRect(colors.background.copy(alpha = fraction))

                val hairline = 1.dp.toPx()
                drawLine(
                    color = colors.border.copy(alpha = fraction),
                    start = Offset(0f, size.height - hairline / 2),
                    end = Offset(size.width, size.height - hairline / 2),
                    strokeWidth = hairline,
                )
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = statusBarHeight)
                .padding(horizontal = sidePadding)
                .height(Metrics.topBarHeight)
                .padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                // One UI 9's back button: a round, filled button rather than a bare arrow.
                BarIconButton(icon = FinTrackIcons.Back, label = "Back", onClick = onBack, filled = true)
            } else {
                // Without a back button the small title lines up with the big one.
                Spacer(Modifier.size(Metrics.textMargin - 6.dp))
            }

            Text(
                text = title,
                style = if (onBack != null) type.barTitle.copy(fontWeight = FontWeight.Bold) else type.barTitle,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = if (onBack != null) 10.dp else 0.dp)
                    .graphicsLayer {
                        val fraction = collapsedFraction()
                        alpha = ((fraction - BAR_TITLE_FADE_STARTS_AT) / (1f - BAR_TITLE_FADE_STARTS_AT)).coerceIn(0f, 1f)
                    },
            )

            actions()
        }
    }
}

/**
 * A round icon button for the top bar.
 *
 * @param label read by a screen reader, since the button has no text
 * @param isActive draws the icon in the accent color: Hide amounts while it's on
 * @param badgeCount shows a small count on the icon's corner (things to review); 0 hides it
 * @param filled draws a soft round background behind the icon, like One UI 9's back button
 */
@Composable
fun BarIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isActive: Boolean = false,
    badgeCount: Int = 0,
    tint: Color? = null,
    filled: Boolean = false,
) {
    val colors = FinTrackTheme.colors
    Box(
        modifier = modifier
            .size(Metrics.touchTarget)
            .clip(CircleShape)
            .then(if (filled) Modifier.background(colors.surface) else Modifier)
            .pressable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (badgeCount > 0) "$label, $badgeCount waiting" else label,
            tint = tint ?: if (isActive) colors.accent else colors.text,
            modifier = Modifier.size(23.dp),
        )
        if (badgeCount > 0) {
            CountBadge(
                count = badgeCount,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 4.dp),
            )
        }
    }
}

/** The little count bubble, e.g. on the Review flag. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    val colors = FinTrackTheme.colors
    Box(
        modifier = modifier
            .heightIn(min = 17.dp)
            .clip(CircleShape)
            .background(colors.warning)
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            style = FinTrackTheme.type.caption.copy(fontWeight = FontWeight.SemiBold),
            // Always dark: the warning color is a bright amber in both themes.
            color = Color(0xFF1C1C1B),
        )
    }
}
