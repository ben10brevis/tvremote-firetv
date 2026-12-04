# TV Access

A separate Android companion app for Fire OS 7 / Android 9 (`minSdk 28`, `targetSdk 28`). It does not modify or replace CleanYourTV (`com.gathin.tvhome/.HomeKeyService`).

## Features
- Foreground Telegram Bot API long-poll listener (`TelegramService`, HTTPS only).
- Strict numeric Telegram chat-ID allowlist.
- Accessibility companion service (`HotstarAccessibilityService`) for best-effort JioHotstar (`in.startv.hotstar`) navigation and playback control.
- Boot receiver (`BootReceiver`) to restart `TelegramService` on `BOOT_COMPLETED` and `MY_PACKAGE_REPLACED`.
- Commands: `/start`, `/help`, `/serial`, `/serial <name>`, `/pause`, `/resume`, `/stop`, `/home`, `/status`.
- Default show: `Intiki Deepam Illalu`; JioHotstar profile: `J`.
- Live in-app and `/status` diagnostics showing whether `onServiceConnected()` actually bound the Accessibility Service (not just whether Secure Settings lists it).

## Preconfigured Build via GitHub Actions Secrets
Configure these repository secrets in GitHub (**Settings > Secrets and variables > Actions**):
- `TELEGRAM_BOT_TOKEN`: Your bot token from `@BotFather`.
- `TELEGRAM_CHAT_ID`: Your numeric Telegram chat ID.

`.github/workflows/build.yml` injects both secrets into `BuildConfig` at build time without printing them in logs or hardcoding them in source code. Keep the repository private if you upload preconfigured APK artifacts.

For local preconfigured builds without committing secrets:
```sh
TELEGRAM_BOT_TOKEN="..." TELEGRAM_CHAT_ID="..." ./gradlew assembleDebug
```

## Build & Verify
```sh
./gradlew testDebugUnitTest assembleDebug
```

### Install & Enable on Fire TV (preserving `com.gathin.tvhome/.HomeKeyService`)
1. Install the APK:
   ```sh
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Enable both `HomeKeyService` and `HotstarAccessibilityService` (toggle clear + set so Android 9 rebinds cleanly after `install -r`):
   ```sh
   adb shell "settings put secure enabled_accessibility_services ''"
   adb shell "settings put secure accessibility_enabled 0"
   adb shell "sleep 1"
   adb shell "settings put secure enabled_accessibility_services 'com.gathin.tvhome/.HomeKeyService:com.navvora.tvaccess/.HotstarAccessibilityService'"
   adb shell "settings put secure accessibility_enabled 1"
   ```
3. Verify both services are bound:
   ```sh
   adb shell dumpsys accessibility
   adb shell "logcat -d -s TVAccess.A11y TVAccess.Telegram"
   ```
4. Launch the app to verify live diagnostics show `CONNECTED`:
   ```sh
   adb shell am start -n com.navvora.tvaccess/.MainActivity
   ```
