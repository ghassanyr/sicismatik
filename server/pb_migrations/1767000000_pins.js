/// <reference path="../pb_data/types.d.ts" />

// A log can have a pin on the map. 0,0 means that there is none.
migrate((app) => {
  for (const name of ["logs", "reports"]) { // a report has it as it was at that moment, like the note
    const collection = app.findCollectionByNameOrId(name)
    collection.fields.add(new GeoPointField({ name: "pin" }))
    app.save(collection)
  }
}, (app) => {
  for (const name of ["logs", "reports"]) {
    const collection = app.findCollectionByNameOrId(name)
    collection.fields.removeByName("pin")
    app.save(collection)
  }
})
