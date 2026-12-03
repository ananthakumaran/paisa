# Paisa Host for Android

This is a self-contained Android ARM64 host for the existing Paisa Go server and web interface. It bundles Ledger CLI from the Termux ARM64 package repository; users do not install Termux.

## Build

The GitHub Actions workflow `Android APK` creates a debug-signed APK artifact on pushes to `master` and on manual runs. Version-tag releases build this APK in parallel with the existing desktop and Docker targets and publish it as `paisa-host-android-arm64.apk`. To build locally, install Go 1.24, Node.js 24, Java 17, Gradle 8.11.1, Android platform 35, build-tools 35.0.0, NDK 27.2.12479018, `patchelf`, and `binutils`, then run:

```sh
npm ci
./scripts/build-android.sh
```

The APK is written to `dist/paisa-host-debug.apk`. It targets Android 11 (API 30) and newer and supports ARM64 (`arm64-v8a`).

## First run and storage

Choose the ordinary shared folder that Syncthing already syncs, such as `Documents/Paisa`. Android asks once for **Allow access to manage all files**, then the system folder picker lets you select the directory. Paisa works directly on `paisa.yaml` and the journal in that directory. If the folder is empty, the app creates `paisa.yaml` and `main.ledger`.

The app stores its SQLite database in its private app files directory and always uses Ledger, regardless of `ledger_cli` in the YAML file. After syncing journal changes from another device, use Paisa's **Sync Journal** action to refresh reports. Avoid editing the same journal simultaneously from multiple devices.

Starting the server creates a persistent foreground-service notification. **Open Paisa** opens the existing web UI in the browser. The app displays a LAN address for other devices. After a device restart, open Paisa Host and tap **Start Paisa server** again.

## Runtime notes

The Go server and Ledger executable are packaged under the Android ARM64 native-library directory so Android can execute these read-only APK components on Android 10 and newer. Ledger and its Termux shared-library dependencies are packaged together; exact package versions and license files are embedded in the APK assets.
