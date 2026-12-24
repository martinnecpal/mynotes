# Privacy in Pero Poznámky

Applies to app version 0.11.1 and newer. Last changed: 24 December 2026. [Slovensky](SUKROMIE.md)

**In short:** Your notes are on your device, and they go to your Dropbox only if you connect it. The author of the app
has no server and can’t get to your notes. The app has no ads, no usage tracking
and no automatic error reporting.

## What is stored on the device

- **Notes and projects.** Other apps have no access to them.
- **Imported PDFs.** A note always contains the whole PDF, including pages you did not select during import.
- **Trash.** Deleted notes are permanently deleted after 30 days, the next time you open the app. To delete them sooner, use ⋮ › Trash.
- **Settings.** If you connect Dropbox, also the access key to it, your email and your account ID.

Exported files (PDF, PNG, ZIP) are saved where you put them. They are not password-protected; anyone
who gets to them can open them.

## Where the app connects

| Where | When | What is sent |
|---|---|---|
| **GitHub** | when you open the app, at most once every 6 hours, when you check by hand and when an update is downloaded | a request for the latest version, no notes |
| **Dropbox** | only if you connect it, also in the background | notes, project names and imported PDFs |

As with any connection, both services see your IP address and usually also the device model and Android version.
They handle data under their own rules: [GitHub](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement),
[Dropbox](https://www.dropbox.com/privacy). The check for a new version can’t be turned off in the app.

**About Dropbox:**

- The app can only see its own folder, not your other files.
- It reads your email and the used space from your account in order to show them to you.
- The transfer is encrypted. The app does not encrypt the notes themselves, so anyone with access to your Dropbox can read them.

**Android system backup:** if it is turned on on your device, Android may also save your notes and settings to your
Google account. The trash and the Dropbox access are not included. You can turn it off in the device settings.

## What the author of the app can see

- How many times the app was downloaded, and summary data from Dropbox such as the number of connected accounts.
- What you send them yourself.

**Reports on GitHub are public.** Before you send a screenshot, check that it contains nothing private.

## How to delete your data

1. **Disconnect Dropbox** on all devices: tap the Dropbox status › **Disconnect**. This deletes the access,
   the email and the account ID from the device. If you are offline at that moment, also remove the access on the Dropbox
   [connected apps](https://www.dropbox.com/account/connected_apps) page. Removing it only on that page does not delete the email
   and account ID from the device.
2. **Delete the app’s folder in Dropbox** (inside the Apps folder). Do this only after disconnecting, otherwise the app
   will upload the notes there again. Dropbox keeps deleted files for some time; you can remove them permanently in its
   deleted files section.
3. **Uninstall the app.** This also deletes all notes in it, so export them first if you want to keep them.
   Delete exported files and the system backup separately.

## Before testing

The app is in an early version and may contain bugs. Don’t put anything in it that you can’t afford to lose, and make
a backup from time to time: ⋮ › Export all notes.

## Questions and changes

Ask in [GitHub issues](https://github.com/martinnecpal/mynotes/issues) (they are public) or privately ask the person
who sent you the app. When what the app stores or sends changes, this text changes too; earlier versions
are in the [file history](https://github.com/martinnecpal/mynotes/commits/main/PRIVACY.md).
