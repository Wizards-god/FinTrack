// The handful of Google Drive calls FinTrack makes. Reading (the database) works with the normal
// sign-in. Writing (change files and app-settings.json) needs the extra "files FinTrack created"
// permission (see google/auth.js, requestWriteAccess) and only ever touches files FinTrack made.

import { CONFIG } from '../config.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentAccessToken, forgetAccessToken, rememberEmail, SignInNeeded } from './auth.js';

const DRIVE_API = 'https://www.googleapis.com/drive/v3';
const DRIVE_UPLOAD_API = 'https://www.googleapis.com/upload/drive/v3';
const FOLDER_MIME_TYPE = 'application/vnd.google-apps.folder';

/**
 * Thrown when Drive refuses a save because FinTrack hasn't been given the permission to save yet
 * (or it was taken away). The caller can ask for it with requestWriteAccess().
 */
export class WriteAccessNeeded extends Error {
  constructor(message = 'Allow FinTrack to save changes first') {
    super(message);
    this.name = 'WriteAccessNeeded';
  }
}

// The reasons Google gives when the token doesn't carry the permission for what was asked.
const MISSING_PERMISSION_REASONS = ['insufficientPermissions', 'insufficientScopes'];

/** Reads Google's error answer, if it sent one, and turns it into the Error to throw. */
async function errorFromResponse(response) {
  let message = `Drive returned ${response.status}`;
  let reasons = [];
  try {
    const body = await response.json();
    message = body.error?.message || message;
    reasons = (body.error?.errors || []).map((problem) => problem.reason);
  } catch {
    // The error body wasn't JSON. The status code will have to do.
  }

  const isMissingPermission = response.status === 403 && reasons.some((reason) => MISSING_PERMISSION_REASONS.includes(reason));
  return isMissingPermission ? new WriteAccessNeeded() : new Error(message);
}

/**
 * Sends one request to Google with your token and checks the answer.
 * `responseType` is how to read a good answer: 'json' (the default), 'blob' for files, or 'text'.
 */
async function sendToGoogle(url, requestOptions = {}, responseType = 'json') {
  const token = currentAccessToken();
  if (!token) throw new SignInNeeded();

  const headers = { Authorization: `Bearer ${token}`, ...requestOptions.headers };
  const response = await fetch(url, { ...requestOptions, headers });

  if (response.status === 401) {
    forgetAccessToken();
    throw new SignInNeeded();
  }
  if (!response.ok) throw await errorFromResponse(response);

  if (responseType === 'blob') return response.blob();
  if (responseType === 'text') return response.text();
  return response.json();
}

/** A GET request to the Drive API. Answers with parsed JSON, a Blob for files, or text. */
function driveRequest(path, params, responseType = 'json') {
  const query = params ? `?${new URLSearchParams(params)}` : '';
  return sendToGoogle(DRIVE_API + path + query, {}, responseType);
}

/** Drive's search language puts names in single quotes, so quotes and backslashes need escaping. */
function quoted(text) {
  return `'${text.replace(/\\/g, '\\\\').replace(/'/g, "\\'")}'`;
}

/** Runs a Drive search. Results come back in pages; keep asking until there are no more. */
async function searchFiles(query) {
  const files = [];
  let pageToken;
  do {
    const page = await driveRequest('/files', {
      q: query,
      fields: 'nextPageToken,files(id,name,mimeType,modifiedTime,size,parents)',
      pageSize: '1000',
      orderBy: 'modifiedTime desc',
      ...(pageToken ? { pageToken } : {}),
    });
    files.push(...(page.files || []));
    pageToken = page.nextPageToken;
  } while (pageToken);
  return files;
}

/** Remembers your email so the next sign-in can skip Google's account picker. */
export async function rememberWhoIsSignedIn() {
  try {
    const about = await driveRequest('/about', { fields: 'user(emailAddress,displayName)' });
    if (about.user?.emailAddress) rememberEmail(about.user.emailAddress);
    return about.user;
  } catch {
    return null; // only a convenience, so a failure here changes nothing
  }
}

/** Finds FinTrack/Database: the ID pinned in config.js, else the one found last time, else a search by name. */
export async function findDatabaseFolder() {
  if (CONFIG.DATABASE_FOLDER_ID) return CONFIG.DATABASE_FOLDER_ID;

  const rememberedFolderId = localStore.read(STORAGE_KEYS.databaseFolderId);
  if (rememberedFolderId) return rememberedFolderId;

  const isFolder = `mimeType = '${FOLDER_MIME_TYPE}' and trashed = false`;
  const rootFolders = await searchFiles(`name = ${quoted(CONFIG.ROOT_FOLDER_NAME)} and ${isFolder}`);
  for (const rootFolder of rootFolders) {
    const databaseFolders = await searchFiles(`name = ${quoted(CONFIG.DATABASE_FOLDER_NAME)} and '${rootFolder.id}' in parents and ${isFolder}`);
    if (databaseFolders.length) {
      localStore.write(STORAGE_KEYS.databaseFolderId, databaseFolders[0].id);
      return databaseFolders[0].id;
    }
  }
  throw new Error(`Couldn't find a "${CONFIG.ROOT_FOLDER_NAME}/${CONFIG.DATABASE_FOLDER_NAME}" folder in your Drive.`);
}

/**
 * Lists the database files by name. If a name shows up twice (a nightly run that died halfway
 * through replacing a file), the newest copy wins.
 */
export async function listDatabaseFiles(folderId) {
  const files = await searchFiles(`'${folderId}' in parents and trashed = false and mimeType != '${FOLDER_MIME_TYPE}'`);
  const newestByName = new Map();
  for (const file of files) {
    const alreadySeen = newestByName.get(file.name);
    if (!alreadySeen || file.modifiedTime > alreadySeen.modifiedTime) newestByName.set(file.name, file);
  }
  return newestByName;
}

export const downloadJson = (fileId) => driveRequest(`/files/${fileId}`, { alt: 'media' }, 'json');
export const downloadText = (fileId) => driveRequest(`/files/${fileId}`, { alt: 'media' }, 'text');
export const downloadFile = (fileId) => driveRequest(`/files/${fileId}`, { alt: 'media' }, 'blob');

/** Opens a file in Drive's own viewer. */
export const driveFileLink = (fileId) => `https://drive.google.com/file/d/${encodeURIComponent(fileId)}/view`;
export const driveFolderLink = (folderId) => `https://drive.google.com/drive/folders/${encodeURIComponent(folderId)}`;

/* -------------------------------------------------------------------------- */
/* Writing (needs the saving permission)                                      */
/* -------------------------------------------------------------------------- */

/**
 * The FinTrack folder: where the app's change files go, and where the nightly sync looks for new
 * files. It's the parent of the Database folder. Remembered after the first lookup.
 */
export async function findInboxFolder(databaseFolderId) {
  const rememberedFolderId = localStore.read(STORAGE_KEYS.inboxFolderId);
  if (rememberedFolderId) return rememberedFolderId;

  const databaseFolder = await driveRequest(`/files/${encodeURIComponent(databaseFolderId)}`, { fields: 'parents' });
  const inboxFolderId = databaseFolder.parents?.[0];
  if (!inboxFolderId) throw new Error(`Couldn't find the "${CONFIG.ROOT_FOLDER_NAME}" folder that holds your database.`);

  localStore.write(STORAGE_KEYS.inboxFolderId, inboxFolderId);
  return inboxFolderId;
}

/**
 * Creates a new file with the given text. `description` and `appProperties` are notes Drive keeps
 * with the file: FinTrack uses them to recognise its own files again without downloading them.
 * Answers { id, name }.
 */
export async function createTextFile({ name, parentId, text, mimeType = 'text/plain', description = '', appProperties = {} }) {
  const details = { name, parents: [parentId], mimeType, appProperties };
  if (description) details.description = description;

  // A "multipart" upload is one request holding two parts: the file's details, then its content.
  const boundary = `fintrack-${crypto.randomUUID?.() || String(Math.random()).slice(2)}`;
  const body = `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(details)}\r\n`
    + `--${boundary}\r\nContent-Type: ${mimeType}; charset=UTF-8\r\n\r\n${text}\r\n`
    + `--${boundary}--`;

  const uploadAddress = `${DRIVE_UPLOAD_API}/files?${new URLSearchParams({ uploadType: 'multipart', fields: 'id,name' })}`;
  const created = await sendToGoogle(uploadAddress, {
    method: 'POST',
    headers: { 'Content-Type': `multipart/related; boundary=${boundary}` },
    body,
  });
  return { id: created.id, name: created.name };
}

/**
 * Creates a new file from a File or Blob (a screenshot, a PDF), keeping its own mime type.
 * Answers { id, name }.
 */
export async function createBinaryFile({ name, parentId, blob, mimeType }) {
  const details = { name, parents: [parentId], mimeType };

  // The same two-part "multipart" upload as createTextFile, but the content part is the raw bytes, so the
  // request body is built from Blobs rather than a string.
  const boundary = `fintrack-${crypto.randomUUID?.() || String(Math.random()).slice(2)}`;
  const body = new Blob([
    `--${boundary}\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n${JSON.stringify(details)}\r\n`,
    `--${boundary}\r\nContent-Type: ${mimeType}\r\n\r\n`,
    blob,
    `\r\n--${boundary}--`,
  ]);

  const uploadAddress = `${DRIVE_UPLOAD_API}/files?${new URLSearchParams({ uploadType: 'multipart', fields: 'id,name' })}`;
  const created = await sendToGoogle(uploadAddress, {
    method: 'POST',
    headers: { 'Content-Type': `multipart/related; boundary=${boundary}` },
    body,
  });
  return { id: created.id, name: created.name };
}

/**
 * The names of the files FinTrack can see directly inside a folder (with the "files FinTrack created"
 * permission, that is the files it put there itself). Used to give an upload a name nothing there has.
 */
export async function listFileNames(parentId) {
  const names = [];
  let pageToken;
  do {
    const page = await driveRequest('/files', {
      q: `'${parentId}' in parents and trashed = false`,
      fields: 'nextPageToken,files(name)',
      pageSize: '1000',
      ...(pageToken ? { pageToken } : {}),
    });
    names.push(...(page.files || []).map((file) => file.name));
    pageToken = page.nextPageToken;
  } while (pageToken);
  return names;
}

/** Replaces the content of a file FinTrack created earlier. */
export async function updateFileText(fileId, text, mimeType = 'text/plain') {
  const uploadAddress = `${DRIVE_UPLOAD_API}/files/${encodeURIComponent(fileId)}?${new URLSearchParams({ uploadType: 'media', fields: 'id' })}`;
  await sendToGoogle(uploadAddress, {
    method: 'PATCH',
    headers: { 'Content-Type': `${mimeType}; charset=UTF-8` },
    body: text,
  });
}

/** Moves a file FinTrack created to the Drive trash (that is how a change is undone). */
export async function trashFile(fileId) {
  const address = `${DRIVE_API}/files/${encodeURIComponent(fileId)}?${new URLSearchParams({ fields: 'id' })}`;
  await sendToGoogle(address, {
    method: 'PATCH',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ trashed: true }),
  });
}

/**
 * The files FinTrack created of one kind ('change' or 'settings') in a folder, oldest first.
 * Each file carries { fintrack: kind } in its appProperties, which is how they're told apart from
 * everything else in the folder.
 */
export async function listAppFiles(parentId, kind) {
  const query = `'${parentId}' in parents and trashed = false and appProperties has { key='fintrack' and value=${quoted(kind)} }`;
  const files = [];
  let pageToken;
  do {
    const page = await driveRequest('/files', {
      q: query,
      fields: 'nextPageToken,files(id,name,description,createdTime,modifiedTime)',
      orderBy: 'createdTime',
      pageSize: '1000',
      ...(pageToken ? { pageToken } : {}),
    });
    files.push(...(page.files || []));
    pageToken = page.nextPageToken;
  } while (pageToken);
  return files;
}
