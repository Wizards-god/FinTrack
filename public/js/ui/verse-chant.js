// Chanting the verse at the foot of the page.
//
// Each verse has a recording of it being chanted (public/audio/verses/<verse id>.wav) and an index.json
// beside them saying when each line of the verse starts. Nothing is downloaded or played until the
// listen button is pressed. ui/verse.js draws the button and the highlighted line; this file does the
// fetching, playing and keeping track of where the chant has got to.
//
// The state lives here, at module level, rather than in the page: when the same page is drawn again (a
// sync finishing, a rotation) the new footer is drawn from it, so the chant carries on and the
// highlight is still on the right line.

const AUDIO_FOLDER = '/audio/verses/';

const NEEDS_CONNECTION = 'Needs a connection the first time';
const NO_CHANT = 'No chant for this verse yet';
const TAP_AGAIN = 'Tap again to listen'; // the browser would not start the sound; the second try is quick

// Where the chant has got to. `status` is 'idle', 'loading' (downloading it) or 'playing'. `lineIndex`
// is the line being chanted, or -1. `note` is the quiet line shown when a chant could not start.
// Read this from outside; change it only through the functions below.
export const chant = { verseId: null, status: 'idle', lineIndex: -1, note: '' };

let audio = null; // the <audio> element playing now
let objectUrl = null; // the address of the downloaded chant, to be given back when it is done
let playToken = 0; // bumped on every start and stop, so a download that finishes late can tell it was cancelled
let animationFrame = 0;
let indexPromise = null; // index.json, fetched once per page load
let onChange = () => {};

/** ui/verse.js passes the function that redraws the button and lines whenever `chant` changes. */
export function onChantChange(listener) {
  onChange = listener;
}

/** index.json, fetched the first time it is needed. A failed fetch is not kept, so the next try asks again. */
function loadIndex() {
  indexPromise ??= fetch(`${AUDIO_FOLDER}index.json`)
    .then((response) => {
      if (!response.ok) throw new Error(`index.json: ${response.status}`);
      return response.json();
    })
    .catch((error) => {
      indexPromise = null;
      throw error;
    });
  return indexPromise;
}

/**
 * The listen button: starts the chant of `verse`, or stops it if one is loading or playing.
 * Fetching with fetch() (rather than pointing <audio> at the file) means the service worker sees the
 * request and keeps a copy, so the chant plays again offline.
 */
export async function toggleChant(verse) {
  if (chant.status !== 'idle') {
    stopChant();
    return;
  }

  stopChant(); // clears an earlier note
  chant.verseId = verse.id;
  chant.status = 'loading';
  onChange();
  const token = ++playToken;
  audio = createAudio(); // made here, inside the tap: Safari only lets a sound start if it began with a tap

  try {
    const index = await loadIndex();
    const timings = index[verse.id];
    if (token !== playToken) return;
    if (!timings) {
      stopChant(NO_CHANT);
      return;
    }

    const response = await fetch(`${AUDIO_FOLDER}${encodeURIComponent(verse.id)}.wav`);
    if (!response.ok) throw new Error(`chant: ${response.status}`);
    const blob = await response.blob();
    if (token !== playToken) return;

    await startPlaying(blob, timings, token);
  } catch {
    // Offline, and this verse was never saved. Quietly say so, no popup.
    if (token === playToken) stopChant(NEEDS_CONNECTION);
  }
}

/**
 * An <audio> element with no sound in it yet, that ends the chant when the sound ends, fails, or is
 * paused from outside (a phone call, headphones pulled out, another app taking over the sound).
 */
function createAudio() {
  const element = new Audio();
  // Events from an element that was already let go of (stopped, or replaced by a newer chant) are ignored.
  element.addEventListener('ended', () => {
    if (audio === element) stopChant();
  });
  element.addEventListener('error', () => {
    if (audio === element) stopChant();
  });
  element.addEventListener('pause', () => {
    // Also fires when a chant reaches its end; `ended` deals with that.
    if (audio === element && !element.ended) stopChant();
  });
  element.load(); // tells Safari this element belongs to the tap
  return element;
}

/** Plays the downloaded chant from a Blob address (the Content-Security-Policy allows media from blob:). */
async function startPlaying(blob, timings, token) {
  objectUrl = URL.createObjectURL(blob);
  audio.src = objectUrl;

  try {
    await audio.play();
  } catch {
    // The browser refused to play it. Not a connection problem, so say to try again instead.
    if (token === playToken) stopChant(TAP_AGAIN);
    return;
  }
  if (token !== playToken) return; // stopped while the browser was starting it (stopChant already cleaned up)

  chant.status = 'playing';
  followLines(timings.lineStarts);
}

/** Keeps `chant.lineIndex` on the line being chanted, checking on every frame while it plays. */
function followLines(lineStarts) {
  if (!audio) return;

  // The last line that has started by now.
  let lineIndex = 0;
  lineStarts.forEach((start, index) => {
    if (audio.currentTime >= start) lineIndex = index;
  });

  // Only redraw when the line changes, not on every frame.
  if (lineIndex !== chant.lineIndex) {
    chant.lineIndex = lineIndex;
    onChange();
  }
  animationFrame = requestAnimationFrame(() => followLines(lineStarts));
}

/**
 * Stops the chant (if any), gives back its memory and returns everything to normal.
 * `note` is the quiet line to leave under the verse; usually there is none.
 */
export function stopChant(note = '') {
  playToken++;
  cancelAnimationFrame(animationFrame);
  if (audio) {
    audio.pause();
    audio = null;
  }
  if (objectUrl) {
    URL.revokeObjectURL(objectUrl);
    objectUrl = null;
  }

  chant.status = 'idle';
  chant.lineIndex = -1;
  chant.note = note;
  onChange();
}
