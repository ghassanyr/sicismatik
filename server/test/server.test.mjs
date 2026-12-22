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
const tokens = {}
const ids = {}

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
const log = (as, extra = {}) =>
  api("POST", logs, { as, body: { user: ids[as], type: "piss", at: iso(Date.now()), ...extra } })

before(async () => {
  const run = (...args) => execFileSync(BIN, [...args, ...flags], { encoding: "utf8" })
  run("migrate", "up")
  run("superuser", "upsert", "admin@test.local", "admin-password-1")
  run("player", "ali", "password-ali", "Ali", "🦍", "#7A4A21")
  run("player", "veli", "password-veli", "Veli", "🐸", "#3E8E5A")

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

  for (const name of ["ali", "veli"]) {
    const r = await api("POST", "collections/users/auth-with-password", {
      body: { identity: name, password: `password-${name}` },
    })
    assert.equal(r.status, 200, JSON.stringify(r.data))
    tokens[name] = r.data.token
    ids[name] = r.data.record.id
  }
  const su = await api("POST", "collections/_superusers/auth-with-password", {
    body: { identity: "admin@test.local", password: "admin-password-1" },
  })
  tokens.admin = su.data.token
})

after(() => {
  server?.kill()
  rmSync(dir, { recursive: true, force: true })
})

test("signed-out visitors see nothing and cannot sign up", async () => {
  await log("ali")
  for (const c of ["logs", "users", "reactions", "week_scores", "devices"]) {
    const r = await api("GET", `collections/${c}/records`)
    assert.equal(r.data.items?.length ?? 0, 0, c)
  }
  const signup = await api("POST", "collections/users/records", {
    body: { username: "eve", name: "Eve", password: "password-eve", passwordConfirm: "password-eve" },
  })
  assert.equal(signup.status, 403)
  const anon = await api("POST", logs, { body: { user: ids.ali, type: "shit", at: iso(Date.now()) } })
  assert.equal(anon.status, 400)
})

test("friends see each other's logs and profiles", async () => {
  const made = await log("ali", { type: "shit" })
  assert.equal(made.status, 200, JSON.stringify(made.data))
  assert.equal((await api("GET", `${logs}/${made.data.id}`, { as: "veli" })).status, 200)
  const users = await api("GET", "collections/users/records", { as: "veli" })
  assert.deepEqual(users.data.items.map((u) => u.username).sort(), ["ali", "veli"])
  assert.equal(users.data.items.find((u) => u.username === "ali").emoji, "🦍")
})

test("you cannot log as, edit or take over someone else", async () => {
  assert.equal((await log("ali", { user: ids.veli })).status, 400)
  const mine = await log("ali")
  const path = `${logs}/${mine.data.id}`
  assert.equal((await api("PATCH", path, { as: "veli", body: { deleted: true } })).status, 404)
  assert.equal((await api("PATCH", path, { as: "ali", body: { user: ids.veli } })).status, 404)
  assert.equal((await api("DELETE", path, { as: "ali" })).status, 403)
  assert.equal((await api("PATCH", path, { as: "ali", body: { note: "efsane" } })).status, 200)
})

test("times: no future, nothing older than 48 hours", async () => {
  const future = await log("ali", { at: iso(Date.now() + HOUR) })
  assert.equal(future.status, 400)
  assert.equal(future.data.data.at.code, "at_future")
  const old = await log("ali", { at: iso(Date.now() - 49 * HOUR) })
  assert.equal(old.status, 400)
  assert.equal(old.data.data.at.code, "at_too_old")
  const ok = await log("ali", { at: iso(Date.now() - 47 * HOUR) })
  assert.equal(ok.status, 200)
  const moved = await api("PATCH", `${logs}/${ok.data.id}`, { as: "ali", body: { at: iso(Date.now() + HOUR) } })
  assert.equal(moved.status, 400)
})

test("an old log can still be deleted or get a note", async () => {
  const old = await api("POST", logs, {
    as: "admin",
    body: { user: ids.ali, type: "shit", at: "2026-03-04 10:00:00.000Z" },
  })
  assert.equal(old.status, 200, JSON.stringify(old.data))
  const r = await api("PATCH", `${logs}/${old.data.id}`, { as: "ali", body: { note: "hatıra", deleted: true } })
  assert.equal(r.status, 200, JSON.stringify(r.data))
})

test("details are optional but validated", async () => {
  const full = await log("ali", { rating: 5, size: "legendary", duration: 600, note: "x" })
  assert.equal(full.status, 200, JSON.stringify(full.data))
  assert.equal((await log("ali", { rating: 6 })).status, 400)
  assert.equal((await log("ali", { size: "colossal" })).status, 400)
  assert.equal((await log("ali", { note: "x".repeat(141) })).status, 400)
  assert.equal((await log("ali", { rating: 0, size: "", duration: 0, note: "" })).status, 200)
})

test("retrying the same log ID does not create a duplicate", async () => {
  const id = newId()
  assert.equal((await log("ali", { id })).status, 200)
  const again = await log("ali", { id })
  assert.equal(again.status, 400)
  assert.equal(again.data.data.id.code, "validation_not_unique")
  const found = await api("GET", `${logs}?filter=${encodeURIComponent(`id="${id}"`)}`, { as: "ali" })
  assert.equal(found.data.totalItems, 1)
})

test("one reaction per person per log", async () => {
  const l = await log("ali")
  const body = { log: l.data.id, user: ids.veli, emoji: "👏" }
  const path = "collections/reactions/records"
  const first = await api("POST", path, { as: "veli", body })
  assert.equal(first.status, 200, JSON.stringify(first.data))
  assert.equal((await api("POST", path, { as: "veli", body })).status, 400)
  assert.equal((await api("PATCH", `${path}/${first.data.id}`, { as: "veli", body: { emoji: "🔥" } })).status, 200)
  assert.equal((await api("PATCH", `${path}/${first.data.id}`, { as: "ali", body: { emoji: "🔥" } })).status, 404)
})

test("push tokens are private", async () => {
  const path = "collections/devices/records"
  assert.equal((await api("POST", path, { as: "ali", body: { user: ids.ali, token: "t1" } })).status, 200)
  assert.equal((await api("GET", path, { as: "veli" })).data.totalItems, 0)
  assert.equal((await api("GET", path, { as: "ali" })).data.totalItems, 1)
})

test("weekly scores split at Monday 00:00 Istanbul and ignore deleted logs", async () => {
  const add = (at, type, extra = {}) =>
    api("POST", logs, { as: "admin", body: { user: ids.veli, type, at, ...extra } })
  // Monday 2026-06-08 00:00 in Istanbul is Sunday 21:00 UTC.
  await add("2026-06-01 09:00:00.000Z", "piss")
  await add("2026-06-07 20:59:59.999Z", "shit")
  await add("2026-06-07 21:00:00.000Z", "shit")
  await add("2026-06-14 20:59:59.000Z", "piss")
  await add("2026-06-10 12:00:00.000Z", "shit", { deleted: true })
  const r = await api("GET", `collections/week_scores/records?sort=week&filter=${encodeURIComponent(`user="${ids.veli}" && week>="2026-06-01" && week<="2026-06-30"`)}`, { as: "ali" })
  assert.equal(r.status, 200, JSON.stringify(r.data))
  assert.deepEqual(
    r.data.items.map(({ week, shits, pisses, points }) => ({ week, shits, pisses, points })),
    [
      { week: "2026-06-01", shits: 1, pisses: 1, points: 4 },
      { week: "2026-06-08", shits: 1, pisses: 1, points: 4 },
    ],
  )
})

test("a friend's log arrives over the live connection", async () => {
  const ctrl = new AbortController()
  const res = await fetch(`${URL_}/api/realtime`, { headers: { Accept: "text/event-stream" }, signal: ctrl.signal })
  const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
  let buf = ""
  const until = async (needle) => {
    while (!buf.includes(needle)) buf += (await reader.read()).value ?? ""
    return buf
  }
  const clientId = JSON.parse((await until("\n\n")).match(/data:(.*)/)[1]).clientId
  const sub = await api("POST", "realtime", { as: "ali", body: { clientId, subscriptions: ["logs/*"] } })
  assert.equal(sub.status, 204)
  const id = newId()
  await log("veli", { id, type: "shit" })
  assert.match(await until(id), /"action":"create"/)
  ctrl.abort()
})

test("repeated wrong passwords get rate limited", async () => {
  let last
  for (let i = 0; i < 12; i++) {
    last = await api("POST", "collections/users/auth-with-password", { body: { identity: "ali", password: "nope" } })
  }
  assert.equal(last.status, 429)
})
