// Add screenshots, on the Review page: pick card screenshots, receipts or PDFs and they are uploaded to the
// FinTrack folder in Drive, where tonight's sync reads them (the same inbox the notes and the Android app's
// "Share to FinTrack" use).
//
// Unlike a note or a change, nothing is kept on this device first: you choose the files and they go straight
// up, so there is no queue. If you are not connected to Drive (or in the demo), it says so instead.
//
// Uploading needs the same "files FinTrack created" permission as saving edits, so the first press asks for
// it through the same question (makeSureSavingIsAllowed). Google's pop-up uses up the click that opened it,
// and a browser only opens the file picker for a fresh click, so after that first question the button is
// pressed once more.

import { currentAccessToken, hasWriteAccess, SignInNeeded, wantsWriteAccess } from '../google/auth.js';
import { createBinaryFile, findInboxFolder, listFileNames, WriteAccessNeeded } from '../google/drive.js';
import { countOf } from '../core/format.js';
import { makeSureSavingIsAllowed } from './changes.js';

const MOST_FILES = 50; // a big batch is fine, but this stops a whole photo library going up by accident

/** What the picker offers: images and PDFs (a receipt). */
const ACCEPTED_TYPES = 'image/*,application/pdf';

const SAVING_WORDS = {
  asking: 'Google will now ask to let FinTrack upload files.',
  declined: 'Allow saving on the Accounts page to upload screenshots.',
  notAllowed: 'Not allowed, so nothing was uploaded. You can allow saving on the Accounts page.',
};

/** True for the files that may be uploaded: images and PDFs. */
function isImageOrPdf(file) {
  return file.type.startsWith('image/') || file.type === 'application/pdf';
}

/**
 * Gives each file a name that no other file in the batch, and no file already in the folder, has: a second
 * "Screenshot.png" becomes "Screenshot (2).png". `takenNames` are the names the folder holds already.
 */
function uniqueNames(files, takenNames) {
  const used = new Set(takenNames);
  return files.map((file) => {
    const dot = file.name.lastIndexOf('.');
    const stem = dot > 0 ? file.name.slice(0, dot) : file.name;
    const extension = dot > 0 ? file.name.slice(dot) : '';

    let name = file.name;
    for (let copy = 2; used.has(name); copy++) name = `${stem} (${copy})${extension}`;
    used.add(name);
    return name;
  });
}

/** The names already in the folder. If Drive can't list them, the batch is still made unique within itself. */
async function namesInFolder(folderId) {
  try {
    return await listFileNames(folderId);
  } catch (error) {
    console.warn('Couldn’t list the FinTrack folder:', error);
    return [];
  }
}

/** Says why an upload stopped, and which files did not go (so they can be added again). */
function failureMessage(error, filesLeft) {
  const whichLeft = filesLeft.length <= 3
    ? filesLeft.map((file) => file.name).join(', ')
    : `${filesLeft.slice(0, 3).map((file) => file.name).join(', ')} and ${filesLeft.length - 3} more`;
  const didntGo = filesLeft.length === 0 ? '' : ` Not uploaded: ${whichLeft}.`;

  if (error instanceof SignInNeeded) return `Sign in again to upload.${didntGo}`;
  if (error instanceof WriteAccessNeeded) return `Allow saving on the Accounts page to upload.${didntGo}`;
  return `Couldn’t upload. Check your connection and try again.${didntGo}`;
}

/** Uploads the chosen files one by one. Says how it went. */
async function uploadFiles(chosenFiles, app) {
  const files = chosenFiles.filter(isImageOrPdf);
  if (!files.length) {
    app.showToast('Only images and PDFs can be uploaded.');
    return;
  }
  if (files.length > MOST_FILES) {
    app.showToast(`Choose up to ${MOST_FILES} files at a time.`);
    return;
  }

  // Say so when some of the choice was skipped; the rest still goes.
  const skipped = chosenFiles.length - files.length;
  app.showToast(`Uploading ${countOf(files.length, 'screenshot')}…${skipped ? ` Skipped ${countOf(skipped, 'file')} that weren’t images or PDFs.` : ''}`);

  let uploaded = 0;
  let names = [];
  try {
    const inboxFolderId = await findInboxFolder(app.raw.folderId);
    names = uniqueNames(files, await namesInFolder(inboxFolderId));
    for (const [index, file] of files.entries()) {
      await createBinaryFile({ name: names[index], parentId: inboxFolderId, blob: file, mimeType: file.type });
      uploaded++;
    }
  } catch (error) {
    console.warn('Couldn’t upload screenshots:', error);
    app.showToast(`${uploaded ? `Uploaded ${uploaded}. ` : ''}${failureMessage(error, files.slice(uploaded))}`);
    return;
  }
  app.showToast(`Uploaded ${countOf(uploaded, 'screenshot')}. Tonight’s sync reads ${uploaded === 1 ? 'it' : 'them'}.`);
}

/** Opens the file picker, and uploads what is chosen. */
function chooseAndUpload(app) {
  // The picker is made on the spot rather than kept in the page, so there is nothing to draw or clean up.
  const picker = document.createElement('input');
  picker.type = 'file';
  picker.multiple = true;
  picker.accept = ACCEPTED_TYPES;
  picker.addEventListener('change', () => uploadFiles([...picker.files], app));
  picker.click();
}

/**
 * The button on Review. Checks that Drive is connected, asks for the saving permission if it has not been
 * given yet, then opens the picker. Called straight from a click, because the permission question is a pop-up.
 */
async function addScreenshots(app) {
  const source = app.raw.source;
  if (source === 'demo') {
    app.showToast('In the demo, nothing is uploaded.');
    return;
  }
  if (source !== 'drive' || !currentAccessToken()) {
    app.showToast('Connect Google Drive to upload screenshots.');
    return;
  }

  // Asking is a pop-up, and it uses up this click: the picker would be blocked. So after the first
  // "Allow", say so and let the next press open the picker.
  const alreadyAllowed = hasWriteAccess() || wantsWriteAccess();
  if (!(await makeSureSavingIsAllowed(app, SAVING_WORDS))) return;
  if (!alreadyAllowed) {
    app.showToast('Allowed. Press Add screenshots again to choose the files.');
    return;
  }
  chooseAndUpload(app);
}

/** What the button does. It goes in app.js's ACTIONS. */
export function screenshotActions(app) {
  return {
    'add-screenshots': () => addScreenshots(app),
  };
}
