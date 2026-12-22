/// <reference path="../pb_data/types.d.ts" />

migrate((app) => {
  // There are no personal accounts. Every phone signs in as one shared "group"
  // user with a key built into the app, then picks which player it belongs to.
  const signedIn = `@request.auth.id != ""`

  const autodates = [
    { name: "created", type: "autodate", onCreate: true },
    { name: "updated", type: "autodate", onCreate: true, onUpdate: true },
  ]

  // --- group key -----------------------------------------------------------
  const users = app.findCollectionByNameOrId("users")
  users.listRule = null
  users.viewRule = null
  users.createRule = null
  users.updateRule = null // so nobody can lock the others out
  users.deleteRule = null
  users.fields.removeByName("avatar")
  users.fields.removeByName("name")
  users.fields.add(new TextField({ name: "username", required: true, max: 24 }))
  users.fields.getByName("email").required = false
  users.addIndex("idx_users_username", true, "username", "")
  users.passwordAuth.enabled = true
  users.passwordAuth.identityFields = ["username"]
  users.authToken.duration = 60 * 60 * 24 * 365
  users.authAlert.enabled = false
  app.save(users)

  // --- players -------------------------------------------------------------
  const players = new Collection({
    type: "base",
    name: "players",
    listRule: signedIn,
    viewRule: signedIn,
    createRule: null,
    updateRule: `${signedIn} && @request.body.kind:isset = false`,
    deleteRule: null,
    fields: [
      { name: "name", type: "text", max: 24 }, // empty = free spot
      { name: "kind", type: "select", values: ["human", "dog"], required: true, maxSelect: 1 },
      { name: "color", type: "text", pattern: "^#[0-9a-fA-F]{6}$" },
      {
        name: "photo", type: "file", maxSelect: 1, maxSize: 1024 * 1024,
        mimeTypes: ["image/jpeg", "image/png", "image/webp"],
      },
      { name: "position", type: "number", onlyInt: true },
      ...autodates,
    ],
  })
  app.save(players)
  for (const [position, kind, name, color] of [
    [1, "human", "", "#E4683A"],
    [2, "human", "", "#3E8E7E"],
    [3, "human", "", "#7C6BC4"],
    [4, "dog", "Jc", "#E0A030"],
  ]) {
    const player = new Record(players)
    player.load({ position, kind, name, color })
    app.save(player)
  }

  // --- logs ----------------------------------------------------------------
  const logs = new Collection({
    type: "base",
    name: "logs",
    listRule: signedIn,
    viewRule: signedIn,
    createRule: signedIn,
    updateRule: signedIn,
    deleteRule: null, // deletes are the `deleted` flag, so offline phones learn about them
    fields: [
      { name: "player", type: "relation", collectionId: players.id, required: true, maxSelect: 1, cascadeDelete: true },
      // Whose phone it came from: differs from `player` when someone logs for the dog.
      { name: "by", type: "relation", collectionId: players.id, maxSelect: 1 },
      { name: "type", type: "select", values: ["shit", "piss"], required: true, maxSelect: 1 },
      { name: "at", type: "date", required: true },
      { name: "deleted", type: "bool" },
      { name: "rating", type: "number", onlyInt: true, min: 1, max: 5 },
      { name: "size", type: "select", values: ["small", "medium", "large", "legendary"], maxSelect: 1 },
      { name: "duration", type: "number", onlyInt: true, min: 1, max: 14400 },
      { name: "note", type: "text", max: 140 },
      ...autodates,
    ],
    indexes: [
      "CREATE INDEX idx_logs_updated ON logs (updated)",
      "CREATE INDEX idx_logs_player_at ON logs (player, at)",
    ],
  })
  app.save(logs)

  // --- reactions -----------------------------------------------------------
  app.save(new Collection({
    type: "base",
    name: "reactions",
    listRule: signedIn,
    viewRule: signedIn,
    createRule: signedIn,
    updateRule: signedIn,
    deleteRule: null,
    fields: [
      { name: "log", type: "relation", collectionId: logs.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "player", type: "relation", collectionId: players.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "emoji", type: "text", required: true, max: 16 },
      { name: "deleted", type: "bool" },
      ...autodates,
    ],
    indexes: [
      "CREATE UNIQUE INDEX idx_reactions_log_player ON reactions (log, player)",
      "CREATE INDEX idx_reactions_updated ON reactions (updated)",
    ],
  }))

  // --- weekly scores -------------------------------------------------------
  // Weeks start Monday 00:00 Istanbul time (UTC+3 all year).
  // Keep the 3/1 points in step with Scoring.kt in the app.
  app.save(new Collection({
    type: "view",
    name: "week_scores",
    listRule: signedIn,
    viewRule: signedIn,
    viewQuery: `
      SELECT
        (l.player || '_' || date(l.at, '+3 hours', 'weekday 0', '-6 days')) AS id,
        l.player AS player,
        CAST(date(l.at, '+3 hours', 'weekday 0', '-6 days') AS TEXT) AS week,
        CAST(SUM(l.type = 'shit') AS INTEGER) AS shits,
        CAST(SUM(l.type = 'piss') AS INTEGER) AS pisses,
        CAST(SUM(CASE l.type WHEN 'shit' THEN 3 ELSE 1 END) AS INTEGER) AS points
      FROM logs l
      WHERE l.deleted = FALSE
      GROUP BY l.player, date(l.at, '+3 hours', 'weekday 0', '-6 days')
    `,
  }))

  // --- settings ------------------------------------------------------------
  const settings = app.settings()
  settings.meta.appName = "Sıçmatik"
  settings.trustedProxy.headers = ["X-Real-IP"] // set by nginx, the only way in
  settings.backups.cron = "0 1 * * *" // 04:00 Istanbul
  settings.backups.cronMaxKeep = 7
  settings.rateLimits.enabled = true
  settings.rateLimits.rules = [
    { label: "*:auth", audience: "@guest", maxRequests: 10, duration: 300 },
    { label: "*:create", audience: "", maxRequests: 60, duration: 10 },
    { label: "/api/", audience: "", maxRequests: 300, duration: 10 },
  ]
  app.save(settings)
}, (app) => {
  for (const name of ["week_scores", "reactions", "logs", "players"]) {
    app.delete(app.findCollectionByNameOrId(name))
  }
})
