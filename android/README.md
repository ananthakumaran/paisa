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

Starting the server creates a persistent foreground-service notification. The host app has Home, Logs, and Settings screens. Home shows server state, process CPU and memory, uptime, the local and LAN addresses, and controls to open, stop, or restart Paisa. The continuous status bar is twice as thick and sweeps the new color out from the center only when state changes. It is green while idle, purple during startup, sync, or recent server activity, yellow when stopped, and red on errors. Logs shows the bounded, color-code-cleaned output captured by the Android service and supports search, copy, and clear.

Settings supports System, Light, and Dark themes, a configurable server port, the synced data folder, an optional start-on-app-launch setting, and hiding the status bar. Port changes apply the next time the server starts. The activity monitor runs only while the host screen is visible; it reads process metrics every two seconds and polls a loopback-only status endpoint to detect requests from other devices. After a device restart, open Paisa Host and tap **Start Paisa server** again.

## Runtime notes

The Go server and Ledger executable are packaged under the Android ARM64 native-library directory so Android can execute these read-only APK components on Android 10 and newer. Ledger and its Termux shared-library dependencies are packaged together; exact package versions and license files are embedded in the APK assets.
