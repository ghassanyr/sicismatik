// From version 0.6, with one shared key and four fixed players, to accounts and groups.
//   PB_BIN=/path/to/pocketbase node --test server/test/*.mjs
import { test, before, after } from "node:test"
import assert from "node:assert/strict"
import { execFileSync } from "node:child_process"
import { cpSync, mkdirSync, readdirSync, writeFileSync } from "node:fs"
import { join } from "node:path"
import { BIN, PNG, iso, root, start } from "./harness.mjs"

const day = (d, time = "09:00:00.000Z") => `2026-12-${String(d).padStart(2, "0")} ${time}`
// Player, by, type, at, deleted. The 13th 21:00 UTC is already Monday in Istanbul.
const LOGS = [
  ["old1", "old1", "shit", day(8), 0], ["old1", "old1", "shit", day(9), 0], ["old2", "old2", "shit", day(9), 0],
  ["old4", "old2", "piss", day(10), 0], ["old3", "old3", "shit", day(10), 1], ["old2", "old2", "piss", day(13, "20:59:59.000Z"), 0],
  ["old2", "old2", "shit", day(13, "21:00:00.000Z"), 0], ["old3", "old3", "piss", day(16), 0], ["old4", "old1", "shit", day(17), 0],
]
const id = (name) => name.padEnd(15, "0")

let s, api, people, before06
before(async () => {
  s = await start(process.env.PB_PORT ?? "18093", (dir) => {
    const old = join(dir, "migrations-0.6")
    mkdirSync(old)
    const files = readdirSync(join(root, "pb_migrations")).filter((f) => f < "1766600000")
    assert.equal(files.length, 3)
    for (const f of files) cpSync(join(root, "pb_migrations", f), join(old, f))
    execFileSync(BIN, ["migrate", "up", `--dir=${dir}`, `--migrationsDir=${old}`, `--hooksDir=${old}`, "--automigrate=false"])
    const sql = (text) => execFileSync("sqlite3", [join(dir, "data.db")], { input: text, encoding: "utf8" })
    const now = day(20)
    sql(`
      DELETE FROM players;
      ${[["old1", "Şükrü", "human"], ["old2", "Işıl", "human"], ["old3", "Deniz", "human"], ["old4", "Jc", "dog"]].map(([p, name, kind], i) =>
        `INSERT INTO players (id, name, kind, color, photo, position, created, updated) VALUES ('${id(p)}', '${name}', '${kind}', '#E4683A', '${p === "old1" ? "me.png" : ""}', ${i + 1}, '${now}', '${now}');`).join("\n")}
      ${LOGS.map(([p, by, type, at, deleted], i) =>
        `INSERT INTO logs (id, player, by, type, at, deleted, note, created, updated) VALUES ('${id(`log${i}x`)}', '${id(p)}', '${id(by)}', '${type}', '${at}', ${deleted}, 'n${i}', '${now}', '${now}');`).join("\n")}
      INSERT INTO reactions (id, log, player, emoji, deleted, created, updated) VALUES ('${id("react1x")}', '${id("log0x")}', '${id("old2")}', '👏', 0, '${now}', '${now}');
      INSERT INTO devices (id, player, token, logs) VALUES ('${id("phone1x")}', '${id("old1")}', 'old-phone', 1);
      INSERT INTO users (id, username, password, tokenKey) VALUES ('${id("group1x")}', 'group', 'x', '${"k".repeat(50)}');
    `)
    before06 = JSON.parse(sql(`.mode json\nSELECT week, player, shits, pisses, points FROM week_scores ORDER BY week, player;`))
    // Where PocketBase keeps the photo of the first player.
    const collection = sql(`SELECT id FROM _collections WHERE name = 'players';`).trim()
    mkdirSync(join(dir, "storage", collection, id("old1")), { recursive: true })
    writeFileSync(join(dir, "storage", collection, id("old1"), "me.png"), PNG)
  })
  ;({ api, people } = s)
})
after(() => s?.stop())

const all = async (who, collection) => (await api("GET", `collections/${collection}/records?perPage=500&sort=id`, { as: who })).data.items
const claim = async (who, code) => {
  const r = await api("POST", "sicmatik/group/join", { as: who, body: { code } })
  if (r.status === 200) people[who] = r.data.player
  return r
}
let codes

test("everything is still there, in one group", async () => {
  const [groups, players, logs, reactions] = await Promise.all(["groups", "players", "logs", "reactions"].map((c) => all("admin", c)))
  assert.deepEqual(groups.map((g) => [g.name, g.timezone]), [["Sıçışmatik", "Europe/Istanbul"]])
  assert.deepEqual(players.map((p) => [p.id, p.name, p.kind, p.walks, p.user, p.left_at]), [
    [id("old1"), "Şükrü", "human", false, "", ""], [id("old2"), "Işıl", "human", false, "", ""],
    [id("old3"), "Deniz", "human", false, "", ""], [id("old4"), "Jc", "pet", true, "", ""],
  ])
  assert.deepEqual(logs.map((l) => [l.player, l.by, l.type, l.at, Number(l.deleted)]), LOGS.map(([p, by, ...rest]) => [id(p), id(by), ...rest]))
  assert.deepEqual(logs.map((l) => l.note), LOGS.map((_, i) => `n${i}`))
  assert.ok(logs.every((l) => l.group === groups[0].id))
  assert.equal(reactions.length, 1)
})

test("the old key and the old phones are gone", async () => {
  assert.equal((await all("admin", "users")).length, 0)
  assert.equal((await all("admin", "devices")).length, 0)
  assert.equal((await api("GET", "collections/week_scores/records", { as: "admin" })).status, 404)
})

test("each player gets a code of their own, the dog doesn't", () => {
  codes = Object.fromEntries(s.run("claim-codes").trim().split("\n").map((line) => line.replace(/^\S+ \S+ /, "").split(": ")))
  assert.deepEqual(Object.keys(codes), ["Şükrü", "Işıl", "Deniz"])
  assert.equal(new Set(Object.values(codes)).size, 3)
})

test("a code makes you that player, with your history, once", async () => {
  await s.signIn("sukru", { name: "Someone" })
  const typed = `${codes["Şükrü"].slice(0, 5).toLowerCase()} ${codes["Şükrü"].slice(5)}`
  assert.equal((await claim("sukru", typed)).status, 200)
  assert.equal(people.sukru, id("old1"))
  const mine = (await all("sukru", "players")).filter((p) => p.user)
  assert.deepEqual(mine.map((p) => [p.name, p.photo]), [["Şükrü", "me.png"]])
  assert.equal((await all("sukru", "logs")).length, LOGS.length)
  const pass = (await api("POST", "files/token", { as: "sukru" })).data.token
  assert.equal((await fetch(`${s.url}/api/files/players/${id("old1")}/me.png?token=${pass}`)).status, 200)

  await s.signIn("thief")
  assert.equal((await claim("thief", codes["Şükrü"])).data.data.group.code, "code_unknown")
  assert.equal((await all("admin", "groups")).length, 2, "only the first group and the thief's own")
})

test("claiming works after joining with the normal invite too", async () => {
  await s.signIn("isil")
  await s.joinGroup("isil", "sukru")
  assert.notEqual(people.isil, id("old2"))
  await claim("isil", codes["Işıl"])
  assert.equal(people.isil, id("old2"))
  assert.equal((await all("isil", "players")).length, 4, "no empty seat left over")
})

test("codes are for the unclaimed only, and new ones replace the old", async () => {
  const again = s.run("claim-codes")
  assert.ok(again.includes("Deniz") && !again.includes("Şükrü") && !again.includes("Işıl"))
  await s.signIn("deniz")
  assert.equal((await claim("deniz", codes.Deniz)).status, 400)
  assert.equal((await claim("deniz", again.trim().split(": ").at(-1))).status, 200)
  assert.equal(people.deniz, id("old3"))
})

test("every week still has the same scores", async () => {
  const table = {}
  for (const l of await all("deniz", "logs")) {
    if (l.deleted) continue
    const local = new Date(Date.parse(l.at.replace(" ", "T")) + 3 * 3600_000)
    local.setUTCDate(local.getUTCDate() - ((local.getUTCDay() + 6) % 7))
    const row = (table[`${iso(+local).slice(0, 10)} ${l.player}`] ??= { shits: 0, pisses: 0 })
    row[l.type === "shit" ? "shits" : "pisses"]++
  }
  const now = Object.entries(table).sort().map(([key, r]) => ({ week: key.split(" ")[0], player: key.split(" ")[1], ...r, points: r.shits * 3 + r.pisses }))
  assert.deepEqual(now, before06)
  assert.ok(before06.length >= 5)
  // The server's own count, through last week's announcement.
  await api("POST", "sicmatik/device", { as: "deniz", body: { token: "new-phone", results: true } })
  await s.at("results", "2026-12-14T06:00:00Z")
  assert.deepEqual(s.google.sent.map((m) => [m.data.week, m.data.winner, m.data.points]), [["2026-12-07", "Şükrü", "6"]])
})
