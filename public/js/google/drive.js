// The handful of Google Drive calls FinTrack makes. Every one of them only reads.

import { CONFIG } from '../config.js';
import { localStore, STORAGE_KEYS } from '../core/storage.js';
import { currentAccessToken, forgetAccessToken, rememberEmail, SignInNeeded } from './auth.js';

const DRIVE_API = 'https://www.googleapis.com/drive/v3';
const FOLDER_MIME_TYPE = 'application/vnd.google-apps.folder';

/** A GET request to the Drive API with your token. Answers with parsed JSON, or a Blob for files. */
async function driveRequest(path, params, responseType = 'json') {
  const token = currentAccessToken();
  if (!token) throw new SignInNeeded();

  const query = params ? `?${new URLSearchParams(params)}` : '';
  const response = await fetch(DRIVE_API + path + query, { headers: { Authorization: `Bearer ${token}` } });

  if (response.status === 401) {
    forgetAccessToken();
    throw new SignInNeeded();
  }
  if (!response.ok) {
    let message = `Drive returned ${response.status}`;
    try {
      const body = await response.json();
      message = body.error?.message || message;
    } catch {
      // The error body wasn't JSON. The status code will have to do.
    }
    throw new Error(message);
  }

  return responseType === 'blob' ? response.blob() : response.json();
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
export const downloadFile = (fileId) => driveRequest(`/files/${fileId}`, { alt: 'media' }, 'blob');

/** Opens a file in Drive's own viewer. */
export const driveFileLink = (fileId) => `https://drive.google.com/file/d/${encodeURIComponent(fileId)}/view`;
export const driveFolderLink = (folderId) => `https://drive.google.com/drive/folders/${encodeURIComponent(folderId)}`;
