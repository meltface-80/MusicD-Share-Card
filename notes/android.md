# The Android shell

None of this is run anywhere but on a phone. `ShellContractTest` reads it for the
mistakes below.

- `startForeground()` is the first thing `CardService.onCreate` does. Android ends an app
  that takes more than about five seconds, and says nothing. The rest starts on another
  thread.
- `CrashLog` is installed before the activity and the service. The last crash is in the
  diagnostics.
- A WebView opens no file picker without a `WebChromeClient`, and an unanswered callback kills
  the field for good. Cancelling and failing answer it too.
- The log is left out of Android's backup: it says what has been played.
- The page is loaded once. Coming back does not reload it.
- The screen is kept upright by `screenOrientation` in the manifest. From Android 16 that counts
  for nothing on a tablet or an unfolded phone, where the page has to do as it is.

## Copying the card

- `ClipData.newUri` over the app's own `FileProvider`. Android passes the permission on to
  whichever app is pasted into, because the provider grants it.
- The WebView's own clipboard says it worked and pastes nothing, so the page asks the app.
- The file's name decides whether it is a picture, so `CardFile` keeps the `.png` however
  long the title.
- There is no Share button. The owner asked for Copy instead.

## Saving to Downloads

Through `MediaStore` from Android 10, which needs no permission. The app cannot use a
download link, because a WebView writes no file for one.

## Updating

- `Updater` reads `dist/latest.json` on `main`, refuses a file on another host, and refuses a
  build that says it is unsigned.
- Seen: GitHub hands out a file by its branch as it was up to five minutes ago, whatever the
  request says, so a version just published was not there to "Check again". The newest commit
  is asked for first (sixty questions an hour, without a key) and the file read by it.
- The bar and the button are only on the device running the app, because that is where it
  installs.
- The APK goes to Android the old way (`ACTION_VIEW`), so each update may bring back the
  restriction on notification access. See [phone.md](phone.md).
