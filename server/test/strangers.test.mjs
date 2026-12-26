// What it takes to let in people we don't know: agreeing, reporting, blocking, and leaving without a trace.
//   PB_BIN=/path/to/pocketbase node --test server/test/*.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { execFileSync } from "node:child_process"
import { existsSync, readFileSync, readdirSync } from "node:fs"
import { join } from "node:path"
import { PNG, iso, start } from "./harness.mjs"

let s, api, people, google
before(async () => {
  s = await start(process.env.PB_PORT ?? "18094")
  ;({ api, people, google } = s)
  for (const who of ["ada", "bora", "cem"]) await s.signIn(who)
  for (const who of ["bora", "cem"]) await s.joinGroup(who, "ada")
  people.jc = (await api("POST", "collections/players/records", { as: "ada", body: { kind: "pet", name: "Jc" } })).data.id
  for (const who of ["ada", "bora", "cem"]) await api("POST", "sicmatik/device", { as: who, body: { token: `phone-${who}`, logs: true, overtakes: true, pokes: true } })
})
after(() => s?.stop())

const logs = "collections/logs/records"
const log = (who, extra = {}) => api("POST", logs, { as: who, body: { player: people[who], type: "piss", at: iso(Date.now()), ...extra } })
const items = async (who, collection) => (await api("GET", `collections/${collection}/records?perPage=500`, { as: who })).data.items ?? []
const received = (who) => google.sent.filter((m) => m.token === `phone-${who}`)
const sql = (text) => execFileSync("sqlite3", ["-readonly", join(s.dir, "data.db"), text], { encoding: "utf8" }).trim()
const setPhoto = async (as, player = people[as]) => {
  const form = new FormData()
  form.set("photo", new Blob([PNG], { type: "image/png" }), "me.png")
  const r = await api("PATCH", `collections/players/records/${player}`, { as, body: form })
  assert.equal(r.status, 200, r.text)
  return r.data.photo
}

// --- agreeing ------------------------------------------------------------------

test("nothing is kept about someone who hasn't agreed", async () => {
  const count = async () => (await items("admin", "users")).length
  const before = await count()
  for (const terms of [0, 2, -1]) {
    const r = await api("POST", "sicmatik/signin", { body: { token: s.idToken({ sub: "google-shy" }), name: "Shy", terms } })
    assert.deepEqual([r.status, r.data.data.terms.code], [400, "terms_needed"])
  }
  assert.equal(await count(), before)
  const { record } = await s.signIn("shy")
  assert.equal(record.terms_version, 1)
  assert.ok(Math.abs(Date.parse(record.terms_at.replace(" ", "T")) - Date.now()) < 60_000)
})

test("agreed to something older: you get in, but post nothing until you agree again", async () => {
  const me = (await s.signIn("cem")).record.id
  const mine = (await log("cem")).data.id
  await api("PATCH", `collections/users/records/${me}`, { as: "admin", body: { terms_version: 0 } })
  assert.equal((await s.signIn("cem", { terms: 0 })).record.terms_version, 0)
  const group = await s.groupOf("cem")
  const attempts = {
    log: log("cem"),
    "change a log": api("PATCH", `${logs}/${mine}`, { as: "cem", body: { note: "x" } }),
    reaction: api("POST", "collections/reactions/records", { as: "cem", body: { log: mine, player: people.cem, emoji: "🔥" } }),
    name: api("PATCH", `collections/players/records/${people.cem}`, { as: "cem", body: { name: "x" } }),
    pet: api("POST", "collections/players/records", { as: "cem", body: { kind: "pet", name: "x" } }),
    "group name": api("PATCH", `collections/groups/records/${group.id}`, { as: "cem", body: { name: "x" } }),
    join: api("POST", "sicmatik/group/join", { as: "cem", body: { code: group.invite_code } }),
    poke: api("POST", "sicmatik/poke", { as: "cem", body: { to: people.ada } }),
  }
  for (const [what, attempt] of Object.entries(attempts)) {
    const r = await attempt
    assert.deepEqual([what, r.status, r.data.data.terms?.code], [what, 403, "terms_needed"])
  }
  assert.equal((await items("cem", "logs")).length, 1, "looking is fine")
  await api("POST", "sicmatik/terms", { as: "cem", body: { version: 7 } })
  assert.equal((await log("cem")).status, 403, "there is no version 7")
  assert.equal((await api("POST", "sicmatik/terms", { as: "cem", body: { version: 1 } })).status, 204)
  assert.equal((await log("cem")).status, 200)
})

test("only the reactions the app has", async () => {
  const l = (await log("ada")).data.id
  const path = "collections/reactions/records"
  const bad = await api("POST", path, { as: "bora", body: { log: l, player: people.bora, emoji: "you suck" } })
  assert.deepEqual([bad.status, bad.data.data.emoji.code], [400, "emoji_unknown"])
  const app = readFileSync(join(import.meta.dirname, "../../app/app/src/main/java/com/sicmatik/app/ui/home/LogSheet.kt"), "utf8")
  const emojis = app.match(/Reactions = listOf\((.*)\)/)[1].match(/[^", ]+/g)
  assert.equal(emojis.length, 6)
  const { id } = (await api("POST", path, { as: "bora", body: { log: l, player: people.bora, emoji: emojis[0] } })).data
  for (const emoji of emojis) assert.equal((await api("PATCH", `${path}/${id}`, { as: "bora", body: { emoji } })).status, 200, emoji)
  assert.equal((await api("PATCH", `${path}/${id}`, { as: "bora", body: { emoji: "🖕" } })).status, 400)
})

// --- blocking ---------------------------------------------------------------------

test("whoever is blocked can't poke, makes no sound, and doesn't find out", async () => {
  const block = (blocked, player = people.bora) => api("POST", "sicmatik/block", { as: "ada", body: { player, blocked } })
  assert.equal((await block(true)).status, 204)
  assert.equal((await block(true)).status, 204, "twice is fine")
  const [mine] = await items("ada", "blocks")
  assert.equal(mine.blocked, (await s.signIn("bora")).record.id)
  assert.deepEqual([await items("bora", "blocks"), await items("cem", "blocks"), await items(undefined, "blocks")], [[], [], []])

  google.sent.length = 0
  assert.deepEqual((await api("POST", "sicmatik/poke", { as: "bora", body: { to: people.ada } })).data, { result: "unreachable", wait: 0 })
  assert.equal(google.sent.length, 0)
  await log("bora", { type: "shit" })
  assert.deepEqual([received("ada")[0].data.show, received("cem")[0].data.show], ["0", "1"], "the scores still count")
  assert.equal((await api("POST", "sicmatik/poke", { as: "cem", body: { to: people.ada } })).data.result, "sent")

  assert.equal((await block(false)).status, 204)
  assert.equal((await items("ada", "blocks")).length, 0)
  assert.equal((await api("POST", "sicmatik/poke", { as: "bora", body: { to: people.ada } })).data.result, "sent")
  for (const player of [people.ada, people.jc, people.shy, "", "nobody"]) assert.equal((await block(true, player)).status, 400, player)
  assert.equal((await api("POST", "sicmatik/block", { body: { player: people.ada, blocked: true } })).status, 401)
})

// --- reporting ---------------------------------------------------------------------

const report = (as, body) => api("POST", "sicmatik/report", { as, body })

test("a report keeps what it was about, and reaches us", async () => {
  assert.match(await s.command("moderator", "nobody at all"), /nobody has that name/)
  assert.match(await s.command("moderator", "cem"), /cem now hears about reports/)
  const photo = await setPhoto("bora")
  const note = (await log("bora", { note: "something awful", place: "somewhere awful", pin: { lon: 28.97, lat: 41.03 } })).data.id
  google.sent.length = 0
  assert.equal((await report("ada", { player: people.bora, log: note, reason: "note", text: "  please look  " })).status, 204)
  assert.deepEqual([received("cem").map((m) => [m.data.event, m.data.reason, m.data.name, m.data.show]), received("bora"), received("ada")], [[["report", "note", "bora", "1"]], [], []])
  assert.equal((await report("ada", { player: people.bora, reason: "photo" })).status, 204)
  await report("ada", { player: people.bora, reason: "photo", text: "again" })

  // They change it before anyone looks.
  await api("PATCH", `${logs}/${note}`, { as: "bora", body: { note: "", place: "", pin: { lon: 0, lat: 0 } } })
  await api("PATCH", `collections/players/records/${people.bora}`, { as: "bora", body: { photo: null } })
  const saved = await items("admin", "reports")
  assert.equal(saved.length, 2, "the same thing twice is one report")
  const [first, second] = ["note", "photo"].map((reason) => saved.find((r) => r.reason === reason))
  assert.deepEqual([first.name, first.note, first.place, first.pin, first.text], ["bora", "something awful", "somewhere awful", { lon: 28.97, lat: 41.03 }, "please look"])
  assert.ok(second.photo && second.photo !== photo)
  const listed = await s.command("reports")
  assert.match(listed, /something awful/)
  assert.match(listed, /somewhere awful/)
  assert.deepEqual(listed.match(/pin: .*/g), ["pin:    41.03, 28.97"], "not for the photo")
  assert.deepEqual(readFileSync(listed.match(/photo: {2}(.*)/)[1]), PNG)
  for (const who of ["ada", "bora", undefined]) assert.equal((await api("GET", "collections/reports/records", { as: who })).status, 403)
})

test("you can only report who you play with, and for a reason", async () => {
  for (const player of [people.ada, people.shy, "", "nobody"]) assert.equal((await report("ada", { player, reason: "name" })).status, 400, player)
  assert.equal((await report("ada", { player: people.bora, reason: "ugly" })).status, 400)
  assert.equal((await report(undefined, { player: people.bora, reason: "name" })).status, 401)
  let last
  for (let i = 0; i < 25; i++) last = await api("POST", "sicmatik/report", { as: "ada", ip: "192.0.2.9", body: { player: people.bora, reason: "ugly" } })
  assert.equal(last.status, 429)
})

test("with a pet, whoever wrote the note is behind it", async () => {
  const note = (await log("bora", { player: people.jc, note: "via the dog", place: "behind the dog", pin: { lon: 29, lat: 41 } })).data.id
  await report("ada", { player: people.jc, log: note, reason: "note" })
  await report("ada", { player: people.jc, reason: "name" })
  const about = (await items("admin", "reports")).filter((r) => r.player === people.jc)
  const bora = (await s.signIn("bora")).record.id
  assert.deepEqual(about.map((r) => [r.reason, r.user]).sort(), [["name", ""], ["note", bora]])
})

const openReport = async (reason, player) => (await items("admin", "reports")).find((r) => r.reason === reason && r.player === player && !r.closed).id

test("we can leave it, or take it away", async () => {
  await s.command("reports", await openReport("note", people.bora), "ok")
  const photo = await setPhoto("bora")
  await s.command("reports", await openReport("photo", people.bora), "clear")
  assert.equal((await items("ada", "players")).find((p) => p.id === people.bora).photo, "", photo)
  const note = await openReport("note", people.jc)
  await s.command("reports", note, "clear")
  assert.ok(!(await items("ada", "logs")).some((l) => l.note === "via the dog" || l.place === "behind the dog" || l.pin.lat === 41))
  await s.command("reports", await openReport("name", people.jc), "clear")
  assert.equal((await items("ada", "players")).find((p) => p.id === people.jc).name, "")
  assert.match(await s.command("reports"), /nothing to look at/)
})

test("a closed account is out everywhere, and can't come back", async () => {
  await s.signIn("dora"); await s.joinGroup("dora", "ada")
  await setPhoto("dora")
  await log("dora", { note: "bad" })
  await log("dora", { place: "bad" })
  await log("dora", { pin: { lon: 28.5, lat: 0 } })
  await report("ada", { player: people.dora, reason: "harassment", text: "every day" })
  const seat = people.dora
  await s.command("reports", await openReport("harassment", seat), "ban")
  const left = (await items("ada", "players")).find((p) => p.id === seat)
  assert.deepEqual([left.name, left.photo, left.left_at !== ""], ["", "", true])
  assert.ok(!(await items("ada", "logs")).some((l) => l.note === "bad" || l.place === "bad" || l.pin.lon === 28.5))
  assert.notEqual((await api("POST", "collections/users/auth-refresh", { as: "dora" })).status, 200)
  assert.equal((await items("dora", "logs")).length, 0)
  const token = () => s.idToken({ sub: "google-dora" })
  const again = await api("POST", "sicmatik/signin", { body: { token: token(), name: "dora", terms: 1 } })
  assert.equal(again.data.data.token.code, "account_banned")
  // They still have the right to have their data deleted, but not to start over.
  assert.equal((await api("POST", "sicmatik/account/delete", { body: { token: token() } })).status, 204)
  assert.ok(!(await items("admin", "players")).some((p) => p.id === seat))
  assert.equal((await api("POST", "sicmatik/signin", { body: { token: token(), name: "dora", terms: 1 } })).data.data.token.code, "account_banned")
})

// --- your data, and leaving with it ---------------------------------------------------

test("you can take along everything about you, and nothing about anyone else", async () => {
  await s.signIn("eda"); await s.joinGroup("eda", "ada")
  await setPhoto("eda")
  await log("eda", { note: "mine", rating: 4, place: "my place", pin: { lon: 29, lat: 41 } })
  await log("eda", { player: people.jc, note: "for the dog" })
  await log("ada", { note: "not yours" })
  const theirs = (await log("ada")).data.id
  await api("POST", "collections/reactions/records", { as: "eda", body: { log: theirs, player: people.eda, emoji: "👑", stars: 3 } })
  await api("POST", "sicmatik/block", { as: "eda", body: { player: people.bora, blocked: true } })
  await api("POST", "sicmatik/poke", { as: "eda", body: { to: people.ada } })
  await api("POST", "sicmatik/device", { as: "eda", body: { token: "phone-eda", logs: true } })
  const inApp = await api("POST", "sicmatik/account/data", { as: "eda" })
  assert.equal(inApp.status, 200, inApp.text)
  const d = inApp.data
  assert.equal(d.account.google_account_number, "google-eda")
  assert.equal(d.profiles.length, 1)
  assert.deepEqual(Buffer.from(d.profiles[0].photo.split(",")[1], "base64"), PNG)
  assert.deepEqual(d.logs.map((l) => [l.note, l.rating, l.place, l.pin]), [["mine", 4, "my place", { lon: 29, lat: 41 }]])
  assert.equal(d.reactions[0].stars, 3)
  assert.match(d.logs[0].at, /^\d{4}-\d\d-\d\d /)
  assert.deepEqual(d.logs_for_pets.map((l) => l.note), ["for the dog"])
  assert.deepEqual([d.reactions.length, d.blocked.length, d.pokes_sent.length, d.phones.length], [1, 1, 1, 1])
  assert.ok(!/not yours|phone-eda/.test(inApp.text))

  const web = await api("POST", "sicmatik/account/data", { body: { token: s.idToken({ sub: "google-eda" }) } })
  assert.deepEqual(web.data, d)
  assert.equal((await api("POST", "sicmatik/account/data", { body: { token: s.idToken({ sub: "google-unknown" }) } })).data.data.token.code, "account_unknown")
  for (const token of ["", "x", s.idToken({ sub: "google-eda", aud: "another app" })]) {
    for (const what of ["data", "delete"]) assert.equal((await api("POST", `sicmatik/account/${what}`, { body: { token } })).status, 400)
  }
})

test("deleting an account leaves nothing behind, and the group is told", async () => {
  const user = (await s.signIn("eda")).record.id
  // Seats in two groups, with logs in both.
  const first = people.eda
  await report("eda", { player: people.bora, reason: "other" })
  await report("ada", { player: first, reason: "photo" })
  const petLog = (await items("ada", "logs")).find((l) => l.note === "for the dog")
  await s.signIn("fikret"); await s.joinGroup("eda", "fikret")
  await log("eda", { note: "second group" })
  const second = people.eda
  await api("POST", "sicmatik/device", { as: "fikret", body: { token: "phone-fikret" } })
  const [here, there] = [await s.listen("fikret"), await s.listen("ada")]
  google.sent.length = 0

  const r = await api("POST", "sicmatik/account/delete", { as: "eda" })
  assert.equal(r.status, 204, r.text)
  assert.ok(await here.until(`"action":"delete"`) && here.text.includes(second), "phones that are open hear it at once")
  assert.ok(await there.until(first))
  here.stop(); there.stop()
  assert.deepEqual([received("fikret"), received("ada")].map((all) => all.map((m) => [m.data.event, m.data.show])), [[["sync", "0"]], [["sync", "0"]]], "one message each, however many logs there were")

  for (const [table, column] of [["users", "id"], ["players", "user"], ["devices", "user"], ["blocks", "user"], ["blocks", "blocked"], ["reports", "reporter"], ["reports", "user"]]) {
    assert.equal(sql(`SELECT count(*) FROM ${table} WHERE ${column} = '${user}'`), "0", `${table}.${column}`)
  }
  for (const [table, column] of [["logs", "player"], ["logs", "by"], ["reactions", "player"], ["nudges", "player"], ["nudges", "sender"], ["reports", "player"]]) {
    assert.equal(sql(`SELECT count(*) FROM ${table} WHERE ${column} IN ('${first}', '${second}')`), "0", `${table}.${column}`)
  }
  const files = readdirSync(join(s.dir, "storage"), { recursive: true }).join("\n")
  for (const seat of [first, second]) assert.ok(!files.includes(seat), "no photo left on the disk")
  const kept = (await items("ada", "logs")).find((l) => l.id === petLog.id)
  assert.equal(kept.by, "", "what they logged for a pet belongs to the pet")
  assert.ok(kept.updated > petLog.updated, "so phones fetch it again")
  assert.equal((await api("POST", "collections/users/auth-refresh", { as: "eda" })).status, 401)

  const back = await s.signIn("eda")
  assert.equal(back.meta.isNew, true)
  assert.deepEqual(await items("eda", "logs"), [], "starting over")
})

test("the last one in a group takes everything in it along", async () => {
  await s.signIn("gül")
  const pet = (await api("POST", "collections/players/records", { as: "gül", body: { kind: "pet", name: "Cat" } })).data.id
  await log("gül", { player: pet })
  const group = await s.groupOf("gül")
  assert.equal((await api("POST", "sicmatik/account/delete", { as: "gül" })).status, 204)
  assert.equal(sql(`SELECT (SELECT count(*) FROM groups WHERE id = '${group.id}') || (SELECT count(*) FROM players WHERE id = '${pet}') || (SELECT count(*) FROM logs WHERE player = '${pet}')`), "000")
})

test("the website can show Google's button", async () => {
  assert.equal((await api("GET", "sicmatik/google")).data.client, "test-client.apps.googleusercontent.com")
  for (const page of ["invite", "privacy", "terms", "delete"]) assert.ok(existsSync(join(import.meta.dirname, `../web/${page}.html`)), page)
})
