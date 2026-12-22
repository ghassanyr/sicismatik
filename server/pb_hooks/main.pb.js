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

// pocketbase player <username> <password> <display name> <emoji> <#colour>
// Creates a player, or updates the one with that username.
$app.rootCmd.addCommand(new Command({
  use: "player",
  short: "Create or update a player",
  run: (cmd, args) => {
    if (args.length !== 5) {
      throw new Error("usage: player <username> <password> <display name> <emoji> <#colour>")
    }
    const [username, password, name, emoji, color] = args
    let record
    try {
      record = $app.findFirstRecordByData("users", "username", username)
    } catch (_) {
      record = new Record($app.findCollectionByNameOrId("users"))
      record.set("username", username)
    }
    record.set("name", name)
    record.set("emoji", emoji)
    record.set("color", color)
    record.set("verified", true)
    record.setPassword(password)
    $app.save(record)
    console.log(`saved player ${username} (${record.id})`)
  },
}))
