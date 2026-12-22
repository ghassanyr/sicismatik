/// <reference path="../pb_data/types.d.ts" />

migrate((app) => {
  const signedIn = `@request.auth.id != ""`
  const own = `@request.auth.id != "" && user = @request.auth.id`
  // Updates may touch a record only if it is yours and stays yours.
  const ownAndStaysOwn = `${own} && (@request.body.user:isset = false || @request.body.user = user)`

  const autodates = [
    { name: "created", type: "autodate", onCreate: true },
    { name: "updated", type: "autodate", onCreate: true, onUpdate: true },
  ]

  // --- players -------------------------------------------------------------
  const users = app.findCollectionByNameOrId("users")
  users.listRule = signedIn
  users.viewRule = signedIn
  users.createRule = null // no sign-up, see the "player" command in main.pb.js
  users.updateRule = `id = @request.auth.id`
  users.deleteRule = null
  users.fields.removeByName("avatar")
  users.fields.add(new TextField({ name: "username", required: true, min: 2, max: 24, pattern: "^[a-z0-9_]+$" }))
  users.fields.add(new TextField({ name: "emoji", max: 16 }))
  users.fields.add(new TextField({ name: "color", pattern: "^#[0-9a-fA-F]{6}$" }))
  users.fields.getByName("name").required = true
  users.fields.getByName("name").max = 24
  users.fields.getByName("email").required = false
  users.addIndex("idx_users_username", true, "username", "")
  users.passwordAuth.enabled = true
  users.passwordAuth.identityFields = ["username"]
  users.authToken.duration = 60 * 60 * 24 * 365
  users.authAlert.enabled = false
  app.save(users)

  // --- logs ----------------------------------------------------------------
  const logs = new Collection({
    type: "base",
    name: "logs",
    listRule: signedIn,
    viewRule: signedIn,
    createRule: own,
    updateRule: ownAndStaysOwn,
    deleteRule: null, // deletes are the `deleted` flag, so offline phones learn about them
    fields: [
      { name: "user", type: "relation", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true },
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
      "CREATE INDEX idx_logs_user_at ON logs (user, at)",
    ],
  })
  app.save(logs)

  // --- reactions -----------------------------------------------------------
  app.save(new Collection({
    type: "base",
    name: "reactions",
    listRule: signedIn,
    viewRule: signedIn,
    createRule: own,
    updateRule: `${ownAndStaysOwn} && (@request.body.log:isset = false || @request.body.log = log)`,
    deleteRule: null,
    fields: [
      { name: "log", type: "relation", collectionId: logs.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "user", type: "relation", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "emoji", type: "text", required: true, max: 16 },
      { name: "deleted", type: "bool" },
      ...autodates,
    ],
    indexes: [
      "CREATE UNIQUE INDEX idx_reactions_log_user ON reactions (log, user)",
      "CREATE INDEX idx_reactions_updated ON reactions (updated)",
    ],
  }))

  // --- push devices --------------------------------------------------------
  app.save(new Collection({
    type: "base",
    name: "devices",
    listRule: own,
    viewRule: own,
    createRule: own,
    updateRule: ownAndStaysOwn,
    deleteRule: own,
    fields: [
      { name: "user", type: "relation", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "token", type: "text", required: true, max: 4096 },
      ...autodates,
    ],
    indexes: ["CREATE UNIQUE INDEX idx_devices_token ON devices (token)"],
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
        (l.user || '_' || date(l.at, '+3 hours', 'weekday 0', '-6 days')) AS id,
        l.user AS user,
        CAST(date(l.at, '+3 hours', 'weekday 0', '-6 days') AS TEXT) AS week,
        CAST(SUM(l.type = 'shit') AS INTEGER) AS shits,
        CAST(SUM(l.type = 'piss') AS INTEGER) AS pisses,
        CAST(SUM(CASE l.type WHEN 'shit' THEN 3 ELSE 1 END) AS INTEGER) AS points
      FROM logs l
      WHERE l.deleted = FALSE
      GROUP BY l.user, date(l.at, '+3 hours', 'weekday 0', '-6 days')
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
  for (const name of ["week_scores", "devices", "reactions", "logs"]) {
    app.delete(app.findCollectionByNameOrId(name))
  }
})
