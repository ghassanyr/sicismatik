// Logs, scores and push messages within a group.
//   PB_BIN=/path/to/pocketbase node --test server/test/*.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { HOUR, PNG, iso, newId, start } from "./harness.mjs"

let s, api, people, google
const heard = [] // by the other group, over the whole run
before(async () => {
  s = await start(process.env.PB_PORT ?? "18091")
  ;({ api, people, google } = s)
  for (const who of ["Şükrü", "Işıl", "Deniz"]) await s.signIn(who)
  for (const who of ["Işıl", "Deniz"]) await s.joinGroup(who, "Şükrü")
  people.Jc = (await api("POST", "collections/players/records", { as: "Şükrü", body: { kind: "pet", name: "Jc", walks: true } })).data.id
  people.Cat = (await api("POST", "collections/players/records", { as: "Şükrü", body: { kind: "pet", name: "Cat" } })).data.id
  // A second group that must never notice any of this.
  const push = google.sent.push
  google.sent.push = (m) => { if (m.token.startsWith("stranger-")) heard.push(m); return push.call(google.sent, m) }
  await s.signIn("Stranger")
  await s.signIn("Strange friend")
  await s.joinGroup("Strange friend", "Stranger")
})
after(() => s?.stop())

const logs = "collections/logs/records"
const log = (who = "Şükrü", extra = {}) => api("POST", logs, { as: who, body: { player: people[who], type: "piss", at: iso(Date.now()), ...extra } })
/** Straight into the database, at any time. */
const past = async (who, type, at, extra = {}) =>
  api("POST", logs, { as: "admin", body: { player: people[who], by: people[who], group: (await s.groupOf("Şükrü")).id, type, at, ...extra } })

test("a photo has to be one", async () => {
  const path = `collections/players/records/${people["Işıl"]}`
  const form = new FormData()
  form.set("photo", new Blob([PNG], { type: "image/png" }), "me.png")
  const up = await api("PATCH", path, { as: "Işıl", body: form })
  assert.equal(up.status, 200, up.text)
  assert.equal(up.data.name, "Işıl")
  const text = new FormData()
  text.set("photo", new Blob(["not an image"], { type: "image/png" }), "x.png")
  assert.equal((await api("PATCH", path, { as: "Işıl", body: text })).status, 400)
})

test("times: no future, nothing older than 48 hours", async () => {
  const future = await log("Şükrü", { at: iso(Date.now() + HOUR) })
  assert.deepEqual([future.status, future.data.data.at.code], [400, "at_future"])
  const old = await log("Şükrü", { at: iso(Date.now() - 49 * HOUR) })
  assert.deepEqual([old.status, old.data.data.at.code], [400, "at_too_old"])
  const ok = await log("Şükrü", { at: iso(Date.now() - 47 * HOUR) })
  assert.equal(ok.status, 200)
  assert.equal((await api("PATCH", `${logs}/${ok.data.id}`, { as: "Şükrü", body: { at: iso(Date.now() + HOUR) } })).status, 400)
})

test("an old log can still be deleted or get a note", async () => {
  const old = await past("Şükrü", "shit", "2026-03-04 10:00:00.000Z")
  assert.equal(old.status, 200, old.text)
  assert.equal((await api("PATCH", `${logs}/${old.data.id}`, { as: "Şükrü", body: { note: "hatıra", deleted: true } })).status, 200)
})

test("details are optional but validated", async () => {
  assert.equal((await log("Şükrü", { rating: 5, size: "legendary", duration: 600, note: "x" })).status, 200)
  assert.equal((await log("Şükrü", { rating: 6 })).status, 400)
  assert.equal((await log("Şükrü", { size: "colossal" })).status, 400)
  assert.equal((await log("Şükrü", { note: "x".repeat(141) })).status, 400)
  assert.equal((await log("Şükrü", { place: "Ofis, 3. kat" })).data.place, "Ofis, 3. kat")
  assert.equal((await log("Şükrü", { place: "x".repeat(61) })).status, 400)
  assert.equal((await log("Şükrü", { rating: 0, size: "", duration: 0, note: "" })).status, 200)
})

test("a log can have a pin on the map", async () => {
  const none = { lon: 0, lat: 0 }
  const pin = { lon: 29.02541, lat: 40.99012 }
  assert.deepEqual((await log()).data.pin, none)
  const { id, ...made } = (await log("Şükrü", { pin })).data
  assert.deepEqual(made.pin, pin)
  const change = async (body) => (await api("PATCH", `${logs}/${id}`, { as: "Şükrü", body })).data.pin
  assert.deepEqual(await change({ note: "x", place: "Ofis" }), pin, "an older app doesn't know about it")
  assert.deepEqual(await change({ pin: { lon: -0.1276, lat: 51.5072 } }), { lon: -0.1276, lat: 51.5072 })
  assert.deepEqual(await change({ pin: none }), none)
  for (const wrong of [{ lon: 181, lat: 1 }, { lon: 1, lat: -91 }]) assert.equal((await log("Şükrü", { pin: wrong })).status, 400, JSON.stringify(wrong))
})

test("retrying the same log ID does not create a duplicate", async () => {
  const id = newId()
  assert.equal((await log("Şükrü", { id })).status, 200)
  const again = await log("Şükrü", { id })
  assert.deepEqual([again.status, again.data.data.id.code], [400, "validation_not_unique"])
  const found = await api("GET", `${logs}?filter=${encodeURIComponent(`id="${id}"`)}`, { as: "Şükrü" })
  assert.equal(found.data.totalItems, 1)
})

test("one reaction per player per log, and only your own", async () => {
  const l = await log()
  const body = { log: l.data.id, player: people["Işıl"], emoji: "👏" }
  const path = "collections/reactions/records"
  const first = await api("POST", path, { as: "Işıl", body })
  assert.equal(first.status, 200, first.text)
  assert.equal((await api("POST", path, { as: "Işıl", body })).status, 400)
  assert.equal((await api("PATCH", `${path}/${first.data.id}`, { as: "Işıl", body: { emoji: "🔥" } })).status, 200)
  assert.equal((await api("PATCH", `${path}/${first.data.id}`, { as: "Deniz", body: { emoji: "💩" } })).status, 404)
  assert.equal((await api("POST", path, { as: "Deniz", body })).status, 400, "not in someone else's name")
})

test("friends give the place stars, with or without an emoji", async () => {
  const path = "collections/reactions/records"
  const l = (await log("Şükrü", { place: "Ofis" })).data.id
  const rate = (who, body, on = l) => api("POST", path, { as: who, body: { log: on, player: people[who], ...body } })
  const first = await rate("Işıl", { stars: 4 })
  assert.deepEqual([first.status, first.data.stars, first.data.emoji], [200, 4, ""], first.text)
  const change = (body) => api("PATCH", `${path}/${first.data.id}`, { as: "Işıl", body })
  assert.deepEqual(await change({ emoji: "🔥" }).then((r) => [r.data.stars, r.data.emoji]), [4, "🔥"])
  assert.equal((await change({ stars: 0 })).data.stars, 0, "only the emoji is left")
  assert.equal((await change({ emoji: "" })).status, 400, "nothing at all isn't a reaction")
  assert.equal((await change({ emoji: "", deleted: true })).status, 200)
  for (const stars of [6, -1, 2.5]) assert.equal((await rate("Deniz", { stars })).status, 400, stars)
  assert.equal((await rate("Deniz", {})).status, 400)
  const own = await rate("Şükrü", { stars: 5 })
  assert.deepEqual([own.status, own.data.data.stars.code], [400, "stars_own"])
  assert.equal((await rate("Şükrü", { emoji: "👑" })).status, 200, "an emoji on your own was always fine")
  const walk = (await log("Işıl", { player: people.Jc, place: "Park" })).data.id
  assert.equal((await rate("Işıl", { stars: 5 }, walk)).status, 400, "nor for a pet you logged for")
  assert.equal((await rate("Şükrü", { stars: 5 }, walk)).status, 200)
})

// --- push ------------------------------------------------------------------

const register = (token, who, wants = { logs: true, overtakes: true, results: true }) =>
  api("POST", "sicmatik/device", { as: who, body: { token, ...wants } })
const received = (token) => google.sent.filter((m) => m.token === token)

test("phones register, and nobody can read the tokens", async () => {
  assert.equal((await register("phone-0", "Şükrü")).status, 204)
  assert.equal((await register("phone-1", "Şükrü")).status, 204)
  assert.equal((await register("phone-1", "Işıl")).status, 204, "the same phone can change hands")
  assert.equal((await register("phone-2", "Deniz", { logs: false, overtakes: false, results: false })).status, 204)
  assert.equal((await register("stranger-1", "Stranger")).status, 204)
  assert.equal((await register("stranger-2", "Strange friend")).status, 204)
  assert.equal((await register("", "Şükrü")).status, 400)
  assert.equal((await api("POST", "sicmatik/device", { body: { token: "x" } })).status, 401)
  assert.equal((await api("GET", "collections/devices/records", { as: "Şükrü" })).status, 403)
  assert.equal((await api("GET", "collections/devices/records", { as: "admin" })).data.totalItems, 5)
})

test("signing out forgets the phone, but only your own", async () => {
  await register("phone-out", "Deniz")
  const count = async () => (await api("GET", `collections/devices/records?filter=${encodeURIComponent('token="phone-out"')}`, { as: "admin" })).data.totalItems
  await api("POST", "sicmatik/device/forget", { as: "Stranger", body: { token: "phone-out" } })
  assert.equal(await count(), 1)
  await api("POST", "sicmatik/device/forget", { as: "Deniz", body: { token: "phone-out" } })
  assert.equal(await count(), 0)
})

test("friends hear about a log, the one who logged does not", async () => {
  google.sent.length = 0
  const r = await log("Şükrü", { type: "shit" })
  assert.equal(r.status, 200)
  assert.equal(received("phone-0").length, 0)
  const [m] = received("phone-1")
  assert.deepEqual([m.data.event, m.data.name, m.data.type, m.data.log, m.data.show], ["log", "Şükrü", "shit", r.data.id, "1"])
  assert.equal(m.android.priority, "HIGH")
  assert.ok(Math.abs(Number(m.data.at) - Date.now()) < 5000)
  const [muted] = received("phone-2")
  assert.deepEqual([muted.data.show, muted.android.priority], ["0", "NORMAL"], "muted phones only refresh")
})

test("logging for a pet reaches everyone except whoever logged it", async () => {
  google.sent.length = 0
  await log("Işıl", { player: people.Jc })
  assert.equal(received("phone-0")[0].data.name, "Jc")
  assert.equal(received("phone-1").length, 0)
})

test("you hear when someone passes you, once", async () => {
  // Clear this week so the numbers are known.
  for (const l of (await api("GET", `${logs}?perPage=500`, { as: "admin" })).data.items) await api("DELETE", `${logs}/${l.id}`, { as: "admin" })
  await log("Işıl", { type: "shit" }) // 3
  await log() // 1
  google.sent.length = 0
  await log() // 2
  await log() // 3, level is not passed
  assert.deepEqual(received("phone-1").map((m) => m.data.overtaken), ["0", "0"])
  await log() // 4, passed
  await log() // 5, still ahead
  assert.deepEqual(received("phone-1").map((m) => m.data.overtaken), ["0", "0", "1", "0"])
})

test("taking a log back removes the notification, and old logs arrive quietly", async () => {
  google.sent.length = 0
  const late = await log("Şükrü", { at: iso(Date.now() - 5 * HOUR) })
  assert.equal(received("phone-1")[0].data.show, "0")
  await api("PATCH", `${logs}/${late.data.id}`, { as: "Şükrü", body: { deleted: true } })
  assert.deepEqual([received("phone-1")[1].data.event, received("phone-1")[1].data.log], ["gone", late.data.id])
})

test("Google is asked for a token once, and a phone without the app is forgotten", async () => {
  assert.equal(google.signIns, 1)
  await register("phone-removed", "Deniz")
  google.gone.add("phone-removed")
  await log()
  const all = await api("GET", "collections/devices/records", { as: "admin" })
  assert.ok(!all.data.items.some((d) => d.token === "phone-removed"))
})

test("logging works while Google is down", async () => {
  google.down = true
  assert.equal((await log()).status, 200)
  google.down = false
  google.silent = true // accepts the connection, never answers
  const began = Date.now()
  assert.equal((await log()).status, 200)
  assert.ok(Date.now() - began < 6000, "gives up for all phones together, not one by one")
  google.silent = false
})

test("the group hears who is new, and who took someone out", async () => {
  await s.signIn("Guest")
  await register("phone-guest", "Guest")
  google.sent.length = 0
  await s.joinGroup("Guest", "Şükrü")
  assert.deepEqual(received("phone-1").map((m) => [m.data.event, m.data.name]), [["joined", "Guest"]])
  assert.equal(received("phone-guest").length, 0)
  google.sent.length = 0
  await api("POST", "sicmatik/group/remove", { as: "Işıl", body: { player: people.Guest } })
  assert.deepEqual(received("phone-0").map((m) => [m.data.event, m.data.name, m.data.by]), [["removed", "Guest", "Işıl"]])
  assert.deepEqual(received("phone-guest").map((m) => [m.data.event, m.data.by]), [["expelled", "Işıl"]])
  assert.equal(received("phone-1").length, 0, "whoever did it knows")
  google.sent.length = 0
  await log()
  assert.equal(received("phone-guest").length, 0, "and nothing after that")
})

test("Monday's results: last week's winners, from nine on the group's clock, once", async () => {
  // Monday 2027-02-08 00:00 in Istanbul is Sunday 21:00 UTC, so this is the last and the first moment of a week.
  await past("Şükrü", "shit", "2027-02-07 20:59:59.999Z")
  await past("Işıl", "shit", "2027-02-07 21:00:00.000Z")
  for (const at of ["2027-02-01 09:00:00.000Z", "2027-02-02 09:00:00.000Z", "2027-01-31 21:00:00.000Z"]) await past("Jc", "piss", at)
  await past("Jc", "piss", "2027-01-31 20:59:59.999Z")
  await past("Işıl", "shit", "2027-02-03 09:00:00.000Z", { deleted: true })
  google.sent.length = 0
  await s.at("results", "2027-02-08T05:45:00Z")
  assert.equal(google.sent.length, 0, "08:45 is too early")
  await s.at("results", "2027-02-08T06:00:00Z")
  const { event, week, winner, points, shit, piss, show } = received("phone-0")[0].data
  assert.deepEqual({ event, week, winner, points, shit, piss, show }, {
    event: "results", week: "2027-02-01", winner: "Şükrü & Jc", points: "3", shit: "Şükrü", piss: "Jc", show: "1",
  })
  assert.equal(received("phone-2")[0].data.show, "0")
  const count = google.sent.length
  await s.at("results", "2027-02-08T06:15:00Z")
  await s.at("results", "2027-02-09T06:00:00Z")
  assert.equal(google.sent.length, count, "once")
})

test("another clock, another Monday", async () => {
  const { id } = await s.groupOf("Şükrü")
  await api("PATCH", `collections/groups/records/${id}`, { as: "Şükrü", body: { timezone: "America/New_York" } })
  // The clocks there go forward on Sunday 2027-03-14, so that week ends at 04:00 UTC instead of 05:00.
  await past("Deniz", "shit", "2027-03-15 03:59:59.000Z")
  await past("Şükrü", "shit", "2027-03-15 04:00:00.000Z")
  await past("Şükrü", "piss", "2027-03-08 05:00:00.000Z")
  google.sent.length = 0
  await s.at("results", "2027-03-15T12:45:00Z")
  assert.equal(google.sent.length, 0)
  await s.at("results", "2027-03-15T13:00:00Z")
  assert.deepEqual([received("phone-0")[0].data.winner, received("phone-0")[0].data.points, received("phone-0")[0].data.piss], ["Deniz", "3", "Şükrü"])
  await api("PATCH", `collections/groups/records/${id}`, { as: "Şükrü", body: { timezone: "Europe/Istanbul" } })
})

test("nobody wins from nobody", async () => {
  await s.signIn("Alone")
  await register("phone-alone", "Alone")
  const group = (await s.groupOf("Alone")).id
  await api("POST", logs, { as: "admin", body: { player: people.Alone, by: people.Alone, group, type: "shit", at: "2027-04-06 09:00:00.000Z" } })
  google.sent.length = 0
  await s.at("results", "2027-04-12T07:00:00Z")
  assert.equal(received("phone-alone").length, 0)
})

// --- reminders ---------------------------------------------------------------

const ALL = { logs: true, overtakes: true, results: true, reminders: true, pets: true, pokes: true }

test("the smart reminder reaches only its player, and only once a day", async () => {
  await register("phone-0", "Şükrü", ALL)
  await register("phone-1", "Işıl", { ...ALL, reminders: false })
  // Sunday 2027-05-09 in Istanbul. Işıl has 4 points, Şükrü has 3.
  await past("Şükrü", "shit", "2027-05-08 09:00:00.000Z")
  await past("Işıl", "shit", "2027-05-08 09:00:00.000Z")
  await past("Işıl", "piss", "2027-05-08 10:00:00.000Z")
  google.sent.length = 0
  await s.at("remind", "2027-05-09T16:45:00Z")
  assert.equal(google.sent.length, 0, "19:45 is too early")
  await s.at("remind", "2027-05-09T17:00:00Z")
  assert.equal(received("phone-1").length, 0, "switched off")
  const [m] = received("phone-0")
  assert.deepEqual([m.data.event, m.data.kind, m.data.gap, m.data.shits, m.data.rival, m.data.show], ["reminder", "chase", "1", "1", "Işıl", "1"])
  assert.deepEqual([m.android.priority, m.android.ttl], ["HIGH", "7200s"])
  await s.at("remind", "2027-05-09T17:15:00Z")
  assert.equal(google.sent.length, 1)
})

test("a streak survives a change of group", async () => {
  await s.signIn("Mover")
  const group = (await s.groupOf("Mover")).id
  for (const day of ["10", "11"]) await api("POST", logs, { as: "admin", body: { player: people.Mover, by: people.Mover, group, type: "shit", at: `2027-05-${day} 09:00:00.000Z` } })
  await s.joinGroup("Mover", "Alone")
  await register("phone-mover", "Mover", ALL)
  google.sent.length = 0
  await s.at("remind", "2027-05-12T18:00:00Z")
  assert.deepEqual(received("phone-mover").map((m) => [m.data.kind, m.data.streak]), [["streak", "2"]])
})

test("a walk is for pets that go out, and for whoever asked", async () => {
  await past("Jc", "piss", "2027-05-17 05:00:00.000Z")
  await past("Cat", "piss", "2027-05-17 05:00:00.000Z")
  await register("phone-2", "Deniz", { ...ALL, pets: false, reminders: false, pokes: false })
  google.sent.length = 0
  await s.at("remind", "2027-05-17T13:15:00Z")
  await s.at("remind", "2027-05-17T13:30:00Z")
  const walks = google.sent.filter((m) => m.data.event === "pet")
  assert.deepEqual(walks.map((m) => [m.token, m.data.name]).sort(), [["phone-0", "Jc"], ["phone-1", "Jc"]])
  assert.deepEqual([walks[0].data.type, Number(walks[0].data.at)], ["piss", Date.parse("2027-05-17T05:00:00Z")])
})

test("the server checks by itself every quarter of an hour", async () => {
  const crons = await api("GET", "crons", { as: "admin" })
  for (const id of ["reminders", "week_results"]) {
    assert.equal(crons.data.find((c) => c.id === id).expression, "*/15 * * * *")
    assert.equal((await api("POST", `crons/${id}`, { as: "admin" })).status, 204)
  }
})

test("poke a friend, then wait three hours", async () => {
  const poke = (from, to) => api("POST", "sicmatik/poke", { as: from, body: { to: people[to] } })
  google.sent.length = 0
  const pokes = () => google.sent.filter((m) => m.data.event === "poke") // the timers from the test before may still be busy
  assert.equal((await poke("Şükrü", "Işıl")).data.result, "sent")
  assert.deepEqual(pokes().map((m) => [m.token, m.data.name]), [["phone-1", "Şükrü"]])
  const again = (await poke("Şükrü", "Işıl")).data
  assert.equal(again.result, "soon")
  assert.ok(again.wait > 3 * 3600 - 60 && again.wait <= 3 * 3600)
  assert.equal((await poke("Işıl", "Şükrü")).data.result, "sent", "poking back is allowed")
  assert.equal((await poke("Şükrü", "Deniz")).data.result, "unreachable", "pokes are off there")
  assert.equal((await poke("Şükrü", "Deniz")).data.result, "unreachable", "and that didn't use it up")
  assert.equal((await poke("Şükrü", "Jc")).status, 400, "not a pet")
  assert.equal((await poke("Şükrü", "Şükrü")).status, 400)
  assert.equal((await poke("Şükrü", "Stranger")).status, 400)
  assert.equal((await poke(undefined, "Işıl")).status, 401)
})

test("the other group never heard a thing", () => {
  assert.ok(google.sent.length > 0)
  assert.equal(heard.length, 0)
})
