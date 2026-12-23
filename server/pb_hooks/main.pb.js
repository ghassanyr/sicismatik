/// <reference path="../pb_data/types.d.ts" />

onRecordCreateRequest((e) => {
  if (!e.hasSuperuserAuth()) {
    require(`${__hooks}/lib/rules.js`).checkLogTime(e.record)
  }
  e.next()
}, "logs")

onRecordUpdateRequest((e) => {
  // Only when the time itself changes, so old logs can still get a note or be deleted.
  const before = e.record.original().getDateTime("at").unix()
  if (!e.hasSuperuserAuth() && before !== e.record.getDateTime("at").unix()) {
    require(`${__hooks}/lib/rules.js`).checkLogTime(e.record)
  }
  e.next()
}, "logs")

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

// Monday 09:00 in Istanbul. Times here are UTC.
cronAdd("week_results", "0 6 * * 1", () => {
  require(`${__hooks}/lib/push.js`).results()
})

// Decides four times an hour whether anyone needs a reminder.
cronAdd("reminders", "*/15 * * * *", () => {
  require(`${__hooks}/lib/push.js`).remind(Math.floor(Date.now() / 1000))
})

routerAdd("POST", "/api/sicmatik/poke", (e) => {
  const body = new DynamicModel({ from: "", to: "" })
  e.bindBody(body)
  return e.json(200, require(`${__hooks}/lib/push.js`).poke(body.from, body.to, Math.floor(Date.now() / 1000)))
}, $apis.requireAuth("users"))

// A phone tells us where to reach it, whose it is, and what it wants to hear about.
routerAdd("POST", "/api/sicmatik/device", (e) => {
  const body = new DynamicModel({
    token: "", player: "", logs: false, overtakes: false, results: false, reminders: false, dog: false, pokes: false,
  })
  e.bindBody(body)
  let device
  try {
    device = $app.findFirstRecordByData("devices", "token", body.token)
  } catch (_) {
    device = new Record($app.findCollectionByNameOrId("devices"))
  }
  device.load({
    token: body.token, player: body.player, logs: body.logs, overtakes: body.overtakes, results: body.results,
    reminders: body.reminders, dog: body.dog, pokes: body.pokes,
  })
  $app.save(device)
  return e.noContent(204)
}, $apis.requireAuth("users"))

// pocketbase group-key <key>
// Sets the shared key that the app signs in with.
$app.rootCmd.addCommand(new Command({
  use: "group-key",
  short: "Set the shared key the app signs in with",
  run: (cmd, args) => {
    if (args.length !== 1) {
      throw new Error("usage: group-key <key>")
    }
    let group
    try {
      group = $app.findFirstRecordByData("users", "username", "group")
    } catch (_) {
      group = new Record($app.findCollectionByNameOrId("users"))
      group.set("username", "group")
    }
    group.setPassword(args[0])
    $app.save(group)
    console.log("group key saved")
  },
}))

// pocketbase remind [time]
// Sends the reminders that are due now, or would be at another time. For testing.
$app.rootCmd.addCommand(new Command({
  use: "remind",
  short: "Send the reminders that are due",
  run: (cmd, args) => {
    const now = args.length > 0 ? Date.parse(args[0]) : Date.now()
    require(`${__hooks}/lib/push.js`).remind(Math.floor(now / 1000))
  },
}))
