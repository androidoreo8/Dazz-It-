const jwks = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
const encoder = new TextEncoder();
let keys;
let refreshAt = 0;

function check(ok) {
  if (!ok) throw new Error("Authentication failed");
}

function bytes(value) {
  return Uint8Array.from(atob(value.replaceAll("-", "+").replaceAll("_", "/")), c => c.charCodeAt(0));
}

function decode(value) {
  return JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(bytes(value)));
}

async function googleKeys() {
  if (!keys || Date.now() >= refreshAt) {
    const response = await fetch(jwks, { redirect: "error" });
    check(response.ok);
    const ttl = Number(response.headers.get("cache-control")?.match(/max-age=(\d+)/i)?.[1] || 0);
    const age = Number(response.headers.get("age") || 0);
    const data = await response.json();
    check(Array.isArray(data.keys));
    keys = data.keys;
    refreshAt = Date.now() + Math.max(0, Math.min(3600, ttl - age)) * 1000;
  }
  return keys;
}

// Use only Google's fixed signing-key endpoint. Never trust a key URL in a JWT.
export async function verify(token, project, getKeys = googleKeys) {
  check(project && token.length <= 8192 && /^[\w-]+\.[\w-]+\.[\w-]+$/.test(token));
  const [head, body, signature] = token.split(".");
  const h = decode(head);
  check(h.alg === "RS256" && typeof h.kid === "string" && h.kid && !h.crit);
  const jwk = (await getKeys()).find(k => k.kid === h.kid && k.alg === "RS256" && k.kty === "RSA");
  check(jwk);
  const key = await crypto.subtle.importKey("jwk", jwk, algorithm, false, ["verify"]);
  check(await crypto.subtle.verify(algorithm, key, bytes(signature), encoder.encode(head + "." + body)));
  const c = decode(body);
  const now = Math.floor(Date.now() / 1000);
  check(c.iss === "https://securetoken.google.com/" + project && c.aud === project &&
    typeof c.sub === "string" && c.sub.length > 0 && c.sub.length <= 128 &&
    c.firebase?.sign_in_provider === "google.com" && !c.firebase.tenant &&
    Number.isSafeInteger(c.auth_time) && c.auth_time > 0 && c.auth_time <= c.iat &&
    Number.isSafeInteger(c.iat) && c.iat <= now && Number.isSafeInteger(c.exp) && c.exp > now &&
    (c.nbf === undefined || (Number.isSafeInteger(c.nbf) && c.nbf <= now)));
  return c;
}

export async function opaque(value) {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return btoa(String.fromCharCode(...new Uint8Array(digest)));
}

export async function authenticate(request, env, entering) {
  const header = request.headers.get("Authorization");
  check(header?.startsWith("Bearer "));
  const token = header.slice(7);
  const c = await verify(token, env.FIREBASE_PROJECT_ID);
  const uid = await opaque("dazz-off:" + c.aud + ":" + c.sub);
  // Cap calls to Identity Toolkit even if the same account changes networks.
  const limiter = entering ? env.MATCH_ENTRY : env.MATCH_RATE;
  if (!(await limiter.limit({ key: uid })).success) return null;
  if (entering) {
    // Ask the issuing provider about revocation only on entry. Request no profile fields.
    const url = new URL("https://identitytoolkit.googleapis.com/v1/accounts:lookup");
    url.searchParams.set("fields", "users(localId,disabled,validSince)");
    const response = await fetch(url, {
      method: "POST", redirect: "error",
      headers: { "Content-Type": "application/json", "X-Goog-Api-Key": env.FIREBASE_API_KEY },
      body: JSON.stringify({ idToken: token }),
    });
    check(response.ok);
    const account = (await response.json()).users?.[0];
    check(account?.localId === c.sub && !account.disabled &&
      /^\d+$/.test(account.validSince) && Number(account.validSince) <= c.auth_time);
  }
  return uid;
}
