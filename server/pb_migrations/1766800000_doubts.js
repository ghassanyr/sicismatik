/// <reference path="../pb_data/types.d.ts" />

// Most of the group didn't believe it, so it gets no points. Only lib/doubts.js decides that.
migrate((app) => {
  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.add(new BoolField({ name: "doubted" }))
  app.save(logs)
}, (app) => {
  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.removeByName("doubted")
  app.save(logs)
})
