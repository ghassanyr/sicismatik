/// <reference path="../pb_data/types.d.ts" />

// What it takes to let in people we don't know: they can report and block each other, and we can act on it.
migrate((app) => {
  const users = app.findCollectionByNameOrId("users")
  users.fields.add(new BoolField({ name: "moderator", hidden: true })) // hears about new reports
  users.fields.add(new BoolField({ name: "banned", hidden: true }))
  app.save(users)

  // Through /api/sicmatik/block. Only you see whom you blocked.
  app.save(new Collection({
    type: "base",
    name: "blocks",
    listRule: `@request.auth.id != "" && user = @request.auth.id`,
    viewRule: null,
    createRule: null,
    updateRule: null,
    deleteRule: null,
    fields: [
      { name: "user", type: "relation", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "blocked", type: "relation", collectionId: users.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "created", type: "autodate", onCreate: true },
    ],
    indexes: ["CREATE UNIQUE INDEX idx_blocks_user_blocked ON blocks (user, blocked)"],
  }))

  // Through /api/sicmatik/report. Nobody can read these back.
  app.save(new Collection({
    type: "base",
    name: "reports",
    listRule: null,
    viewRule: null,
    createRule: null,
    updateRule: null,
    deleteRule: null,
    fields: [
      { name: "reporter", type: "relation", collectionId: users.id, maxSelect: 1 },
      // Who is behind it. Empty for a pet's name or photo, because anyone in the group can change those.
      { name: "user", type: "relation", collectionId: users.id, maxSelect: 1, cascadeDelete: true },
      { name: "player", type: "relation", collectionId: app.findCollectionByNameOrId("players").id, maxSelect: 1 },
      { name: "log", type: "relation", collectionId: app.findCollectionByNameOrId("logs").id, maxSelect: 1 },
      { name: "reason", type: "select", values: ["photo", "name", "note", "harassment", "underage", "other"], required: true, maxSelect: 1 },
      { name: "text", type: "text", max: 500 },
      // As it was at that moment, because it may be changed by the time someone looks.
      { name: "name", type: "text", max: 24 },
      { name: "note", type: "text", max: 140 },
      { name: "photo", type: "file", maxSelect: 1, maxSize: 1024 * 1024, protected: true },
      { name: "closed", type: "date" },
      { name: "outcome", type: "text", max: 16 },
      { name: "created", type: "autodate", onCreate: true },
    ],
    indexes: ["CREATE INDEX idx_reports_closed ON reports (closed)"],
  }))

  const settings = app.settings()
  settings.rateLimits.rules = [
    { label: "*:auth", audience: "@guest", maxRequests: 10, duration: 300 },
    // Many phones on a mobile network can share one address.
    { label: "POST /api/sicmatik/signin", audience: "", maxRequests: 60, duration: 300 },
    { label: "POST /api/sicmatik/group/join", audience: "", maxRequests: 20, duration: 300 },
    { label: "POST /api/sicmatik/report", audience: "", maxRequests: 20, duration: 300 },
    { label: "POST /api/sicmatik/account/delete", audience: "", maxRequests: 20, duration: 300 },
    { label: "POST /api/sicmatik/account/data", audience: "", maxRequests: 20, duration: 300 },
    { label: "*:create", audience: "", maxRequests: 60, duration: 10 },
    { label: "/api/", audience: "", maxRequests: 300, duration: 10 },
  ]
  app.save(settings)
}, (app) => {
  app.delete(app.findCollectionByNameOrId("reports"))
  app.delete(app.findCollectionByNameOrId("blocks"))
  const users = app.findCollectionByNameOrId("users")
  for (const name of ["moderator", "banned"]) users.fields.removeByName(name)
  app.save(users)
})
