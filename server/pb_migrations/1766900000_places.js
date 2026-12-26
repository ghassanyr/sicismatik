/// <reference path="../pb_data/types.d.ts" />

// A log can say where it happened, and friends can give that place stars.
migrate((app) => {
  const logs = app.findCollectionByNameOrId("logs")
  logs.fields.add(new TextField({ name: "place", max: 60 }))
  app.save(logs)

  // Next to the emoji, because both are what one person thinks of one log. Either can be there without the other.
  const reactions = app.findCollectionByNameOrId("reactions")
  reactions.fields.getByName("emoji").required = false
  reactions.fields.add(new NumberField({ name: "stars", onlyInt: true, min: 1, max: 5 }))
  app.save(reactions)

  const reports = app.findCollectionByNameOrId("reports")
  reports.fields.add(new TextField({ name: "place", max: 60 })) // as it was at that moment, like the note
  app.save(reports)
}, (app) => {
  app.db().newQuery("DELETE FROM reactions WHERE emoji = ''").execute()
  const reactions = app.findCollectionByNameOrId("reactions")
  reactions.fields.getByName("emoji").required = true
  reactions.fields.removeByName("stars")
  app.save(reactions)
  for (const name of ["logs", "reports"]) {
    const collection = app.findCollectionByNameOrId(name)
    collection.fields.removeByName("place")
    app.save(collection)
  }
})
