// Push messages through Firebase. Only data is sent: the phone writes the text itself,
// in its own language, and uses the same message to refresh the widget.
//
// PUSH_DIR holds config.json and key.pem, see deploy/install-push.sh. Without them
// everything else works and no messages are sent.

const POINTS = { shit: 3, piss: 1 } // same as the week_scores view
const HOUR = 60 * 60
const ISTANBUL = 3 * HOUR
const TIMEOUT = 4 // seconds, because the phone that logged is waiting

function config() {
  const dir = $os.getenv("PUSH_DIR")
  if (!dir) return null
  try {
    return Object.assign(JSON.parse(toString($os.readFile(`${dir}/config.json`))), { key: `${dir}/key.pem` })
  } catch (_) {
    return null
  }
}

function accessToken(cfg) {
  const now = Math.floor(Date.now() / 1000)
  const cached = JSON.parse($app.store().get("push_token") || "null")
  if (cached && cached.until > now) return cached.token

  const claims = {
    iss: cfg.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: cfg.token_uri,
    iat: now,
    exp: now + HOUR,
  }
  const signed = toString($os.cmd(
    "sh", `${__hooks}/lib/sign-jwt.sh`,
    JSON.stringify({ alg: "RS256", typ: "JWT" }), JSON.stringify(claims), cfg.key,
  ).output())
  const res = $http.send({
    method: "POST",
    url: cfg.token_uri,
    body: `grant_type=${encodeURIComponent("urn:ietf:params:oauth:grant-type:jwt-bearer")}&assertion=${signed}`,
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    timeout: TIMEOUT,
  })
  if (res.statusCode !== 200) throw new Error(`sign-in to Google failed: ${res.statusCode}`)
  $app.store().set("push_token", JSON.stringify({ token: res.json.access_token, until: now + res.json.expires_in - 300 }))
  return res.json.access_token
}

/** `show` decides whether the phone makes a sound or only refreshes quietly. Returns whether it was accepted. */
function send(cfg, token, device, { data, show, hours = 12 }) {
  const res = $http.send({
    method: "POST",
    url: `${cfg.fcm_url || "https://fcm.googleapis.com"}/v1/projects/${cfg.project_id}/messages:send`,
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      message: {
        token: device.getString("token"),
        data: Object.assign({ show: show ? "1" : "0" }, data),
        android: { priority: show ? "HIGH" : "NORMAL", ttl: `${hours * HOUR}s` },
      },
    }),
    timeout: TIMEOUT,
  })
  if (res.statusCode === 200) return true
  if (res.statusCode === 401) $app.store().remove("push_token")
  if (res.statusCode === 404) {
    $app.delete(device) // the app was removed from that phone
    return false
  }
  throw new Error(`Firebase answered ${res.statusCode}`)
}

/** Sends to every phone `pick` returns something for, and counts them. A failure never reaches the caller. */
function broadcast(pick) {
  let sent = 0
  const cfg = config()
  if (!cfg) return sent
  const devices = $app.findAllRecords("devices")
  if (devices.length === 0) return sent
  const started = Date.now()
  try {
    const token = accessToken(cfg)
    for (const device of devices) {
      const message = pick(device)
      if (!message) continue
      try {
        if (send(cfg, token, device, message)) sent++
      } catch (err) {
        // One bad phone is skipped, but if Google itself is slow, don't wait again for each one.
        if (Date.now() - started >= TIMEOUT * 1000) throw err
        $app.logger().warn("push failed", "error", String(err))
      }
    }
  } catch (err) {
    $app.logger().warn("push stopped", "error", String(err))
  }
  return sent
}

/** Monday of the week a moment falls in, in Istanbul, as YYYY-MM-DD. */
function weekOf(seconds) {
  const day = new Date((seconds + ISTANBUL) * 1000)
  day.setUTCDate(day.getUTCDate() - ((day.getUTCDay() + 6) % 7))
  return day.toISOString().slice(0, 10)
}

function scores(week) {
  return $app.findAllRecords("week_scores", $dbx.hashExp({ week })).map((r) => ({
    player: r.getString("player"),
    points: r.getInt("points"),
    shits: r.getInt("shits"),
    pisses: r.getInt("pisses"),
  }))
}

function name(playerId) {
  return $app.findRecordById("players", playerId).getString("name")
}

function logged(log) {
  if (log.getBool("deleted")) return
  const now = Math.floor(Date.now() / 1000)
  const at = log.getDateTime("at").unix()
  const player = log.getString("player")
  const from = log.getString("by") || player
  const type = log.getString("type")

  // Who was level or ahead before this log, and is behind now?
  const passed = []
  if (weekOf(at) === weekOf(now)) {
    const table = scores(weekOf(now))
    const after = (table.find((s) => s.player === player) || { points: 0 }).points
    const before = after - POINTS[type]
    for (const s of table) {
      if (s.player !== player && s.points >= before && s.points < after) passed.push(s.player)
    }
  }
  const data = { event: "log", log: log.id, player, name: name(player), type, at: String(at * 1000) }
  const recent = now - at < HOUR // logs that were stuck offline arrive without a sound

  broadcast((device) => {
    const owner = device.getString("player")
    if (owner === from) return null
    const overtaken = passed.includes(owner) && device.getBool("overtakes")
    return {
      data: Object.assign({ overtaken: overtaken ? "1" : "0" }, data),
      show: recent && (overtaken || device.getBool("logs")),
    }
  })
}

/** Edited or taken back: refresh quietly, and drop the notification of a deleted log. */
function changed(log) {
  const from = log.getString("by") || log.getString("player")
  const data = { event: log.getBool("deleted") ? "gone" : "sync", log: log.id }
  broadcast((device) => (device.getString("player") === from ? null : { data, show: false }))
}

/** Monday morning: who won the week that just ended. */
function results() {
  const week = weekOf(Math.floor(Date.now() / 1000) - 7 * 24 * HOUR)
  const table = scores(week)
  if (table.length === 0) return
  const holders = (field) => {
    const best = Math.max(...table.map((s) => s[field]))
    return best > 0 ? table.filter((s) => s[field] === best).map((s) => name(s.player)).join(" & ") : ""
  }
  const data = {
    event: "results",
    week,
    winner: holders("points"),
    points: String(Math.max(...table.map((s) => s.points))),
    shit: holders("shits"),
    piss: holders("pisses"),
  }
  broadcast((device) => ({ data, show: device.getBool("results") }))
}

function logsOf(player, since) {
  const rows = arrayOf(new DynamicModel({ type: "", at: 0 }))
  $app.db()
    .newQuery("SELECT type, CAST(strftime('%s', at) AS INTEGER) AS at FROM logs WHERE player = {:player} AND deleted = false AND at >= {:since}")
    .bind({ player, since: new Date(since * 1000).toISOString().replace("T", " ") })
    .all(rows)
  return rows.map((row) => ({ type: row.type, at: row.at }))
}

function lastNudge(kind, player, sender) {
  const match = sender ? { kind, player, sender } : { kind, player }
  const [last] = $app.findRecordsByFilter("nudges", Object.keys(match).map((k) => `${k} = {:${k}}`).join(" && "), "-at", 1, 0, match)
  return last ? last.getInt("at") : 0
}

/** Written down before sending, so a slow or failing Google can't cause the same one twice. */
function remember(kind, player, now, sender) {
  const nudge = new Record($app.findCollectionByNameOrId("nudges"))
  nudge.load({ kind, player, sender: sender || "", at: now })
  $app.save(nudge)
  return nudge
}

/** Runs every quarter of an hour. When and what is decided in reminders.js. */
function remind(now) {
  const { forPlayer, forDog } = require(`${__hooks}/lib/reminders.js`)
  $app.db().newQuery("DELETE FROM nudges WHERE at < {:old}").bind({ old: now - 7 * 24 * HOUR }).execute()
  const devices = $app.findAllRecords("devices")
  const table = scores(weekOf(now))
  for (const record of $app.findAllRecords("players")) {
    const player = record.id
    if (record.getString("kind") === "dog") {
      if (!devices.some((d) => d.getBool("dog"))) continue
      const last = forDog({ logs: logsOf(player, now - 3 * 24 * HOUR), lastSent: lastNudge("dog", player), now })
      if (!last) continue
      remember("dog", player, now)
      const data = { event: "dog", player, name: record.getString("name"), type: last.type, at: String(last.at * 1000) }
      broadcast((device) => (device.getBool("dog") ? { data, show: true, hours: 2 } : null))
      continue
    }
    const wants = (d) => d.getString("player") === player && d.getBool("reminders")
    if (!devices.some(wants)) continue
    const due = forPlayer({ player, logs: logsOf(player, now - 400 * 24 * HOUR), table, lastSent: lastNudge("reminder", player), now })
    if (!due) continue
    remember("reminder", player, now)
    const data = {
      event: "reminder",
      kind: due.kind,
      streak: String(due.streak || 0),
      gap: String(due.gap || 0),
      shits: String(due.shits || 0),
      rival: (due.rivals || []).map(name).join(" & "),
    }
    broadcast((device) => (wants(device) ? { data, show: true, hours: 2 } : null))
  }
}

const POKE_PAUSE = 3 * HOUR

/** One player pokes another. Says what happened, and how many seconds to wait if it was too soon. */
function poke(from, to, now) {
  const [sender, target] = [$app.findRecordById("players", from), $app.findRecordById("players", to)]
  if (from === to || target.getString("kind") === "dog") throw new BadRequestError("Only friends can be poked.")
  const wait = lastNudge("poke", to, from) + POKE_PAUSE - now
  if (wait > 0) return { result: "soon", wait }
  const nudge = remember("poke", to, now, from)
  const { isDaytime } = require(`${__hooks}/lib/reminders.js`)
  const data = { event: "poke", player: from, name: sender.getString("name"), silent: isDaytime(now) ? "0" : "1" }
  const phones = broadcast((device) => (device.getString("player") === to && device.getBool("pokes") ? { data, show: true, hours: 3 } : null))
  if (phones > 0) return { result: "sent", wait: POKE_PAUSE }
  $app.delete(nudge) // nobody noticed, so it doesn't count
  return { result: "unreachable", wait: 0 }
}

module.exports = { logged, changed, results, remind, poke, weekOf }
