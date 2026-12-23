// Decides who gets reminded of what. Plain functions without a database, so every case can be tested.
// Times are in seconds, days and hours are Istanbul's.

const MINUTE = 60
const HOUR = 60 * MINUTE
const DAY = 24 * HOUR
const ISTANBUL = 3 * HOUR

const DAY_STARTS = 9 * 60 // minutes after midnight, never a reminder before this
const DAY_ENDS = 23 * 60 // or after this
const FINAL_HOURS = 20 * 60
const LAST_CALL = 21 * 60

const dayOf = (at) => Math.floor((at + ISTANBUL) / DAY)
const minuteOf = (at) => Math.floor(((at + ISTANBUL) % DAY) / MINUTE)
const isSunday = (at) => (dayOf(at) + 4) % 7 === 0
const isDaytime = (at) => minuteOf(at) >= DAY_STARTS && minuteOf(at) < DAY_ENDS

/** By which minute of the day someone has nearly always shat. Null until there are five days to learn from. */
function usualTime(shits, now) {
  const today = dayOf(now)
  const first = {}
  for (const at of shits) {
    const day = dayOf(at)
    if (day < today && day >= today - 14) first[day] = Math.min(day in first ? first[day] : DAY, minuteOf(at))
  }
  const times = Object.values(first).sort((a, b) => a - b)
  return times.length < 5 ? null : times[Math.ceil(times.length * 0.8) - 1]
}

/** Days in a row with a shit, up to and including yesterday. */
function streakBefore(shits, now) {
  const days = new Set(shits.map(dayOf))
  let count = 0
  while (days.has(dayOf(now) - 1 - count)) count++
  return count
}

/** The last evening of the week, when the throne is within reach or in danger. */
function race(table, player) {
  const points = (id) => (table.find((s) => s.player === id) || { points: 0 }).points
  const mine = points(player)
  const others = table.filter((s) => s.player !== player && s.points > 0)
  if (others.length === 0) return null
  const best = Math.max(...others.map((s) => s.points))
  const rivals = others.filter((s) => s.points === best).map((s) => s.player)
  const gap = best - mine
  if (gap === 0) return { kind: "tied", gap: 0, rivals }
  if (gap > 0 && gap <= 8) return { kind: "chase", gap, rivals, shits: Math.floor(gap / 3) + 1 }
  if (gap < 0 && gap >= -6) return { kind: "defend", gap: -gap, rivals }
  return null
}

/**
 * The one reminder of the day for a player, or null.
 * `logs` are theirs as { type, at }, `table` is this week's scores, `lastSent` their previous reminder.
 */
function forPlayer({ player, logs, table, lastSent, now }) {
  const today = dayOf(now)
  if (!isDaytime(now) || (lastSent && dayOf(lastSent) === today)) return null
  if (!logs.some((l) => l.at > now - 7 * DAY)) return null // stopped playing, leave them alone

  const minute = minuteOf(now)
  // Sunday's reminder is saved for the evening.
  if (isSunday(now)) {
    const close = minute >= FINAL_HOURS && race(table, player)
    if (close) return close
  }
  const shits = logs.filter((l) => l.type === "shit").map((l) => l.at)
  if (shits.some((at) => dayOf(at) === today)) return null
  const streak = streakBefore(shits, now)
  if (!isSunday(now)) {
    const usual = usualTime(shits, now)
    if (usual !== null && usual + 60 < LAST_CALL && minute >= usual + 60) return { kind: "forgot", streak }
  }
  if (minute >= LAST_CALL) {
    if (streak >= 2) return { kind: "streak", streak }
    if (!logs.some((l) => dayOf(l.at) === today)) return { kind: "empty", streak }
  }
  return null
}

/** The dog's last log when that was too long ago, or null. Again after a day, and not when the dog is simply away. */
function forDog({ logs, lastSent, now }) {
  if (!isDaytime(now) || logs.length === 0) return null
  const last = logs.reduce((a, b) => (b.at > a.at ? b : a))
  const since = now - last.at
  if (since < 8 * HOUR || since > 48 * HOUR) return null
  if (lastSent && lastSent >= last.at && now - lastSent < DAY) return null
  return last
}

module.exports = { forPlayer, forDog, isDaytime, usualTime, streakBefore }
