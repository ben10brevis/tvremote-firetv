const json = (data, status = 200) => new Response(JSON.stringify(data), {
  status, headers: { "content-type": "application/json; charset=utf-8" }
});
const now = () => Math.floor(Date.now() / 1000);
const hex = (bytes) => [...new Uint8Array(bytes)].map(x => x.toString(16).padStart(2, "0")).join("");
async function sha(value) {
  return hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value)));
}
function randomHex(bytes = 24) {
  const a = new Uint8Array(bytes); crypto.getRandomValues(a); return hex(a);
}
let tablesReady = false;
async function telegram(env, method, body) {
  const r = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body)
  });
  const data = await r.json();
  if (!data.ok) throw new Error(data.description || "Telegram API error");
  return data.result;
}
async function safeTelegram(env, method, body) {
  try {
    return await telegram(env, method, body);
  } catch (e) {
    console.warn("telegram_api_warn", method, e?.message || "unknown");
    return null;
  }
}
async function reply(env, chatId, text, extra = {}) {
  return telegram(env, "sendMessage", { chat_id: chatId, text, ...extra });
}
async function safeReply(env, chatId, text, extra = {}) {
  return safeTelegram(env, "sendMessage", { chat_id: chatId, text, ...extra });
}
async function ensureBotTables(db) {
  if (tablesReady) return;
  await db.prepare(`CREATE TABLE IF NOT EXISTS bot_user_settings (
    chat_id TEXT PRIMARY KEY, last_profile TEXT NOT NULL DEFAULT 'J',
    seek_seconds INTEGER NOT NULL DEFAULT 15, last_app TEXT NOT NULL DEFAULT 'jiohotstar'
  )`).run();
  try {
    await db.prepare("ALTER TABLE bot_user_settings ADD COLUMN seek_seconds INTEGER NOT NULL DEFAULT 15").run();
  } catch (_) {}
  try {
    await db.prepare("ALTER TABLE bot_user_settings ADD COLUMN last_app TEXT NOT NULL DEFAULT 'jiohotstar'").run();
  } catch (_) {}
  await db.prepare(`CREATE TABLE IF NOT EXISTS bot_sessions (
    chat_id TEXT PRIMARY KEY, step TEXT NOT NULL, selected_app TEXT NOT NULL DEFAULT 'jiohotstar',
    profile TEXT NOT NULL DEFAULT 'J', updated_at INTEGER NOT NULL
  )`).run();
  tablesReady = true;
}
async function getUserSettings(db, chatId) {
  const row = await db.prepare("SELECT last_profile, seek_seconds, last_app FROM bot_user_settings WHERE chat_id = ?").bind(chatId).first();
  const seek = [10, 15, 30].includes(Number(row?.seek_seconds)) ? Number(row.seek_seconds) : 15;
  const lastApp = row?.last_app === "youtube" ? "youtube" : "jiohotstar";
  return { lastProfile: row?.last_profile || "J", seekSeconds: seek, lastApp };
}
async function getLastProfile(db, chatId) {
  return (await getUserSettings(db, chatId)).lastProfile;
}
function buildRemoteKeyboard(seekSeconds) {
  const s = [10, 15, 30].includes(Number(seekSeconds)) ? Number(seekSeconds) : 15;
  const stepBtn = (sec) => ({ text: s === sec ? `✓ ${sec}s` : `${sec}s`, callback_data: `step:${sec}` });
  return {
    inline_keyboard: [
      [
        { text: `⏪ -${s}s`, callback_data: "ctrl:rew" },
        { text: "⏸ Pause", callback_data: "ctrl:pause" },
        { text: "▶️ Resume", callback_data: "ctrl:resume" },
        { text: `+${s}s ⏩`, callback_data: "ctrl:ff" }
      ],
      [stepBtn(10), stepBtn(15), stepBtn(30)],
      [
        { text: "🔉 Vol -", callback_data: "ctrl:voldown" },
        { text: "🔇 Mute", callback_data: "ctrl:mute" },
        { text: "🔊 Vol +", callback_data: "ctrl:volup" }
      ],
      [
        { text: "🎬 Another Show", callback_data: "ctrl:another" },
        { text: "⏹ Stop", callback_data: "ctrl:stop" },
        { text: "🏠 Home", callback_data: "ctrl:home" }
      ]
    ]
  };
}
async function sendRemotePanel(env, db, chatId, deviceName, heading = "") {
  const { seekSeconds } = await getUserSettings(db, chatId);
  const title = heading || `🎛️ TV Remote · ${deviceName}`;
  return safeReply(env, chatId, `${title}\nSeek step: ${seekSeconds}s (change anytime below)`, {
    reply_markup: buildRemoteKeyboard(seekSeconds)
  });
}
async function setSession(db, chatId, step, app = "jiohotstar", profile = "J") {
  await db.prepare(`INSERT INTO bot_sessions (chat_id, step, selected_app, profile, updated_at)
    VALUES (?, ?, ?, ?, ?) ON CONFLICT(chat_id) DO UPDATE SET
    step=excluded.step, selected_app=excluded.selected_app, profile=excluded.profile, updated_at=excluded.updated_at`)
    .bind(chatId, step, app, profile, now()).run();
}
async function clearSession(db, chatId) {
  await db.prepare("DELETE FROM bot_sessions WHERE chat_id = ?").bind(chatId).run();
}
async function getSelected(db, chatId) {
  const row = await db.prepare("SELECT selected_device_id FROM user_preferences WHERE chat_id = ?").bind(chatId).first();
  if (row?.selected_device_id) {
    const d = await db.prepare("SELECT * FROM devices WHERE id = ? AND chat_id = ? AND active = 1")
      .bind(row.selected_device_id, chatId).first();
    if (d) return d;
  }
  return db.prepare("SELECT * FROM devices WHERE chat_id = ? AND active = 1 ORDER BY created_at LIMIT 1")
    .bind(chatId).first();
}
async function askForApp(env, chatId) {
  return safeReply(env, chatId, "🎬 Choose the app you want to use:", {
    reply_markup: { inline_keyboard: [
      [{ text: "✨ JioHotstar", callback_data: "app:jiohotstar" }],
      [{ text: "▶️ YouTube", callback_data: "app:youtube" }]
    ] }
  });
}
async function askForProfile(env, chatId, db) {
  const last = await getLastProfile(db, chatId);
  return safeReply(env, chatId, `👤 Choose your JioHotstar profile. Your last profile was “${last}”.`, {
    reply_markup: { inline_keyboard: [
      [{ text: `✓ Use ${last}`, callback_data: "profile:last" }],
      [{ text: "＋ Change profile", callback_data: "profile:change" }]
    ] }
  });
}
async function askForShow(env, chatId, profile) {
  return safeReply(env, chatId, `✅ Profile selected: ${profile}\n\n🎞️ Now enter the show name:`);
}
async function finishShow(env, db, chatId, showName, profile) {
  const show = showName.trim().slice(0, 180);
  if (!show) return safeReply(env, chatId, "Please send a valid show name.");
  const device = await getSelected(db, chatId);
  if (!device) {
    await clearSession(db, chatId);
    return safeReply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
  }
  await db.prepare(`INSERT INTO bot_user_settings (chat_id, last_profile, seek_seconds, last_app) VALUES (?, ?, 15, 'jiohotstar')
    ON CONFLICT(chat_id) DO UPDATE SET last_profile = excluded.last_profile, last_app = 'jiohotstar'`)
    .bind(chatId, profile).run();
  await db.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, ?, ?, ?)")
    .bind(device.id, "SERIAL", profile + "\n" + show, now()).run();
  await clearSession(db, chatId);
  return safeReply(env, chatId, `📺 Sent to ${device.name}\n🎬 App: JioHotstar\n👤 Profile: ${profile}\n▶️ Show: ${show}`);
}
async function finishYouTube(env, db, chatId, query) {
  const title = query.trim().slice(0, 180);
  if (!title) return safeReply(env, chatId, "Please send a valid YouTube video title.");
  const device = await getSelected(db, chatId);
  if (!device) {
    await clearSession(db, chatId);
    return safeReply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
  }
  await db.prepare(`INSERT INTO bot_user_settings (chat_id, last_profile, seek_seconds, last_app) VALUES (?, 'J', 15, 'youtube')
    ON CONFLICT(chat_id) DO UPDATE SET last_app = 'youtube'`)
    .bind(chatId).run();
  await db.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, ?, ?, ?)")
    .bind(device.id, "YOUTUBE", title, now()).run();
  await clearSession(db, chatId);
  return safeReply(env, chatId, `📺 Sent to ${device.name}\n▶️ App: YouTube\n🔎 Search: ${title}`);
}
async function handleMessage(env, msg) {
  const chatId = String(msg.chat?.id || "");
  if (msg.chat?.type !== "private" || String(msg.from?.id || "") !== chatId) return;
  const text = String(msg.text || "").trim();
  if (!chatId) return;
  const [rawCommand, ...args] = text.split(/\s+/);
  const command = rawCommand.split("@")[0].toLowerCase();
  if (command === "/cancel") {
    await clearSession(env.DB, chatId);
    return safeReply(env, chatId, "Cancelled. Send /show whenever you're ready.");
  }
  if (command === "/start" || command === "/help") {
    await safeTelegram(env, "setMyCommands", { commands: [
      { command: "show", description: "Choose app, profile and show" },
      { command: "remote", description: "Open playback and sound controls" },
      { command: "devices", description: "View paired Fire TVs" },
      { command: "select", description: "Select a Fire TV device" },
      { command: "status", description: "Check TV connection" },
      { command: "pause", description: "Pause playback" },
      { command: "resume", description: "Resume playback" },
      { command: "stop", description: "Stop playback" },
      { command: "home", description: "Go to Fire TV home" },
      { command: "cancel", description: "Cancel current selection" }
    ] });
    return safeReply(env, chatId,
      "📺 NAVVORA TV ACCESS\n\nControl your Fire TV from Telegram.\n\n🎬 /show — choose app, profile and show\n🎛️ /remote — open playback & sound controls\n📱 /devices — view paired TVs\n🔀 /select DEVICE_ID — switch TV\n⏸ /pause  ▶️ /resume  ⏹ /stop\n🏠 /home  ℹ️ /status\n\nCurrently supported: Fire TV Stick + JioHotstar and YouTube.");
  }
  if (command === "/remote") {
    const device = await getSelected(env.DB, chatId);
    if (!device) return safeReply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
    return sendRemotePanel(env, env.DB, chatId, device.name);
  }
  if (command === "/show") {
    await setSession(env.DB, chatId, "await_app");
    return askForApp(env, chatId);
  }
  if (command === "/connect") {
    const code = (args[0] || "").toUpperCase();
    if (!/^\d{6}$/.test(code)) return safeReply(env, chatId, "Usage: /connect CODE\nGenerate a fresh code in the TV Access app.");
    const codeHash = await sha(code);
    const pending = await env.DB.prepare("SELECT * FROM pairing_codes WHERE code_hash = ? AND consumed = 0 AND expires_at > ?")
      .bind(codeHash, now()).first();
    if (!pending) return safeReply(env, chatId, "That pairing code is invalid or expired. Generate a new one on your Fire TV.");
    const deviceId = pending.device_id;
    await env.DB.batch([
      env.DB.prepare("INSERT INTO devices (id, chat_id, name, token_hash, created_at, last_seen, active) VALUES (?, ?, ?, ?, ?, ?, 1)")
        .bind(deviceId, chatId, pending.device_name, pending.token_hash, now(), now()),
      env.DB.prepare("UPDATE pairing_codes SET consumed = 1 WHERE code_hash = ?").bind(codeHash),
      env.DB.prepare("INSERT INTO user_preferences (chat_id, selected_device_id) VALUES (?, ?) ON CONFLICT(chat_id) DO UPDATE SET selected_device_id = excluded.selected_device_id")
        .bind(chatId, deviceId)
    ]);
    return safeReply(env, chatId, `✅ Connected: ${pending.device_name}\nDevice ID: ${deviceId}\nUse /devices to manage your TVs.`);
  }
  if (command === "/devices") {
    const { results } = await env.DB.prepare("SELECT id, name, last_seen FROM devices WHERE chat_id = ? AND active = 1 ORDER BY created_at")
      .bind(chatId).all();
    if (!results.length) return safeReply(env, chatId, "No Fire TVs paired yet. Open TV Access on your Fire TV and send /connect CODE.");
    const selected = await getSelected(env.DB, chatId);
    const lines = results.map(d => `${d.id === selected?.id ? "👉 " : ""}${d.name} — ${d.id} — ${d.last_seen && now() - d.last_seen < 180 ? "online" : "not recently seen"}`);
    return safeReply(env, chatId, "📺 YOUR FIRE TVs\n\n" + lines.join("\n") + "\n\nSelect one with /select DEVICE_ID");
  }
  if (command === "/select") {
    const id = args[0] || "";
    const d = await env.DB.prepare("SELECT id FROM devices WHERE id = ? AND chat_id = ? AND active = 1").bind(id, chatId).first();
    if (!d) return safeReply(env, chatId, "Device not found. Use /devices.");
    await env.DB.prepare("INSERT INTO user_preferences (chat_id, selected_device_id) VALUES (?, ?) ON CONFLICT(chat_id) DO UPDATE SET selected_device_id = excluded.selected_device_id")
      .bind(chatId, id).run();
    return safeReply(env, chatId, "✅ Selected device " + id);
  }
  if (command === "/disconnect") {
    const id = args[0] || (await getSelected(env.DB, chatId))?.id;
    if (!id) return safeReply(env, chatId, "No paired device found.");
    await env.DB.prepare("UPDATE devices SET active = 0 WHERE id = ? AND chat_id = ?").bind(id, chatId).run();
    await env.DB.prepare("DELETE FROM command_queue WHERE device_id = ?").bind(id).run();
    return safeReply(env, chatId, "Device disconnected: " + id);
  }
  const actions = { "/pause": "PAUSE", "/resume": "RESUME", "/stop": "STOP", "/home": "HOME", "/status": "STATUS" };
  if (actions[command]) {
    const device = await getSelected(env.DB, chatId);
    if (!device) return safeReply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
    await env.DB.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, ?, ?, ?)")
      .bind(device.id, actions[command], "", now()).run();
    return safeReply(env, chatId, `📺 Sent ${actions[command]} to ${device.name}.`);
  }
  if (!text.startsWith("/")) {
    const session = await env.DB.prepare("SELECT * FROM bot_sessions WHERE chat_id = ?").bind(chatId).first();
    if (session && session.updated_at < now() - 600) {
      await clearSession(env.DB, chatId);
      return safeReply(env, chatId, "Previous /show selection expired. Send /show to start again.");
    }
    if (session?.step === "await_profile_name") {
      const profile = text.slice(0, 48);
      if (!profile) return safeReply(env, chatId, "Please enter a valid profile name.");
      await env.DB.prepare("INSERT INTO bot_user_settings (chat_id, last_profile) VALUES (?, ?) ON CONFLICT(chat_id) DO UPDATE SET last_profile=excluded.last_profile")
        .bind(chatId, profile).run();
      await setSession(env.DB, chatId, "await_show", "jiohotstar", profile);
      return askForShow(env, chatId, profile);
    }
    if (session?.step === "await_show") return finishShow(env, env.DB, chatId, text, session.profile || "J");
    if (session?.step === "await_youtube_query") return finishYouTube(env, env.DB, chatId, text);
  }
  return safeReply(env, chatId, "Unknown command. Send /help.");
}
async function handleCallback(env, query) {
  const chatId = String(query.message?.chat?.id || "");
  if (!chatId || query.message?.chat?.type !== "private" || String(query.from?.id || "") !== chatId) return;
  const data = String(query.data || "");
  if (data === "app:youtube") {
    await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id });
    await setSession(env.DB, chatId, "await_youtube_query", "youtube", "");
    return safeReply(env, chatId, "▶️ Enter the YouTube video title or search phrase:");
  }
  if (data === "app:jiohotstar") {
    await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id });
    const last = await getLastProfile(env.DB, chatId);
    await setSession(env.DB, chatId, "await_profile_choice", "jiohotstar", last);
    return askForProfile(env, chatId, env.DB);
  }
  if (data === "profile:last") {
    await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id });
    const last = await getLastProfile(env.DB, chatId);
    await setSession(env.DB, chatId, "await_show", "jiohotstar", last);
    return askForShow(env, chatId, last);
  }
  if (data === "profile:change") {
    await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id });
    await setSession(env.DB, chatId, "await_profile_name", "jiohotstar", "");
    return safeReply(env, chatId, "✏️ Enter your JioHotstar profile name:");
  }
  if (data.startsWith("step:")) {
    const sec = Number(data.slice(5));
    if (![10, 15, 30].includes(sec)) {
      return safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id, text: "Unsupported seek step." });
    }
    await env.DB.prepare(`INSERT INTO bot_user_settings (chat_id, last_profile, seek_seconds) VALUES (?, 'J', ?)
      ON CONFLICT(chat_id) DO UPDATE SET seek_seconds = excluded.seek_seconds`).bind(chatId, sec).run();
    await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id, text: `Seek step set to ${sec}s` });
    if (query.message?.message_id) {
      await safeTelegram(env, "editMessageReplyMarkup", {
        chat_id: chatId,
        message_id: query.message.message_id,
        reply_markup: buildRemoteKeyboard(sec)
      });
    }
    return;
  }
  if (data.startsWith("ctrl:")) {
    const ctrl = data.slice(5);
    const device = await getSelected(env.DB, chatId);
    if (!device) {
      await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id, text: "No Fire TV paired." });
      return safeReply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
    }
    const { lastProfile, seekSeconds, lastApp } = await getUserSettings(env.DB, chatId);
    if (ctrl === "another") {
      await env.DB.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, 'STOP', '', ?)")
        .bind(device.id, now()).run();
      await safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id, text: "Stopping current playback..." });
      if (lastApp === "youtube") {
        await setSession(env.DB, chatId, "await_youtube_query", "youtube", "");
        return safeReply(env, chatId, `⏹ Stopped current playback on ${device.name}.\n\n▶️ Enter the next YouTube video title or search phrase:`);
      }
      await setSession(env.DB, chatId, "await_show", "jiohotstar", lastProfile);
      return safeReply(env, chatId, `⏹ Stopped current playback on ${device.name}.\n\n🎞️ Enter the next show name to play in JioHotstar (Profile: ${lastProfile}):`, {
        reply_markup: { inline_keyboard: [[{ text: "＋ Change profile", callback_data: "profile:change" }]] }
      });
    }
    const map = {
      rew: ["SEEK_BACKWARD", String(seekSeconds), `⏪ Seeking -${seekSeconds}s`],
      ff: ["SEEK_FORWARD", String(seekSeconds), `⏩ Seeking +${seekSeconds}s`],
      pause: ["PAUSE", "", "⏸ Pausing playback"],
      resume: ["RESUME", "", "▶️ Resuming playback"],
      voldown: ["VOLUME_DOWN", "", "🔉 Volume down"],
      mute: ["VOLUME_MUTE", "", "🔇 Toggling mute"],
      volup: ["VOLUME_UP", "", "🔊 Volume up"],
      stop: ["STOP", "", "⏹ Stopping playback"],
      home: ["HOME", "", "🏠 Going to Fire TV Home"]
    };
    const entry = map[ctrl];
    if (!entry) {
      return safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id });
    }
    await env.DB.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, ?, ?, ?)")
      .bind(device.id, entry[0], entry[1], now()).run();
    return safeTelegram(env, "answerCallbackQuery", { callback_query_id: query.id, text: entry[2] });
  }
}
async function route(request, env) {
  const url = new URL(request.url);
  if (request.method === "GET" && url.pathname === "/health") return json({ ok: true, service: "TV Access gateway" });
  if (request.method === "POST" && url.pathname === "/telegram/webhook") {
    if (!env.TELEGRAM_WEBHOOK_SECRET || request.headers.get("x-telegram-bot-api-secret-token") !== env.TELEGRAM_WEBHOOK_SECRET)
      return json({ error: "unauthorized" }, 401);
    await ensureBotTables(env.DB);
    const update = await request.json();
    if (update.message) await handleMessage(env, update.message);
    if (update.callback_query) await handleCallback(env, update.callback_query);
    return json({ ok: true });
  }
  if (request.method === "POST" && url.pathname === "/device/pair/start") {
    const currentNow = now();
    await env.DB.prepare("DELETE FROM pairing_codes WHERE expires_at <= ? OR consumed = 1").bind(currentNow).run();
    const pendingCount = await env.DB.prepare("SELECT COUNT(*) AS cnt FROM pairing_codes WHERE consumed = 0 AND expires_at > ?")
      .bind(currentNow).first();
    if ((pendingCount?.cnt || 0) >= 200) {
      return json({ error: "Too many active pairing requests. Try again shortly." }, 429);
    }
    const body = await request.json().catch(() => ({}));
    const code = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1000000).padStart(6, "0");
    const deviceId = randomHex(6).toUpperCase();
    const deviceToken = randomHex(32);
    await env.DB.prepare("INSERT INTO pairing_codes (code_hash, device_id, token_hash, device_name, expires_at) VALUES (?, ?, ?, ?, ?)")
      .bind(await sha(code), deviceId, await sha(deviceToken), String(body.name || "Fire TV").slice(0, 48), currentNow + 300).run();
    return json({ code, deviceId, deviceToken, expiresIn: 300 });
  }
  if (url.pathname.startsWith("/device/")) {
    const token = request.headers.get("authorization")?.replace(/^Bearer\s+/i, "") || "";
    if (!token) return json({ error: "unauthorized" }, 401);
    const tokenHash = await sha(token);
    const currentNow = now();
    const device = await env.DB.prepare("SELECT id, chat_id, last_seen FROM devices WHERE token_hash = ? AND active = 1").bind(tokenHash).first();
    if (!device) {
      const pending = await env.DB.prepare("SELECT device_id FROM pairing_codes WHERE token_hash = ? AND consumed = 0 AND expires_at > ?")
        .bind(tokenHash, currentNow).first();
      if (!pending) return json({ error: "unauthorized" }, 401);
      if (url.pathname === "/device/pair/status") {
        const linked = await env.DB.prepare("SELECT id FROM devices WHERE id = ? AND active = 1").bind(pending.device_id).first();
        return json({ paired: !!linked });
      }
      return json({ error: "pairing_pending" }, 409);
    }
    if (url.pathname === "/device/pair/status" && request.method === "GET") return json({ paired: true, deviceId: device.id });
    if (url.pathname === "/device/commands" && request.method === "GET") {
      const cutoff = currentNow - 300;
      const { results } = await env.DB.prepare("SELECT id, action, argument FROM command_queue WHERE device_id = ? AND delivered_at IS NULL AND created_at >= ? ORDER BY id LIMIT 10")
        .bind(device.id, cutoff).all();
      if (!device.last_seen || currentNow - device.last_seen >= 60) {
        await env.DB.prepare("UPDATE devices SET last_seen = ? WHERE id = ? AND (last_seen IS NULL OR last_seen < ?)")
          .bind(currentNow, device.id, currentNow - 55).run();
      }
      return json({ commands: results });
    }
    if (url.pathname === "/device/commands/ack" && request.method === "POST") {
      const body = await request.json();
      const ids = Array.isArray(body.ids) ? body.ids.filter(x => Number.isInteger(x) && x > 0).slice(0, 10) : [];
      if (ids.length) {
        const placeholders = ids.map(() => "?").join(",");
        await env.DB.prepare("UPDATE command_queue SET delivered_at = ? WHERE device_id = ? AND id IN (" + placeholders + ") AND delivered_at IS NULL")
          .bind(currentNow, device.id, ...ids).run();
      }
      await env.DB.prepare("DELETE FROM command_queue WHERE device_id = ? AND ((delivered_at IS NOT NULL AND delivered_at < ?) OR (delivered_at IS NULL AND created_at < ?))")
        .bind(device.id, currentNow - 86400, currentNow - 86400).run();
      return json({ ok: true });
    }
    if (url.pathname === "/device/reply" && request.method === "POST") {
      const body = await request.json();
      const message = String(body.message || "").slice(0, 3500);
      if (!message) return json({ error: "message_required" }, 400);
      const extra = {};
      if (body.showControls === true) {
        await ensureBotTables(env.DB);
        const { seekSeconds } = await getUserSettings(env.DB, device.chat_id);
        extra.reply_markup = buildRemoteKeyboard(seekSeconds);
      }
      await reply(env, device.chat_id, message, extra);
      return json({ ok: true });
    }
    if (url.pathname === "/device/heartbeat" && request.method === "POST") {
      await env.DB.prepare("UPDATE devices SET last_seen = ? WHERE id = ?").bind(now(), device.id).run();
      return json({ ok: true });
    }
  }
  return json({ error: "not_found" }, 404);
}
export default {
  async fetch(request, env) {
    try { return await route(request, env); }
    catch (e) { console.error("gateway_error", e?.message || "unknown"); return json({ error: "internal_error" }, 500); }
  }
};