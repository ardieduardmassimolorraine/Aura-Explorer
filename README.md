# Aura Explorer 2.0

Dual-panel file manager and file opener for Android. By Atlas Company. English and Spanish.

## Install

- Open **Releases** on this repository
- Download `AuraExplorer.apk` from the newest release
- Uninstall any earlier Aura Explorer first (your files are not touched), then open the APK on your phone
- Allow "All files access" when the app asks

## Features

- Two panels: swipe in portrait, side by side in landscape and on tablets
- Drag and drop between panels and onto folders; copy or move, asked or automatic
- Tap any part of the path to jump there; hold Up to return to internal storage
- Home screen with storage ring, categories, gallery and pinned items
- Built-in image viewer, video player, music player, PDF reader, text editor
- "Open with Aura" from other apps
- Create ZIP (optional AES password)
- Extract ZIP, RAR, RAR5, 7z, TAR, GZ, BZ2, XZ
- Storage analyzer: open folders and files from the results
- Search with type filters; folder sizes in the list
- Trash, pins, editable Places
- PC link from any browser ([API](docs/PC-LINK-API.md))
- Themes: dark, pure black, graphite, light; eight accent colors

## Tests

Every push builds the app and runs it on an Android 14 emulator:
ZIP, RAR, 7z and TAR archives made by the official tools are compared byte for byte, and the main screens are used by script.
The release is published only when everything passes. Screenshots and logs are in the `ci-results` branch.

## Updating

Each build is currently signed with a new key, so a newer APK cannot install over an older one yet: uninstall first.

## Not included yet

- Account-based cloud sync (needs a server)
- Native desktop app
- Creating RAR files (the format is proprietary)
