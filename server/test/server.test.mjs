// Runs the real migrations and hooks against a throwaway PocketBase.
//   PB_BIN=/path/to/pocketbase node --test server/test/server.test.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { execFileSync, spawn } from "node:child_process"
import { mkdtempSync, rmSync } from "node:fs"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import { fileURLToPath } from "node:url"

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

  server = spawn(BIN, ["serve", `--http=127.0.0.1:${PORT}`, ...flags])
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
  rmSync(dir, { recursive: true, force: true })
})

test("without the group key you see nothing and cannot write", async () => {
  await log()
  for (const c of ["logs", "users", "players", "reactions", "week_scores"]) {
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

test("repeated wrong passwords get rate limited", async () => {
  let last
  for (let i = 0; i < 12; i++) {
    last = await api("POST", "collections/users/auth-with-password", { body: { identity: "group", password: "nope" } })
  }
  assert.equal(last.status, 429)
})
