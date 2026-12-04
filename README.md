# TV Access

TV Access is an Android companion app that lets you control a paired Fire TV Stick through the shared Telegram bot **@firetvremotebot**.

## Current tested compatibility

- Tested device: Amazon Fire TV Stick
- Tested OS: Fire OS 7.7.1.7 / Android 9
- Tested streaming app: JioHotstar (`in.startv.hotstar`)
- Initial remembered JioHotstar profile: `J` (can be changed in Telegram)
- Default serial: `Intiki Deepam Illalu`

Other Fire TV models, Android TV devices, streaming apps and Fire OS versions are **not yet verified**. Playback navigation uses Android Accessibility and is best-effort; app UI changes, ads, dialogs or profile prompts can interrupt it.

## User pairing flow

1. Install the TV Access APK on your Fire TV.
2. Open TV Access and choose **Connect Telegram account**.
3. The app displays a one-time code valid for five minutes.
4. Open [@firetvremotebot](https://t.me/firetvremotebot) and send `/connect CODE`.
5. Keep TV Access open until it confirms pairing.
6. Use `/devices` in Telegram to view and select your paired TVs. Use `/show` to choose JioHotstar, select your profile and enter a show name.

One Telegram account can pair multiple Fire TVs. Commands are routed only to the selected device belonging to that Telegram account.

## Telegram commands

- `/start` or `/help` — instructions
- `/connect CODE` — pair a Fire TV
- `/devices` — list paired Fire TVs
- `/select DEVICE_ID` — select a Fire TV
- `/disconnect [DEVICE_ID]` — disconnect a Fire TV
- `/show` — choose JioHotstar, select/remember a profile, then enter a show name
- `/pause`, `/resume`, `/stop`, `/home`, `/status`

## Architecture

- Cloudflare Worker receives Telegram webhook updates for the shared bot.
- Cloudflare D1 stores pairing state and per-device command queues.
- Each Fire TV polls only its own queue using a unique random device credential.
- The device credential is encrypted at rest using Android Keystore AES-GCM.
- The Telegram bot token and webhook secret stay in Cloudflare Worker secrets and are never embedded in the APK.
- Commands are acknowledged by the device after dispatch.

## Backend deployment (maintainer)

See [backend/README.md](backend/README.md). Before building a distributable APK:

1. Deploy the Worker and D1 database.
2. Configure Worker secrets `TELEGRAM_BOT_TOKEN` and `TELEGRAM_WEBHOOK_SECRET`.
3. Set the Telegram webhook to `/telegram/webhook` with the matching secret token.
4. Set the GitHub Actions repository variable `GATEWAY_BASE_URL` to the deployed Worker URL (for example, `https://your-worker.your-subdomain.workers.dev`).
5. Run the **Build TV Access APK** workflow and test pairing on a Fire TV Stick.

Do not publish an APK built with an empty gateway URL; pairing will not work.

## Build locally

```sh
GATEWAY_BASE_URL="https://your-worker.your-subdomain.workers.dev" ./gradlew testDebugUnitTest assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Security and release status

This is an early public implementation, not yet a production-hardened service. Before inviting large numbers of users, add abuse/rate limits for pairing, Telegram webhook update deduplication, queue retention/cleanup, operational monitoring and a complete end-to-end test. Keep ADB port 5555 off the public internet. Never commit bot tokens, webhook secrets, or user device credentials.
