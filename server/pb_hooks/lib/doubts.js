// When most of the group calls bullshit on a log, it gets no points.
// A doubt is a reaction, so everyone has one per log and can take it back.

const DOUBT = "🤥" // the same as in Crew.kt in the app
const LEAST = 2 // or else one person alone could decide it
const FINAL_AFTER = 48 * 60 * 60 // seconds, as long as a log's time can change

/** Counts again whether this log is believed. */
function judge(logId, now) {
  let author = ""
  $app.runInTransaction((app) => {
    const log = app.findRecordById("logs", logId)
    if (log.getBool("deleted") || log.getDateTime("at").unix() < now - FINAL_AFTER) return
    const by = log.getString("by") || log.getString("player")
    const voters = app
      .findRecordsByFilter("players", "group = {:group} && left_at = '' && user != '' && id != {:by}", "", 0, 0, { group: log.getString("group"), by })
      .map((p) => p.id)
    const doubts = app
      .findRecordsByFilter("reactions", "log = {:log} && emoji = {:emoji} && deleted = false", "", 0, 0, { log: logId, emoji: DOUBT })
      .filter((r) => voters.includes(r.getString("player"))).length
    const doubted = doubts >= LEAST && doubts * 2 > voters.length
    if (doubted === log.getBool("doubted")) return
    log.set("doubted", doubted)
    app.save(log)
    author = by
  })
  if (author) require(`${__hooks}/lib/push.js`).judged(author) // the others hear of it like of any other change
}

module.exports = { DOUBT, judge }
