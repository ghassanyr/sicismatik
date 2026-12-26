// What keeps people from logging things that never happened: a daily limit, no sound for repeats, and doubts.
//   PB_BIN=/path/to/pocketbase node --test server/test/*.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { HOUR, iso, newId, start } from "./harness.mjs"

const MINUTE = 60_000
let s, api, people, google, group
before(async () => {
  s = await start(process.env.PB_PORT ?? "18097")
  ;({ api, people, google } = s)
  for (const who of ["ada", "bora", "cem"]) await s.signIn(who)
  for (const who of ["bora", "cem"]) await s.joinGroup(who, "ada")
  people.jc = (await api("POST", "collections/players/records", { as: "ada", body: { kind: "pet", name: "Jc" } })).data.id
  for (const who of ["ada", "bora", "cem"]) await api("POST", "sicmatik/device", { as: who, body: { token: `phone-${who}`, logs: true, overtakes: true, results: true } })
  group = (await s.groupOf("ada")).id
})
after(() => s?.stop())

const logs = "collections/logs/records"
const log = (who, extra = {}) => api("POST", logs, { as: who, body: { player: people[who], type: "piss", at: iso(Date.now()), ...extra } })
const change = (who, id, body) => api("PATCH", `${logs}/${id}`, { as: who, body })
/** Straight into the database, at any time. */
const past = async (who, type, at, extra = {}) => {
  const r = await api("POST", logs, { as: "admin", body: { player: people[who], by: people[who], group, type, at, ...extra } })
  assert.equal(r.status, 200, r.text)
  return r.data.id
}
const clear = async () => {
  for (const l of (await api("GET", `${logs}?perPage=500`, { as: "admin" })).data.items) await api("DELETE", `${logs}/${l.id}`, { as: "admin" })
}
const received = (who) => google.sent.filter((m) => m.token === `phone-${who}`)
const code = (r) => [r.status, r.data.data?.at?.code]
const REFUSED = [400, "at_limit"]

// --- the daily limit -----------------------------------------------------------

// Yesterday on Istanbul's clock (UTC+3), which is always over and never more than 48 hours ago.
const midnight = Math.floor((Date.now() + 3 * HOUR) / (24 * HOUR)) * 24 * HOUR - 3 * HOUR
const yesterday = (minutes) => iso(midnight - 24 * HOUR + minutes * MINUTE)

test("ten shits a day, and the next day starts at zero", async () => {
  for (let i = 0; i < 10; i++) assert.equal((await log("ada", { type: "shit", at: yesterday(i * 60) })).status, 200, `number ${i + 1}`)
  assert.deepEqual(code(await log("ada", { type: "shit", at: yesterday(24 * 60 - 1) })), REFUSED)
  assert.equal((await log("ada", { type: "piss", at: yesterday(30) })).status, 200, "the other kind has a limit of its own")
  assert.equal((await log("bora", { type: "shit", at: yesterday(30) })).status, 200, "and so does everyone else")
  assert.equal((await log("ada", { type: "shit", at: iso(midnight) })).status, 200, "midnight is the next day")
})

test("no way around it by moving a log or bringing one back", async () => {
  const today = (await log("ada", { type: "shit" })).data.id
  assert.deepEqual(code(await change("ada", today, { at: yesterday(700) })), REFUSED)
  assert.equal((await change("ada", today, { note: "still fine" })).status, 200)
  const gone = await log("ada", { type: "shit", at: yesterday(700), deleted: true })
  assert.equal(gone.status, 200, "taken back before it was sent")
  assert.deepEqual(code(await change("ada", gone.data.id, { deleted: false })), REFUSED)
})

test("a log that did arrive, but whose answer got lost, isn't refused for being too many", async () => {
  await clear()
  const id = newId()
  for (let i = 0; i < 9; i++) await past("ada", "shit", yesterday(i * 60))
  assert.equal((await log("ada", { id, type: "shit", at: yesterday(700) })).status, 200)
  const again = await log("ada", { id, type: "shit", at: yesterday(700) })
  assert.equal(again.data.data.id.code, "validation_not_unique")
})

test("a dog may piss more often than a person", async () => {
  await clear()
  for (let i = 0; i < 20; i++) for (const who of ["ada", "jc"]) await past(who, "piss", yesterday(i))
  assert.deepEqual(code(await log("ada", { at: yesterday(60) })), REFUSED)
  assert.equal((await log("ada", { player: people.jc, at: yesterday(60) })).status, 200)
  for (let i = 21; i < 50; i++) await past("jc", "piss", yesterday(i))
  assert.deepEqual(code(await log("ada", { player: people.jc, at: yesterday(60) })), REFUSED)
})

// --- repeats ---------------------------------------------------------------------

test("the same again within five minutes arrives without a sound", async () => {
  await clear()
  const now = Date.now()
  const shown = async (who, extra) => {
    google.sent.length = 0
    assert.equal((await log(who, extra)).status, 200)
    return received("cem")[0].data.show
  }
  assert.equal(await shown("ada", { at: iso(now - 20 * MINUTE) }), "1")
  assert.equal(await shown("ada", { at: iso(now - 15 * MINUTE) }), "1", "five minutes is long enough")
  assert.equal(await shown("ada", { at: iso(now - 11 * MINUTE) }), "0")
  assert.equal(await shown("ada", { at: iso(now - 11 * MINUTE), type: "shit" }), "1", "the other kind")
  assert.equal(await shown("bora", { at: iso(now - 11 * MINUTE) }), "1", "someone else")
  assert.equal(await shown("ada", { player: people.jc, at: iso(now - 3 * MINUTE) }), "1")
  assert.equal(await shown("bora", { player: people.jc, at: iso(now - 2 * MINUTE) }), "0", "on a walk")
})

test("nor does passing someone with it", async () => {
  await clear()
  await past("bora", "piss", iso(Date.now() - 2 * MINUTE))
  await log("ada")
  google.sent.length = 0
  await log("ada")
  assert.deepEqual([received("bora")[0].data.overtaken, received("bora")[0].data.show], ["1", "0"])
})

test("one that was taken back doesn't make the next one a repeat", async () => {
  await clear()
  const { id } = (await log("ada")).data
  await change("ada", id, { deleted: true })
  google.sent.length = 0
  await log("ada")
  assert.equal(received("cem")[0].data.show, "1")
})

// --- doubts ------------------------------------------------------------------------

const reactions = "collections/reactions/records"
const react = (who, log, emoji = "🤥") => api("POST", reactions, { as: who, body: { log, player: people[who], emoji } })
const doubted = async (id) => (await api("GET", `${logs}/${id}`, { as: "ada" })).data.doubted

test("both others have to doubt it, and can think again", async () => {
  await clear()
  const { id } = (await log("ada", { type: "shit" })).data
  assert.equal((await react("ada", id)).status, 200)
  const bora = await react("bora", id)
  assert.equal(bora.status, 200, bora.text)
  assert.equal(await doubted(id), false, "doubting yourself doesn't count")
  google.sent.length = 0
  const live = await s.listen("ada", ["logs/*"])
  await react("cem", id)
  assert.equal(await doubted(id), true)
  assert.ok(await live.until('"doubted":true'), "live")
  live.stop()
  assert.deepEqual(received("ada").map((m) => [m.data.event, m.data.show]), [["sync", "0"]], "whoever made it finds out")
  assert.deepEqual(received("bora").map((m) => [m.data.event, m.data.show]), [["sync", "0"]])

  await api("PATCH", `${reactions}/${bora.data.id}`, { as: "bora", body: { emoji: "😂" } })
  assert.equal(await doubted(id), false)
  await api("PATCH", `${reactions}/${bora.data.id}`, { as: "bora", body: { emoji: "🤥" } })
  assert.equal(await doubted(id), true)
  await api("PATCH", `${reactions}/${bora.data.id}`, { as: "bora", body: { deleted: true } })
  assert.equal(await doubted(id), false)
})

test("a phone can't decide it alone", async () => {
  const mine = await log("ada", { doubted: true, at: iso(Date.now() - HOUR) })
  assert.equal(mine.data.doubted, false)
  for (const who of ["bora", "cem"]) await react(who, mine.data.id)
  await change("ada", mine.data.id, { doubted: false, note: "I swear" })
  assert.equal(await doubted(mine.data.id), true)
})

test("for a pet, it is about whoever logged it", async () => {
  const { id } = (await log("bora", { player: people.jc })).data
  await react("bora", id)
  await react("ada", id)
  assert.equal(await doubted(id), false)
  await react("cem", id)
  assert.equal(await doubted(id), true)
})

test("after 48 hours it is settled", async () => {
  const id = await past("ada", "piss", iso(Date.now() - 49 * HOUR))
  for (const who of ["bora", "cem"]) assert.equal((await react(who, id)).status, 200)
  assert.equal(await doubted(id), false)
})

test("whoever isn't believed gets no points", async () => {
  for (const [who, extra] of [["ada", { doubted: true }], ["bora", {}]]) for (const hour of ["09", "10"]) {
    await past(who, "piss", `2027-02-03 ${hour}:00:00.000Z`)
    await past(who, "shit", `2027-02-03 ${hour}:00:00.000Z`, extra)
  }
  google.sent.length = 0
  await s.at("results", "2027-02-08T06:00:00Z")
  const { winner, points, shit, piss } = received("cem")[0].data
  assert.deepEqual([winner, points, shit, piss], ["bora", "8", "bora", "ada & bora"])
})

test("in a group of four, two of three are enough", async () => {
  await s.signIn("dora")
  const { id } = (await log("ada", { at: iso(Date.now() - 2 * HOUR) })).data
  await s.joinGroup("dora", "ada")
  await react("bora", id)
  assert.equal(await doubted(id), false)
  await react("dora", id)
  assert.equal(await doubted(id), true)
})

test("two people can't doubt each other", async () => {
  for (const who of ["eda", "fuat"]) await s.signIn(who)
  await s.joinGroup("fuat", "eda")
  const { id } = (await log("eda")).data
  assert.equal((await react("fuat", id)).status, 200)
  assert.equal((await api("GET", `${logs}/${id}`, { as: "eda" })).data.doubted, false)
})

test("nothing went wrong unseen", async () => {
  await new Promise((r) => setTimeout(r, 3500)) // PocketBase writes its log every three seconds
  const kept = await api("GET", `logs?filter=${encodeURIComponent('message = "doubts not counted" || message = "push failed"')}`, { as: "admin" })
  assert.deepEqual(kept.data.items, [])
})
