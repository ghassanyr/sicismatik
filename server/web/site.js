// Shows one language of a page that has both. Without this script both stay visible.
const languages = document.querySelectorAll("article[data-lang]")
function speak(lang) {
  document.documentElement.lang = lang
  for (const e of document.querySelectorAll("[data-lang]")) e.hidden = e.dataset.lang !== lang
  const title = document.querySelector(`[data-lang="${lang}"] h1`)?.textContent
  if (title && languages.length) document.title = `${title} · Sıçışmatik`
}
for (const button of document.querySelectorAll("[data-speak]")) {
  button.hidden = false
  button.addEventListener("click", () => speak(button.dataset.speak))
}
speak(/^tr\b/i.test(navigator.language) ? "tr" : "en")

// The invite: https://…/j/CODE
const code = document.getElementById("code")
if (code) code.textContent = location.pathname.split("/").pop().toUpperCase().replace(/(.{4})(?=.)/g, "$1 ")
