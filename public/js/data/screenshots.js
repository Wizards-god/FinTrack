// Add screenshots, on the Review page: pick card screenshots, receipts or PDFs and they are uploaded to the
// FinTrack folder in Drive, where tonight's sync reads them (the same inbox the notes and the Android app's
// "Share to FinTrack" use).
//
// Unlike a note or a change, nothing is kept on this device first: you choose the files and they go straight
// up, so there is no queue. If you are not connected to Drive (or in the demo), it says so instead.
//
// Uploading needs the same "files FinTrack created" permission as saving edits, so the first press asks for
// it through the same question (makeSureSavingIsAllowed).

import { currentAccessToken } from '../google/auth.js';
import { createBinaryFile, findInboxFolder } from '../google/drive.js';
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
 * Gives each file a name no other file in the batch has: a second "Screenshot.png" becomes
 * "Screenshot (2).png". Names Drive already holds are not checked: Drive allows two files with one name.
 */
function uniqueNames(files) {
  const used = new Set();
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

  const names = uniqueNames(files);
  let uploaded = 0;
  try {
    const inboxFolderId = await findInboxFolder(app.raw.folderId);
    for (const [index, file] of files.entries()) {
      await createBinaryFile({ name: names[index], parentId: inboxFolderId, blob: file, mimeType: file.type });
      uploaded++;
    }
  } catch (error) {
    console.warn('Couldn’t upload screenshots:', error);
    const left = files.length - uploaded;
    app.showToast(uploaded
      ? `Uploaded ${uploaded}, but ${left} didn’t go. Check your connection and add those again.`
      : 'Couldn’t upload. Check your connection and try again.');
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

  if (!(await makeSureSavingIsAllowed(app, SAVING_WORDS))) return;
  chooseAndUpload(app);
}

/** What the button does. It goes in app.js's ACTIONS. */
export function screenshotActions(app) {
  return {
    'add-screenshots': () => addScreenshots(app),
  };
}
