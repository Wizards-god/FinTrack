// The quiet verse at the foot of every page.
//
// When you scroll to the bottom of any page there is a small block with a verse from Indian
// scripture: the Sanskrit, an English translation, one line on what it can mean for how you live or
// handle money, and where it comes from. A small button beside the source shows another verse.
//
// Which verse shows. The pick is random, but it works like a shuffled bag: every verse comes round
// once before any verse comes round a second time. The ids already drawn from the bag are remembered
// in this browser (STORAGE_KEYS.versesSeen), so the bag survives a reload. When it is empty it is
// refilled, and the verse just shown is kept out of the first draw so it never appears twice in a row.
//
// When it changes. A new page gets a new verse. A redraw of the same page (a sync finishing, a new
// month picked) keeps the verse you were reading. The verses themselves live in data/verses.js.
//
// Listening. A second small button chants the verse (ui/verse-chant.js does the fetching and playing).
// While it chants, the line being chanted is highlighted and the others dim. A new verse, or a new page,
// stops the chant; a redraw of the same page does not, and draws the playing state again.

import { escapeHtml } from '../core/dom.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { VERSES } from '../data/verses.js';
import { ICONS } from '../icons.js';
import { chant, onChantChange, stopChant, toggleChant } from './verse-chant.js';

// The id of the verse on screen now. Empty until the first page is drawn.
let shownVerseId = null;

/* -------------------------------------------------------------------------- */
/* Choosing a verse (the shuffle bag)                                         */
/* -------------------------------------------------------------------------- */

/**
 * Draws the next verse from the bag.
 *
 * `seenIds` are the ids already drawn since the bag was last refilled, oldest first. Ids that are not in
 * `verses` any more (a verse was removed from the list) are ignored. The last id in `seenIds` counts as the
 * verse shown most recently, so when the bag has to be refilled that one is left out of the first draw.
 * Returns the chosen verse and the new list of seen ids to remember, or null when there are no verses.
 * `random` is Math.random in the app; tests pass their own so the draw is predictable.
 *
 * drawFromBag(verses, [], Math.random) → { verse: <any one verse>, seenIds: [<its id>] }
 * drawFromBag(verses, [every id], Math.random) → a refilled bag: { verse: <not the last seen>, seenIds: [<its id>] }
 */
export function drawFromBag(verses, seenIds, random = Math.random) {
  if (verses.length === 0) return null;

  const knownIds = new Set(verses.map((verse) => verse.id));
  // Keep only ids that still exist, and each one once, in the order they were drawn.
  let stillSeenIds = [...new Set(seenIds)].filter((id) => knownIds.has(id));
  const mostRecentId = stillSeenIds.at(-1);

  let unseenVerses = verses.filter((verse) => !stillSeenIds.includes(verse.id));

  if (unseenVerses.length === 0) {
    // Every verse has had its turn: refill the bag. With more than one verse, the one just shown sits out
    // the first draw so the same verse never shows twice in a row.
    stillSeenIds = [];
    unseenVerses = verses.length > 1 ? verses.filter((verse) => verse.id !== mostRecentId) : verses;
  }

  const verse = unseenVerses[Math.floor(random() * unseenVerses.length)];
  return { verse, seenIds: [...stillSeenIds, verse.id] };
}

/** Picks the next verse, remembers that it has been seen, and returns it (null if there are no verses). */
function chooseNextVerse() {
  const remembered = localStore.read(STORAGE_KEYS.versesSeen, []);
  const seenIds = Array.isArray(remembered) ? remembered : [];

  const draw = drawFromBag(VERSES, seenIds);
  if (!draw) return null;

  localStore.write(STORAGE_KEYS.versesSeen, draw.seenIds);
  shownVerseId = draw.verse.id;
  stopChant(); // a chant belongs to the verse that was on screen
  return draw.verse;
}

/** The verse on screen now, or undefined if none has been chosen yet (or it was removed from the list). */
function currentVerse() {
  return VERSES.find((verse) => verse.id === shownVerseId);
}

/* -------------------------------------------------------------------------- */
/* The block on the page                                                      */
/* -------------------------------------------------------------------------- */

/**
 * The verse block, to go after a page's content.
 * `pickNew` is true when you have just arrived on a page and false when the same page is being drawn again,
 * in which case the verse you were reading stays. Returns an empty string if there are no verses at all.
 *
 * verseFooterHtml({ pickNew: true }) → '<aside class="verse" aria-label="A verse to end on">…</aside>'
 */
export function verseFooterHtml({ pickNew }) {
  const verse = pickNew ? chooseNextVerse() : currentVerse() || chooseNextVerse();
  if (!verse) return '';

  // The button stays put when "another verse" is pressed; only .verse-body and .verse-source are swapped.
  // That is what keeps keyboard focus on the button.
  return `<aside class="verse" aria-label="A verse to end on">
      <div class="verse-body" aria-live="polite">${verseBodyHtml(verse)}</div>
      <div class="verse-foot">
        <span class="verse-source">${escapeHtml(verse.source)}</span>
        ${chantButtonHtml()}
        <button type="button" class="verse-another" data-action="another-verse" aria-label="Another verse" title="Another verse">${ICONS.shuffle}</button>
      </div>
      <p class="verse-chant-note" role="status" aria-live="polite">${escapeHtml(chant.note)}</p>
    </aside>`;
}

/** The Sanskrit (one line of the verse per line on screen), the translation and the lesson. */
function verseBodyHtml(verse) {
  const sanskritLines = verse.sanskrit
    .split('\n')
    .map((line, index) => `<span class="${lineClass(index)}">${escapeHtml(line)}</span>`)
    .join('');

  return `<p class="${sanskritClass()}" lang="sa">${sanskritLines}</p>
      <p class="verse-translation">${escapeHtml(verse.translation)}</p>
      <p class="verse-lesson">${escapeHtml(verse.lesson)}</p>`;
}

/* -------------------------------------------------------------------------- */
/* The listen button and the highlighted line                                 */
/* -------------------------------------------------------------------------- */

/** True while the verse on screen is being chanted (as opposed to downloading, or silent). */
function isChanting() {
  return chant.status === 'playing';
}

/** The classes of the Sanskrit paragraph: `is-chanting` dims every line that is not the current one. */
function sanskritClass() {
  return isChanting() ? 'verse-sanskrit is-chanting' : 'verse-sanskrit';
}

/** The classes of one line of the Sanskrit; the line being chanted is `is-current`. */
function lineClass(index) {
  return isChanting() && index === chant.lineIndex ? 'verse-line is-current' : 'verse-line';
}

/** What the listen button says and shows right now: its name, whether it is busy, and its icon. */
function chantButtonLook() {
  if (chant.status === 'loading') {
    // A spinner while the chant downloads. Pressing the button again cancels.
    return { label: 'Listen to this verse', busy: 'true', icon: '<span class="verse-spinner"></span>' };
  }
  if (chant.status === 'playing') return { label: 'Stop chanting', busy: 'false', icon: ICONS.stop };
  return { label: 'Listen to this verse', busy: 'false', icon: ICONS.play };
}

/** The listen button, drawn for the current state. */
function chantButtonHtml() {
  const look = chantButtonLook();
  return `<button type="button" class="verse-chant" data-action="chant-verse" aria-label="${look.label}" title="${look.label}" aria-busy="${look.busy}">${look.icon}</button>`;
}

/**
 * Brings the verse block on screen up to date with the chant: the button, which line is highlighted and
 * the quiet note. It changes the existing elements in place (rather than redrawing the block) so the
 * button keeps keyboard focus and the page does not jump.
 */
function paintChant() {
  const block = document.querySelector('.verse');
  if (!block) return; // no page drawn yet

  const look = chantButtonLook();
  const button = block.querySelector('.verse-chant');
  button.setAttribute('aria-label', look.label);
  button.title = look.label;
  button.setAttribute('aria-busy', look.busy);
  button.innerHTML = look.icon;

  block.querySelector('.verse-sanskrit').classList.toggle('is-chanting', isChanting());
  block.querySelectorAll('.verse-line').forEach((line, index) => {
    line.classList.toggle('is-current', isChanting() && index === chant.lineIndex);
  });

  block.querySelector('.verse-chant-note').textContent = chant.note;
}

onChantChange(paintChant);

/* -------------------------------------------------------------------------- */
/* The "another verse" button                                                 */
/* -------------------------------------------------------------------------- */

/** Button handlers for app.js to merge into its ACTIONS table. */
export function verseActions() {
  return { 'another-verse': showAnotherVerse, 'chant-verse': chantShownVerse };
}

/** The listen button: chants the verse on screen, or stops it. */
function chantShownVerse() {
  const verse = currentVerse();
  if (verse) toggleChant(verse);
}

/**
 * Swaps in a different verse without redrawing the page. Only the text inside the block changes, so the
 * scroll position stays and the button keeps keyboard focus.
 */
function showAnotherVerse(button) {
  const block = button.closest('.verse');
  const verse = block && chooseNextVerse();
  if (!verse) return;

  const body = block.querySelector('.verse-body');
  const source = block.querySelector('.verse-source');

  // The block sits at the very end of the page, so a shorter verse could shrink the page and pull the
  // scroll position up. Keeping the old height as a minimum means the block can only grow.
  body.style.minHeight = `${body.offsetHeight}px`;
  body.innerHTML = verseBodyHtml(verse);
  source.textContent = verse.source;

  // The button was never replaced, so it still has focus from the keyboard. Some browsers do not focus a
  // button that was clicked with the mouse, so make sure it is focused either way, without scrolling.
  button.focus({ preventScroll: true });
}
