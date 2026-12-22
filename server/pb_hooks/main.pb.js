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
