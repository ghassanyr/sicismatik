// Accounts and groups: who gets in, and above all who doesn't.
//   PB_BIN=/path/to/pocketbase node --test server/test/*.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { createHmac } from "node:crypto"
import { HOUR, PNG, iso, newId, signer, start } from "./harness.mjs"

let s, api, people
before(async () => {
  s = await start(process.env.PB_PORT ?? "18092")
  ;({ api, people } = s)
})
after(() => s?.stop())

const logs = "collections/logs/records"
const log = (who, extra = {}) => api("POST", logs, { as: who, body: { player: people[who], by: people[who], type: "piss", at: iso(Date.now()), ...extra } })
const items = async (who, collection) => (await api("GET", `collections/${collection}/records?perPage=500`, { as: who })).data.items ?? []
const code = (r) => r.data?.data?.group?.code
const pet = (who, name, extra = {}) => api("POST", "collections/players/records", { as: who, body: { kind: "pet", name, ...extra } })

// --- signing in ----------------------------------------------------------------

test("the first sign-in makes an account, alone in its own group, and the next one finds it again", async () => {
  const first = await s.signIn("ada", { timezone: "America/New_York", terms: 1 })
  assert.equal(first.meta.isNew, true)
  assert.equal((await s.groupOf("ada")).timezone, "America/New_York")
  assert.deepEqual((await items("ada", "players")).map((p) => [p.name, p.kind]), [["ada", "human"]])
  const again = await s.signIn("ada", { name: "someone else" })
  assert.equal(again.record.id, first.record.id)
  assert.equal(again.meta.isNew, false)
  assert.equal((await items("ada", "players"))[0].name, "ada")
  assert.equal((await s.signIn("nowhere", { timezone: "Mars/Olympus" })).meta.isNew, true)
  assert.equal((await s.groupOf("nowhere")).timezone, "Europe/Istanbul")
})

test("Google's number and email address never come out", async () => {
  const { record } = await s.signIn("ada")
  assert.ok(!JSON.stringify(record).includes("google-ada"))
  const stored = (await api("GET", `collections/users/records/${record.id}`, { as: "admin" })).data
  assert.equal(stored.google_sub, "google-ada")
  assert.ok(!JSON.stringify(stored).includes("example.com"), "the address in the token isn't kept")
  assert.equal((await api("GET", `collections/users/records?filter=${encodeURIComponent('google_sub != ""')}`, { as: "ada" })).status, 400)
})

test("tokens that aren't from Google, for this app, or from now are refused", async () => {
  const now = Math.floor(Date.now() / 1000)
  const good = s.idToken({ sub: "google-ada" })
  const [header, claims, signature] = good.split(".")
  const other = Buffer.from(JSON.stringify({ ...JSON.parse(Buffer.from(claims, "base64url")), sub: "google-victim" })).toString("base64url")
  const none = Buffer.from('{"alg":"none"}').toString("base64url")
  const hs = Buffer.from('{"alg":"HS256"}').toString("base64url")
  const bad = {
    "another key": s.idToken({}, { key: signer(s.dir, "evil").key }),
    "changed person": `${header}.${other}.${signature}`,
    "no signature": `${none}.${claims}.`,
    "alg none": `${none}.${claims}.${signature}`,
    "certificate used as a password": `${hs}.${claims}.${createHmac("sha256", s.google.keys.a.cert).update(`${hs}.${claims}`).digest("base64url")}`,
    "another app": s.idToken({ aud: "other.apps.googleusercontent.com" }),
    "several apps": s.idToken({ aud: ["other"] }),
    "another issuer": s.idToken({ iss: "https://evil.example" }),
    expired: s.idToken({ exp: now - 60 }),
    "never expires": s.idToken({ exp: undefined }),
    nobody: s.idToken({ sub: "" }),
    empty: "",
    junk: "a.b.c",
    huge: `${good}${"x".repeat(9000)}`,
    shell: "$(touch /tmp/x).`id`.;ls",
  }
  const accounts = (await api("GET", "collections/users/records", { as: "admin" })).data.totalItems
  for (const [what, token] of Object.entries(bad)) {
    const r = await api("POST", "sicmatik/signin", { body: { token, name: "eve" } })
    assert.equal(r.status, 400, `${what}: ${r.text}`)
    assert.equal(r.data.data.token.code, "token_invalid", what)
  }
  assert.equal((await api("GET", "collections/users/records", { as: "admin" })).data.totalItems, accounts)
})

test("other ways in are closed", async () => {
  assert.notEqual((await api("POST", "collections/users/auth-with-password", { body: { identity: "group", password: "x" } })).status, 200)
  const signup = await api("POST", "collections/users/records", { body: { google_sub: "google-ada2", password: "12345678", passwordConfirm: "12345678" } })
  assert.equal(signup.status, 403)
  const methods = (await api("GET", "collections/users/auth-methods")).data
  assert.deepEqual([methods.password.enabled, methods.oauth2.enabled, methods.otp.enabled, methods.mfa.enabled], [false, false, false, false])
  const me = (await s.signIn("ada")).record.id
  for (const body of [{ player: people.nowhere }, { google_sub: "x" }, { terms_version: 9 }]) {
    assert.equal((await api("PATCH", `collections/users/records/${me}`, { as: "ada", body })).status, 403)
  }
})

// --- groups ----------------------------------------------------------------------

test("friends join with a code, however it is typed", async () => {
  for (const who of ["bora", "cem", "dilan"]) await s.signIn(who)
  assert.equal((await s.joinGroup("cem", "bora")).status, 200)
  const { invite_code } = await s.groupOf("bora")
  const typed = ` ${invite_code.slice(0, 4).toLowerCase()}-${invite_code.slice(4)} `
  const r = await api("POST", "sicmatik/group/join", { as: "dilan", body: { code: typed } })
  assert.equal(r.status, 200, r.text)
  people.dilan = r.data.player
  assert.deepEqual((await items("cem", "players")).map((p) => p.name).sort(), ["bora", "cem", "dilan"])
  assert.equal(new Set((await items("cem", "players")).map((p) => p.color)).size, 3, "everyone gets a colour of their own")
  assert.equal((await s.groupOf("dilan")).id, (await s.groupOf("bora")).id)
  assert.equal((await s.joinGroup("dilan", "bora")).data.player, people.dilan, "joining again changes nothing")
  for (const wrong of ["", "ZZZZZZZZ", "%", "' OR 1=1"]) {
    assert.equal(code(await api("POST", "sicmatik/group/join", { as: "ada", body: { code: wrong } })), "code_unknown")
  }
})

test("the empty group someone came from is gone", async () => {
  const names = (await api("GET", "collections/players/records?perPage=500", { as: "admin" })).data.items
  const groups = (await api("GET", "collections/groups/records?perPage=500", { as: "admin" })).data.items
  assert.equal(names.filter((p) => p.name === "cem").length, 1)
  for (const g of groups) assert.ok(names.some((p) => p.group === g.id), "no group without anyone")
})

test("pets: anyone adds, renames and logs for them, and nobody can sneak in as something else", async () => {
  const jc = await pet("bora", "Jc", { walks: true, user: "x", group: "x", position: 99, color: "#000000" })
  assert.equal(jc.status, 200, jc.text)
  people.jc = jc.data.id
  assert.deepEqual([jc.data.user, jc.data.group, jc.data.position], ["", (await s.groupOf("bora")).id, 4])
  assert.equal((await api("PATCH", `collections/players/records/${people.jc}`, { as: "cem", body: { name: "Jecé" } })).status, 200)
  const walk = await log("cem", { player: people.jc, by: people.bora })
  assert.equal(walk.status, 200, walk.text)
  assert.equal(walk.data.by, people.cem, "whoever really did it, not who they say")
  assert.notEqual((await api("POST", "collections/players/records", { as: "bora", body: { kind: "human", name: "x" } })).status, 200)
  for (const body of [{ kind: "human" }, { user: "x" }, { group: "x" }, { left_at: iso(0) }]) {
    assert.equal((await api("PATCH", `collections/players/records/${people.jc}`, { as: "bora", body })).status, 404, JSON.stringify(body))
  }
  // Hidden fields are ignored instead of refused.
  await api("PATCH", `collections/players/records/${people.jc}`, { as: "bora", body: { claim_code: "MINE" } })
  assert.equal((await api("GET", `collections/players/records/${people.jc}`, { as: "admin" })).data.claim_code, "")
  assert.equal((await api("DELETE", `collections/players/records/${people.jc}`, { as: "bora" })).status, 403)
})

test("you change your own name, photo and logs, not your friends'", async () => {
  const mine = await log("bora", { note: "mine" })
  assert.equal((await api("PATCH", `collections/players/records/${people.bora}`, { as: "bora", body: { name: "Şükrü" } })).status, 200)
  assert.equal((await api("PATCH", `collections/players/records/${people.bora}`, { as: "cem", body: { name: "Loser" } })).status, 404)
  assert.equal((await api("PATCH", `${logs}/${mine.data.id}`, { as: "cem", body: { deleted: true } })).status, 404)
  assert.equal((await log("cem", { player: people.bora })).status, 400, "nor log for them")
  assert.equal((await log("cem", { by: people.bora })).data.by, people.cem)
  const moved = await api("PATCH", `${logs}/${mine.data.id}`, { as: "bora", body: { player: people.cem, by: people.cem, group: "x", type: "shit", note: "still mine" } })
  assert.deepEqual([moved.status, moved.data.player, moved.data.by, moved.data.type, moved.data.note], [200, people.bora, people.bora, "piss", "still mine"])
})

test("a group has room for eight, pets included", async () => {
  await s.signIn("full")
  for (let i = 1; i < 8; i++) assert.equal((await pet("full", `cat ${i}`)).status, 200)
  assert.equal(code(await pet("full", "one too many")), "group_full")
  assert.equal(code(await s.joinGroup("ada", "full")), "group_full")
  const [cat] = (await items("full", "players")).filter((p) => p.kind === "pet")
  assert.equal((await api("POST", "sicmatik/group/remove", { as: "full", body: { player: cat.id } })).status, 204)
  assert.equal((await pet("full", "room again")).status, 200)
})

test("the group's name and clock can change, its code only for a random one", async () => {
  const g = await s.groupOf("bora")
  const path = `collections/groups/records/${g.id}`
  assert.equal((await api("PATCH", path, { as: "dilan", body: { name: "Tayfa", timezone: "Asia/Tokyo" } })).status, 200)
  assert.equal((await api("PATCH", path, { as: "dilan", body: { timezone: "Asia/Atlantis" } })).status, 400)
  assert.equal((await api("PATCH", path, { as: "dilan", body: { timezone: "Europe/Istanbul" } })).status, 200)
  assert.equal((await api("PATCH", path, { as: "dilan", body: { invite_code: "AAAAAAAA" } })).status, 404)
  assert.equal((await api("PATCH", path, { as: "ada", body: { name: "Hacked" } })).status, 404)
  const fresh = (await api("POST", "sicmatik/group/code", { as: "dilan" })).data.code
  assert.notEqual(fresh, g.invite_code)
  assert.equal(code(await api("POST", "sicmatik/group/join", { as: "ada", body: { code: g.invite_code } })), "code_unknown")
})

// --- the wall between groups ------------------------------------------------------

/** Tries everything the app can do on another group's things. */
async function assertShutOut(who, secret) {
  const strangers = [secret.log, secret.reaction, secret.player, secret.pet, secret.group]
  for (const c of ["logs", "players", "reactions", "groups", "users"]) {
    const seen = await items(who, c)
    for (const r of seen) assert.ok(!strangers.includes(r.id), `${who ?? "a guest"} sees ${r.id} in ${c}`)
    assert.ok(!/secret note|invite_code/.test(JSON.stringify(c === "groups" ? [] : seen)), c)
  }
  for (const c of ["devices", "nudges", "_superusers", "_externalAuths", "_authOrigins"]) {
    const r = await api("GET", `collections/${c}/records`, { as: who })
    assert.ok(r.status >= 400 || r.data.items.length === 0, c)
  }
  for (const [c, id] of [["logs", secret.log], ["players", secret.player], ["players", secret.pet], ["reactions", secret.reaction], ["groups", secret.group]]) {
    assert.equal((await api("GET", `collections/${c}/records/${id}`, { as: who })).status, 404, `view ${c}`)
    assert.ok((await api("PATCH", `collections/${c}/records/${id}`, { as: who, body: { name: "x", note: "x", deleted: true, emoji: "x" } })).status >= 400, `change ${c}`)
    assert.ok((await api("DELETE", `collections/${c}/records/${id}`, { as: who })).status >= 400, `delete ${c}`)
  }
  // Sideways: guessing through filters, sorting and expanding.
  for (const filter of [`group.name = "Tayfa"`, `player.name ~ "cem"`, `note ~ "secret"`, `group.invite_code != ""`, `player.group.invite_code ~ "A"`]) {
    const r = await api("GET", `${logs}?filter=${encodeURIComponent(filter)}`, { as: who })
    assert.ok(r.status >= 400 || !r.text.includes(secret.log), filter)
  }
  const expanded = await api("GET", `${logs}?expand=player.group,by,group,player.user`, { as: who })
  for (const word of [secret.code, "Tayfa", secret.photo]) assert.ok(!expanded.text.includes(word), "expand")
  // Writing into it.
  const now = iso(Date.now())
  for (const player of [secret.player, secret.pet]) {
    assert.ok((await api("POST", logs, { as: who, body: { player, by: player, group: secret.group, type: "shit", at: now } })).status >= 400, "log for them")
  }
  if (who) {
    const own = await api("POST", logs, { as: who, body: { player: people[who], group: secret.group, type: "shit", at: now } })
    assert.notEqual(own.data.group, secret.group, "log into their group")
    assert.ok((await api("POST", "collections/reactions/records", { as: who, body: { log: secret.log, player: people[who], emoji: "🔥" } })).status >= 400, "react")
    const sneaky = await pet(who, "spy", { group: secret.group })
    assert.notEqual(sneaky.data.group, secret.group)
    await api("POST", "sicmatik/group/remove", { as: who, body: { player: sneaky.data.id } })
  }
  assert.ok((await api("POST", "sicmatik/poke", { as: who, body: { to: secret.player, from: secret.player } })).status >= 400, "poke")
  assert.ok((await api("POST", "sicmatik/group/remove", { as: who, body: { player: secret.player } })).status >= 400, "remove")
  // Photos.
  const plain = await fetch(`${s.url}/api/files/players/${secret.player}/${secret.photo}`)
  assert.notEqual(plain.status, 200, "photo without a sign-in")
  const pass = (await api("POST", "files/token", { as: who })).data?.token
  if (pass) assert.notEqual((await fetch(`${s.url}/api/files/players/${secret.player}/${secret.photo}?token=${pass}`)).status, 200, "photo")
}

async function secretsOf(who, petId) {
  const form = new FormData()
  form.set("photo", new Blob([PNG], { type: "image/png" }), "me.png")
  const photo = (await api("PATCH", `collections/players/records/${people[who]}`, { as: who, body: form })).data.photo
  assert.ok(photo)
  const l = await log(who, { note: "secret note" })
  const r = await api("POST", "collections/reactions/records", { as: who, body: { log: l.data.id, player: people[who], emoji: "👏" } })
  assert.equal(r.status, 200, r.text)
  const g = await s.groupOf(who)
  return { log: l.data.id, reaction: r.data.id, player: people[who], pet: petId, group: g.id, code: g.invite_code, photo }
}

test("friends see each other's photos", async () => {
  const secret = await secretsOf("bora", people.jc)
  const pass = (await api("POST", "files/token", { as: "cem" })).data.token
  assert.equal((await fetch(`${s.url}/api/files/players/${secret.player}/${secret.photo}?token=${pass}`)).status, 200)
})

test("a guest gets nothing", async () => assertShutOut(undefined, await secretsOf("bora", people.jc)))

test("someone from another group gets nothing", async () => {
  await s.signIn("outsider")
  await assertShutOut("outsider", await secretsOf("bora", people.jc))
})

test("live, too: nothing crosses over, and it stops the moment someone is removed", async () => {
  const [friend, outsider, guest] = [await s.listen("cem"), await s.listen("outsider"), await s.listen(undefined)]
  const first = (await log("bora", { note: "live one" })).data.id
  assert.ok(await friend.until(first))
  await api("PATCH", `collections/players/records/${people.jc}`, { as: "bora", body: { name: "Jc" } })
  assert.ok(await friend.until('"name":"Jc"'))

  // The connection stays open while they are taken out.
  const old = people.cem
  await log("cem")
  assert.equal((await api("POST", "sicmatik/group/remove", { as: "bora", body: { player: people.cem } })).status, 204)
  assert.ok(await friend.until('"left_at":"2'), "they hear that they are out")
  const second = (await log("bora", { note: "after" })).data.id
  await api("PATCH", `collections/players/records/${people.bora}`, { as: "bora", body: { name: "Bora" } })
  await new Promise((r) => setTimeout(r, 500))
  assert.ok(!friend.text.includes(second), "a removed friend still receives logs")
  assert.ok(!friend.text.includes('"name":"Bora"'), "or players")
  for (const live of [outsider, guest]) assert.ok(!live.text.includes(first) && !live.text.includes(second))
  for (const live of [friend, outsider, guest]) live.stop()
  people.cem = (await s.signIn("cem")).record.player
  assert.notEqual(people.cem, old)
})

test("a removed friend gets nothing, and the old code is useless", async () => {
  const secret = await secretsOf("bora", people.jc)
  await assertShutOut("cem", secret)
})

// --- leaving ------------------------------------------------------------------------

test("whoever leaves keeps their own logs, and the group keeps its results", async () => {
  await s.signIn("eda")
  await s.joinGroup("eda", "bora")
  const [seat, form] = [people.eda, new FormData()]
  form.set("photo", new Blob([PNG], { type: "image/png" }), "eda.png")
  await api("PATCH", `collections/players/records/${seat}`, { as: "eda", body: form })
  const kept = (await log("eda", { type: "shit" })).data.id
  const r = await api("POST", "sicmatik/group/leave", { as: "eda" })
  assert.equal(r.status, 200, r.text)
  people.eda = r.data.player

  const inGroup = (await items("bora", "players")).find((p) => p.id === seat)
  assert.ok(inGroup.left_at, "still there, as someone who left")
  assert.ok((await items("bora", "logs")).some((l) => l.id === kept))
  assert.deepEqual((await items("eda", "logs")).map((l) => l.id), [kept], "nothing but their own")
  const seats = await items("eda", "players")
  assert.deepEqual(seats.map((p) => p.name), ["eda", "eda"])
  const now = seats.find((p) => p.id === people.eda)
  assert.ok(now.photo && now.photo !== inGroup.photo, "the photo came along as a copy")
  const pass = (await api("POST", "files/token", { as: "eda" })).data.token
  const copy = await fetch(`${s.url}/api/files/players/${now.id}/${now.photo}?token=${pass}`)
  assert.equal(copy.status, 200)
  assert.deepEqual(Buffer.from(await copy.arrayBuffer()), PNG)

  assert.equal((await api("PATCH", `${logs}/${kept}`, { as: "eda", body: { note: "mine to change" } })).status, 200)
  assert.equal((await api("PATCH", `collections/players/records/${seat}`, { as: "eda", body: { name: "ghost" } })).status, 404, "the old seat is closed")
})

test("a log made before leaving still arrives, a later one doesn't", async () => {
  const seat = (await items("bora", "players")).find((p) => p.name === "eda").id
  const before = await log("eda", { player: seat, at: iso(Date.now() - 5 * 60_000) })
  assert.equal(before.status, 200, before.text)
  assert.equal(before.data.group, (await s.groupOf("bora")).id)
  const late = await log("eda", { player: seat, at: iso(Date.now() + 60_000) })
  assert.deepEqual([late.status, late.data.data.at.code], [400, "at_left"])
})

test("a new group doesn't see what you did before, and coming back gives you your old seat", async () => {
  const seat = (await items("bora", "players")).find((p) => p.name === "eda").id
  await s.joinGroup("eda", "ada")
  const fresh = (await log("eda")).data.id
  assert.deepEqual((await items("ada", "logs")).filter((l) => l.player === people.eda).map((l) => l.id), [fresh])
  assert.equal((await items("ada", "players")).filter((p) => p.name === "eda").length, 1)
  await s.joinGroup("eda", "bora")
  assert.equal(people.eda, seat)
  assert.equal((await items("bora", "players")).find((p) => p.id === seat).left_at, "")
})

test("the last one out takes the pets along, and nobody else's logs", async () => {
  await s.signIn("fadik"); await s.signIn("gul")
  await s.joinGroup("gul", "fadik")
  const cat = (await pet("gul", "Mırnav")).data.id
  const old = await s.groupOf("gul")
  const mine = (await log("gul")).data.id
  await log("gul", { player: cat })
  await api("POST", "sicmatik/group/leave", { as: "gul" })
  await s.joinGroup("fadik", "ada")
  assert.equal((await api("GET", `collections/players/records/${cat}`, { as: "admin" })).status, 404)
  assert.equal((await api("GET", `collections/groups/records/${old.id}`, { as: "admin" })).status, 200, "gul's old log still counts there")
  assert.ok((await items("gul", "logs")).some((l) => l.id === mine))
})

test("you can't remove yourself, or someone who already left", async () => {
  const gone = (await items("bora", "players")).find((p) => p.left_at)
  for (const player of [people.bora, gone.id, "nobody", ""]) {
    assert.equal(code(await api("POST", "sicmatik/group/remove", { as: "bora", body: { player } })), "player_unknown")
  }
})

test("two people can't take the last place at once", async () => {
  await s.signIn("host")
  for (let i = 1; i < 7; i++) await pet("host", `pet ${i}`)
  const rushers = ["r1", "r2", "r3", "r4"]
  for (const r of rushers) await s.signIn(r)
  const { invite_code } = await s.groupOf("host")
  const results = await Promise.all(rushers.map((as) => api("POST", "sicmatik/group/join", { as, body: { code: invite_code } })))
  assert.deepEqual(results.map((r) => r.status).sort(), [200, 400, 400, 400])
  assert.equal((await items("host", "players")).length, 8)
  for (const r of rushers) assert.equal((await items(r, "players")).filter((p) => !p.left_at && p.user).length >= 1, true, "nobody ends up without a seat")
})

test("guessing codes gets slowed down", async () => {
  let last
  for (let i = 0; i < 25; i++) last = await api("POST", "sicmatik/group/join", { as: "ada", ip: "192.0.2.7", body: { code: `GUESS${i}` } })
  assert.equal(last.status, 429)
})

test("Google's new keys are picked up, and bad tokens don't make us ask again and again", async () => {
  const asked = s.google.certsAsked
  s.google.keys.b = signer(s.dir, "b")
  const token = s.idToken({ sub: "google-ada" }, { key: s.google.keys.b.key })
  for (let i = 0; i < 5; i++) await api("POST", "sicmatik/signin", { body: { token } })
  assert.ok(s.google.certsAsked - asked <= 1)
})
