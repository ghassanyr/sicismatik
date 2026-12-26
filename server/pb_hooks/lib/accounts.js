// Signing in, agreeing to the terms, and getting out again with or without your data.
// The first sign-in makes an account, which starts alone in a group of its own.

const HOME = "Europe/Istanbul" // when a phone doesn't say where it is

// Goes up when the terms change so much that everyone has to agree again. Release an app that knows the new
// number first. Version 1 is three separate yeses: to the terms, to being 18 or older, and to storing what
// someone logs about their body.
const TERMS = 1

const refuse = (field, code, message) => new BadRequestError(message, { [field]: new ValidationError(code, message) })
const needTerms = () => refuse("terms", "terms_needed", "Agree to the terms first.")

function find(app, sub) {
  try {
    return app.findFirstRecordByData("users", "google_sub", sub)
  } catch (_) {
    return null
  }
}

function setTerms(user, terms) {
  if (terms !== TERMS || user.getInt("terms_version") >= TERMS) return
  user.set("terms_version", terms)
  user.set("terms_at", new DateTime())
}

/** Returns the account, and whether it is a new one. Nothing is kept about someone who hasn't agreed to it. */
function signIn({ token, name, timezone, terms }) {
  const sub = require(`${__hooks}/lib/google.js`).whoIs(token)
  const { isZone } = require(`${__hooks}/lib/time.js`)
  const { newGroup, newSeat } = require(`${__hooks}/lib/groups.js`)
  let id
  let isNew = false
  $app.runInTransaction((app) => {
    let user = find(app, sub)
    if (user && user.getBool("banned")) throw refuse("token", "account_banned", "This account was closed.")
    if (!user) {
      if (terms !== TERMS) throw needTerms()
      isNew = true
      user = new Record(app.findCollectionByNameOrId("users"))
      user.set("google_sub", sub)
      user.setRandomPassword() // nobody knows it, and signing in with one is switched off
    }
    setTerms(user, terms)
    app.save(user)
    if (isNew) newSeat(app, user, newGroup(app, isZone(timezone) ? timezone : HOME).id, { name: name.trim().slice(0, 24) })
    id = user.id
  })
  return { user: $app.findRecordById("users", id), isNew }
}

/** For someone who already had an account when the terms changed. */
function agree(user, terms) {
  setTerms(user, terms)
  $app.save(user)
}

/** Nobody posts anything before they agreed. A 403, so that phones keep what they have and send it later. */
function checkTerms(user) {
  if (user && user.getInt("terms_version") < TERMS) {
    throw new ForbiddenError("Agree to the terms first.", { terms: new ValidationError("terms_needed", "Agree to the terms first.") })
  }
}

/** Whose account this is about: whoever is signed in, or on the website whoever Google says it is. */
function owner(auth, token) {
  if (auth && auth.collection().name === "users") return auth
  const user = find($app, require(`${__hooks}/lib/google.js`).whoIs(token))
  if (!user) throw refuse("token", "account_unknown", "There is no account for this Google account.")
  return user
}

/** Deletes everything about someone, everywhere. Returns the groups they were in. */
function erase(user) {
  const { sweep } = require(`${__hooks}/lib/groups.js`)
  const groups = []
  $app.runInTransaction((app) => {
    const seats = app.findRecordsByFilter("players", "user = {:user}", "", 0, 0, { user: user.id })
    const db = app.db()
    // All at once instead of one by one, because every log that is saved on its own sends messages to phones.
    // Phones drop the logs and reactions of a player who is gone.
    for (const seat of seats) {
      const mine = (sql) => db.newQuery(sql).bind({ id: seat.id }).execute()
      mine("DELETE FROM reactions WHERE player = {:id} OR log IN (SELECT id FROM logs WHERE player = {:id})")
      mine("DELETE FROM logs WHERE player = {:id}")
      mine("UPDATE logs SET by = '', updated = strftime('%Y-%m-%d %H:%M:%fZ', 'now') WHERE by = {:id}") // a pet's
    }
    for (const seat of seats) {
      if (!groups.includes(seat.getString("group"))) groups.push(seat.getString("group"))
      app.delete(seat)
    }
    for (const group of groups) sweep(app, group)

    const left = app.findRecordById("users", user.id)
    if (!left.getBool("banned")) return app.delete(left)
    // Only Google's number stays, or else this would be the way around a ban.
    for (const device of app.findAllRecords("devices", $dbx.hashExp({ user: user.id }))) app.delete(device)
    left.set("terms_version", 0)
    left.set("terms_at", null)
    app.save(left)
  })
  return groups
}

function base64(bytes) {
  const chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
  const out = []
  for (let i = 0; i < bytes.length; i += 3) {
    const [a, b, c] = [bytes[i], bytes[i + 1], bytes[i + 2]]
    out.push(chars[a >> 2], chars[((a & 3) << 4) | (b >> 4)], b === undefined ? "=" : chars[((b & 15) << 2) | (c >> 6)], c === undefined ? "=" : chars[c & 63])
  }
  return out.join("")
}

/** Everything we have about someone, for them to keep. */
function dataOf(user) {
  const { readPhoto } = require(`${__hooks}/lib/groups.js`)
  const all = (collection, filter, sort, values) => $app.findRecordsByFilter(collection, filter, sort, 0, 0, values)
  const pick = (record, ...fields) => Object.fromEntries(fields.map((f) => [f, record.get(f)]).map(([f, v]) => [f, v instanceof DateTime ? v.string() : v]))
  const me = { user: user.id }
  const seats = all("players", "user = {:user}", "created", me)
  const nameOf = {}
  for (const seat of seats) nameOf[seat.getString("group")] = $app.findRecordById("groups", seat.getString("group")).getString("name")
  const logs = (filter) => all("logs", filter, "at", me).map((log) =>
    Object.assign(pick(log, "id", "type", "at", "rating", "size", "duration", "place", "pin", "note", "deleted", "doubted", "created"), { group: log.getString("group") }))
  return {
    account: { google_account_number: user.getString("google_sub"), created: user.getString("created"), terms_version: user.getInt("terms_version"), terms_accepted_at: user.getString("terms_at") },
    profiles: seats.map((seat) => {
      const photo = readPhoto($app, seat)
      return Object.assign(pick(seat, "name", "color", "created", "left_at"), {
        group: seat.getString("group"), group_name: nameOf[seat.getString("group")],
        photo: photo ? `data:image/${photo.type};base64,${base64(photo.bytes)}` : null,
      })
    }),
    logs: logs("player.user = {:user}"),
    logs_for_pets: logs("by.user = {:user} && player.kind = 'pet'"),
    reactions: all("reactions", "player.user = {:user}", "created", me).map((r) => pick(r, "log", "emoji", "stars", "deleted", "created")),
    pokes_sent: all("nudges", "sender.user = {:user}", "at", me).map((n) => new Date(n.getInt("at") * 1000).toISOString()),
    phones: all("devices", "user = {:user}", "created", me).map((d) => pick(d, "logs", "overtakes", "results", "reminders", "pets", "pokes", "created")),
    blocked: all("blocks", "user = {:user}", "created", me).map((b) => pick(b, "blocked", "created")),
    reports_made: all("reports", "reporter = {:user}", "created", me).map((r) => pick(r, "reason", "text", "name", "created")),
  }
}

module.exports = { TERMS, signIn, agree, checkTerms, owner, erase, dataOf }
