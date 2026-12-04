# TV Access (prototype)

A separate Android companion app for Fire OS 7 / Android 9. It does not modify or replace CleanYourTV.

## What is included
- Android app module (`minSdk 28`, target SDK 28) for Fire OS 7 / Android 9.
- Foreground Telegram Bot API long-poll listener (HTTPS only).
- Strict numeric Telegram chat-ID allowlist.
- Accessibility companion service for best-effort JioHotstar UI navigation.
- Boot receiver to restart the listener after reboot.
- Commands: `/start`, `/help`, `/serial [name]`, `/pause`, `/resume`, `/stop`, `/home`, `/status`.

Default show: `Intiki Deepam Illalu`; profile target: exact profile label `J`.

## Important limitations
This is an initial prototype, not a tested release. JioHotstar's UI is not a stable automation API. The profile/search/playback flow uses visible text and can need tuning against screenshots from the actual Fire TV. `/pause` and `/resume` currently use visible accessibility labels and may not work on every player version. `/status` reports agent readiness, not verified playback state. The app cannot guarantee the exact episode resumes.

The default package string `in.startv.hotstar` is configurable in the app. If JioHotstar is installed under another package name on this Fire TV, update it before use.

## Build
Use Android Studio with JDK 17 and Android SDK 34, or run `./gradlew assembleDebug`.

## Setup
1. Create a Telegram bot with @BotFather; keep its token secret.
2. Obtain your numeric Telegram chat ID from a trusted bot/getUpdates flow; enter it in the app.
3. Install the APK, enter the token and chat ID, save/start.
4. Enable **TV Access** in Fire TV Accessibility settings.
5. Keep the TV online. Allow background activity and disable battery optimization for TV Access if Fire OS exposes those controls.
6. Test `/status`, then `/home`, then `/serial` while someone is present to observe the UI.

Never expose ADB port 5555 publicly. Telegram bot token is stored in app preferences in this prototype; use a dedicated bot and revoke its token if compromised.

### Find your numeric chat ID
1. Open your new bot in Telegram and press **Start** / send `/start`.
2. On a trusted device, open this URL after replacing `<TOKEN>` with the bot token:
   `https://api.telegram.org/bot<TOKEN>/getUpdates`
3. Find `message.chat.id` in the returned JSON. Do not share this URL or its response publicly; the URL contains your bot token.
4. Enter that numeric ID in TV Access. Then save/start the listener.

The build workflow in `.github/workflows/build.yml` can build the APK on GitHub Actions and upload it as an artifact. This environment could not download Gradle because outbound network access to `services.gradle.org` was unavailable, so no APK has been compiled or device-tested here.
