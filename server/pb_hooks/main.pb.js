/// <reference path="../pb_data/types.d.ts" />

// First of all, so nothing gets posted by someone who hasn't agreed to the terms.
onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) require(`${__hooks}/lib/accounts.js`).checkTerms(e.auth)
  e.next()
}, "logs", "reactions", "players")

onRecordUpdateRequest((e) => {
  if (!e.hasSuperuserAuth()) require(`${__hooks}/lib/accounts.js`).checkTerms(e.auth)
  e.next()
}, "logs", "reactions", "players", "groups")

onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    const { checkLogTime, checkDailyLimit, signLog } = require(`${__hooks}/lib/rules.js`)
    checkLogTime(e.record)
    signLog(e.record, e.auth)
    checkDailyLimit(e.record)
  }
  e.next()
}, "logs")

onRecordUpdateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    const { checkLogTime, checkDailyLimit, keep } = require(`${__hooks}/lib/rules.js`)
    keep(e.record, "player", "group", "by", "type", "doubted")
    // Only when the time itself changes, so old logs can still get a note or be deleted.
    const moved = e.record.original().getDateTime("at").unix() !== e.record.getDateTime("at").unix()
    if (moved) checkLogTime(e.record)
    if (moved || e.record.original().getBool("deleted")) checkDailyLimit(e.record)
  }
  e.next()
}, "logs")

onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) require(`${__hooks}/lib/rules.js`).checkReaction(e.record)
  e.next()
}, "reactions")

onRecordUpdateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    const { checkReaction, keep } = require(`${__hooks}/lib/rules.js`)
    keep(e.record, "log", "player")
    checkReaction(e.record)
  }
  e.next()
}, "reactions")

onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) require(`${__hooks}/lib/rules.js`).placePet($app, e.record, e.auth)
  e.next()
}, "players")

onRecordUpdateRequest((e) => {
  if (!require(`${__hooks}/lib/time.js`).isZone(e.record.getString("timezone"))) {
    throw new BadRequestError("Unknown time zone.", { timezone: new ValidationError("timezone_unknown", "Unknown time zone.") })
  }
  e.next()
}, "groups")

onRecordAfterCreateSuccess((e) => {
  e.next()
  try {
    require(`${__hooks}/lib/push.js`).logged(e.record)
  } catch (err) {
    $app.logger().warn("push failed", "error", String(err))
  }
}, "logs")

onRecordAfterUpdateSuccess((e) => {
  e.next()
  try {
    require(`${__hooks}/lib/push.js`).changed(e.record)
  } catch (err) {
    $app.logger().warn("push failed", "error", String(err))
  }
}, "logs")

for (const hook of [onRecordAfterCreateSuccess, onRecordAfterUpdateSuccess]) {
  hook((e) => {
    e.next()
    try {
      require(`${__hooks}/lib/doubts.js`).judge(e.record.getString("log"), Math.floor(Date.now() / 1000))
    } catch (err) {
      $app.logger().warn("doubts not counted", "error", String(err))
    }
  }, "reactions")
}

// Both look four times an hour whether there is something to say, on each group's own clock.
cronAdd("week_results", "*/15 * * * *", () => {
  require(`${__hooks}/lib/push.js`).results(Math.floor(Date.now() / 1000))
})

cronAdd("reminders", "*/15 * * * *", () => {
  require(`${__hooks}/lib/push.js`).remind(Math.floor(Date.now() / 1000))
})

cronAdd("old_reports", "30 3 * * *", () => {
  require(`${__hooks}/lib/safety.js`).forgetOld(Math.floor(Date.now() / 1000))
})

// --- accounts ------------------------------------------------------------------

routerAdd("POST", "/api/sicmatik/signin", (e) => {
  const body = new DynamicModel({ token: "", name: "", timezone: "", terms: 0 })
  e.bindBody(body)
  const { user, isNew } = require(`${__hooks}/lib/accounts.js`).signIn(body)
  return $apis.recordAuthResponse(e, user, "", { isNew })
}, $apis.requireGuestOnly())

routerAdd("POST", "/api/sicmatik/terms", (e) => {
  const body = new DynamicModel({ version: 0 })
  e.bindBody(body)
  require(`${__hooks}/lib/accounts.js`).agree(e.auth, body.version)
  return e.noContent(204)
}, $apis.requireAuth("users"))

// These two also work on the website, for someone who no longer has the app. They send Google's token instead.
routerAdd("POST", "/api/sicmatik/account/delete", (e) => {
  const body = new DynamicModel({ token: "" })
  e.bindBody(body)
  const { owner, erase } = require(`${__hooks}/lib/accounts.js`)
  const groups = erase(owner(e.auth, body.token))
  require(`${__hooks}/lib/push.js`).departed(groups)
  return e.noContent(204)
})

routerAdd("POST", "/api/sicmatik/account/data", (e) => {
  const body = new DynamicModel({ token: "" })
  e.bindBody(body)
  const { owner, dataOf } = require(`${__hooks}/lib/accounts.js`)
  return e.json(200, dataOf(owner(e.auth, body.token)))
})

// The website needs this to show Google's button. It isn't a secret.
routerAdd("GET", "/api/sicmatik/google", (e) => e.json(200, { client: $os.getenv("GOOGLE_CLIENT_ID") }))

// --- groups --------------------------------------------------------------------

routerAdd("POST", "/api/sicmatik/group/join", (e) => {
  const body = new DynamicModel({ code: "" })
  e.bindBody(body)
  require(`${__hooks}/lib/accounts.js`).checkTerms(e.auth)
  const before = e.auth.getString("player")
  let seat
  $app.runInTransaction((app) => {
    seat = require(`${__hooks}/lib/groups.js`).join(app, e.auth.id, body.code)
  })
  if (seat.id !== before) require(`${__hooks}/lib/push.js`).joined(seat)
  return e.json(200, { player: seat.id, group: seat.getString("group") })
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/group/leave", (e) => {
  let seat
  $app.runInTransaction((app) => {
    seat = require(`${__hooks}/lib/groups.js`).leave(app, e.auth.id)
  })
  return e.json(200, { player: seat.id, group: seat.getString("group") })
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/group/remove", (e) => {
  const body = new DynamicModel({ player: "" })
  e.bindBody(body)
  let gone
  $app.runInTransaction((app) => {
    gone = require(`${__hooks}/lib/groups.js`).remove(app, e.auth.id, body.player)
  })
  require(`${__hooks}/lib/push.js`).removed(gone)
  return e.noContent(204)
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/group/code", (e) => {
  const { renewCode, seatOf } = require(`${__hooks}/lib/groups.js`)
  return e.json(200, { code: renewCode($app, seatOf($app, e.auth.id).getString("group")) })
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/poke", (e) => {
  const body = new DynamicModel({ to: "" })
  e.bindBody(body)
  require(`${__hooks}/lib/accounts.js`).checkTerms(e.auth)
  const me = require(`${__hooks}/lib/groups.js`).seatOf($app, e.auth.id)
  return e.json(200, require(`${__hooks}/lib/push.js`).poke(me, body.to, Math.floor(Date.now() / 1000)))
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/report", (e) => {
  const body = new DynamicModel({ player: "", log: "", reason: "", text: "" })
  e.bindBody(body)
  const report = require(`${__hooks}/lib/safety.js`).report($app, e.auth.id, body)
  require(`${__hooks}/lib/push.js`).reported(report)
  return e.noContent(204)
}, $apis.requireAuth("users"))

routerAdd("POST", "/api/sicmatik/block", (e) => {
  const body = new DynamicModel({ player: "", blocked: false })
  e.bindBody(body)
  require(`${__hooks}/lib/safety.js`).block($app, e.auth.id, body.player, body.blocked)
  return e.noContent(204)
}, $apis.requireAuth("users"))

// A phone tells us where to reach it, and what it wants to hear about. It belongs to whoever is signed in.
routerAdd("POST", "/api/sicmatik/device", (e) => {
  const body = new DynamicModel({
    token: "", logs: false, overtakes: false, results: false, reminders: false, pets: false, pokes: false,
  })
  e.bindBody(body)
  let device
  try {
    device = $app.findFirstRecordByData("devices", "token", body.token)
  } catch (_) {
    device = new Record($app.findCollectionByNameOrId("devices"))
  }
  device.load({
    user: e.auth.id, token: body.token, logs: body.logs, overtakes: body.overtakes, results: body.results,
    reminders: body.reminders, pets: body.pets, pokes: body.pokes,
  })
  $app.save(device)
  return e.noContent(204)
}, $apis.requireAuth("users"))

// Signing out: nothing more for this phone.
routerAdd("POST", "/api/sicmatik/device/forget", (e) => {
  const body = new DynamicModel({ token: "" })
  e.bindBody(body)
  for (const device of $app.findAllRecords("devices", $dbx.hashExp({ token: body.token, user: e.auth.id }))) $app.delete(device)
  return e.noContent(204)
}, $apis.requireAuth("users"))

// --- commands ----------------------------------------------------------------

// pocketbase claim-codes
// Prints a code for every player from before there were accounts. Whoever types it into the app becomes that player.
$app.rootCmd.addCommand(new Command({
  use: "claim-codes",
  short: "Print a one-time code for every player nobody has claimed yet",
  run: () => {
    const { newCode } = require(`${__hooks}/lib/groups.js`)
    for (const player of $app.findRecordsByFilter("players", "kind = 'human' && user = '' && left_at = ''", "position")) {
      player.set("claim_code", newCode(10))
      $app.save(player)
      console.log(`${player.getString("name")}: ${player.getString("claim_code")}`)
    }
  },
}))

// pocketbase reports                       what people reported and nobody looked at yet
// pocketbase reports <id> ok|clear|ban     leaves it, takes away what was reported, or closes the account
$app.rootCmd.addCommand(new Command({
  use: "reports",
  short: "Show the open reports, or decide about one: reports <id> ok|clear|ban",
  run: (cmd, args) => {
    const { openReports, close } = require(`${__hooks}/lib/safety.js`)
    if (args.length > 0) {
      close(args[0], args[1])
      console.log("done")
      return
    }
    const open = openReports()
    if (open.length === 0) console.log("nothing to look at")
    for (const r of open) {
      const pin = r.get("pin")
      console.log([
        `${r.id}  ${r.getString("created").slice(0, 16)}  ${r.getString("reason")}`,
        `  about:  ${r.getString("name") || "(no name)"}`,
        r.getString("place") && `  place:  ${r.getString("place")}`,
        (pin.lat !== 0 || pin.lon !== 0) && `  pin:    ${pin.lat}, ${pin.lon}`,
        r.getString("note") && `  note:   ${r.getString("note")}`,
        r.getString("text") && `  said:   ${r.getString("text")}`,
        r.getString("photo") && `  photo:  ${$app.dataDir()}/storage/${r.baseFilesPath()}/${r.getString("photo")}`,
      ].filter(Boolean).join("\n"))
    }
  },
}))

// pocketbase moderator <name>
// Whoever this is gets a message on their phone when something is reported.
$app.rootCmd.addCommand(new Command({
  use: "moderator",
  short: "Send new reports to someone's phone: moderator <name or player id>",
  run: (cmd, args) => {
    const who = args[0] || ""
    const found = $app.findRecordsByFilter("players", "user != '' && left_at = '' && (id = {:who} || name = {:who})", "", 0, 0, { who })
    if (found.length !== 1) {
      console.log(found.length === 0 ? "nobody has that name" : "there are several, so use one of these instead of the name:")
      for (const p of found) console.log(`  ${p.id}  joined ${p.getString("created").slice(0, 16)}`)
      return
    }
    const user = $app.findRecordById("users", found[0].getString("user"))
    user.set("moderator", true)
    $app.save(user)
    console.log(`${found[0].getString("name")} now hears about reports`)
  },
}))

// pocketbase remind [time]
// pocketbase results [time]
// Sends what is due now, or would be at another time. For testing.
$app.rootCmd.addCommand(new Command({
  use: "remind",
  short: "Send the reminders that are due",
  run: (cmd, args) => {
    const now = args.length > 0 ? Date.parse(args[0]) : Date.now()
    require(`${__hooks}/lib/push.js`).remind(Math.floor(now / 1000))
  },
}))

$app.rootCmd.addCommand(new Command({
  use: "results",
  short: "Send the weekly results that are due",
  run: (cmd, args) => {
    const now = args.length > 0 ? Date.parse(args[0]) : Date.now()
    require(`${__hooks}/lib/push.js`).results(Math.floor(now / 1000))
  },
}))
