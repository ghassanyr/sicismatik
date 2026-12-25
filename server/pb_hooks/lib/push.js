// Push messages through Firebase. Only data is sent: the phone writes the text itself,
// in its own language, and uses the same message to refresh the widget.
//
// PUSH_DIR holds config.json and key.pem, see deploy/install-push.sh. Without them
// everything else works and no messages are sent.

const POINTS = { shit: 3, piss: 1 } // same as Scoring.kt in the app
const HOUR = 60 * 60
const DAY = 24 * HOUR
const REPEAT_WITHIN = 5 * 60 // the same as in Repeats.kt in the app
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

/** Sends to every one of these phones that `pick` returns something for, and counts them. A failure never reaches the caller. */
function broadcast(devices, pick) {
  let sent = 0
  const cfg = config()
  if (!cfg || devices.length === 0) return sent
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

/** The phones of everyone in a group, and of nobody else. */
const phonesIn = (group) => $app.findRecordsByFilter("devices", "user.player.group = {:group}", "", 0, 0, { group })
const phonesOf = (user) => (user ? $app.findRecordsByFilter("devices", "user = {:user}", "", 0, 0, { user }) : [])

/** Groups where at least one phone could receive something. */
function reachableGroups() {
  const rows = arrayOf(new DynamicModel({ id: "" }))
  $app.db().newQuery("SELECT DISTINCT p.`group` AS id FROM devices d JOIN users u ON u.id = d.user JOIN players p ON p.id = u.player").all(rows)
  return rows.map((row) => $app.findRecordById("groups", row.id))
}

const playersIn = (group) => $app.findRecordsByFilter("players", "group = {:group} && left_at = ''", "position", 0, 0, { group })

/** What everyone in a group scored in a week, in the order they sit, including who has left since. */
function scores(group, week) {
  const { stored } = require(`${__hooks}/lib/time.js`)
  const rows = arrayOf(new DynamicModel({ player: "", shits: 0, pisses: 0 }))
  $app.db()
    .newQuery(`
      SELECT l.player AS player, SUM(l.type = 'shit') AS shits, SUM(l.type = 'piss') AS pisses
      FROM logs l JOIN players p ON p.id = l.player
      WHERE l.\`group\` = {:group} AND l.deleted = FALSE AND l.doubted = FALSE AND l.at >= {:start} AND l.at < {:end}
      GROUP BY l.player ORDER BY p.position, p.id
    `)
    .bind({ group, start: stored(week.start), end: stored(week.end) })
    .all(rows)
  return rows.map(({ player, shits, pisses }) => ({ player, shits, pisses, points: shits * POINTS.shit + pisses * POINTS.piss }))
}

const thisWeek = (group, now) => require(`${__hooks}/lib/time.js`).weekOf(now, group.getString("timezone"))

function name(playerId) {
  return $app.findRecordById("players", playerId).getString("name")
}

/** The same again within a few minutes. It counts, but it is not worth a sound. */
function isRepeat(log) {
  const at = log.getString("at")
  const since = new Date(Date.parse(at.replace(" ", "T")) - REPEAT_WITHIN * 1000).toISOString().replace("T", " ")
  return $app.countRecords("logs", $dbx.exp(
    "player = {:player} AND type = {:type} AND deleted = FALSE AND id != {:id} AND at > {:since} AND at <= {:at}",
    { player: log.getString("player"), type: log.getString("type"), id: log.id, since, at },
  )) > 0
}

function logged(log) {
  if (log.getBool("deleted")) return
  const phones = phonesIn(log.getString("group"))
  if (phones.length === 0) return
  const now = Math.floor(Date.now() / 1000)
  const at = log.getDateTime("at").unix()
  const player = log.getString("player")
  const from = log.getString("by") || player
  const type = log.getString("type")

  // Who was level or ahead before this log, and is behind now?
  const passed = []
  const week = thisWeek($app.findRecordById("groups", log.getString("group")), now)
  if (at >= week.start && at < week.end) {
    const table = scores(log.getString("group"), week)
    const after = (table.find((s) => s.player === player) || { points: 0 }).points
    const before = after - POINTS[type]
    for (const s of table) {
      if (s.player !== player && s.points >= before && s.points < after) passed.push(userOf(s.player))
    }
  }
  const data = { event: "log", log: log.id, player, name: name(player), type, at: String(at * 1000) }
  const loud = now - at < HOUR && !isRepeat(log) // logs that were stuck offline arrive without a sound
  const author = userOf(from)
  const blockers = require(`${__hooks}/lib/safety.js`).blockersOf(author)

  broadcast(phones, (device) => {
    const owner = device.getString("user")
    if (owner === author) return null
    const overtaken = passed.includes(owner) && device.getBool("overtakes")
    return {
      data: Object.assign({ overtaken: overtaken ? "1" : "0" }, data),
      show: loud && !blockers.includes(owner) && (overtaken || device.getBool("logs")),
    }
  })
}

const userOf = (playerId) => $app.findRecordById("players", playerId).getString("user")

/** Edited or taken back: refresh quietly, and drop the notification of a deleted log. */
function changed(log) {
  const author = userOf(log.getString("by") || log.getString("player"))
  const data = { event: log.getBool("deleted") ? "gone" : "sync", log: log.id }
  broadcast(phonesIn(log.getString("group")), (device) => (device.getString("user") === author ? null : { data, show: false }))
}

/** The group changed its mind about whether to believe a log. Whoever made it needs to know too. */
function judged(author) {
  broadcast(phonesOf(userOf(author)), () => ({ data: { event: "sync" }, show: false }))
}

/** Someone is new in the group. */
function joined(player) {
  const data = { event: "joined", player: player.id, name: player.getString("name") }
  broadcast(phonesIn(player.getString("group")), (device) => (device.getString("user") === player.getString("user") ? null : { data, show: true }))
}

/** Someone was taken out of the group. Everybody hears who did it, except whoever that was. */
function removed({ name, user, group, by }) {
  const from = by.getString("name")
  broadcast(phonesIn(group), (device) => (device.getString("user") === by.getString("user") ? null : { data: { event: "removed", name, by: from }, show: true }))
  broadcast(phonesOf(user), () => ({ data: { event: "expelled", by: from }, show: true }))
}

/** Someone deleted their account. Quietly, so that phones forget them too. */
function departed(groups) {
  for (const group of groups) broadcast(phonesIn(group), () => ({ data: { event: "sync" }, show: false }))
}

/** There is a new report. Only we hear about it. */
function reported(report) {
  const data = { event: "report", reason: report.getString("reason"), name: report.getString("name") }
  broadcast($app.findRecordsByFilter("devices", "user.moderator = true"), () => ({ data, show: true, hours: 72 }))
}

/** Monday from 09:00 on the group's clock: who won the week that just ended. Once for each week. */
function results(now) {
  const { offsetIn, weekOf } = require(`${__hooks}/lib/time.js`)
  for (const group of reachableGroups()) {
    const zone = group.getString("timezone")
    const today = weekOf(now, zone)
    const local = now + offsetIn(zone)(now)
    const isMonday = new Date(local * 1000).toISOString().slice(0, 10) === today.monday
    const hour = Math.floor((local % DAY) / HOUR)
    const week = weekOf(now, zone, 1)
    if (!isMonday || hour < 9 || hour >= 21 || group.getString("results_week") === week.monday) continue
    group.set("results_week", week.monday) // before sending, so a failing Google can't cause the same one twice
    $app.save(group)

    const table = scores(group.id, week)
    if (table.length === 0 || playersIn(group.id).length < 2) continue // winning from nobody is no news
    const holders = (field) => {
      const best = Math.max(...table.map((s) => s[field]))
      return best > 0 ? table.filter((s) => s[field] === best).map((s) => name(s.player)).join(" & ") : ""
    }
    const data = {
      event: "results",
      week: week.monday,
      winner: holders("points"),
      points: String(Math.max(...table.map((s) => s.points))),
      shit: holders("shits"),
      piss: holders("pisses"),
    }
    broadcast(phonesIn(group.id), (device) => ({ data, show: device.getBool("results") }))
  }
}

/** For people this includes what they logged in earlier groups, because a streak goes on. */
function logsOf(player, since) {
  const user = player.getString("user")
  const rows = arrayOf(new DynamicModel({ type: "", at: 0 }))
  $app.db()
    .newQuery(`
      SELECT type, CAST(strftime('%s', at) AS INTEGER) AS at FROM logs
      WHERE player IN (SELECT id FROM players WHERE ${user ? "user = {:user}" : "id = {:player}"}) AND deleted = FALSE AND at >= {:since}
    `)
    .bind({ player: player.id, user, since: require(`${__hooks}/lib/time.js`).stored(since) })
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
  $app.db().newQuery("DELETE FROM nudges WHERE at < {:old}").bind({ old: now - 7 * DAY }).execute()
  for (const group of reachableGroups()) remindGroup(group, now)
}

function remindGroup(group, now) {
  const { forPlayer, forPet, isDaytime } = require(`${__hooks}/lib/reminders.js`)
  const offset = require(`${__hooks}/lib/time.js`).offsetIn(group.getString("timezone"))
  if (!isDaytime(now, offset)) return
  const phones = phonesIn(group.id)
  const table = scores(group.id, thisWeek(group, now))
  for (const player of playersIn(group.id)) {
    if (player.getString("kind") === "pet") {
      if (!player.getBool("walks") || !phones.some((d) => d.getBool("pets"))) continue
      const last = forPet({ logs: logsOf(player, now - 3 * DAY), lastSent: lastNudge("pet", player.id), now, offset })
      if (!last) continue
      remember("pet", player.id, now)
      const data = { event: "pet", player: player.id, name: player.getString("name"), type: last.type, at: String(last.at * 1000) }
      broadcast(phones, (device) => (device.getBool("pets") ? { data, show: true, hours: 2 } : null))
      continue
    }
    const wants = (d) => player.getString("user") !== "" && d.getString("user") === player.getString("user") && d.getBool("reminders")
    if (!phones.some(wants)) continue
    const due = forPlayer({ player: player.id, logs: logsOf(player, now - 400 * DAY), table, lastSent: lastNudge("reminder", player.id), now, offset })
    if (!due) continue
    remember("reminder", player.id, now)
    const data = {
      event: "reminder",
      kind: due.kind,
      streak: String(due.streak || 0),
      gap: String(due.gap || 0),
      shits: String(due.shits || 0),
      rival: (due.rivals || []).map(name).join(" & "),
    }
    broadcast(phones, (device) => (wants(device) ? { data, show: true, hours: 2 } : null))
  }
}

const POKE_PAUSE = 3 * HOUR

/** `sender` pokes someone in the same group. Says what happened, and how many seconds to wait if it was too soon. */
function poke(sender, to, now) {
  const group = $app.findRecordById("groups", sender.getString("group"))
  const target = playersIn(group.id).find((p) => p.id === to)
  if (!target || target.id === sender.id || target.getString("kind") === "pet") throw new BadRequestError("Only friends can be poked.")
  // Doesn't give away that they were blocked: it looks the same as having pokes switched off.
  if (require(`${__hooks}/lib/safety.js`).blockersOf(sender.getString("user")).includes(target.getString("user"))) return { result: "unreachable", wait: 0 }
  const wait = lastNudge("poke", to, sender.id) + POKE_PAUSE - now
  if (wait > 0) return { result: "soon", wait }
  const nudge = remember("poke", to, now, sender.id)
  const day = require(`${__hooks}/lib/reminders.js`).isDaytime(now, require(`${__hooks}/lib/time.js`).offsetIn(group.getString("timezone")))
  const data = { event: "poke", player: sender.id, name: sender.getString("name"), silent: day ? "0" : "1" }
  const phones = broadcast(phonesOf(target.getString("user")), (device) => (device.getBool("pokes") ? { data, show: true, hours: 3 } : null))
  if (phones > 0) return { result: "sent", wait: POKE_PAUSE }
  $app.delete(nudge) // nobody noticed, so it doesn't count
  return { result: "unreachable", wait: 0 }
}

module.exports = { logged, changed, judged, joined, removed, departed, reported, results, remind, poke }
