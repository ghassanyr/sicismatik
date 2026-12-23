// Shared by the handlers in main.pb.js. Each handler runs in its own isolated
// context, so it has to require() this instead of using outer variables.

const MAX_AGE_SECONDS = 48 * 60 * 60
const CLOCK_SKEW_SECONDS = 2 * 60

const EMOJIS = ["👏", "😂", "🔥", "🤢", "👑", "💀"] // the same as in LogSheet.kt in the app

const refuse = (code, message) => new BadRequestError(message, { at: new ValidationError(code, message) })

/** Rejects log times in the future or more than 48 hours old. */
function checkLogTime(record) {
  const at = record.getDateTime("at").unix()
  const now = Math.floor(Date.now() / 1000)
  if (at > now + CLOCK_SKEW_SECONDS) throw refuse("at_future", "The time is in the future.")
  if (at < now - MAX_AGE_SECONDS) throw refuse("at_too_old", "The time is more than 48 hours ago.")
}

/** Fills in what the phone has no say in: which group a log counts for, and who made it. */
function signLog(record, me) {
  const player = $app.findRecordById("players", record.getString("player"))
  // Made without signal, and sent after leaving the group. It still counts there, but nothing newer does.
  const left = player.getDateTime("left_at")
  if (!left.isZero() && record.getDateTime("at").unix() > left.unix()) throw refuse("at_left", "That player had left the group by then.")
  record.set("group", player.getString("group"))
  record.set("by", player.getString("kind") === "pet" ? me.getString("player") : player.id)
}

/** Only what the app offers, or else this would be a place for messages that nobody can report. */
function checkEmoji(record) {
  if (!EMOJIS.includes(record.getString("emoji"))) {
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

module.exports = { checkLogTime, signLog, checkEmoji, keep, placePet }
