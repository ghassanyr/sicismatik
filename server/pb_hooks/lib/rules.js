// Shared by the handlers in main.pb.js. Each handler runs in its own isolated
// context, so it has to require() this instead of using outer variables.

const MAX_AGE_SECONDS = 48 * 60 * 60
const CLOCK_SKEW_SECONDS = 2 * 60

/** For one player on one day. More than anyone honest needs. */
const DAILY_LIMIT = { human: { shit: 10, piss: 20 }, pet: { shit: 10, piss: 50 } }

const EMOJIS = ["👏", "😂", "🔥", "🤢", "👑", "💀"] // the same as in LogSheet.kt in the app

const refuse = (code, message) => new BadRequestError(message, { at: new ValidationError(code, message) })

/** Rejects log times in the future or more than 48 hours old. */
function checkLogTime(record) {
  const at = record.getDateTime("at").unix()
  const now = Math.floor(Date.now() / 1000)
  if (at > now + CLOCK_SKEW_SECONDS) throw refuse("at_future", "The time is in the future.")
  if (at < now - MAX_AGE_SECONDS) throw refuse("at_too_old", "The time is more than 48 hours ago.")
}

/** Rejects a log when that player has too many of the same kind on that day already, on the group's clock. */
function checkDailyLimit(record) {
  if (record.getBool("deleted")) return
  const { dayOf, stored } = require(`${__hooks}/lib/time.js`)
  const player = $app.findRecordById("players", record.getString("player"))
  const type = record.getString("type")
  const zone = $app.findRecordById("groups", record.getString("group")).getString("timezone")
  const day = dayOf(record.getDateTime("at").unix(), zone)
  // Not counting itself, because a phone sends a log again when the answer got lost.
  const others = $app.countRecords("logs", $dbx.exp(
    "player = {:player} AND type = {:type} AND deleted = FALSE AND id != {:id} AND at >= {:start} AND at < {:end}",
    { player: player.id, type, id: record.id, start: stored(day.start), end: stored(day.end) },
  ))
  if (others >= DAILY_LIMIT[player.getString("kind")][type]) throw refuse("at_limit", "That is too many for one day.")
}

/** Fills in what the phone has no say in: which group a log counts for, and who made it. */
function signLog(record, me) {
  const player = $app.findRecordById("players", record.getString("player"))
  // Made without signal, and sent after leaving the group. It still counts there, but nothing newer does.
  const left = player.getDateTime("left_at")
  if (!left.isZero() && record.getDateTime("at").unix() > left.unix()) throw refuse("at_left", "That player had left the group by then.")
  record.set("group", player.getString("group"))
  record.set("doubted", false)
  record.set("by", player.getString("kind") === "pet" ? me.getString("player") : player.id)
}

/** An emoji, stars for the place, or both. Not for your own log, because you'd give yourself five. */
function checkReaction(record) {
  const stars = record.getInt("stars") > 0
  if (stars) {
    const log = $app.findRecordById("logs", record.getString("log"))
    if ((log.getString("by") || log.getString("player")) === record.getString("player")) {
      throw new BadRequestError("You can't rate your own.", { stars: new ValidationError("stars_own", "You can't rate your own.") })
    }
  }
  if (record.getString("emoji") === "" && (stars || record.getBool("deleted"))) return
  checkEmoji(record)
}

/** Only what the app offers, or else this would be a place for messages that nobody can report. */
function checkEmoji(record) {
  const { DOUBT } = require(`${__hooks}/lib/doubts.js`)
  if (![...EMOJIS, DOUBT].includes(record.getString("emoji"))) {
    throw new BadRequestError("Unknown reaction.", { emoji: new ValidationError("emoji_unknown", "Unknown reaction.") })
  }
}

/** A phone sends the whole record back. These parts of it never change. */
function keep(record, ...fields) {
  for (const field of fields) record.set(field, record.original().get(field))
}

/** A new pet goes in the group of whoever adds it. */
function placePet(app, pet, me) {
  const { checkRoom, place, seatOf } = require(`${__hooks}/lib/groups.js`)
  const group = seatOf(app, me.id).getString("group")
  checkRoom(app, group)
  for (const field of ["user", "left_at", "claim_code", "color"]) pet.set(field, "")
  place(app, pet, group)
}

module.exports = { checkLogTime, checkDailyLimit, signLog, checkReaction, keep, placePet }
