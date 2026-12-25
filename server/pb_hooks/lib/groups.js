// Seats in groups: taking one, leaving one, and who still sits where.
// Everything here runs inside a transaction, so `app` is that transaction.

const LIMIT = 8 // people and pets together
const CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789" // nothing that looks like something else
const COLORS = ["#E4683A", "#3E8E7E", "#7C6BC4", "#E0A030", "#4A90C2", "#D1495B", "#8DA63F", "#C65FA0"]

const newCode = (length) => $security.randomStringWithAlphabet(length, CODE_CHARS)

const problem = (code, message) => new BadRequestError(message, { group: new ValidationError(code, message) })

/** Everyone who is in the group now. */
function seated(app, group) {
  return app.findRecordsByFilter("players", "group = {:group} && left_at = ''", "position", 0, 0, { group })
}

function find(app, collection, filter, values) {
  try {
    return app.findFirstRecordByFilter(collection, filter, values)
  } catch (_) {
    return null
  }
}

function checkRoom(app, group) {
  if (seated(app, group).length >= LIMIT) throw problem("group_full", `A group has room for ${LIMIT}.`)
}

/** Puts a new player last in the group, in a colour nobody there has yet if possible. */
function place(app, player, group) {
  const others = seated(app, group)
  const taken = others.map((p) => p.getString("color"))
  const free = COLORS.find((c) => !taken.includes(c)) || COLORS[others.length % COLORS.length]
  player.set("group", group)
  player.set("position", 1 + Math.max(0, ...others.map((p) => p.getInt("position"))))
  if (!player.getString("color") || taken.includes(player.getString("color"))) player.set("color", free)
}

function newGroup(app, timezone) {
  const group = new Record(app.findCollectionByNameOrId("groups"))
  group.load({ timezone, invite_code: newCode(8) })
  app.save(group)
  return group
}

/** Someone's photo as { bytes, type }, or null. */
function readPhoto(app, seat) {
  const photo = seat.getString("photo")
  if (!photo) return null
  const files = app.newFilesystem()
  try {
    const reader = files.getReader(`${seat.baseFilesPath()}/${photo}`)
    const bytes = toBytes(reader)
    reader.close()
    return { bytes, type: photo.slice(photo.lastIndexOf(".") + 1) }
  } catch (err) {
    app.logger().warn("photo not read", "error", String(err)) // not worth keeping someone in a group for
    return null
  } finally {
    files.close()
  }
}

/** A copy of it, to put somewhere else. */
function photoOf(app, seat) {
  const photo = readPhoto(app, seat)
  return photo && $filesystem.fileFromBytes(photo.bytes, `photo.${photo.type}`)
}

/** What someone takes along to their next seat. */
const profileOf = (app, seat) => ({ name: seat.getString("name"), color: seat.getString("color"), photo: photoOf(app, seat) })

function sit(app, user, seat) {
  seat.set("user", user.id)
  app.save(seat)
  user.set("player", seat.id)
  app.save(user)
  return seat
}

function newSeat(app, user, group, profile) {
  const seat = new Record(app.findCollectionByNameOrId("players"))
  seat.load({ kind: "human", name: profile.name || "", color: profile.color || "" })
  if (profile.photo) seat.set("photo", profile.photo)
  place(app, seat, group)
  return sit(app, user, seat)
}

/** Gets up. With logs the seat stays behind for the old results, without them nobody needs it. */
function vacate(app, seat) {
  const group = seat.getString("group")
  close(app, seat)
  sweep(app, group)
}

/** After the last one out. Nobody can see the pets any more, and an empty group is no use to anyone. */
function sweep(app, group) {
  if (seated(app, group).some((p) => p.getString("kind") === "human")) return
  for (const pet of app.findRecordsByFilter("players", "group = {:group} && kind = 'pet'", "", 0, 0, { group })) app.delete(pet)
  if (app.countRecords("players", $dbx.hashExp({ group })) === 0) app.delete(app.findRecordById("groups", group))
}

function close(app, seat) {
  if (app.countRecords("logs", $dbx.hashExp({ player: seat.id })) === 0) {
    app.delete(seat)
    return
  }
  seat.set("left_at", new DateTime())
  app.save(seat)
}

const seatOf = (app, userId) => app.findRecordById("players", app.findRecordById("users", userId).getString("player"))

/** Swaps someone's seat for another one: first out, then in, because nobody can have two. */
function move(app, userId, take) {
  const seat = seatOf(app, userId)
  const profile = profileOf(app, seat)
  vacate(app, seat)
  return take(app.findRecordById("users", userId), profile)
}

/** With a group's invite code, or with a code that claims a seat that was already played on. */
function join(app, userId, typed) {
  const code = typed.toUpperCase().replace(/[^A-Z0-9]/g, "")
  const unknown = () => problem("code_unknown", "No group has this code.")
  if (code === "") throw unknown()

  const claimed = find(app, "players", "claim_code = {:code} && user = '' && left_at = ''", { code })
  if (claimed) {
    return move(app, userId, (user) => {
      claimed.set("claim_code", "")
      return sit(app, user, claimed)
    })
  }

  const group = find(app, "groups", "invite_code = {:code}", { code })
  if (!group) throw unknown()
  const now = seatOf(app, userId)
  if (now.getString("group") === group.id) return now
  checkRoom(app, group.id)
  const before = find(app, "players", "group = {:group} && user = {:user}", { group: group.id, user: userId })
  return move(app, userId, (user, profile) => {
    if (!before) return newSeat(app, user, group.id, profile)
    before.set("left_at", "")
    before.set("name", profile.name)
    if (profile.photo) before.set("photo", profile.photo)
    return sit(app, user, before)
  })
}

/** Out of the group and on alone, with the same clock. */
function leave(app, userId) {
  const { timezone } = groupOf(app, userId)
  return move(app, userId, (user, profile) => newSeat(app, user, newGroup(app, timezone).id, profile))
}

function groupOf(app, userId) {
  const group = app.findRecordById("groups", seatOf(app, userId).getString("group"))
  return { id: group.id, timezone: group.getString("timezone") }
}

/** Takes someone else, or a pet, out of the group. They can't come back with the old code. */
function remove(app, userId, playerId) {
  const mine = seatOf(app, userId)
  const seat = find(app, "players", "id = {:id} && group = {:group} && left_at = ''", { id: playerId, group: mine.getString("group") })
  if (!seat || seat.id === mine.id) throw problem("player_unknown", "That player isn't in your group.")
  const removed = { id: seat.id, name: seat.getString("name"), user: seat.getString("user"), group: mine.getString("group"), by: mine }
  if (removed.user) leave(app, removed.user)
  else close(app, seat)
  if (seat.getString("kind") === "human") renewCode(app, removed.group)
  return removed
}

function renewCode(app, groupId) {
  const group = app.findRecordById("groups", groupId)
  group.set("invite_code", newCode(8))
  app.save(group)
  return group.getString("invite_code")
}

module.exports = { LIMIT, newCode, checkRoom, place, newGroup, newSeat, seatOf, seated, sweep, readPhoto, photoOf, join, leave, remove, renewCode }
