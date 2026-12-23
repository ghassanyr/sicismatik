// Checks the token a phone gets when someone signs in with Google. It says who they are, and that
// Google itself says so, for this app and not for another one.
//
// GOOGLE_CLIENT_ID is the "web" client ID of our Google project, which the app asks its tokens for.

const ISSUERS = ["https://accounts.google.com", "accounts.google.com"]
const TIMEOUT = 5
const PAUSE = 60 // seconds before asking Google for its certificates again, however many bad tokens arrive

function certificates(now, again) {
  const saved = JSON.parse($app.store().get("google_certs") || "null")
  if (saved && (again ? now - saved.at < PAUSE : saved.until > now)) return again ? [] : saved.certs
  const res = $http.send({ url: $os.getenv("GOOGLE_CERTS_URL") || "https://www.googleapis.com/oauth2/v1/certs", timeout: TIMEOUT })
  if (res.statusCode !== 200) throw new Error(`Google's certificates: ${res.statusCode}`)
  const age = /max-age=(\d+)/.exec(String((res.headers["Cache-Control"] || [])[0]))
  const certs = Object.values(res.json)
  $app.store().set("google_certs", JSON.stringify({ certs, at: now, until: now + (age ? Number(age[1]) : 3600) }))
  return certs
}

function signedByOneOf(certs, hash, signature) {
  return certs.some((cert) => {
    try {
      $os.cmd("sh", `${__hooks}/lib/verify-jwt.sh`, hash, signature, cert).run()
      return true
    } catch (_) {
      return false
    }
  })
}

/** Google's number for whoever signed in. Throws when the token is not genuine, not for us, or too old. */
function whoIs(token) {
  const refused = () => new BadRequestError("Sign-in refused.", { token: new ValidationError("token_invalid", "Google didn't confirm this sign-in.") })
  const parts = /^([\w-]+\.[\w-]+)\.([\w-]+)$/.exec(token)
  const audience = $os.getenv("GOOGLE_CLIENT_ID")
  if (!audience) throw new Error("GOOGLE_CLIENT_ID is not set")
  if (!parts || token.length > 8192) throw refused()

  const now = Math.floor(Date.now() / 1000)
  let claims
  try {
    claims = $security.parseUnverifiedJWT(token)
  } catch (_) {
    throw refused() // unreadable or expired
  }
  // The cheap checks first. None of it counts until the signature is checked below.
  if (claims.aud !== audience || !ISSUERS.includes(claims.iss) || !(claims.exp > now) || !claims.sub) throw refused()

  const hash = $security.sha256(parts[1])
  // Google changes its keys every few days, so a new one may not be in our copy yet.
  if (!signedByOneOf(certificates(now, false), hash, parts[2]) && !signedByOneOf(certificates(now, true), hash, parts[2])) throw refused()
  return String(claims.sub)
}

module.exports = { whoIs }
