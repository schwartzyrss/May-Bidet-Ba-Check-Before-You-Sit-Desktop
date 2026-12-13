import test from "node:test";
import assert from "node:assert/strict";

// Minimal browser globals so supabaseClient.js can be unit-tested cleanly in Node
const memStorage = new Map();
globalThis.localStorage = {
  getItem: (k) => (memStorage.has(k) ? memStorage.get(k) : null),
  setItem: (k, v) => memStorage.set(k, String(v)),
  removeItem: (k) => memStorage.delete(k),
  clear: () => memStorage.clear()
};
globalThis.window = { MAYBIDETBA_CONFIG: {} };

const client = await import("../supabaseClient.js");

test("slugify normalizes accents, symbols, and whitespace", () => {
  assert.equal(client.slugify("SM Megamall Mandaluyong"), "sm-megamall-mandaluyong");
  assert.equal(client.slugify("  Café Niño — BGC!  "), "cafe-nino-bgc");
});

test("computeMetrics applies 40/30/30 weights and bidet status overrides", () => {
  const elite = client.computeMetrics({
    bidet_status: "WORKING",
    reviews: [{ poopability_rating: 5, cleanliness_rating: 5, water_pressure_rating: 4 }]
  });
  assert.equal(elite.weighted, 4.7);
  assert.equal(elite.badge, "Elite Throne");

  const broken = client.computeMetrics({
    bidet_status: "BROKEN",
    reviews: [{ poopability_rating: 5, cleanliness_rating: 5, water_pressure_rating: 5 }]
  });
  assert.equal(broken.badge, "Emergency Only");

  const unrated = client.computeMetrics({ bidet_status: "WORKING", reviews: [] });
  assert.equal(unrated.badge, "Unrated");
  assert.equal(unrated.count, 0);
});

test("saveSupabaseConfig enforces secret hygiene", () => {
  memStorage.clear();
  assert.throws(
    () => client.saveSupabaseConfig("https://example.supabase.co", "sb_secret_leaked_key"),
    /SECRET HYGIENE/i
  );
  client.saveSupabaseConfig("https://example.supabase.co/", "sb_publishable_safe_123");
  assert.equal(client.getSupabaseConfig().url, "https://example.supabase.co");
  assert.equal(client.isSupabaseConnected(), true);
  memStorage.clear();
});

test("createRestroomEntry validates required fields and PHP 0-9999.99 entry fee", async () => {
  memStorage.clear();
  await assert.rejects(
    () => client.createRestroomEntry({ venue_name: "", floor_level: "2F", landmark_hint: "Food court", fee_php: 0 }),
    /Venue name is required/
  );
  await assert.rejects(
    () => client.createRestroomEntry({ venue_name: "Mall", floor_level: "2F", landmark_hint: "Food court", fee_php: -5 }),
    /Entry fee must be between/
  );
  await assert.rejects(
    () => client.createRestroomEntry({ venue_name: "Mall", floor_level: "2F", landmark_hint: "Food court", fee_php: 10000 }),
    /Entry fee must be between/
  );
});

test("offline member registration, sign-in, favorites, review, and flag work end-to-end", async () => {
  memStorage.clear();
  assert.equal(client.isSupabaseConnected(), false);

  const member = await client.registerMember("Alex Rivera", "alex_r", "secret123");
  assert.equal(member.username, "alex_r");
  assert.equal(member.authProvider, "local");
  assert.equal(client.isLocalUsernameTaken("alex_r"), true);
  assert.equal(client.isLocalUsernameTaken("alex_r99"), false);
  assert.equal(client.isLocalUsernameTaken("alex@example.com"), false);
  await assert.rejects(() => client.sendMagicLink("not-an-email"), /valid email/);

  await client.signOutMember();
  assert.equal(client.getActiveMember(), null);

  const signedIn = await client.signInMember("alex_r", "secret123");
  assert.equal(signedIn.displayName, "Alex Rivera");

  const created = await client.createRestroomEntry({
    venue_name: "Test Mall",
    venue_category: "MALL",
    city: "Makati",
    province: "Metro Manila",
    floor_level: "2F",
    landmark_hint: "Near Cinema",
    gender_access: "ALL_GENDER",
    bidet_status: "WORKING",
    fee_php: 10,
    has_tissue: true,
    has_soap: true,
    has_working_lock: true,
    has_aircon: true,
    is_pwd_accessible: true
  });
  assert.ok(created.id.startsWith("local-"));

  const addedFav = await client.toggleFavoriteEntry("alex_r", created.id);
  assert.equal(addedFav, true);
  assert.equal(client.getFavorites("alex_r").has(created.id), true);

  await client.submitReviewEntry(
    created,
    { poopability: 5, cleanliness: 4, pressure: 5, crowd: "QUIET", notes: "Strong bidet!" },
    signedIn
  );
  await client.flagIssueEntry(created, "BIDET_BROKEN", "Hose leaking", signedIn);

  const loaded = await client.fetchAllRestrooms();
  const found = loaded.items.find((x) => x.id === created.id);
  assert.equal(found.reviews.length, 1);
  assert.equal(found.flags.length, 1);
});
