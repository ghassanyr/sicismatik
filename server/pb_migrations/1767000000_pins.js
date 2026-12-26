/// <reference path="../pb_data/types.d.ts" />

// A log can have a pin on the map. 0,0 means that there is none.
migrate((app) => {
  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.add(new GeoPointField({ name: "pin" }))
  app.save(logs)
}, (app) => {
  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.removeByName("pin")
  app.save(logs)
})
