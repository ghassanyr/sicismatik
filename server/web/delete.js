// Google says who is asking, and the server checks that with Google's token.
const $ = (id) => document.getElementById(id)
const cards = ["google", "choose", "sure", "done", "unknown", "failed"]
const show = (...ids) => { for (const id of cards) $(id).hidden = !ids.includes(id) }
let token = ""

async function send(what) {
  const buttons = document.querySelectorAll(".card button")
  for (const b of buttons) b.disabled = true
  try {
    const res = await fetch(`/api/sicmatik/account/${what}`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ token }) })
    if (res.ok) return res
    const code = (await res.json().catch(() => null))?.data?.token?.code
    if (code === "account_unknown") show("google", "unknown")
    else show("failed")
  } catch {
    show("failed")
  } finally {
    for (const b of buttons) b.disabled = false
  }
  return null
}

$("download").addEventListener("click", async () => {
  const res = await send("data")
  if (!res) return
  const link = Object.assign(document.createElement("a"), { href: URL.createObjectURL(await res.blob()), download: "sicismatik.json" })
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 60_000)
})
$("ask").addEventListener("click", () => show("sure"))
$("cancel").addEventListener("click", () => show("choose"))
$("delete").addEventListener("click", async () => { if (await send("delete")) show("done") })

// Without Google's button there is still the email address.
async function start() {
  const { client } = await (await fetch("/api/sicmatik/google")).json()
  if (!client) return
  await new Promise((resolve, reject) => {
    document.head.append(Object.assign(document.createElement("script"), { src: "https://accounts.google.com/gsi/client", onload: resolve, onerror: reject }))
  })
  google.accounts.id.initialize({ client_id: client, callback: (answer) => { token = answer.credential; show("choose") } })
  google.accounts.id.renderButton(document.querySelector("#google .google"), { size: "large", shape: "pill", text: "continue_with", locale: document.documentElement.lang })
  show("google")
}
start().catch(() => {})
