/// <reference path="../pb_data/types.d.ts" />

// Three more things a phone can ask for. Phones with an older app never ask, so they get none.
// `nudges` remembers what was sent, to keep reminders to one a day and pokes a few hours apart.
migrate((app) => {
  const devices = app.findCollectionByNameOrId("devices")
  for (const name of ["reminders", "dog", "pokes"]) devices.fields.add(new BoolField({ name }))
  app.save(devices)

  const players = app.findCollectionByNameOrId("players")
  app.save(new Collection({
    type: "base",
    name: "nudges",
    listRule: null,
    viewRule: null,
    createRule: null,
    updateRule: null,
    deleteRule: null,
    fields: [
      { name: "player", type: "relation", collectionId: players.id, required: true, maxSelect: 1, cascadeDelete: true },
      { name: "sender", type: "relation", collectionId: players.id, maxSelect: 1, cascadeDelete: true },
      { name: "kind", type: "select", values: ["reminder", "dog", "poke"], required: true, maxSelect: 1 },
      { name: "at", type: "number", required: true, onlyInt: true },
    ],
    indexes: ["CREATE INDEX idx_nudges_player ON nudges (player, kind, at)"],
  }))
}, (app) => {
  app.delete(app.findCollectionByNameOrId("nudges"))
  const devices = app.findCollectionByNameOrId("devices")
  for (const name of ["reminders", "dog", "pokes"]) devices.fields.removeByName(name)
  app.save(devices)
})
