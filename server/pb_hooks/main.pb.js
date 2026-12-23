/// <reference path="../pb_data/types.d.ts" />

onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    const { checkLogTime, signLog } = require(`${__hooks}/lib/rules.js`)
    checkLogTime(e.record)
    signLog(e.record, e.auth)
  }
  e.next()
}, "logs")

onRecordUpdateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    const { checkLogTime, keep } = require(`${__hooks}/lib/rules.js`)
    keep(e.record, "player", "group", "by", "type")
    // Only when the time itself changes, so old logs can still get a note or be deleted.
    if (e.record.original().getDateTime("at").unix() !== e.record.getDateTime("at").unix()) checkLogTime(e.record)
  }
  e.next()
}, "logs")

onRecordUpdateRequest((e) => {
  if (!e.hasSuperuserAuth()) require(`${__hooks}/lib/rules.js`).keep(e.record, "log", "player")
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

// Both look four times an hour whether there is something to say, on each group's own clock.
cronAdd("week_results", "*/15 * * * *", () => {
  require(`${__hooks}/lib/push.js`).results(Math.floor(Date.now() / 1000))
})

cronAdd("reminders", "*/15 * * * *", () => {
  require(`${__hooks}/lib/push.js`).remind(Math.floor(Date.now() / 1000))
})

// --- accounts and groups -----------------------------------------------------

routerAdd("POST", "/api/sicmatik/signin", (e) => {
  const body = new DynamicModel({ token: "", name: "", timezone: "", terms: 0 })
  e.bindBody(body)
  const { user, isNew } = require(`${__hooks}/lib/accounts.js`).signIn(body)
  return $apis.recordAuthResponse(e, user, "", { isNew })
}, $apis.requireGuestOnly())

routerAdd("POST", "/api/sicmatik/group/join", (e) => {
  const body = new DynamicModel({ code: "" })
  e.bindBody(body)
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
  const me = require(`${__hooks}/lib/groups.js`).seatOf($app, e.auth.id)
  return e.json(200, require(`${__hooks}/lib/push.js`).poke(me, body.to, Math.floor(Date.now() / 1000)))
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
