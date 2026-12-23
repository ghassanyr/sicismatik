// A throwaway PocketBase with the real migrations and hooks, and a stand-in for Google.
import { execFile, execFileSync, spawn } from "node:child_process"
import { createSign, createVerify, generateKeyPairSync } from "node:crypto"
import { mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs"
import { createServer } from "node:http"
import { tmpdir } from "node:os"
import { dirname, join } from "node:path"
import { fileURLToPath } from "node:url"
import { promisify } from "node:util"

export const BIN = process.env.PB_BIN ?? "/opt/sicmatik/pocketbase"
export const root = join(dirname(fileURLToPath(import.meta.url)), "..")
export const HOUR = 3600_000
export const iso = (ms) => new Date(ms).toISOString()
export const newId = () => Array.from({ length: 15 }, () => "abcdefghijklmnopqrstuvwxyz0123456789"[Math.floor(Math.random() * 36)]).join("")
export const PNG = Buffer.from("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==", "base64")

const CLIENT = "test-client.apps.googleusercontent.com"
const b64 = (value) => Buffer.from(typeof value === "string" ? value : JSON.stringify(value)).toString("base64url")

/** A key with a certificate, like the ones Google signs with. */
export function signer(dir, name) {
  const [key, cert] = [join(dir, `${name}.key`), join(dir, `${name}.pem`)]
  const cert_ = execFileSync("openssl", ["req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", key, "-days", "2", "-subj", `/CN=${name}`], { stdio: ["ignore", "pipe", "ignore"], encoding: "utf8" })
  writeFileSync(cert, cert_)
  return { key: execFileSync("cat", [key], { encoding: "utf8" }), cert: cert_ }
}

/** `prepare` can fill the database first, to see what an update makes of it. */
export async function start(port, prepare) {
  const url = `http://127.0.0.1:${port}`
  const dir = mkdtempSync(join(tmpdir(), "sicmatik-test-"))
  const flags = [`--dir=${dir}`, `--hooksDir=${join(root, "pb_hooks")}`, `--migrationsDir=${join(root, "pb_migrations")}`, "--automigrate=false"]

  // Signs people in, hands out a token for push messages after checking the signature, and collects the messages.
  const push = generateKeyPairSync("rsa", { modulusLength: 2048 })
  const google = { sent: [], signIns: 0, gone: new Set(), down: false, keys: { a: signer(dir, "a") }, certsAsked: 0 }
  const googleServer = createServer((req, res) => {
    let body = ""
    req.on("data", (d) => (body += d))
    req.on("end", () => {
      const reply = (status, json) => res.writeHead(status, { "Content-Type": "application/json", "Cache-Control": "public, max-age=3600" }).end(JSON.stringify(json))
      if (req.url === "/certs") {
        google.certsAsked++
        return reply(200, Object.fromEntries(Object.entries(google.keys).map(([id, k]) => [id, k.cert])))
      }
      if (google.silent) return
      if (google.down) return reply(503, {})
      if (req.url === "/token") {
        const [header, claims, signature] = new URLSearchParams(body).get("assertion").split(".")
        const valid = createVerify("RSA-SHA256").update(`${header}.${claims}`).verify(push.publicKey, Buffer.from(signature, "base64url"))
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
  await new Promise((done) => googleServer.listen(0, "127.0.0.1", done))
  const fake = `http://127.0.0.1:${googleServer.address().port}`
  const pushDir = join(dir, "push")
  mkdirSync(pushDir)
  writeFileSync(join(pushDir, "key.pem"), push.privateKey.export({ type: "pkcs8", format: "pem" }))
  writeFileSync(join(pushDir, "config.json"), JSON.stringify({ project_id: "test", client_email: "push@test", token_uri: `${fake}/token`, fcm_url: fake }))
  const env = { ...process.env, PUSH_DIR: pushDir, GOOGLE_CLIENT_ID: CLIENT, GOOGLE_CERTS_URL: `${fake}/certs` }

  const run = (...args) => execFileSync(BIN, [...args, ...flags], { encoding: "utf8", env })
  prepare?.(dir)
  run("migrate", "up")
  run("superuser", "upsert", "admin@test.local", "admin-password-1")

  let output = ""
  const server = spawn(BIN, ["serve", `--http=127.0.0.1:${port}`, ...flags], { env })
  server.stdout.on("data", (d) => (output += d))
  server.stderr.on("data", (d) => (output += d))
  for (let i = 0; ; i++) {
    try {
      if ((await fetch(`${url}/api/health`)).ok) break
    } catch {}
    if (i > 100) throw new Error(`server did not start:\n${output}`)
    await new Promise((r) => setTimeout(r, 100))
  }

  const tokens = {}
  /** Every call comes from an address of its own, so the rate limits only matter where they are tested. */
  let calls = 0
  async function api(method, path, { as, body, ip } = {}) {
    calls++
    const slow = setTimeout(() => console.error(`still waiting after 8 seconds: ${method} ${path}`), 8000)
    const form = body instanceof FormData
    const res = await fetch(`${url}/api/${path}`, {
      method,
      headers: {
        "X-Real-IP": ip ?? `10.${(calls >> 16) & 255}.${(calls >> 8) & 255}.${calls & 255}`,
        ...(form ? {} : { "Content-Type": "application/json" }), ...(as ? { Authorization: tokens[as] } : {}),
      },
      body: form ? body : body ? JSON.stringify(body) : undefined,
    })
    const text = await res.text()
    clearTimeout(slow)
    let data = null
    try { data = JSON.parse(text) } catch {}
    return { status: res.status, data, text }
  }

  function idToken(claims = {}, { key = google.keys.a.key, header = { alg: "RS256", kid: "a", typ: "JWT" } } = {}) {
    const now = Math.floor(Date.now() / 1000)
    const input = `${b64(header)}.${b64({ iss: "https://accounts.google.com", aud: CLIENT, sub: "1", iat: now, exp: now + 3600, email: "x@example.com", ...claims })}`
    return `${input}.${createSign("RSA-SHA256").update(input).sign(key).toString("base64url")}`
  }
  const people = {}
  /** Signs someone in, and remembers their token and where they sit. */
  async function signIn(who, extra = {}) {
    const r = await api("POST", "sicmatik/signin", { body: { token: idToken({ sub: `google-${who}` }), name: who, timezone: "Europe/Istanbul", terms: 1, ...extra } })
    if (r.status !== 200) throw new Error(`sign-in failed: ${JSON.stringify(r.data)}`)
    tokens[who] = r.data.token
    people[who] = r.data.record.player
    return r.data
  }
  const groupOf = async (who) => (await api("GET", "collections/groups/records", { as: who })).data.items[0]
  async function joinGroup(who, host) {
    const r = await api("POST", "sicmatik/group/join", { as: who, body: { code: (await groupOf(host)).invite_code } })
    if (r.status === 200) people[who] = r.data.player
    return r
  }

  /** Listens to the live connection. */
  async function listen(as, subscriptions = ["logs/*", "reactions/*", "players/*", "groups/*", "users/*"]) {
    const ctrl = new AbortController()
    const res = await fetch(`${url}/api/realtime`, { headers: { Accept: "text/event-stream" }, signal: ctrl.signal })
    const reader = res.body.pipeThrough(new TextDecoderStream()).getReader()
    const live = { text: "", stop: () => ctrl.abort() }
    ;(async () => { try { for (;;) { const r = await reader.read(); if (r.done) break; live.text += r.value } } catch {} })()
    live.until = async (needle, ms = 3000) => {
      for (let t = 0; t < ms; t += 20) { if (live.text.includes(needle)) return true; await new Promise((r) => setTimeout(r, 20)) }
      return false
    }
    await live.until("clientId")
    const clientId = JSON.parse(live.text.match(/data:(.*)/)[1]).clientId
    live.status = (await api("POST", "realtime", { as, body: { clientId, subscriptions } })).status
    return live
  }

  const admin = await api("POST", "collections/_superusers/auth-with-password", { body: { identity: "admin@test.local", password: "admin-password-1" } })
  tokens.admin = admin.data.token

  return {
    url, dir, google, tokens, people, api, idToken, signIn, groupOf, joinGroup, listen, run,
    /** Runs a command next to the running server, as if it were another moment. */
    at: (command, time) => promisify(execFile)(BIN, [command, time, ...flags], { env }),
    /** Any other command. Doesn't hold up the stand-in for Google, which `run` does. */
    command: async (...args) => (await promisify(execFile)(BIN, [...args, ...flags], { env })).stdout,
    output: () => output,
    stop() {
      server.kill()
      googleServer.closeAllConnections()
      googleServer.close()
      rmSync(dir, { recursive: true, force: true })
    },
  }
}
