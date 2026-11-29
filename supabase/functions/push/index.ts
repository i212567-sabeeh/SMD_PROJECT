// LeagueX push sender. The database calls this (through pg_net) with a topic, a title, a body and some data; it signs
// in to Firebase with the service account and sends the message to that topic with FCM's HTTP v1 API.
//
// Secrets (Edge Functions → Secrets):
//   FIREBASE_SERVICE_ACCOUNT  the service account's JSON key, pasted whole
//   PUSH_SECRET               a long random string, also saved in the database's Vault as push_secret
//
// Deploy it with "Verify JWT" off: the database has no user session, and PUSH_SECRET is what protects the function.
// Checked by ../../tests/push-message.test.mjs (node --test).

type ServiceAccount = { project_id: string; client_email: string; private_key: string; token_uri?: string };

/** Each kind of notification goes to its Android channel, so people can silence one kind. */
const CHANNELS: Record<string, string> = {
  reminder: "reminders",
  goal: "scores",
  result: "scores",
  schedule: "schedule",
  announcement: "news",
};

const TOKEN_URL = "https://oauth2.googleapis.com/token";
const TOPIC = /^[a-zA-Z0-9\-_.~%]+$/;

let cached: { token: string; expires: number } | null = null;

/** True only when the request carries the configured shared secret. */
export function authorized(request: Request, secret: string | undefined): boolean {
  return !!secret && request.headers.get("x-push-secret") === secret;
}

/**
 * The FCM message for a push: data only, with the title and body inside, so the app itself always shows it on the
 * kind's channel with a tap that opens the match or announcement (a notification payload would be shown by Android
 * and open the app's start screen instead). Empty data values are left out; FCM wants strings.
 */
export function fcmMessage(topic: string, title: string, body: string, data: Record<string, unknown> | undefined) {
  const values: Record<string, string> = {};
  for (const [key, value] of Object.entries(data ?? {})) {
    if (value !== null && value !== undefined && value !== "") values[key] = String(value);
  }
  const channel = CHANNELS[values.kind ?? ""] ?? "account";
  Object.assign(values, { channel, title, body });
  return { message: { topic, data: values, android: { priority: "HIGH" } } };
}

function base64url(data: ArrayBuffer | string): string {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : new Uint8Array(data);
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

async function signingKey(pem: string): Promise<CryptoKey> {
  const body = pem.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const der = Uint8Array.from(atob(body), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey("pkcs8", der, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
}

/** A Google access token for FCM, from a JWT the service account signs (RS256); kept until shortly before it ends. */
async function accessToken(account: ServiceAccount): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  if (cached && cached.expires - 60 > now) return cached.token;
  const audience = account.token_uri ?? TOKEN_URL;
  const header = base64url(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claims = base64url(JSON.stringify({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/firebase.messaging",
    aud: audience,
    iat: now,
    exp: now + 3600,
  }));
  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    await signingKey(account.private_key),
    new TextEncoder().encode(`${header}.${claims}`),
  );
  const response = await fetch(audience, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: `${header}.${claims}.${base64url(signature)}`,
    }),
  });
  if (!response.ok) throw new Error(`Google refused the service account: ${response.status} ${await response.text()}`);
  const json = await response.json();
  cached = { token: json.access_token, expires: now + (json.expires_in ?? 3600) };
  return cached.token;
}

/** Handles one request from the database: checks the secret and the message, then sends it to Firebase. */
export async function handle(request: Request, env: (name: string) => string | undefined): Promise<Response> {
  if (request.method !== "POST") return new Response("Only POST", { status: 405 });
  if (!authorized(request, env("PUSH_SECRET"))) return new Response("Unauthorized", { status: 401 });

  let payload: { topic?: unknown; title?: unknown; body?: unknown; data?: Record<string, unknown> };
  try {
    payload = await request.json();
  } catch {
    return new Response("The body isn't JSON", { status: 400 });
  }
  const { topic, title, body, data } = payload;
  if (typeof topic !== "string" || !TOPIC.test(topic) || typeof title !== "string") {
    return new Response("A message needs a topic and a title", { status: 400 });
  }

  const raw = env("FIREBASE_SERVICE_ACCOUNT");
  if (!raw) return new Response("FIREBASE_SERVICE_ACCOUNT isn't set", { status: 500 });
  const account = JSON.parse(raw) as ServiceAccount;
  const message = fcmMessage(topic, title, typeof body === "string" ? body : "", data);
  try {
    const sent = await fetch(`https://fcm.googleapis.com/v1/projects/${account.project_id}/messages:send`, {
      method: "POST",
      headers: { Authorization: `Bearer ${await accessToken(account)}`, "Content-Type": "application/json" },
      body: JSON.stringify(message),
    });
    return new Response(await sent.text(), { status: sent.status, headers: { "Content-Type": "application/json" } });
  } catch (error) {
    return new Response(String(error), { status: 502 });
  }
}

// On Supabase (Deno) this file is the function; under Node's test runner it's only imported.
// deno-lint-ignore no-explicit-any
const deno = (globalThis as any).Deno;
if (deno?.serve) deno.serve((request: Request) => handle(request, (name) => deno.env.get(name)));
