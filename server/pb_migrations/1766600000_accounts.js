/// <reference path="../pb_data/types.d.ts" />

// Everyone gets an account of their own, and plays in a private group.
//
// A player is a seat in a group. An account has one seat at a time (users.player). Leaving a group
// closes the seat (left_at) and opens one somewhere else, so the old group keeps its results.
//
// There is no way back from here: restore the backup instead.
migrate((app) => {
  const signedIn = `@request.auth.id != ""`
  const myGroup = `@request.auth.player.group`

  // --- the shared key goes ---------------------------------------------------
  app.delete(app.findCollectionByNameOrId("week_scores")) // weeks now depend on the group's time zone
  app.db().newQuery("DELETE FROM devices").execute() // every phone gets a new app
  app.db().newQuery("DELETE FROM users").execute()

  const users = app.findCollectionByNameOrId("users")
  users.passwordAuth.enabled = false
  users.passwordAuth.identityFields = ["email"]
  users.removeIndex("idx_users_username")
  users.fields.removeByName("username")
  // Google's number for this person in this app. The only thing we keep from their Google account.
  users.fields.add(new TextField({ name: "google_sub", required: true, hidden: true, max: 255 }))
  users.fields.add(new NumberField({ name: "terms_version", onlyInt: true }))
  users.fields.add(new DateField({ name: "terms_at" }))
  users.addIndex("idx_users_google_sub", true, "google_sub", "")
  users.listRule = "id = @request.auth.id"
  users.viewRule = "id = @request.auth.id"
  app.save(users)

  // --- groups ------------------------------------------------------------------
  const groups = new Collection({
    type: "base",
    name: "groups",
    listRule: null,
    viewRule: null,
    createRule: null,
    updateRule: null,
    deleteRule: null,
    fields: [
      { name: "name", type: "text", max: 40 },
      { name: "timezone", type: "text", required: true, max: 64 },
      { name: "invite_code", type: "text", required: true, max: 16 },
      { name: "results_week", type: "text", hidden: true, max: 10 }, // the last week whose winner was announced
      { name: "created", type: "autodate", onCreate: true },
      { name: "updated", type: "autodate", onCreate: true, onUpdate: true },
    ],
    indexes: ["CREATE UNIQUE INDEX idx_groups_invite_code ON groups (invite_code)"],
  })
  app.save(groups)

  // --- players -----------------------------------------------------------------
  const players = app.findCollectionByNameOrId("players")
  players.fields.add(new RelationField({ name: "group", collectionId: groups.id, maxSelect: 1, cascadeDelete: true }))
  players.fields.add(new RelationField({ name: "user", collectionId: users.id, maxSelect: 1, cascadeDelete: true })) // empty for pets
  players.fields.add(new DateField({ name: "left_at" })) // empty while they are in the group
  players.fields.add(new BoolField({ name: "walks" })) // a pet that has to go out
  players.fields.add(new TextField({ name: "claim_code", hidden: true, max: 16 }))
  players.fields.getByName("photo").protected = true
  players.fields.getByName("kind").values = ["human", "dog", "pet"]
  app.save(players)

  users.fields.add(new RelationField({ name: "player", collectionId: players.id, maxSelect: 1 }))
  app.save(users)

  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.add(new RelationField({ name: "group", collectionId: groups.id, maxSelect: 1, cascadeDelete: true }))
  app.save(logs)

  // --- the first group ---------------------------------------------------------
  // Whoever played before this keeps everything. A new server starts empty.
  const played = app.countRecords("logs") > 0 || app.countRecords("players", $dbx.exp("kind = 'human' AND name != ''")) > 0
  if (played) {
    app.db().newQuery("DELETE FROM players WHERE name = '' AND id NOT IN (SELECT player FROM logs)").execute()
    const first = new Record(groups)
    first.load({
      name: "Sıçışmatik",
      timezone: "Europe/Istanbul",
      invite_code: $security.randomStringWithAlphabet(8, "ABCDEFGHJKMNPQRSTUVWXYZ23456789"),
    })
    app.save(first)
    app.db().newQuery("UPDATE players SET `group` = {:id}").bind({ id: first.id }).execute()
    app.db().newQuery("UPDATE players SET kind = 'pet', walks = TRUE WHERE kind = 'dog'").execute()
    app.db().newQuery("UPDATE logs SET `group` = {:id}").bind({ id: first.id }).execute()
  } else {
    app.db().newQuery("DELETE FROM players").execute()
  }

  // --- who may see and change what -----------------------------------------------
  // `signedIn` comes first everywhere: without it, a guest's empty id would match a pet's empty user.
  groups.listRule = `${signedIn} && id = ${myGroup}`
  groups.viewRule = groups.listRule
  groups.updateRule = `${groups.listRule} && @request.body.invite_code:isset = false && @request.body.results_week:isset = false`
  app.save(groups)

  players.fields.getByName("group").required = true
  players.fields.getByName("kind").values = ["human", "pet"]
  players.listRule = `${signedIn} && (group = ${myGroup} || user = @request.auth.id)`
  players.viewRule = players.listRule
  players.createRule = `${signedIn} && @request.body.kind = "pet"` // the group is filled in by main.pb.js
  players.updateRule = `${signedIn} && left_at = "" && (user = @request.auth.id || (kind = "pet" && group = ${myGroup}))`
    + ["kind", "group", "user", "left_at", "position", "claim_code"].map((f) => ` && @request.body.${f}:isset = false`).join("")
  players.addIndex("idx_players_group", false, "`group`", "")
  players.addIndex("idx_players_user", true, "`user`", "`user` != '' AND `left_at` = ''")
  app.save(players)

  // Your own logs stay yours after you leave a group. A pet's belong to whoever is in its group.
  logs.fields.getByName("group").required = true
  logs.listRule = `${signedIn} && (group = ${myGroup} || player.user = @request.auth.id)`
  logs.viewRule = logs.listRule
  logs.createRule = `${signedIn} && (player.user = @request.auth.id || (player.kind = "pet" && player.group = ${myGroup}))`
  logs.updateRule = logs.createRule
  logs.addIndex("idx_logs_group_at", false, "`group`, at", "")
  app.save(logs)

  const reactions = app.findCollectionByNameOrId("reactions")
  reactions.listRule = `${signedIn} && log.group = ${myGroup}`
  reactions.viewRule = reactions.listRule
  reactions.createRule = `${signedIn} && player = @request.auth.player && log.group = ${myGroup}`
  reactions.updateRule = reactions.createRule
  app.save(reactions)

  // --- phones ------------------------------------------------------------------
  // They belong to an account, so they follow it from group to group.
  const devices = app.findCollectionByNameOrId("devices")
  devices.fields.removeByName("player")
  devices.fields.add(new RelationField({ name: "user", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true }))
  devices.fields.getByName("dog").name = "pets"
  devices.addIndex("idx_devices_user", false, "`user`", "")
  app.save(devices)

  app.db().newQuery("DELETE FROM nudges").execute()
  const nudges = app.findCollectionByNameOrId("nudges")
  nudges.fields.getByName("kind").values = ["reminder", "pet", "poke"]
  app.save(nudges)

  // --- settings ----------------------------------------------------------------
  const settings = app.settings()
  settings.rateLimits.rules = [
    { label: "*:auth", audience: "@guest", maxRequests: 10, duration: 300 },
    // Many phones on a mobile network can share one address.
    { label: "POST /api/sicmatik/signin", audience: "", maxRequests: 60, duration: 300 },
    { label: "POST /api/sicmatik/group/join", audience: "", maxRequests: 20, duration: 300 },
    { label: "*:create", audience: "", maxRequests: 60, duration: 10 },
    { label: "/api/", audience: "", maxRequests: 300, duration: 10 },
  ]
  app.save(settings)
})
