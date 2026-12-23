// The rules for when to remind whom. No server needed.
//   node --test server/test/reminders.test.mjs
import { test } from "node:test"
import assert from "node:assert/strict"
import { createRequire } from "node:module"
const { forPlayer, forPet } = createRequire(import.meta.url)("../pb_hooks/lib/reminders.js")

const offset = () => 3 * 3600

/** Istanbul time. 2026-12-21 is a Monday, 2026-12-27 a Sunday. */
const at = (day, time) => Date.parse(`2026-12-${String(day).padStart(2, "0")}T${time}:00+03:00`) / 1000
const shit = (day, time) => ({ type: "shit", at: at(day, time) })
const piss = (day, time) => ({ type: "piss", at: at(day, time) })
const scores = (points) => Object.entries(points).map(([player, p]) => ({ player, points: p }))
const due = (logs, now, extra = {}) => forPlayer({ player: "me", logs, table: [], lastSent: 0, now, offset, ...extra })

// Shits at 08:00–08:20 every day from the 15th to the 22nd.
const regular = [15, 16, 17, 18, 19, 20, 21, 22].map((d) => shit(d, d % 2 ? "08:00" : "08:20"))

test("forgot: an hour after the usual time, once it is known", () => {
  assert.equal(due(regular, at(23, "09:15")), null, "08:20 plus an hour is not over yet")
  assert.deepEqual(due(regular, at(23, "09:30")), { kind: "forgot", streak: 8 })
  assert.equal(due([...regular, shit(23, "07:50")], at(23, "09:30")), null, "already logged")
  assert.equal(due([...regular, piss(23, "07:50")], at(23, "09:30")).kind, "forgot", "a piss doesn't count")
  assert.equal(due(regular.slice(-4), at(23, "12:00")), null, "four days are too few to know")
})

test("one odd late day doesn't move the usual time", () => {
  assert.equal(due([...regular.slice(0, 7), shit(22, "20:00")], at(23, "09:30")).kind, "forgot")
})

test("never at night, and at most one a day", () => {
  const early = regular.map((l) => ({ ...l, at: l.at - 4 * 3600 }))
  assert.equal(due(early, at(23, "08:59")), null)
  assert.equal(due(early, at(23, "09:00")).kind, "forgot")
  assert.equal(due(regular, at(23, "23:00")), null)
  assert.equal(due(regular, at(23, "21:00"), { lastSent: at(23, "09:30") }), null)
  assert.equal(due(regular, at(23, "21:00"), { lastSent: at(22, "22:30") }).kind, "forgot")
})

test("streak: at 21:00, while there is something to lose", () => {
  const two = [shit(21, "13:00"), shit(22, "18:00")]
  assert.equal(due(two, at(23, "20:45")), null)
  assert.deepEqual(due(two, at(23, "21:00")), { kind: "streak", streak: 2 })
  assert.equal(due([...two, shit(23, "20:50")], at(23, "21:00")), null, "saved in time")
  assert.equal(due([shit(20, "13:00"), piss(23, "10:00")], at(23, "21:00")), null, "no streak, and something was logged")
})

test("empty: at 21:00 when nothing at all was logged", () => {
  assert.equal(due([piss(22, "10:00")], at(23, "21:00")).kind, "empty")
  assert.equal(due([piss(22, "10:00"), piss(23, "00:10")], at(23, "21:00")), null)
})

test("someone who stopped playing is left alone", () => {
  assert.equal(due([piss(16, "20:00")], at(23, "21:00")), null)
  assert.equal(due([], at(23, "21:00")), null)
})

test("Sunday evening is about the throne", () => {
  const now = at(27, "20:00")
  const mine = [shit(26, "10:00"), shit(27, "10:00")]
  const race = (points, time = now) => due(mine, time, { table: scores(points) })
  assert.deepEqual(race({ me: 8, kaan: 9 }), { kind: "chase", gap: 1, rivals: ["kaan"], shits: 1 })
  assert.equal(race({ me: 6, kaan: 9 }).shits, 2, "one shit would only draw level")
  assert.equal(race({ me: 1, kaan: 10 }), null, "out of reach")
  assert.deepEqual(race({ me: 9, kaan: 9, efe: 9 }), { kind: "tied", gap: 0, rivals: ["kaan", "efe"] })
  assert.deepEqual(race({ me: 9, kaan: 5 }), { kind: "defend", gap: 4, rivals: ["kaan"] })
  assert.equal(race({ me: 20, kaan: 5 }), null, "safe")
  assert.equal(race({ me: 3 }), null, "nobody else plays")
  assert.equal(race({ me: 8, kaan: 9 }, at(27, "19:45")), null)
  assert.equal(race({ me: 8, kaan: 9 }, at(26, "20:00")), null, "only on Sunday")
})

test("on Sunday the usual reminder waits, and the streak still gets saved", () => {
  const logs = [21, 22, 23, 24, 25, 26].map((d) => shit(d, "08:00"))
  assert.equal(due(logs, at(27, "12:00")), null)
  assert.deepEqual(due(logs, at(27, "21:00")), { kind: "streak", streak: 6 })
})

test("a pet: after eight hours, by day, once", () => {
  const logs = [piss(23, "07:10"), shit(23, "07:05")]
  assert.equal(forPet({ offset, logs, lastSent: 0, now: at(23, "15:00") }), null)
  assert.deepEqual(forPet({ offset, logs, lastSent: 0, now: at(23, "15:15") }), piss(23, "07:10"))
  assert.equal(forPet({ offset, logs, lastSent: at(23, "15:15"), now: at(23, "15:30") }), null)
  assert.ok(forPet({ offset, logs, lastSent: at(22, "15:15"), now: at(23, "15:15") }), "an older reminder was about an older walk")
  assert.ok(forPet({ offset, logs, lastSent: at(23, "15:15"), now: at(24, "15:15") }), "again a day later")
  assert.equal(forPet({ offset, logs, lastSent: 0, now: at(25, "09:00") }), null, "away")
  assert.equal(forPet({ offset, logs: [piss(22, "23:30")], lastSent: 0, now: at(23, "08:45") }), null, "still night")
  assert.equal(forPet({ offset, logs: [], lastSent: 0, now: at(23, "15:00") }), null)
})

test("a clock change doesn't break a streak or move the day", () => {
  // New York goes from UTC-5 to UTC-4 on Sunday 2026-03-08 at 07:00 UTC.
  const newYork = (t) => (t < Date.parse("2026-03-08T07:00:00Z") / 1000 ? -5 : -4) * 3600
  const utc = (time) => Date.parse(time) / 1000
  // 23:30 on the 6th and 7th, 00:30 on the 9th: three different days there, whatever UTC says.
  const logs = ["2026-03-07T04:30:00Z", "2026-03-08T04:30:00Z", "2026-03-08T16:00:00Z", "2026-03-09T04:30:00Z"].map((t) => ({ type: "shit", at: utc(t) }))
  const tenth = utc("2026-03-11T01:00:00Z") // the 10th, 21:00
  assert.deepEqual(forPlayer({ player: "me", logs, table: [], lastSent: 0, now: tenth, offset: newYork }), { kind: "streak", streak: 4 })
  assert.equal(forPlayer({ player: "me", logs, table: [], lastSent: 0, now: tenth - 60, offset: newYork }), null, "20:59")
})
