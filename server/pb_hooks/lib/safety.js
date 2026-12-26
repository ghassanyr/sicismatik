// Reports and blocks, and what we can do about a report.

const REASONS = ["photo", "name", "note", "harassment", "underage", "other"]
const KEEP_DAYS = 365
const NO_PIN = { lon: 0, lat: 0 }

const problem = (code, message) => new BadRequestError(message, { report: new ValidationError(code, message) })

function find(app, collection, filter, values) {
  try {
    return app.findFirstRecordByFilter(collection, filter, values)
  } catch (_) {
    return null
  }
}

/** Someone who sits or sat in the same group as `userId`, but isn't them. */
function other(app, userId, player) {
  const { seatOf } = require(`${__hooks}/lib/groups.js`)
  const group = seatOf(app, userId).getString("group")
  const found = find(app, "players", "id = {:player} && group = {:group} && user != {:userId}", { player, group, userId })
  if (!found) throw problem("player_unknown", "That player isn't in your group.")
  return found
}

function report(app, userId, { player, log, reason, text }) {
  const { photoOf } = require(`${__hooks}/lib/groups.js`)
  if (!REASONS.includes(reason)) throw problem("reason_unknown", "Unknown reason.")
  const about = other(app, userId, player)
  const entry = log ? find(app, "logs", "id = {:log} && player = {:player}", { log, player }) : null
  let user = about.getString("user")
  if (entry && about.getString("kind") === "pet" && entry.getString("by")) {
    user = app.findRecordById("players", entry.getString("by")).getString("user") // whoever wrote it
  }
  const same = { reporter: userId, player, log: entry ? entry.id : "", reason }
  const open = find(app, "reports", "reporter = {:reporter} && player = {:player} && log = {:log} && reason = {:reason} && closed = ''", same)
  const record = open || new Record(app.findCollectionByNameOrId("reports"))
  record.load(Object.assign({ user, text: text.trim().slice(0, 500), name: about.getString("name"), note: entry ? entry.getString("note") : "", place: entry ? entry.getString("place") : "", pin: entry ? entry.get("pin") : NO_PIN }, same))
  const photo = reason === "photo" && !open && photoOf(app, about)
  if (photo) record.set("photo", photo)
  app.save(record)
  return record
}

/** Blocks belong to the person, not to the seat, so they still count in another group. */
function block(app, userId, playerId, on) {
  const user = userId
  const blocked = other(app, userId, playerId).getString("user")
  if (!blocked) throw problem("player_unknown", "Only people can be blocked.")
  const existing = find(app, "blocks", "user = {:user} && blocked = {:blocked}", { user, blocked })
  if (on && !existing) {
    const record = new Record(app.findCollectionByNameOrId("blocks"))
    record.load({ user, blocked })
    app.save(record)
  }
  if (!on && existing) app.delete(existing)
}

/** Everyone who doesn't want to hear from this person. */
const blockersOf = (blocked) => (blocked ? $app.findRecordsByFilter("blocks", "blocked = {:blocked}", "", 0, 0, { blocked }).map((b) => b.getString("user")) : [])

// --- for us -------------------------------------------------------------------

const openReports = () => $app.findRecordsByFilter("reports", "closed = ''", "created")

/** Everything that someone wrote or pointed at in a log. */
function silence(app, log) {
  log.set("note", "")
  log.set("place", "")
  log.set("pin", NO_PIN)
  app.save(log)
}

/** Takes away what was reported. */
function clear(app, report) {
  const reason = report.getString("reason")
  if (reason === "note") return silence(app, app.findRecordById("logs", report.getString("log")))
  if (reason !== "photo" && reason !== "name") throw new Error(`there is nothing to clear for "${reason}"`)
  const player = app.findRecordById("players", report.getString("player"))
  player.set(reason, reason === "photo" ? null : "")
  app.save(player)
}

/** Closes someone's account: out of the group, signed out everywhere, and nothing they wrote stays visible. */
function ban(app, report) {
  const id = report.getString("user")
  if (!id) throw new Error("nobody in particular is behind this one")
  const said = "(note != '' || place != '' || pin.lat != 0 || pin.lon != 0)"
  for (const log of app.findRecordsByFilter("logs", `${said} && (player.user = {:id} || by.user = {:id})`, "", 0, 0, { id })) silence(app, log)
  require(`${__hooks}/lib/groups.js`).leave(app, id)
  for (const seat of app.findRecordsByFilter("players", "user = {:id}", "", 0, 0, { id })) {
    seat.set("name", "")
    seat.set("photo", null)
    app.save(seat)
  }
  const user = app.findRecordById("users", id)
  user.set("banned", true)
  user.refreshTokenKey()
  app.save(user)
}

function close(id, outcome) {
  const act = { ok: () => {}, clear, ban }[outcome]
  if (!act) throw new Error("choose ok, clear or ban")
  $app.runInTransaction((app) => {
    const report = app.findRecordById("reports", id)
    act(app, report)
    report.set("closed", new DateTime())
    report.set("outcome", outcome)
    app.save(report)
  })
}

const forgetOld = (now) => {
  const { stored } = require(`${__hooks}/lib/time.js`)
  for (const report of $app.findRecordsByFilter("reports", "created < {:old}", "", 0, 0, { old: stored(now - KEEP_DAYS * 24 * 60 * 60) })) $app.delete(report)
}

module.exports = { report, block, blockersOf, openReports, close, forgetOld }
