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
const pdfGuide = await import("../pdfGuide.js");
const mapView = await import("../mapView.js");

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

  // Offline duplicate check prevents silently overwriting/duplicating same venue+location+gender
  await assert.rejects(
    () => client.createRestroomEntry({
      venue_name: "Test Mall",
      venue_category: "MALL",
      city: "Makati",
      province: "Metro Manila",
      floor_level: "2F",
      landmark_hint: "Near Cinema",
      gender_access: "ALL_GENDER",
      bidet_status: "BROKEN",
      fee_php: 0,
      has_tissue: false,
      has_soap: false,
      has_working_lock: true,
      has_aircon: false,
      is_pwd_accessible: false
    }),
    /Duplicate restroom/
  );
});

test("createRestroomEntry reuses verified venue without merge-duplicates and rejects duplicate restroom conflicts", async () => {
  memStorage.clear();
  client.saveSupabaseConfig("https://example.supabase.co", "sb_publishable_test_key");

  // Unauthenticated cloud writes must be blocked cleanly before hitting PostgREST
  await assert.rejects(
    () => client.createRestroomEntry({
      venue_name: "SM Megamall",
      venue_category: "MALL",
      city: "Mandaluyong",
      province: "Metro Manila",
      floor_level: "3F",
      landmark_hint: "Near Cinema",
      gender_access: "BOTH_SEPARATE",
      bidet_status: "WORKING",
      fee_php: 0
    }),
    /Sign in with a cloud email account/
  );

  // Simulate active authenticated Supabase cloud session
  localStorage.setItem("mbb_active_member_v1", JSON.stringify({
    userId: "user-uuid-123",
    email: "member@example.com",
    username: "member",
    displayName: "Member One",
    accessToken: "jwt-token-abc",
    refreshToken: "refresh-xyz",
    expiresAt: Math.floor(Date.now() / 1000) + 3600,
    authProvider: "supabase"
  }));

  const calls = [];
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (url, init = {}) => {
    calls.push({ url: String(url), method: init.method || "GET", headers: init.headers || {}, body: init.body });
    if (String(url).includes("/rest/v1/venues?select=id")) {
      return { ok: true, status: 200, json: async () => [{ id: "venue-verified-1", canonical_key: "sm-megamall-mandaluyong" }] };
    }
    if (String(url).endsWith("/rest/v1/restrooms") && init.method === "POST") {
      const parsed = JSON.parse(init.body);
      if (parsed[0].location_detail.includes("Existing")) {
        return { ok: false, status: 409, json: async () => ({ code: "23505", message: "duplicate key value violates unique constraint" }) };
      }
      return { ok: true, status: 201, json: async () => [{ id: "restroom-new-1", ...parsed[0] }] };
    }
    if (String(url).endsWith("/rest/v1/rpc/confirm_restroom_working")) {
      return { ok: true, status: 200, json: async () => new Date().toISOString() };
    }
    throw new Error(`Unexpected fetch: ${init.method || "GET"} ${url}`);
  };

  try {
    // 1. Existing venue is reused (NO POST /venues), new floor inserted strictly as PENDING with JWT & auth_user_id
    const saved = await client.createRestroomEntry({
      venue_name: "SM Megamall",
      venue_category: "MALL",
      city: "Mandaluyong",
      province: "Metro Manila",
      building_wing: "Mega Fashion Hall",
      floor_level: "4F",
      landmark_hint: "Beside Bookstore",
      gender_access: "BOTH_SEPARATE",
      bidet_status: "WORKING",
      fee_php: 0,
      has_tissue: true,
      has_soap: true,
      has_working_lock: true,
      has_aircon: true,
      is_pwd_accessible: true
    });
    assert.equal(saved.id, "restroom-new-1");
    assert.equal(calls.some((c) => c.method === "POST" && c.url.includes("/rest/v1/venues")), false, "Must NOT overwrite existing venue");
    const restroomPost = calls.find((c) => c.method === "POST" && c.url.endsWith("/rest/v1/restrooms"));
    assert.ok(restroomPost);
    assert.equal(restroomPost.headers.Authorization, "Bearer jwt-token-abc");
    assert.equal(restroomPost.headers.Prefer, "return=representation");
    assert.ok(!String(restroomPost.headers.Prefer).includes("merge-duplicates"));
    const body = JSON.parse(restroomPost.body)[0];
    assert.equal(body.venue_id, "venue-verified-1");
    assert.equal(body.auth_user_id, "user-uuid-123");
    assert.equal(body.verification_status, "PENDING");

    // 2. Duplicate restroom conflict (409) surfaces clear error instead of overwriting verified data
    await assert.rejects(
      () => client.createRestroomEntry({
        venue_name: "SM Megamall",
        venue_category: "MALL",
        city: "Mandaluyong",
        province: "Metro Manila",
        floor_level: "2F",
        landmark_hint: "Existing Food Court",
        gender_access: "BOTH_SEPARATE",
        bidet_status: "BROKEN",
        fee_php: 0
      }),
      /Duplicate restroom/
    );

    // 3. confirmStillWorkingEntry uses safe SECURITY DEFINER RPC with user JWT (never direct PATCH)
    await client.confirmStillWorkingEntry({ id: "restroom-verified-9" });
    const rpcCall = calls.find((c) => c.url.endsWith("/rest/v1/rpc/confirm_restroom_working"));
    assert.ok(rpcCall);
    assert.equal(rpcCall.headers.Authorization, "Bearer jwt-token-abc");
  } finally {
    globalThis.fetch = origFetch;
    memStorage.clear();
  }
});

test("fetchAllPaginated and fetchAllRestrooms paginate past 1000 rows with explicit ORDER BY", async () => {
  memStorage.clear();
  client.saveSupabaseConfig("https://example.supabase.co", "sb_publishable_test_key");

  const totalRestrooms = 2350;
  const totalReviews = 2000; // exact multiple of 1000 to verify HTTP 416 handling
  const requestedRanges = [];
  const requestedUrls = [];
  const origFetch = globalThis.fetch;

  globalThis.fetch = async (url, init = {}) => {
    const u = String(url);
    requestedUrls.push(u);
    const range = init.headers?.Range || "";
    requestedRanges.push({ table: u.split("/rest/v1/")[1]?.split("?")[0], range });
    const [startStr, endStr] = range.split("-");
    const start = Number(startStr || 0);
    const end = Number(endStr || 999);

    if (u.includes("/rest/v1/restrooms?")) {
      if (start >= totalRestrooms) return { ok: false, status: 416, json: async () => [] };
      const count = Math.min(end - start + 1, totalRestrooms - start);
      const batch = Array.from({ length: count }, (_, idx) => ({
        id: `r-${start + idx}`,
        venue_id: `v-${start + idx}`,
        location_detail: `Floor ${start + idx}`,
        gender_access: "ALL_GENDER",
        bidet_status: "YES",
        water_pressure: "STRONG",
        created_at: "2026-12-14T00:00:00Z",
        venues: { id: `v-${start + idx}`, name: `Venue ${start + idx}`, city: "Makati", province_or_region: "Metro Manila" }
      }));
      return { ok: true, status: 206, json: async () => batch };
    }
    if (u.includes("/rest/v1/reviews?")) {
      if (start >= totalReviews) return { ok: false, status: 416, json: async () => [] };
      const count = Math.min(end - start + 1, totalReviews - start);
      const batch = Array.from({ length: count }, (_, idx) => ({
        id: `rev-${start + idx}`,
        restroom_id: `r-${(start + idx) % totalRestrooms}`,
        poopability_rating: 5,
        cleanliness_rating: 5,
        water_pressure_rating: 5,
        created_at: "2026-12-14T00:00:00Z"
      }));
      return { ok: true, status: 206, json: async () => batch };
    }
    return { ok: true, status: 200, json: async () => [] };
  };

  try {
    const res = await client.fetchAllRestrooms();
    assert.equal(res.mode, "SUPABASE");
    assert.equal(res.items.length, totalRestrooms, "Must fetch all 2,350 restrooms across 3 pages");
    const attachedReviews = res.items.reduce((sum, item) => sum + item.reviews.length, 0);
    assert.equal(attachedReviews, totalReviews, "Must fetch all 2,000 reviews and handle HTTP 416 cleanly");

    // Verify no hardcoded limit=1000 and every query has explicit ORDER BY
    assert.ok(requestedUrls.every((u) => !u.includes("limit=1000")), "No hardcoded limit=1000 queries");
    assert.ok(requestedUrls.every((u) => u.includes("order=")), "Every paginated query must include explicit ORDER BY");
    const restroomRanges = requestedRanges.filter((x) => x.table === "restrooms").map((x) => x.range);
    assert.deepEqual(restroomRanges, ["0-999", "1000-1999", "2000-2999"]);
    const reviewRanges = requestedRanges.filter((x) => x.table === "reviews").map((x) => x.range);
    assert.deepEqual(reviewRanges, ["0-999", "1000-1999", "2000-2999"]);
  } finally {
    globalThis.fetch = origFetch;
    memStorage.clear();
  }
});

test("buildRestroomGuidePdfBytes generates valid openable single- and multi-page PDF 1.4 documents", () => {
  const sample = Array.from({ length: 28 }, (_, i) => ({
    venue_name: `SM Megamall Branch #${i + 1}`,
    city: "Mandaluyong",
    province: "Metro Manila",
    building_wing: "Mega Fashion Hall",
    floor_level: `${(i % 5) + 1}F`,
    landmark_hint: "Beside Uniqlo & VIP Lounge",
    bidet_status: "WORKING",
    fee_php: i % 2 === 0 ? 0 : 10,
    is_pwd_accessible: true,
    has_tissue: true,
    has_soap: true,
    has_aircon: true,
    verification_status: "VERIFIED",
    _metrics: { weighted: 4.85, badge: "Elite Throne", count: 12 }
  }));

  const bytes = pdfGuide.buildRestroomGuidePdfBytes(sample, "Working Bidet, Free, PWD");
  assert.ok(bytes instanceof Uint8Array);
  assert.ok(bytes.length > 2000);

  const text = new TextDecoder("latin1").decode(bytes);
  assert.ok(text.startsWith("%PDF-1.4\n"), "Must start with %PDF-1.4 header");
  assert.ok(text.includes("xref\n"), "Must include xref table");
  assert.ok(text.trimEnd().endsWith("%%EOF"), "Must end with %%EOF trailer");
  assert.ok(text.includes("/Count 2"), "28 rows should paginate cleanly across multiple pages");

  // Verify empty list also produces a valid 1-page PDF
  const emptyBytes = pdfGuide.buildRestroomGuidePdfBytes([], "All Restrooms");
  const emptyText = new TextDecoder("latin1").decode(emptyBytes);
  assert.ok(emptyText.startsWith("%PDF-1.4\n"));
  assert.ok(emptyText.trimEnd().endsWith("%%EOF"));
  assert.ok(emptyText.includes("No restrooms matched the selected filters."));
});

test("mapView classifies pin tiers, filters mappable coordinates, and builds lightweight amenity metadata", () => {
  const elite = mapView.getPinTier({ bidet_status: "WORKING", _metrics: { weighted: 4.85, badge: "Elite Throne" } });
  assert.equal(elite.key, "elite");
  assert.equal(elite.isElite, true);

  const working = mapView.getPinTier({ bidet_status: "WORKING", _metrics: { weighted: 4.0, badge: "Bidet Approved" } });
  assert.equal(working.key, "working");
  assert.equal(working.isElite, false);

  const caution = mapView.getPinTier({ bidet_status: "WEAK_PRESSURE" });
  assert.equal(caution.key, "caution");

  const alert = mapView.getPinTier({ bidet_status: "BROKEN" });
  assert.equal(alert.key, "alert");

  const { pinned, unpinnedCount } = mapView.filterMappableRestrooms([
    { id: "1", latitude: 14.5847, longitude: 121.0567 },
    { id: "2", latitude: null, longitude: null },
    { id: "3", latitude: 0, longitude: 0 },
    { id: "4", latitude: 13.7565, longitude: 121.0583 }
  ]);
  assert.equal(pinned.length, 2);
  assert.equal(unpinnedCount, 2);

  const meta = mapView.buildAmenityMetadata({
    fee_php: 0,
    is_pwd_accessible: true,
    has_tissue: true,
    has_soap: true,
    has_working_lock: true,
    has_aircon: false
  }, 5);
  assert.equal(meta.feeText, "Free");
  assert.equal(meta.feeKind, "free");
  assert.deepEqual(meta.items, ["PWD", "Tissue", "Soap", "Lock"]);
  assert.equal(meta.reviewsText, "5 reviews");

  // Ensure zero-API-key tile providers are configured (no CARTO API-key-gated URLs)
  assert.ok(mapView.MAP_TILE_CONFIG.primaryUrl.includes("tile.openstreetmap.org"));
  assert.ok(!mapView.MAP_TILE_CONFIG.primaryUrl.includes("cartocdn.com"));
  assert.ok(mapView.MAP_TILE_CONFIG.fallbackUrl.includes("arcgisonline.com"));
});

test("local member account (e.g., contributor) can submit reviews, flags, check-ins, and restrooms while Supabase is live", async () => {
  memStorage.clear();
  client.saveSupabaseConfig("https://example.supabase.co", "sb_publishable_test_key");

  const member = await client.signInMember("contributor", "contrib123");
  assert.equal(member.authProvider, "local");
  assert.equal(member.displayName, "Juan Dela Cruz");

  const origFetch = globalThis.fetch;
  globalThis.fetch = async (url) => {
    const u = String(url);
    if (u.includes("/rest/v1/restrooms?")) {
      return {
        ok: true,
        status: 200,
        json: async () => [{
          id: "cloud-cr-1",
          venue_id: "cloud-v-1",
          location_detail: "2F Near Food Court",
          gender_access: "BOTH_SEPARATE",
          bidet_status: "YES",
          water_pressure: "STRONG",
          verification_status: "NEEDS_RECHECK",
          last_verified_at: "2025-01-01T00:00:00Z",
          created_at: "2025-01-01T00:00:00Z",
          venues: { id: "cloud-v-1", name: "SM Megamall", city: "Mandaluyong", province_or_region: "Metro Manila" }
        }]
      };
    }
    return { ok: true, status: 200, json: async () => [] };
  };

  try {
    const target = { id: "cloud-cr-1", venue_name: "SM Megamall" };

    const revRes = await client.submitReviewEntry(
      target,
      { poopability: 4, cleanliness: 4, pressure: 4, crowd: "MODERATE", notes: "Nice good pressure!" },
      member
    );
    assert.equal(revRes.savedScope, "local");
    assert.ok(revRes.review.id.startsWith("local-rev-"));

    const flagRes = await client.flagIssueEntry(target, "NO_TISSUE", "Empty dispenser", member);
    assert.equal(flagRes.savedScope, "local");
    assert.ok(flagRes.flag.id.startsWith("local-flag-"));

    const checkinRes = await client.confirmStillWorkingEntry(target);
    assert.equal(checkinRes.savedScope, "local");

    const newCr = await client.createRestroomEntry({
      venue_name: "Robinsons Galleria",
      venue_category: "MALL",
      city: "Quezon City",
      province: "Metro Manila",
      floor_level: "3F",
      landmark_hint: "Near Cinema",
      gender_access: "BOTH_SEPARATE",
      bidet_status: "WORKING",
      fee_php: 0,
      has_tissue: true,
      has_soap: true,
      has_working_lock: true,
      has_aircon: true,
      is_pwd_accessible: true
    });
    assert.equal(newCr._savedScope, "local");

    // Live Supabase fetch must merge all local member submissions seamlessly
    const loaded = await client.fetchAllRestrooms();
    assert.equal(loaded.mode, "SUPABASE");
    assert.equal(loaded.items.length, 2);
    const cloudRow = loaded.items.find((x) => x.id === "cloud-cr-1");
    assert.equal(cloudRow.reviews.length, 1);
    assert.equal(cloudRow.reviews[0].field_notes, "Nice good pressure!");
    assert.equal(cloudRow.flags.length, 1);
    assert.equal(cloudRow.verification_status, "VERIFIED");

    // Local review & flag deletion must work cleanly
    await client.deleteReviewEntry(revRes.review.id);
    await client.deleteFlagEntry(flagRes.flag.id);
    const afterDelete = await client.fetchAllRestrooms();
    const updatedRow = afterDelete.items.find((x) => x.id === "cloud-cr-1");
    assert.equal(updatedRow.reviews.length, 0);
    assert.equal(updatedRow.flags.length, 0);
  } finally {
    globalThis.fetch = origFetch;
    memStorage.clear();
  }
});

test("getAuthRedirectUrl avoids localhost/appassets, verifyEmailOtp works, and RLS rejection falls back safely", async () => {
  memStorage.clear();
  client.saveSupabaseConfig("https://example.supabase.co", "sb_publishable_test_key");

  const origWindow = globalThis.window;
  try {
    globalThis.window = {
      MAYBIDETBA_CONFIG: { PUBLIC_WEB_URL: "https://may-bidet-ba.vercel.app" },
      location: { protocol: "https:", hostname: "appassets.androidplatform.net", origin: "https://appassets.androidplatform.net", pathname: "/assets/www/index.html" }
    };
    assert.equal(client.getAuthRedirectUrl(), "maybidetba://auth-callback");

    globalThis.window = {
      MAYBIDETBA_CONFIG: { PUBLIC_WEB_URL: "https://may-bidet-ba.vercel.app" },
      location: { protocol: "http:", hostname: "localhost", origin: "http://localhost:8080", pathname: "/" }
    };
    assert.equal(client.getAuthRedirectUrl(), "https://may-bidet-ba.vercel.app");

    globalThis.window = {
      MAYBIDETBA_CONFIG: { PUBLIC_WEB_URL: "https://may-bidet-ba.vercel.app" },
      location: { protocol: "https:", hostname: "may-bidet-ba.vercel.app", origin: "https://may-bidet-ba.vercel.app", pathname: "/" }
    };
    assert.equal(client.getAuthRedirectUrl(), "https://may-bidet-ba.vercel.app/");
  } finally {
    globalThis.window = origWindow;
  }

  // Test verifyEmailOtp + RLS 42501 fallback on review submission
  const origFetch = globalThis.fetch;
  globalThis.fetch = async (url, init = {}) => {
    const u = String(url);
    if (u.endsWith("/auth/v1/verify")) {
      return {
        ok: true,
        status: 200,
        json: async () => ({
          access_token: "otp-jwt-token",
          refresh_token: "otp-refresh",
          expires_in: 3600,
          user: { id: "uuid-otp-1", email: "zyver@example.com", user_metadata: { display_name: "Zyver" } }
        })
      };
    }
    if (u.includes("/rest/v1/user_favorites")) {
      return { ok: true, status: 200, json: async () => [] };
    }
    if (u.endsWith("/rest/v1/reviews") && init.method === "POST") {
      return {
        ok: false,
        status: 403,
        json: async () => ({ code: "42501", message: 'new row violates row-level security policy for table "reviews"' })
      };
    }
    return { ok: false, status: 400, json: async () => ({}) };
  };

  try {
    const session = await client.verifyEmailOtp("zyver@example.com", "123456");
    assert.equal(session.authProvider, "supabase");
    assert.equal(session.userId, "uuid-otp-1");

    const res = await client.submitReviewEntry(
      { id: "cloud-cr-99", venue_name: "City College of Tagaytay" },
      { poopability: 4, cleanliness: 4, pressure: 4, crowd: "QUIET", notes: "clean facility" },
      session
    );
    assert.equal(res.savedScope, "local_fallback");
    assert.ok(res.review.id.startsWith("local-rev-"));
  } finally {
    globalThis.fetch = origFetch;
    memStorage.clear();
  }
});
