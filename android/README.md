# Android alpha

Install the standalone APK on Android 8+ with Google Play services. Select **Connect Google Drive** and use the same Google account as SteamOS. Check that the expected games appear before uploading. Pick a game and its local save folder. Close the emulator and export a backup outside the selected folder before downloading. Upload replaces the cloud ZIP. Download overwrites matching files and keeps unrelated files. Transfers are manual. Avoid simultaneous writers because Drive updates the ZIP and catalog separately.

## Maintainer setup

Enable Drive API and register an Android OAuth client for `org.emusync.android` with the signing certificate SHA-1 from the Actions signing report in the same Google Cloud project as the SteamOS OAuth client. Check the consent screen and test-user access. The app requests drive.file. A separate project may see an empty library. No desktop secret or user-supplied OAuth configuration belongs in the app.

Run Gradle 8.9 on JDK 17 with Android SDK 35 using `gradle -p android :app:testDebugUnitTest :app:assembleDebug :app:signingReport` from the repo root. For repeatable alpha installs, set the Actions secret ANDROID_ALPHA_KEYSTORE_BASE64 to a base64-encoded dedicated Android debug keystore (default debug alias and passwords) before building and registering its SHA-1. Without this secret each fresh runner signs with a new key. A changed key requires a new OAuth registration and uninstalling the previous APK. Never use a production signing key for debug builds.
