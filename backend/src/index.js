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
async function telegram(env, method, body) {
  const r = await fetch(`https://api.telegram.org/bot${env.TELEGRAM_BOT_TOKEN}/${method}`, {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body)
  });
  const data = await r.json();
  if (!data.ok) throw new Error(data.description || "Telegram API error");
  return data.result;
}
async function reply(env, chatId, text) {
  return telegram(env, "sendMessage", { chat_id: chatId, text });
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
async function handleMessage(env, msg) {
  const chatId = String(msg.chat?.id || "");
  if (msg.chat?.type !== "private" || String(msg.from?.id || "") !== chatId) return;
  const text = String(msg.text || "").trim();
  if (!chatId || !text.startsWith("/")) return;
  const [rawCommand, ...args] = text.split(/\s+/);
  const command = rawCommand.split("@")[0].toLowerCase();
  if (command === "/start" || command === "/help") {
    return reply(env, chatId,
      "📺 TV Access\n\n1) On your Fire TV, open TV Access and generate a pairing code.\n2) Send /connect CODE here.\n3) Use /devices to view your TVs.\n\nCommands: /devices, /select DEVICE_ID, /disconnect [DEVICE_ID], /serial [name], /pause, /resume, /stop, /home, /status\n\nCurrently tested on Fire TV Stick + JioHotstar only.");
  }
  if (command === "/connect") {
    const code = (args[0] || "").toUpperCase();
    if (!/^[A-F0-9]{12}$/.test(code)) return reply(env, chatId, "Usage: /connect CODE\nGenerate a fresh code in the TV Access app.");
    const codeHash = await sha(code);
    const pending = await env.DB.prepare("SELECT * FROM pairing_codes WHERE code_hash = ? AND consumed = 0 AND expires_at > ?")
      .bind(codeHash, now()).first();
    if (!pending) return reply(env, chatId, "That pairing code is invalid or expired. Generate a new one on your Fire TV.");
    const deviceId = pending.device_id;
    await env.DB.batch([
      env.DB.prepare("INSERT INTO devices (id, chat_id, name, token_hash, created_at, last_seen, active) VALUES (?, ?, ?, ?, ?, ?, 1)")
        .bind(deviceId, chatId, pending.device_name, pending.token_hash, now(), now()),
      env.DB.prepare("UPDATE pairing_codes SET consumed = 1 WHERE code_hash = ?").bind(codeHash),
      env.DB.prepare("INSERT INTO user_preferences (chat_id, selected_device_id) VALUES (?, ?) ON CONFLICT(chat_id) DO UPDATE SET selected_device_id = excluded.selected_device_id")
        .bind(chatId, deviceId)
    ]);
    return reply(env, chatId, `✅ Connected: ${pending.device_name}\nDevice ID: ${deviceId}\nUse /devices to manage your TVs.`);
  }
  if (command === "/devices") {
    const { results } = await env.DB.prepare("SELECT id, name, last_seen FROM devices WHERE chat_id = ? AND active = 1 ORDER BY created_at")
      .bind(chatId).all();
    if (!results.length) return reply(env, chatId, "No Fire TVs paired yet. Open TV Access on your Fire TV and send /connect CODE.");
    const selected = await getSelected(env.DB, chatId);
    const lines = results.map(d => `${d.id === selected?.id ? "👉 " : ""}${d.name} — ${d.id} — ${d.last_seen && now() - d.last_seen < 120 ? "online" : "not recently seen"}`);
    return reply(env, chatId, "Your Fire TVs:\n" + lines.join("\n") + "\n\nSelect one with /select DEVICE_ID");
  }
  if (command === "/select") {
    const id = args[0] || "";
    const d = await env.DB.prepare("SELECT id FROM devices WHERE id = ? AND chat_id = ? AND active = 1").bind(id, chatId).first();
    if (!d) return reply(env, chatId, "Device not found. Use /devices.");
    await env.DB.prepare("INSERT INTO user_preferences (chat_id, selected_device_id) VALUES (?, ?) ON CONFLICT(chat_id) DO UPDATE SET selected_device_id = excluded.selected_device_id")
      .bind(chatId, id).run();
    return reply(env, chatId, "✅ Selected device " + id);
  }
  if (command === "/disconnect") {
    const id = args[0] || (await getSelected(env.DB, chatId))?.id;
    if (!id) return reply(env, chatId, "No paired device found.");
    await env.DB.prepare("UPDATE devices SET active = 0 WHERE id = ? AND chat_id = ?").bind(id, chatId).run();
    await env.DB.prepare("DELETE FROM command_queue WHERE device_id = ?").bind(id).run();
    return reply(env, chatId, "Device disconnected: " + id);
  }
  const actions = {
    "/serial": "SERIAL", "/pause": "PAUSE", "/resume": "RESUME",
    "/stop": "STOP", "/home": "HOME", "/status": "STATUS"
  };
  if (!actions[command]) return reply(env, chatId, "Unknown command. Send /help.");
  const device = await getSelected(env.DB, chatId);
  if (!device) return reply(env, chatId, "No Fire TV selected. Pair one using /connect CODE.");
  const arg = command === "/serial" ? (args.join(" ") || "Intiki Deepam Illalu") : "";
  await env.DB.prepare("INSERT INTO command_queue (device_id, action, argument, created_at) VALUES (?, ?, ?, ?)")
    .bind(device.id, actions[command], arg, now()).run();
  return reply(env, chatId, `📺 Sent ${actions[command]} to ${device.name}.`);
}
async function route(request, env) {
  const url = new URL(request.url);
  if (request.method === "GET" && url.pathname === "/health") return json({ ok: true, service: "TV Access gateway" });
  if (request.method === "POST" && url.pathname === "/telegram/webhook") {
    if (!env.TELEGRAM_WEBHOOK_SECRET || request.headers.get("x-telegram-bot-api-secret-token") !== env.TELEGRAM_WEBHOOK_SECRET)
      return json({ error: "unauthorized" }, 401);
    const update = await request.json();
    if (update.message) await handleMessage(env, update.message);
    return json({ ok: true });
  }
  if (request.method === "POST" && url.pathname === "/device/pair/start") {
    const body = await request.json().catch(() => ({}));
    const code = randomHex(6).toUpperCase();
    const deviceId = randomHex(6).toUpperCase();
    const deviceToken = randomHex(32);
    await env.DB.prepare("INSERT INTO pairing_codes (code_hash, device_id, token_hash, device_name, expires_at) VALUES (?, ?, ?, ?, ?)")
      .bind(await sha(code), deviceId, await sha(deviceToken), String(body.name || "Fire TV").slice(0, 48), now() + 300).run();
    return json({ code, deviceId, deviceToken, expiresIn: 300 });
  }
  if (url.pathname.startsWith("/device/")) {
    const token = request.headers.get("authorization")?.replace(/^Bearer\s+/i, "") || "";
    if (!token) return json({ error: "unauthorized" }, 401);
    const tokenHash = await sha(token);
    const device = await env.DB.prepare("SELECT id, chat_id FROM devices WHERE token_hash = ? AND active = 1").bind(tokenHash).first();
    if (!device) {
      const pending = await env.DB.prepare("SELECT device_id FROM pairing_codes WHERE token_hash = ? AND consumed = 0 AND expires_at > ?")
        .bind(tokenHash, now()).first();
      if (!pending) return json({ error: "unauthorized" }, 401);
      if (url.pathname === "/device/pair/status") {
        const linked = await env.DB.prepare("SELECT id FROM devices WHERE id = ? AND active = 1").bind(pending.device_id).first();
        return json({ paired: !!linked });
      }
      return json({ error: "pairing_pending" }, 409);
    }
    if (url.pathname === "/device/pair/status" && request.method === "GET") {
      return json({ paired: true, deviceId: device.id });
    }
    if (url.pathname === "/device/commands" && request.method === "GET") {
      const { results } = await env.DB.prepare("SELECT id, action, argument FROM command_queue WHERE device_id = ? AND delivered_at IS NULL ORDER BY id LIMIT 10")
        .bind(device.id).all();

      await env.DB.prepare("UPDATE devices SET last_seen = ? WHERE id = ?").bind(now(), device.id).run();
      return json({ commands: results });
    }
    if (url.pathname === "/device/commands/ack" && request.method === "POST") {
      const body = await request.json();
      const ids = Array.isArray(body.ids) ? body.ids.filter(x => Number.isInteger(x) && x > 0).slice(0, 10) : [];
      if (ids.length) {
        const placeholders = ids.map(() => "?").join(",");
        await env.DB.prepare("UPDATE command_queue SET delivered_at = ? WHERE device_id = ? AND id IN (" + placeholders + ") AND delivered_at IS NULL").bind(now(), device.id, ...ids).run();
      }
      return json({ ok: true });
    }
    if (url.pathname === "/device/reply" && request.method === "POST") {
      const body = await request.json();
      const message = String(body.message || "").slice(0, 3500);
      if (!message) return json({ error: "message_required" }, 400);
      await reply(env, device.chat_id, message);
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
