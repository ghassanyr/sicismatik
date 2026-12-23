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

/** `show` decides whether the phone makes a sound or only refreshes quietly. */
function send(cfg, token, device, data, show) {
  const res = $http.send({
    method: "POST",
    url: `${cfg.fcm_url || "https://fcm.googleapis.com"}/v1/projects/${cfg.project_id}/messages:send`,
    headers: { "Content-Type": "application/json", Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      message: {
        token: device.getString("token"),
        data: Object.assign({ show: show ? "1" : "0" }, data),
        android: { priority: show ? "HIGH" : "NORMAL", ttl: "43200s" },
      },
    }),
    timeout: TIMEOUT,
  })
  if (res.statusCode === 200) return
  if (res.statusCode === 401) $app.store().remove("push_token")
  if (res.statusCode === 404) {
    $app.delete(device) // the app was removed from that phone
    return
  }
  throw new Error(`Firebase answered ${res.statusCode}`)
}

/** Sends to every phone `pick` returns something for. A failure never reaches the caller. */
function broadcast(pick) {
  const cfg = config()
  if (!cfg) return
  const devices = $app.findAllRecords("devices")
  if (devices.length === 0) return
  const started = Date.now()
  try {
    const token = accessToken(cfg)
    for (const device of devices) {
      const message = pick(device)
      if (!message) continue
      try {
        send(cfg, token, device, message.data, message.show)
      } catch (err) {
        // One bad phone is skipped, but if Google itself is slow, don't wait again for each one.
        if (Date.now() - started >= TIMEOUT * 1000) throw err
        $app.logger().warn("push failed", "error", String(err))
      }
    }
  } catch (err) {
    $app.logger().warn("push stopped", "error", String(err))
  }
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

module.exports = { logged, changed, results, weekOf }
