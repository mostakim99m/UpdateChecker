# Update Checker

Check every app on your phone for updates in one tap, then open the store or the download page.

<p align="center"><img src="docs/screenshot.png" alt="Update Checker" width="560"></p>

## Features

- **Check all** looks up the newest version of every app; or check one app at a time.
- **Update** opens the right place: apps from the Play Store (or another store) open in that store, apps installed from a file or browser open their download page in your browser.
- No download page known? The button opens a Google search for the app instead.
- The home screen shows all apps at a glance: update available, latest, or unknown.
- Filters for updates, apps not from a store, and apps not updated for 6 months.
- App details: installed and latest version, where it came from, size, permissions, open and uninstall.
- Optional **weekly check** that notifies you when updates are found (off by default).
- Android version, security patch age and a shortcut to the phone's own system update.
- Light and dark theme.

## Where versions come from

| Installed from | Source |
| --- | --- |
| Play Store or another store | Aptoide API (can be turned off in Settings) |
| File, browser or F-Droid | Aptoide API and F-Droid API |
| My own apps | GitHub Releases API |

A check sends app package names to these services. Nothing else leaves the phone.

## Install

1. Download the latest `UpdateChecker-x.y.z.apk` from **[Releases](https://github.com/mostakim99m/UpdateChecker/releases/latest)**.
2. Open it on your phone and allow *Install unknown apps* when asked. New versions install over the old one.

Requires Android 8.0 or newer.

## Known limits

- Google has no public API for Play Store versions, so store apps are looked up on Aptoide. Apps it does not have show "no version info", and a new version can reach Aptoide and Play on different days.
- An Aptoide version only counts when it is signed with the same key as the app on your phone.
- F-Droid often signs apps with its own key. An app installed from somewhere else may need to be uninstalled before the F-Droid version installs.
- Android does not let a normal app update other apps silently, so the last tap is always in the store or browser.

## Building

Every push to `main` builds the signed APK with GitHub Actions and publishes it under Releases (the last 5 are kept). To build manually: **Actions › Build APK › Run workflow**. Bump `versionName` in `app/build.gradle.kts` for a new version.

You can also upload a `.zip` of the updated project to the repo root (**Add file › Upload files**): it is unpacked into the repo, built and released automatically.

---

Developed by **Mostakim Alam**
