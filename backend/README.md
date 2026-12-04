# TV Access shared bot gateway (early implementation)

This Worker is the central Telegram webhook + per-device command queue for the public shared-bot model. It replaces the unsafe design where every Fire TV polls Telegram's `getUpdates` using the same bot token.

## Current scope

- One shared bot: `@firetvremotebot`
- One Telegram account can pair multiple Fire TV devices.
- One-time pairing codes expire after five minutes.
- Each device receives a unique bearer token; only its own command queue is returned.
- Commands: `/start`, `/help`, `/connect CODE`, `/devices`, `/select DEVICE_ID`, `/disconnect [DEVICE_ID]`, `/serial [name]`, `/pause`, `/resume`, `/stop`, `/home`, `/status`.

**This is backend groundwork, not a complete public release.** The current Android APK still contains its old direct Telegram polling/configuration flow. The Android app must be updated to call these pairing/device endpoints before users can pair with this Worker. Do not distribute this as a working multi-user release yet.

## Deploy

1. Create a Cloudflare Worker and D1 database named `tv-access`.
2. Replace `database_id` in `wrangler.toml`.
3. Apply the schema: `npx wrangler d1 execute tv-access --remote --file=backend/schema.sql`.
4. From the `backend` directory, configure secrets:
   - `npx wrangler secret put TELEGRAM_BOT_TOKEN`
   - `npx wrangler secret put TELEGRAM_WEBHOOK_SECRET` (a random 32+ character secret)
5. Deploy: `npx wrangler deploy`.
6. Set the Telegram webhook once, using the bot token and Worker URL:
   `https://api.telegram.org/bot<TOKEN>/setWebhook?url=<WORKER_URL>/telegram/webhook&secret_token=<WEBHOOK_SECRET>`

Do not put either secret in source control, APK resources, build logs, or screenshots.

## API contract for the Android pairing integration

- `POST /device/pair/start` JSON: `{"name":"Living Room Fire TV"}`
  - Returns `code`, `deviceId`, `deviceToken`, `expiresIn`. Persist the token securely on the Fire TV. Display the code for the user to send to the bot.
- `GET /device/pair/status` with `Authorization: Bearer <deviceToken>`
  - Returns `{"paired":true|false}`.
- `GET /device/commands` with the same authorization header
  - Returns `{"commands":[{"id":1,"action":"PAUSE","argument":""}]}`.
- `POST /device/heartbeat` with the same authorization header.
- `GET /health` returns service health.

The app must poll only its own device endpoint, never Telegram `getUpdates`. A production hardening pass should add command acknowledgement/retry semantics, pairing-code rate limits, webhook update deduplication, abuse controls, and data retention limits before broad public use.

## Tested compatibility

The existing app has only been tested on Fire TV Stick / Fire OS 7.7.1.7 (Android 9) with JioHotstar. Other devices and apps are unverified.
