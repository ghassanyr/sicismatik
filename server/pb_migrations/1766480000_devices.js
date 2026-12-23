/// <reference path="../pb_data/types.d.ts" />

// Phones that get push messages. Every phone shares one key, so tokens can't be read
// through the API at all. They are registered through /api/sicmatik/device in main.pb.js.
migrate((app) => {
  const players = app.findCollectionByNameOrId("players")
  app.save(new Collection({
    type: "base",
    name: "devices",
    listRule: null,
    viewRule: null,
    createRule: null,
    updateRule: null,
    deleteRule: null,
    fields: [
      { name: "player", type: "relation", collectionId: players.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "token", type: "text", required: true, max: 4096 },
      { name: "logs", type: "bool" },
      { name: "overtakes", type: "bool" },
      { name: "results", type: "bool" },
      { name: "created", type: "autodate", onCreate: true },
      { name: "updated", type: "autodate", onCreate: true, onUpdate: true },
    ],
    indexes: ["CREATE UNIQUE INDEX idx_devices_token ON devices (token)"],
  }))
}, (app) => {
  app.delete(app.findCollectionByNameOrId("devices"))
})
