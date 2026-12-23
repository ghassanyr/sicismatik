// Signing in. The first time makes an account, which starts alone in a group of its own.

const HOME = "Europe/Istanbul" // when a phone doesn't say where it is

/** Returns the account, and whether it is a new one. */
function signIn({ token, name, timezone, terms }) {
  const sub = require(`${__hooks}/lib/google.js`).whoIs(token)
  const { isZone } = require(`${__hooks}/lib/time.js`)
  const { newGroup, newSeat } = require(`${__hooks}/lib/groups.js`)
  let id
  let isNew = false
  $app.runInTransaction((app) => {
    let user
    try {
      user = app.findFirstRecordByData("users", "google_sub", sub)
    } catch (_) {
      isNew = true
      user = new Record(app.findCollectionByNameOrId("users"))
      user.set("google_sub", sub)
      user.setRandomPassword() // nobody knows it, and signing in with one is switched off
    }
    if (terms > user.getInt("terms_version")) {
      user.set("terms_version", terms)
      user.set("terms_at", new DateTime())
    }
    app.save(user)
    if (isNew) newSeat(app, user, newGroup(app, isZone(timezone) ? timezone : HOME).id, { name: name.trim().slice(0, 24) })
    id = user.id
  })
  return { user: $app.findRecordById("users", id), isNew }
}

module.exports = { signIn }
