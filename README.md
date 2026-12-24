# Inkuna – handwritten notes

Simple handwritten notes for Android tablets with a stylus (S Pen).
Tuned for the Samsung Galaxy Tab S11 Ultra (Android 16); needs Android 10 or newer.

The app is in English, and in Slovak on devices set to Slovak. On Android 13 and newer you can pick the language
in the system settings: Apps › Inkuna › Language.

## Installation

1. On the tablet, open this link in Chrome:
   **https://github.com/martinnecpal/mynotes/releases/latest/download/PeroPoznamky.apk**
2. When the download finishes, tap the notification (or open My Files › Downloads).
   The file still has the app’s former name, Pero Poznámky.
3. Allow installs from this source. If Play Protect shows a warning, expand the details and choose “Install anyway”.

The app offers new versions by itself: tap **Update** and confirm the installation, your notes will be kept.
For the first update you need to allow installs from this app, just once. You can also check by hand in the ⋮ menu.

**Don’t uninstall the app if an update fails.** Uninstalling deletes your notes.

What the app stores, where it connects and how to delete your data: [Privacy](PRIVACY.md).

## For testers

This is an early version and it may contain bugs. Don’t keep anything in it that you can’t afford to lose, and make
a backup from time to time: ⋮ › Export all notes.

What helps most is using it for your real notes. In particular, please try:

- writing, highlighting and erasing, also while your palm rests on the screen
- importing a PDF and writing on it, then exporting it
- connecting your own Dropbox, ideally on two devices
- deleting a note and restoring it from the trash
- updating the app when it offers a new version

Report bugs and ideas in [GitHub issues](https://github.com/martinnecpal/mynotes/issues/new/choose), or privately to the person who
sent you the app. Please include your device model, the app version and the steps that led to the problem.
**GitHub issues are public**, so check that your screenshots contain nothing private.

## Controls

| What | How |
|---|---|
| Write | S Pen (line width follows pressure) |
| Erase | the Eraser tool, or hold the button on the pen |
| Scroll / zoom | one finger / two fingers |
| Find what you have written | the “Show all content” icon at the top, or the preview at the bottom of the left panel (tap / drag) |
| Original size | the “100%” button |
| Draw with a finger | the hand icon in the toolbar |
| Projects | tap the name above the note list to open, create or delete a project (its notes go to the trash) |
| Move a note | ⋮ › Move to project |
| Write on a PDF | ⋮ › Import PDF, choose the pages (up to 32 MB); a new note is created |
| Restore a deleted note | ⋮ › Trash; notes stay there for 30 days |
| Export | ⋮ › Export to PDF or as image (PNG) |
| Back up everything | ⋮ › Export all notes; creates a ZIP file including projects |
| Load a backup | ⋮ › Import from backup; existing notes are not overwritten |

Notes are saved automatically on the device (`.ppn` files in the app’s storage).

## Backup and sync with your own Dropbox

Everyone connects their own Dropbox account; a free one is enough. The author of the app can’t see your notes.

1. In the note list, tap **Connect Dropbox** and then **Open Dropbox**.
2. Sign in, allow access and copy the code you are shown.
3. Return to the app, paste the code and tap **Connect**.

Do the same on each device with the same account; from then on notes sync by themselves. In Dropbox the app
can only see its own folder.

- If you edit the same note on two devices at once, both versions are kept (one as “copy from another device”).
- Below the sync status you can see the space in your whole Dropbox: green is used, blue is free.
- A damaged note stays in the list as **Unreadable note**. Tap it and choose **Restore from Dropbox**.
- Each project is a separate folder in Dropbox; notes without a project are outside these folders.
- Deleting a note or a project carries over to all your devices.
- With battery saver on, the last change may only be uploaded the next time you open the app.

## Development

The test build **Inkuna DEBUG** installs next to the release one (different package ID, its own notes).
With a tablet connected over adb: `scripts/tablet.sh run` (build and start), `shot` (screenshot),
`log`, `crash`, `pr <number>` (test APK from a PR).

- Kotlin, Jetpack Compose, [Jetpack Ink](https://developer.android.com/jetpack/androidx/releases/ink) 1.0
- `./gradlew assembleRelease` – APK, `./gradlew testDebugUnitTest` – tests
- Texts: `app/src/main/res/values` (English, default) and `values-sk` (Slovak)
- Sync: `dropbox.appKey=…` in `local.properties`, the `DROPBOX_APP_KEY` secret in Actions; without the key it is turned off
- Signing: a `keystore.properties` file (not in git), otherwise the debug key
- On every push to `main`, GitHub Actions (`.github/workflows/build.yml`) runs the tests,
  builds an APK signed with the key from the `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` secrets and publishes it in Releases
