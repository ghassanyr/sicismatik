// Days and weeks on a group's own clock. Moments are in seconds.

const DAY = 24 * 60 * 60

function isZone(name) {
  return name !== "" && name !== "Local" && new Timezone(name).string() === name
}

/** How far a time zone is ahead of UTC at a given moment, as a function. Summer time included. */
function offsetIn(zone) {
  const location = new Timezone(zone)
  return (at) => new DateTime(new Date(at * 1000).toISOString()).time().in(location).zone()[1]
}

const dateOf = (days) => new Date(days * DAY * 1000).toISOString().slice(0, 10)
const midnight = (days, zone) => new DateTime(`${dateOf(days)} 00:00:00`, zone).unix()

/** The week a moment falls in, or one that is `ago` weeks earlier: its Monday, and when it starts and ends. */
function weekOf(at, zone, ago = 0) {
  const today = Math.floor((at + offsetIn(zone)(at)) / DAY)
  const monday = today - ((today + 3) % 7) - 7 * ago
  return { monday: dateOf(monday), start: midnight(monday, zone), end: midnight(monday + 7, zone) }
}

/** When the day a moment falls in starts and ends. */
function dayOf(at, zone) {
  const today = Math.floor((at + offsetIn(zone)(at)) / DAY)
  return { start: midnight(today, zone), end: midnight(today + 1, zone) }
}

/** A moment the way the database writes it, so the two can be compared. */
const stored = (at) => new Date(at * 1000).toISOString().replace("T", " ")

module.exports = { isZone, offsetIn, weekOf, dayOf, stored }
