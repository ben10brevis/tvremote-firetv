# TV Access shared-bot gateway

Cloudflare Worker + D1 gateway for the shared **@firetvremotebot** architecture.

## What it does

- Receives Telegram updates through one webhook (Fire TVs never call Telegram's getUpdates).
- Supports multiple Fire TV devices per Telegram account.
- Pairs a device using a single-use six-byte random code that expires after five minutes.
- Stores only SHA-256 hashes of device credentials and pairing codes in D1.
- Routes commands to the selected device owned by the Telegram chat.
- Lets devices acknowledge delivered commands and send status/error replies.
- Accepts bot commands only in private Telegram chats.

## Deploy

1. Create a Cloudflare Worker and D1 database named `tv-access`.
2. Replace `database_id` in `wrangler.toml` with the database ID.
3. Apply the schema:
   `npx wrangler d1 execute tv-access --remote --file=backend/schema.sql`
4. From `backend/`, configure secrets:
   - `npx wrangler secret put TELEGRAM_BOT_TOKEN`
   - `npx wrangler secret put TELEGRAM_WEBHOOK_SECRET` (generate a random value of at least 32 characters)
5. Deploy:
   `npx wrangler deploy`
6. Set the Telegram webhook to `https://YOUR-WORKER-URL/telegram/webhook` and supply the same webhook secret as Telegram's `secret_token`. Use a URL-encoded value if setting it through a query string.
7. In GitHub repository Settings → Secrets and variables → Actions → Variables, create `GATEWAY_BASE_URL` with the deployed Worker base URL. This is a public endpoint URL, not a secret.
8. Run the Android build workflow. Never distribute an APK built with an empty gateway URL.

## Pairing API

- `POST /device/pair/start` JSON `{"name":"Living Room Fire TV"}` — returns `code`, `deviceId`, `deviceToken`, `expiresIn`. The app stores the device token encrypted using Android Keystore AES-GCM.
- `GET /device/pair/status` with `Authorization: Bearer <deviceToken>` — returns pairing status.
- `GET /device/commands` — returns only that device's pending commands.
- `POST /device/commands/ack` JSON `{"ids":[1]}` — acknowledges command IDs belonging to that device.
- `POST /device/reply` JSON `{"message":"..." }` — sends a status/error message to the owning Telegram account.
- `GET /health` — public health check.

## Bot commands

`/start`, `/help`, `/connect CODE`, `/devices`, `/select DEVICE_ID`, `/disconnect [DEVICE_ID]`, `/show` (interactive app → profile → show selection), `/pause`, `/resume`, `/stop`, `/home`, `/status`.

The Worker creates its two lightweight bot conversation tables automatically on the first webhook update; no manual D1 migration is required for the interactive /show flow.\n\n## Important release caveats

This is an early implementation. It still needs pairing endpoint rate limits, webhook update deduplication, D1 retention/cleanup, abuse monitoring and end-to-end testing before a broad public launch. Pairing-code issuance is currently public and must be protected with Cloudflare rate limiting before a large-scale release. Commands are acknowledged after dispatch; the Android app's UI automation remains best-effort.

Do not put the Telegram bot token, webhook secret, or per-device tokens in source control or the APK. Keep ADB port 5555 private.
