# TV Access

**Control your paired Fire TV Stick from Telegram — using the shared bot [@firetvremotebot](https://t.me/firetvremotebot).**

[![Build TV Access APK](https://github.com/ben10brevis/tvremote-firetv/actions/workflows/build.yml/badge.svg)](https://github.com/ben10brevis/tvremote-firetv/actions/workflows/build.yml)
[![Latest Release](https://img.shields.io/github/v/release/ben10brevis/tvremote-firetv?display_name=tag)](https://github.com/ben10brevis/tvremote-firetv/releases/latest)

## 📥 Downloads

Open **[TV Access Releases](https://github.com/ben10brevis/tvremote-firetv/releases/latest)** and download:

| File | Use |
|---|---|
| `app-release.apk` | Recommended — signed release build |
| `app-debug.apk` | Debug/testing build |

Install the release APK on your Fire TV Stick. If GitHub shows no release yet, the maintainer must first configure the signing secrets and run the workflow with **Publish a GitHub Release** enabled.

## ✨ Features

- 🔗 Pair a Fire TV with a six-digit one-time code
- 📱 Manage multiple paired Fire TV devices from one Telegram account
- 🎬 Start a JioHotstar show using `/show`
- ▶️ Search and open YouTube videos using `/show`
- 👤 Select and remember the JioHotstar profile
- ⏯️ Send pause, resume, stop and home commands
- 🔐 Per-device credentials protected with Android Keystore
- ☁️ Cloudflare Worker + D1 backend; bot credentials are not embedded in the APK

## 🚀 How to use

### 1. Install and pair

1. Download `app-release.apk` from the [latest release](https://github.com/ben10brevis/tvremote-firetv/releases/latest).
2. Install it on your Fire TV Stick. If prompted, allow installation from the app you used to open the APK.
3. Open **TV Access** and enable its Accessibility service when prompted/instructed by the app.
4. In TV Access, choose **Connect Telegram account** and note the six-digit code.
5. On your phone, open [@firetvremotebot](https://t.me/firetvremotebot) and send `/connect 123456`, replacing the example with the code shown on your TV.
6. Wait for the pairing confirmation.

### 2. Start a show

1. In Telegram, send `/devices` and select your Fire TV if you have more than one.
2. Send `/show`.
3. Choose **JioHotstar** or **YouTube**.
4. For JioHotstar, select your profile and enter the show or serial name. For YouTube, enter a video title or search phrase.
5. Keep the TV Access service enabled while the TV performs the navigation.

### 3. Other bot commands

| Command | Action |
|---|---|
| `/start`, `/help` | Show bot instructions |
| `/devices` | List paired TVs |
| `/select DEVICE_ID` | Select a paired TV |
| `/disconnect [DEVICE_ID]` | Disconnect a TV |
| `/pause`, `/resume` | Playback controls |
| `/stop`, `/home` | Stop automation / go home |
| `/status` | Check device status |

## 📺 Compatibility

- **Tested:** Amazon Fire TV Stick
- **Tested OS:** Fire OS 7.7.1.7 / Android 9
- **Supported apps:** JioHotstar (`in.startv.hotstar`) and YouTube (`com.amazon.firetv.youtube`)
- **Initial remembered profile:** `J` (changeable in Telegram)

Other Fire TV models, Android TV devices, streaming apps and Fire OS versions are not yet verified. Playback navigation uses Android Accessibility and is best-effort; app UI changes, ads, dialogs or profile prompts can interrupt it.

## 🧩 How it works

- Cloudflare Worker receives Telegram webhook updates for the shared bot.
- Cloudflare D1 stores pairing state and per-device command queues.
- Each Fire TV polls only its own queue using a unique random device credential.
- Device credentials are encrypted at rest using Android Keystore AES-GCM.
- Telegram bot token and webhook secret remain in Cloudflare Worker secrets.
- Commands are acknowledged by the device after dispatch.

## 🛠️ Maintainer: backend and signing setup

See [backend/README.md](backend/README.md) for Worker deployment. Configure the Worker secrets `TELEGRAM_BOT_TOKEN` and `TELEGRAM_WEBHOOK_SECRET`, and set the webhook to `/telegram/webhook`.

For signed APK builds, add these GitHub repository Actions secrets (Settings → Secrets and variables → Actions):

- `RELEASE_KEYSTORE_BASE64` — base64 text of the PKCS#12 release keystore
- `RELEASE_STORE_PASSWORD` — keystore password
- `RELEASE_KEY_ALIAS` — signing key alias
- `RELEASE_KEY_PASSWORD` — signing key password

Set the repository Actions variable `GATEWAY_BASE_URL` to the deployed HTTPS Worker URL if it differs from the configured default. Run **Actions → Build TV Access APK → Run workflow**, keep **Publish a GitHub Release** enabled, and provide a new release tag. Keep the keystore and passwords private and backed up; losing the signing key prevents future APK updates from being signed as the same app.

## 🔒 Security notes

This is an early public implementation, not yet a production-hardened service. Keep ADB port 5555 off the public internet. Never commit bot tokens, webhook secrets, signing keys, or user device credentials.
