// What the push function sends to Firebase, checked with Node's test runner (Node 22.18+ reads the TypeScript):
//   node --test supabase/tests/push-message.test.mjs
import assert from "node:assert/strict";
import { test } from "node:test";
import { authorized, fcmMessage } from "../functions/push/index.ts";

test("a push is data-only, so the app shows it and a tap opens what it's about", () => {
  const sent = fcmMessage("c_abc_scores", "MAR 1–0 RAW", "Goal", { kind: "goal", match_id: "m1", announcement_id: null, competition_id: "abc" });
  assert.equal(sent.message.topic, "c_abc_scores");
  assert.equal(sent.message.notification, undefined, "a notification payload would let Android open the app's start screen instead");
  assert.equal(sent.message.android.priority, "HIGH");
  assert.deepEqual(sent.message.data, { kind: "goal", match_id: "m1", competition_id: "abc", channel: "scores", title: "MAR 1–0 RAW", body: "Goal" });
});

test("each kind goes to its channel, and anything else to the account channel", () => {
  assert.equal(fcmMessage("t", "x", "y", { kind: "reminder" }).message.data.channel, "reminders");
  assert.equal(fcmMessage("t", "x", "y", { kind: "announcement" }).message.data.channel, "news");
  assert.equal(fcmMessage("t", "x", "y", { kind: "invite" }).message.data.channel, "account");
});

test("only the shared secret gets in", () => {
  const request = (secret) => new Request("https://x.supabase.co/functions/v1/push", { method: "POST", headers: secret ? { "x-push-secret": secret } : {} });
  assert.equal(authorized(request("s3cret"), "s3cret"), true);
  assert.equal(authorized(request("wrong"), "s3cret"), false);
  assert.equal(authorized(request(null), "s3cret"), false);
  assert.equal(authorized(request("anything"), undefined), false, "no secret configured means nobody");
});
