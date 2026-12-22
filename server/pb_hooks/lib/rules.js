// Shared by the handlers in main.pb.js. Each handler runs in its own isolated
// context, so it has to require() this instead of using outer variables.

const MAX_AGE_SECONDS = 48 * 60 * 60
const CLOCK_SKEW_SECONDS = 2 * 60

/** Rejects log times in the future or more than 48 hours old. */
function checkLogTime(record) {
  const at = record.getDateTime("at").unix()
  const now = Math.floor(Date.now() / 1000)
  if (at > now + CLOCK_SKEW_SECONDS) {
    throw new BadRequestError("Future time.", { at: new ValidationError("at_future", "The time is in the future.") })
  }
  if (at < now - MAX_AGE_SECONDS) {
    throw new BadRequestError("Too old.", { at: new ValidationError("at_too_old", "The time is more than 48 hours ago.") })
  }
}

module.exports = { checkLogTime }
