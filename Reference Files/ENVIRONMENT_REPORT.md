# Amanah Circle — Environment Inspection Report (Phase 0)

**Inspection Date:** 2026-12-10  
**Host OS:** Windows 10 (`10.0.19045`)  
**Constraint Followed:** Read-only inspection only; no software installed and no system settings modified.

---

## 1. Tooling Availability Matrix

| Required Tool | Status | Observed Location / Version | Notes & Impact |
|---|---|---|---|
| **JDK 17 (or compatible)** | **NOT INSTALLED** | Not on `PATH`; not in `Program Files`, `LOCALAPPDATA`, or user profile | Required for Gradle sync, Kotlin compilation, Robolectric unit tests, `keytool`, and APK/AAB builds (`build-release-apk.yml` uses Temurin JDK 17) |
| **Android SDK (`compileSdk = 36.1`)** | **NOT INSTALLED** | `C:\Users\kahns\AppData\Local\Android\Sdk` does not exist | Required for Android compilation, unit tests, lint, and APK/AAB packaging |
| **Android Platform Tools (`adb`)** | **INSTALLED** | `C:\platform-tools-latest-windows\platform-tools\adb.exe` (`Version 37.0.1-15733141`) | Present outside `PATH`; can be invoked directly for physical device inspection/installation |
| **Gradle / Wrapper** | **NOT AVAILABLE ON WINDOWS** | `gradle` not found; only POSIX `./gradlew` exists (targeting `gradle-9.3.1-bin.zip`); no `gradlew.bat` | Requires Gradle 9.3.1 (or `gradlew.bat`) + JDK 17 to build on Windows |
| **Node.js** | **INSTALLED** | `C:\Program Files\nodejs\node.exe` (`v24.18.0`) | Ready for migration scripts and `firestore.test.js` |
| **npm** | **INSTALLED (PS1 Restricted)** | `npm.cmd` (`11.16.0`) works via `cmd` / `npm.cmd`; `npm.ps1` blocked by PowerShell ExecutionPolicy | Use `npm.cmd` in PowerShell |
| **Firebase CLI (`firebase`)** | **NOT INSTALLED** | Not on `PATH` and not in `%APPDATA%\npm` | Needed (with JDK for Emulator Suite) to run `firestore.test.js` and deploy `firestore.rules` |
| **Google Cloud CLI (`gcloud`)** | **NOT INSTALLED** | Not found | Optional; useful only if exporting Firestore via GCS bucket |
| **Windows Package Manager (`winget`)** | **INSTALLED** | `C:\Users\kahns\AppData\Local\Microsoft\WindowsApps\winget.exe` | Available if user approves installing JDK 17, Gradle, Android SDK tools, or Firebase CLI |

---

## 2. What Is Required Before Phase 7/8 Builds & Rules Testing
1. **To run Android Unit Tests & Build APK/AAB locally on Windows:**
   - Install **Temurin JDK 17** (sets `JAVA_HOME` + provides `java`, `javac`, `keytool`).
   - Install **Android SDK** (`platforms;android-36`, `build-tools;36.0.0` or `36.1.0`, `platform-tools`).
   - Install **Gradle 9.3.1** (matching `gradle/wrapper/gradle-wrapper.properties`) or generate `gradlew.bat`.
   - Provide or generate `debug.keystore` (for `debugConfig`) and provide your existing release `.jks` / passwords (or create a new one securely if starting fresh) for `assembleRelease` / `bundleRelease`.
   - *(Alternative)* Run unit tests and APK builds in GitHub Actions via `.github/workflows/build-release-apk.yml`.
2. **To run `firestore.test.js` & deploy `firestore.rules` locally:**
   - Install **Firebase CLI** (`npm.cmd install -g firebase-tools`) + **JDK 17** (required by Firebase Firestore Emulator) and authenticate with `wfund66@gmail.com`.
