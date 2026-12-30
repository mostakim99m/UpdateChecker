# Update Checker

Check every app on your phone for updates in one tap, then open the store or the download page.

<p align="center"><img src="docs/screenshot.png" alt="Update Checker" width="560"></p>

## Features

- **Check all** looks up the newest version of every app; or check one app at a time.
- **Update** opens the right place: apps from the Play Store (or another store) open in that store, apps installed from a file or browser open their download page in your browser.
- Every app is tagged **Play Store**, another store's name, or **APK file** (installed from a file or browser, like most mods).
- No download page known for an APK file? The button opens a Google search for it instead.
- The home screen shows all apps at a glance: update available, latest, or unknown.
- Filters for updates, store apps, APK files, and apps not updated for 6 months.
- Apps that did not come from the Play Store but have a page there get an **Open Play** link in their details.
- Sort by updates, name, date, Play Store, APK files or size, and hide the apps that already have the latest version.
- App details: installed and latest version, where it came from, size, permissions, open and uninstall.
- Optional **weekly check** that notifies you when updates are found (off by default).
- Android version, security patch age and a shortcut to the phone's own system update.
- Light and dark theme.

## Where versions come from

| Installed from | Source |
| --- | --- |
| Play Store or another store | The app's Play Store page |
| File, browser or F-Droid | F-Droid API, then the Play Store page |
| My own apps | GitHub Releases API |

Aptoide can be turned on in Settings as an extra source; some networks block it. A check looks apps up by package name on these services. Nothing else leaves the phone.

## Install

1. Download the latest `UpdateChecker-x.y.z.apk` from **[Releases](https://github.com/mostakim99m/UpdateChecker/releases/latest)**.
2. Open it on your phone and allow *Install unknown apps* when asked. New versions install over the old one.

Requires Android 8.0 or newer.

## Known limits

- Google has no public API for Play Store versions, so they are read from the app's public Play Store page. This is unofficial and can stop working when Google changes the page. Some pages say "Varies with device" instead of a version. For those the date of the last update on Play is compared with the date on your phone; an APK file installed after that date stays "no version info".
- Play rolls updates out in stages, so the Play Store may not offer a new version to your phone yet.
- A check loads one web page per app, so use Wi-Fi if your data is limited.
- Android cannot tell a mod from the original app. "APK file" only means the app did not come from a store.
- F-Droid often signs apps with its own key. An app installed from somewhere else may need to be uninstalled before the F-Droid version installs.
- Android does not let a normal app update other apps silently, so the last tap is always in the store or browser.

## Building

Every push to `main` builds the signed APK with GitHub Actions and publishes it under Releases (the last 5 are kept). To build manually: **Actions › Build APK › Run workflow**. Bump `versionName` in `app/build.gradle.kts` for a new version.

You can also upload a `.zip` of the updated project to the repo root (**Add file › Upload files**): it is unpacked into the repo, built and released automatically.

---

Developed by **Mostakim Alam**
