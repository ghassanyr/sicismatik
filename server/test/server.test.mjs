// Runs the real migrations and hooks against a throwaway PocketBase.
//   PB_BIN=/path/to/pocketbase node --test server/test/server.test.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { execFile, execFileSync, spawn } from "node:child_process"
import { createVerify, generateKeyPairSync } from "node:crypto"
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs"
import { createServer } from "node:http"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import { fileURLToPath } from "node:url"
import { promisify } from "node:util"

const BIN = process.env.PB_BIN ?? "/opt/sicmatik/pocketbase"
const PORT = process.env.PB_PORT ?? "18091"
const URL_ = `http://127.0.0.1:${PORT}`
const root = join(dirname(fileURLToPath(import.meta.url)), "..")
const dir = mkdtempSync(join(tmpdir(), "sicmatik-test-"))
const flags = [
  `--dir=${dir}`,
  `--hooksDir=${join(root, "pb_hooks")}`,
  `--migrationsDir=${join(root, "pb_migrations")}`,
  "--automigrate=false",
]

// Stands in for Google: checks the signature, hands out a token, collects the messages.
const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 })
const google = { sent: [], signIns: 0, gone: new Set(), down: false }
const googleServer = createServer((req, res) => {
  let body = ""
  req.on("data", (d) => (body += d))
  req.on("end", () => {
    const reply = (status, json) => res.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(json))
    if (google.silent) return
    if (google.down) return reply(503, {})
    if (req.url === "/token") {
      const [header, claims, signature] = new URLSearchParams(body).get("assertion").split(".")
      const valid = createVerify("RSA-SHA256").update(`${header}.${claims}`)
        .verify(publicKey, Buffer.from(signature, "base64url"))
      const { iss, scope, exp, iat } = JSON.parse(Buffer.from(claims, "base64url"))
      if (!valid || iss !== "push@test" || !scope.endsWith("firebase.messaging") || exp - iat !== 3600) return reply(401, {})
      google.signIns++
      return reply(200, { access_token: "good-token", expires_in: 3600 })
    }
    if (req.headers.authorization !== "Bearer good-token" || req.url !== "/v1/projects/test/messages:send") return reply(401, {})
    const { message } = JSON.parse(body)
    if (google.gone.has(message.token)) return reply(404, {})
    google.sent.push(message)
    reply(200, {})
  })
})

let server
let output = ""
const KEY = "test-group-key"
const tokens = {}
let players = []

const HOUR = 3600_000
const iso = (ms) => new Date(ms).toISOString()
const newId = () => Array.from({ length: 15 }, () => "abcdefghijklmnopqrstuvwxyz0123456789"[Math.floor(Math.random() * 36)]).join("")

async function api(method, path, { as, body } = {}) {
  const res = await fetch(`${URL_}/api/${path}`, {
    method,
    headers: { "Content-Type": "application/json", ...(as ? { Authorization: tokens[as] } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  })
  const text = await res.text()
  return { status: res.status, data: text ? JSON.parse(text) : null }
}
const logs = "collections/logs/records"
const log = (extra = {}) =>
  api("POST", logs, { as: "app", body: { player: players[0].id, by: players[0].id, type: "piss", at: iso(Date.now()), ...extra } })

before(async () => {
  const run = (...args) => execFileSync(BIN, [...args, ...flags], { encoding: "utf8" })
  run("migrate", "up")
  run("superuser", "upsert", "admin@test.local", "admin-password-1")
  run("group-key", "old-key-123")
  run("group-key", KEY)

  await new Promise((done) => googleServer.listen(0, "127.0.0.1", done))
  const fake = `http://127.0.0.1:${googleServer.address().port}`
  const pushDir = join(dir, "push")
  mkdirSync(pushDir)
  writeFileSync(join(pushDir, "key.pem"), privateKey.export({ type: "pkcs8", format: "pem" }))
  writeFileSync(join(pushDir, "config.json"), JSON.stringify({
    project_id: "test", client_email: "push@test", token_uri: `${fake}/token`, fcm_url: fake,
  }))

  server = spawn(BIN, ["serve", `--http=127.0.0.1:${PORT}`, ...flags], { env: { ...process.env, PUSH_DIR: pushDir } })
  server.stdout.on("data", (d) => (output += d))
  server.stderr.on("data", (d) => (output += d))
  for (let i = 0; ; i++) {
    try {
      if ((await fetch(`${URL_}/api/health`)).ok) break
    } catch {}
    if (i > 100) throw new Error(`server did not start:\n${output}`)
    await new Promise((r) => setTimeout(r, 100))
  }

  const group = await api("POST", "collections/users/auth-with-password", { body: { identity: "group", password: KEY } })
  assert.equal(group.status, 200, JSON.stringify(group.data))
  tokens.app = group.data.token
  players = (await api("GET", "collections/players/records?sort=position", { as: "app" })).data.items
  const su = await api("POST", "collections/_superusers/auth-with-password", {
    body: { identity: "admin@test.local", password: "admin-password-1" },
  })
  tokens.admin = su.data.token
})

after(() => {
  server?.kill()
  googleServer.closeAllConnections()
  googleServer.close()
  rmSync(dir, { recursive: true, force: true })
})

test("without the group key you see nothing and cannot write", async () => {
  await log()
  for (const c of ["logs", "users", "players", "reactions", "week_scores", "devices"]) {
    const r = await api("GET", `collections/${c}/records`)
    assert.equal(r.data.items?.length ?? 0, 0, c)
  }
  const anon = await api("POST", logs, { body: { player: players[0].id, type: "shit", at: iso(Date.now()) } })
  assert.equal(anon.status, 400)
  const rename = await api("PATCH", `collections/players/records/${players[0].id}`, { body: { name: "Eve" } })
  assert.equal(rename.status, 404)
  const signup = await api("POST", "collections/users/records", { body: { username: "eve", password: KEY, passwordConfirm: KEY } })
  assert.equal(signup.status, 403)
})

test("the app cannot change the shared key and lock the others out", async () => {
  const me = JSON.parse(atob(tokens.app.split(".")[1])).id
  const r = await api("PATCH", `collections/users/records/${me}`, {
    as: "app", body: { oldPassword: KEY, password: "hijacked-key", passwordConfirm: "hijacked-key" },
  })
  assert.equal(r.status, 403)
})

test("three free spots and Jc the dog", () => {
  assert.deepEqual(players.map((p) => [p.name, p.kind]), [["", "human"], ["", "human"], ["", "human"], ["Jc", "dog"]])
})

test("anyone can change a name and photo, but not add, remove or turn players into dogs", async () => {
  const path = `collections/players/records/${players[1].id}`
  assert.equal((await api("PATCH", path, { as: "app", body: { name: "Işıl Ğöçü" } })).data.name, "Işıl Ğöçü")

  const png = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64")
  const form = new FormData()
  form.set("photo", new Blob([png], { type: "image/png" }), "me.png")
  const up = await fetch(`${URL_}/api/${path}`, { method: "PATCH", headers: { Authorization: tokens.app }, body: form })
  const saved = await up.json()
  assert.equal(up.status, 200, JSON.stringify(saved))
  const file = await fetch(`${URL_}/api/files/players/${players[1].id}/${saved.photo}`)
  assert.equal(file.status, 200)
  assert.equal(saved.name, "Işıl Ğöçü")

  const text = new FormData()
  text.set("photo", new Blob(["not an image"], { type: "image/png" }), "x.png")
  assert.equal((await fetch(`${URL_}/api/${path}`, { method: "PATCH", headers: { Authorization: tokens.app }, body: text })).status, 400)

  assert.equal((await api("PATCH", path, { as: "app", body: { kind: "dog" } })).status, 404)
  assert.equal((await api("DELETE", path, { as: "app" })).status, 403)
  assert.equal((await api("POST", "collections/players/records", { as: "app", body: { name: "x", kind: "human" } })).status, 403)
})

test("a friend can log for the dog", async () => {
  const r = await log({ player: players[3].id, by: players[0].id, type: "shit" })
  assert.equal(r.status, 200, JSON.stringify(r.data))
  assert.equal(r.data.player, players[3].id)
  assert.equal(r.data.by, players[0].id)
})

test("times: no future, nothing older than 48 hours", async () => {
  const future = await log({ at: iso(Date.now() + HOUR) })
  assert.equal(future.status, 400)
  assert.equal(future.data.data.at.code, "at_future")
  const old = await log({ at: iso(Date.now() - 49 * HOUR) })
  assert.equal(old.status, 400)
  assert.equal(old.data.data.at.code, "at_too_old")
  const ok = await log({ at: iso(Date.now() - 47 * HOUR) })
  assert.equal(ok.status, 200)
  const moved = await api("PATCH", `${logs}/${ok.data.id}`, { as: "app", body: { at: iso(Date.now() + HOUR) } })
  assert.equal(moved.status, 400)
})

test("an old log can still be deleted or get a note", async () => {
  const old = await api("POST", logs, {
    as: "admin",
    body: { player: players[0].id, type: "shit", at: "2026-03-04 10:00:00.000Z" },
  })
  assert.equal(old.status, 200, JSON.stringify(old.data))
  const r = await api("PATCH", `${logs}/${old.data.id}`, { as: "app", body: { note: "hatıra", deleted: true } })
  assert.equal(r.status, 200, JSON.stringify(r.data))
})

test("details are optional but validated", async () => {
  const full = await log({ rating: 5, size: "legendary", duration: 600, note: "x" })
  assert.equal(full.status, 200, JSON.stringify(full.data))
  assert.equal((await log({ rating: 6 })).status, 400)
  assert.equal((await log({ size: "colossal" })).status, 400)
  assert.equal((await log({ note: "x".repeat(141) })).status, 400)
  assert.equal((await log({ rating: 0, size: "", duration: 0, note: "" })).status, 200)
})

test("retrying the same log ID does not create a duplicate", async () => {
  const id = newId()
  assert.equal((await log({ id })).status, 200)
  const again = await log({ id })
  assert.equal(again.status, 400)
  assert.equal(again.data.data.id.code, "validation_not_unique")
  const found = await api("GET", `${logs}?filter=${encodeURIComponent(`id="${id}"`)}`, { as: "app" })
  assert.equal(found.data.totalItems, 1)
})

test("one reaction per player per log", async () => {
  const l = await log()
  const body = { log: l.data.id, player: players[1].id, emoji: "👏" }
  const path = "collections/reactions/records"
  const first = await api("POST", path, { as: "app", body })
  assert.equal(first.status, 200, JSON.stringify(first.data))
  assert.equal((await api("POST", path, { as: "app", body })).status, 400)
  assert.equal((await api("PATCH", `${path}/${first.data.id}`, { as: "app", body: { emoji: "🔥" } })).status, 200)
})

test("weekly scores split at Monday 00:00 Istanbul and ignore deleted logs", async () => {
  const add = (at, type, extra = {}) =>
    api("POST", logs, { as: "admin", body: { player: players[2].id, type, at, ...extra } })
  // Monday 2026-06-08 00:00 in Istanbul is Sunday 21:00 UTC.
  await add("2026-06-01 09:00:00.000Z", "piss")
  await add("2026-06-07 20:59:59.999Z", "shit")
  await add("2026-06-07 21:00:00.000Z", "shit")
  await add("2026-06-14 20:59:59.000Z", "piss")
  await add("2026-06-10 12:00:00.000Z", "shit", { deleted: true })
  const r = await api("GET", `collections/week_scores/records?sort=week&filter=${encodeURIComponent(`player="${players[2].id}" && week>="2026-06-01" && week<="2026-06-30"`)}`, { as: "app" })
  assert.equal(r.status, 200, JSON.stringify(r.data))
  assert.deepEqual(
    r.data.items.map(({ week, shits, pisses, points }) => ({ week, shits, pisses, points })),
    [
      { week: "2026-06-01", shits: 1, pisses: 1, points: 4 },
      { week: "2026-06-08", shits: 1, pisses: 1, points: 4 },
    ],
  )
})

test("a new log arrives over the live connection", async () => {
  const ctrl = new AbortController()
  const res = await fetch(`${URL_}/api/realtime`, { headers: { Accept: "text/event-stream" }, signal: ctrl.signal })
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buf = ""
  const until = async (needle) => {
    while (!buf.includes(needle)) buf += (await reader.read()).value ?? ""
    return buf
  }
  const clientId = JSON.parse((await until("\n\n")).match(/data:(.*)/)[1]).clientId
  const sub = await api("POST", "realtime", { as: "app", body: { clientId, subscriptions: ["logs/*"] } })
  assert.equal(sub.status, 204)
  const id = newId()
  await log({ id, type: "shit" })
  assert.match(await until(id), /"action":"create"/)
  ctrl.abort()
})

// --- push ------------------------------------------------------------------

const register = (token, player, wants = { logs: true, overtakes: true, results: true }) =>
  api("POST", "sicmatik/device", { as: "app", body: { token, player: players[player].id, ...wants } })
const received = (token) => google.sent.filter((m) => m.token === token)

test("phones register, and nobody can read the tokens", async () => {
  assert.equal((await register("phone-0", 0)).status, 204)
  assert.equal((await register("phone-1", 0)).status, 204)
  assert.equal((await register("phone-1", 1)).status, 204, "the same phone can change hands")
  assert.equal((await register("phone-2", 2, { logs: false, overtakes: false, results: false })).status, 204)
  assert.equal((await register("", 0)).status, 400)
  assert.equal((await api("POST", "sicmatik/device", { body: { token: "x", player: players[0].id } })).status, 401)
  assert.equal((await api("GET", "collections/devices/records", { as: "app" })).status, 403)
  const all = await api("GET", "collections/devices/records", { as: "admin" })
  assert.equal(all.data.totalItems, 3)
})

test("friends hear about a log, the one who logged does not", async () => {
  await api("PATCH", `collections/players/records/${players[0].id}`, { as: "app", body: { name: "Şükrü" } })
  google.sent.length = 0
  const r = await log({ type: "shit" })
  assert.equal(r.status, 200)
  assert.equal(received("phone-0").length, 0)
  const [m] = received("phone-1")
  assert.deepEqual([m.data.event, m.data.name, m.data.type, m.data.log, m.data.show], ["log", "Şükrü", "shit", r.data.id, "1"])
  assert.equal(m.android.priority, "HIGH")
  assert.ok(Math.abs(Number(m.data.at) - Date.now()) < 5000)
  const [muted] = received("phone-2")
  assert.deepEqual([muted.data.show, muted.android.priority], ["0", "NORMAL"], "muted phones only refresh")
})

test("logging for the dog reaches everyone except whoever logged it", async () => {
  google.sent.length = 0
  await log({ player: players[3].id, by: players[1].id })
  assert.equal(received("phone-0")[0].data.name, "Jc")
  assert.equal(received("phone-1").length, 0)
})

test("you hear when someone passes you, once", async () => {
  // Clear this week so the numbers are known.
  const all = await api("GET", `${logs}?perPage=500`, { as: "admin" })
  for (const l of all.data.items) await api("DELETE", `${logs}/${l.id}`, { as: "admin" })
  const by = (i, type) => log({ player: players[i].id, by: players[i].id, type })
  await by(1, "shit") // 1 has 3
  await by(0, "piss") // 0 has 1
  google.sent.length = 0
  await by(0, "piss") // 2
  await by(0, "piss") // 3, level is not passed
  assert.deepEqual(received("phone-1").map((m) => m.data.overtaken), ["0", "0"])
  await by(0, "piss") // 4, passed
  await by(0, "piss") // 5, still ahead
  assert.deepEqual(received("phone-1").map((m) => m.data.overtaken), ["0", "0", "1", "0"])
})

test("taking a log back removes the notification, and old logs arrive quietly", async () => {
  google.sent.length = 0
  const late = await log({ at: iso(Date.now() - 5 * HOUR) })
  assert.equal(received("phone-1")[0].data.show, "0")
  await api("PATCH", `${logs}/${late.data.id}`, { as: "app", body: { deleted: true } })
  assert.deepEqual([received("phone-1")[1].data.event, received("phone-1")[1].data.log], ["gone", late.data.id])
})

test("Google is asked for a token once, and a phone without the app is forgotten", async () => {
  assert.equal(google.signIns, 1)
  await register("phone-removed", 2)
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
  const start = Date.now()
  assert.equal((await log()).status, 200)
  assert.ok(Date.now() - start < 6000, "gives up for all phones together, not one by one")
  google.silent = false
})

test("Monday's results name last week's winners", async () => {
  const lastWeek = iso(Date.now() - 7 * 24 * HOUR)
  const add = (i, type) => api("POST", logs, { as: "admin", body: { player: players[i].id, by: players[i].id, type, at: lastWeek } })
  await add(0, "shit"); await add(3, "piss"); await add(3, "piss"); await add(3, "piss")
  google.sent.length = 0
  assert.equal((await api("POST", "crons/week_results", { as: "admin" })).status, 204)
  for (let i = 0; i < 40 && google.sent.length < 3; i++) await new Promise((r) => setTimeout(r, 50))
  const { event, winner, points, shit, piss, show } = received("phone-0")[0].data
  assert.deepEqual({ event, winner, points, shit, piss, show }, { event: "results", winner: "Şükrü & Jc", points: "3", shit: "Şükrü", piss: "Jc", show: "1" })
  assert.equal(received("phone-2")[0].data.show, "0")
})

// --- reminders ---------------------------------------------------------------

const ALL = { logs: true, overtakes: true, results: true, reminders: true, dog: true, pokes: true }
/** Runs the quarter-hourly check as if it were another moment. */
const remindAt = (time) =>
  promisify(execFile)(BIN, ["remind", time, ...flags], { env: { ...process.env, PUSH_DIR: join(dir, "push") } })

test("the smart reminder reaches only its player, and only once a day", async () => {
  await register("phone-0", 0, ALL)
  await register("phone-1", 1, { ...ALL, reminders: false })
  // Sunday 2027-03-07 in Istanbul. Player 1 has 4 points, player 0 has 3.
  const add = (i, type, at) => api("POST", logs, { as: "admin", body: { player: players[i].id, by: players[i].id, type, at } })
  await add(0, "shit", "2027-03-06 09:00:00.000Z")
  await add(1, "shit", "2027-03-06 09:00:00.000Z")
  await add(1, "piss", "2027-03-06 10:00:00.000Z")
  google.sent.length = 0
  await remindAt("2027-03-07T16:45:00Z")
  assert.equal(google.sent.length, 0, "19:45 is too early")
  await remindAt("2027-03-07T17:00:00Z")
  assert.equal(received("phone-1").length, 0, "switched off")
  const [m] = received("phone-0")
  assert.deepEqual(
    [m.data.event, m.data.kind, m.data.gap, m.data.shits, m.data.rival, m.data.show],
    ["reminder", "chase", "1", "1", "Işıl Ğöçü", "1"],
  )
  assert.deepEqual([m.android.priority, m.android.ttl], ["HIGH", "7200s"])
  await remindAt("2027-03-07T17:15:00Z")
  assert.equal(google.sent.length, 1)
})

test("the dog's walk goes to whoever asked for it", async () => {
  await api("POST", logs, { as: "admin", body: { player: players[3].id, by: players[0].id, type: "piss", at: "2027-03-08 05:00:00.000Z" } })
  await register("phone-2", 2, { ...ALL, dog: false, reminders: false, pokes: false })
  google.sent.length = 0
  await remindAt("2027-03-08T13:15:00Z")
  await remindAt("2027-03-08T13:30:00Z")
  const walks = google.sent.filter((m) => m.data.event === "dog")
  assert.deepEqual(walks.map((m) => m.token).sort(), ["phone-0", "phone-1"])
  assert.deepEqual([walks[0].data.name, walks[0].data.type, Number(walks[0].data.at)], ["Jc", "piss", Date.parse("2027-03-08T05:00:00Z")])
})

test("the server checks by itself every quarter of an hour", async () => {
  const crons = await api("GET", "crons", { as: "admin" })
  assert.equal(crons.data.find((c) => c.id === "reminders").expression, "*/15 * * * *")
  assert.equal((await api("POST", "crons/reminders", { as: "admin" })).status, 204)
})

test("poke a friend, then wait three hours", async () => {
  const poke = (from, to, as = "app") => api("POST", "sicmatik/poke", { as, body: { from: players[from].id, to: players[to].id } })
  google.sent.length = 0
  assert.equal((await poke(0, 1)).data.result, "sent")
  assert.equal(google.sent.length, 1)
  assert.deepEqual([google.sent[0].token, google.sent[0].data.event, google.sent[0].data.name], ["phone-1", "poke", "Şükrü"])
  const again = (await poke(0, 1)).data
  assert.equal(again.result, "soon")
  assert.ok(again.wait > 3 * 3600 - 60 && again.wait <= 3 * 3600)
  assert.equal((await poke(1, 0)).data.result, "sent", "poking back is allowed")
  assert.equal((await poke(0, 2)).data.result, "unreachable", "pokes are off there")
  assert.equal((await poke(0, 2)).data.result, "unreachable", "and that didn't use it up")
  assert.equal((await poke(0, 3)).status, 400, "not the dog")
  assert.equal((await poke(0, 0)).status, 400)
  assert.equal((await poke(0, 1, null)).status, 401)
  assert.equal((await api("GET", "collections/nudges/records", { as: "app" })).status, 403)
})

test("repeated wrong passwords get rate limited", async () => {
  let last
  for (let i = 0; i < 12; i++) {
    last = await api("POST", "collections/users/auth-with-password", { body: { identity: "group", password: "nope" } })
  }
  assert.equal(last.status, 429)
})
