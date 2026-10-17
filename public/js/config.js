// FinTrack settings. Nothing in here is secret.
//
// A Google client ID only tells Google which app is asking. Drive hands over data only after you
// sign in with your own account, and while the OAuth app stays in "Testing" mode, yours is the only
// account Google lets in at all.

export const CONFIG = {
  // The OAuth 2.0 "Web application" client ID from Google Cloud Console (SETUP.md, step 2).
  // It looks like '1234567890-abcdefg.apps.googleusercontent.com'.
  GOOGLE_CLIENT_ID: '966608532233-72tmj4ca5mf702pcces6biqdomib0fki.apps.googleusercontent.com',

  // Read-only. FinTrack never writes to your Drive; only the nightly Claude sync does.
  SCOPE: 'https://www.googleapis.com/auth/drive.readonly',

  // Where the database lives. Leave the ID empty and FinTrack finds "FinTrack/Database" by name.
  DATABASE_FOLDER_ID: '',
  ROOT_FOLDER_NAME: 'FinTrack',
  DATABASE_FOLDER_NAME: 'Database',
};
