// FinTrack settings. Nothing in here is secret.
//
// A Google client ID only tells Google which app is asking. Drive hands over data only after you
// sign in with your own account, and while the OAuth app stays in "Testing" mode, yours is the only
// account Google lets in at all.

export const CONFIG = {
  // The OAuth 2.0 "Web application" client ID from Google Cloud Console (SETUP.md, step 2).
  // It looks like '1234567890-abcdefg.apps.googleusercontent.com'.
  GOOGLE_CLIENT_ID: '966608532233-72tmj4ca5mf702pcces6biqdomib0fki.apps.googleusercontent.com',

  // Reading. FinTrack always signs in with read-only access to your Drive. The database itself is
  // only ever written by the nightly Claude sync.
  SCOPE: 'https://www.googleapis.com/auth/drive.readonly',

  // Saving. Asked for only when you first allow FinTrack to save changes (Accounts > Saving changes,
  // or your first Save). It lets FinTrack create files and change or trash only the files it created
  // itself (the change files and app-settings.json). It can't see anything new, and it can't touch
  // your database. SETUP.md explains how to add this scope in the Google Cloud console.
  WRITE_SCOPE: 'https://www.googleapis.com/auth/drive.file',

  // Where the database lives. Leave the ID empty and FinTrack finds "FinTrack/Database" by name.
  DATABASE_FOLDER_ID: '',
  ROOT_FOLDER_NAME: 'FinTrack',
  DATABASE_FOLDER_NAME: 'Database',
};
