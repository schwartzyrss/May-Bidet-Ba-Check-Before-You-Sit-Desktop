/**
 * Supabase PostgREST client + offline localStorage fallback aligned 1:1 with SCHEMA.md.
 * Strictly enforces SECRET HYGIENE: ONLY accepts SUPABASE_PUBLISHABLE_KEY (sb_publishable_... or anon JWT).
 */

const STORAGE_KEYS = {
  URL: "mbb_supabase_url",
  PUB_KEY: "mbb_supabase_pub_key",
  LOCAL_DATA: "mbb_local_restrooms_v1",
  LOCAL_OVERLAYS: "mbb_local_overlays_v1",
  MEMBERS: "mbb_local_members_v1",
  SESSION: "mbb_active_member_v1",
  FAVORITES: "mbb_favorites_v1"
};

const DEMO_SEED = [
  {
    id: "demo-1",
    venue_id: "v-1",
    venue_name: "SM Megamall",
    venue_category: "MALL",
    city: "Mandaluyong",
    province: "Metro Manila",
    address: "EDSA cor. Julia Vargas Ave",
    latitude: 14.5847,
    longitude: 121.0567,
    building_wing: "Bldg. B",
    floor_level: "2F",
    landmark_hint: "Near Food Court",
    location_detail: "Bldg. B 2F - Near Food Court",
    gender_access: "BOTH_SEPARATE",
    bidet_status: "WORKING",
    water_pressure: "STRONG",
    has_tissue: true,
    has_soap: true,
    has_working_lock: true,
    has_aircon: true,
    is_pwd_accessible: true,
    fee_php: 0,
    verification_status: "VERIFIED",
    last_verified_at: "2026-12-01T08:00:00Z",
    reviews: [
      {
        reviewer_name: "Juan Dela Cruz",
        poopability_rating: 5,
        cleanliness_rating: 5,
        water_pressure_rating: 5,
        crowd_level: "MODERATE",
        field_notes: "Malakas ang buga, malinis, may tissue at malamig ang aircon.",
        visited_date: "2026-12-01"
      }
    ],
    flags: [],
    source_posts: []
  },
  {
    id: "demo-2",
    venue_id: "v-2",
    venue_name: "Bonifacio High Street Central",
    venue_category: "MALL",
    city: "Taguig",
    province: "Metro Manila",
    address: "7th Ave, BGC",
    latitude: 14.5508,
    longitude: 121.0504,
    building_wing: "Central Square",
    floor_level: "B1",
    landmark_hint: "Near Marketplace Escalator",
    location_detail: "Central Square B1 - Near Marketplace Escalator",
    gender_access: "BOTH_SEPARATE",
    bidet_status: "WORKING",
    water_pressure: "STRONG",
    has_tissue: true,
    has_soap: true,
    has_working_lock: true,
    has_aircon: true,
    is_pwd_accessible: true,
    fee_php: 0,
    verification_status: "VERIFIED",
    last_verified_at: "2026-12-02T09:00:00Z",
    reviews: [
      {
        reviewer_name: "Juan Dela Cruz",
        poopability_rating: 4,
        cleanliness_rating: 5,
        water_pressure_rating: 5,
        crowd_level: "QUIET",
        field_notes: "Quiet, air-conditioned, great water pressure.",
        visited_date: "2026-12-02"
      }
    ],
    flags: [],
    source_posts: []
  },
  {
    id: "demo-3",
    venue_id: "v-3",
    venue_name: "Glorietta 4",
    venue_category: "MALL",
    city: "Makati",
    province: "Metro Manila",
    address: "Ayala Center, Makati",
    latitude: 14.5515,
    longitude: 121.0258,
    building_wing: "Cinema Wing",
    floor_level: "3F",
    landmark_hint: "Beside Food Choices",
    location_detail: "Cinema Wing 3F - Beside Food Choices",
    gender_access: "BOTH_SEPARATE",
    bidet_status: "WORKING",
    water_pressure: "MODERATE",
    has_tissue: true,
    has_soap: true,
    has_working_lock: true,
    has_aircon: true,
    is_pwd_accessible: false,
    fee_php: 0,
    verification_status: "VERIFIED",
    last_verified_at: "2026-11-28T10:00:00Z",
    reviews: [
      {
        reviewer_name: "Community",
        poopability_rating: 4,
        cleanliness_rating: 4,
        water_pressure_rating: 4,
        crowd_level: "BUSY",
        field_notes: "Sakto lang pressure, clean cubicles, busy on weekends.",
        visited_date: "2026-11-28"
      }
    ],
    flags: [],
    source_posts: []
  },
  {
    id: "demo-4",
    venue_id: "v-4",
    venue_name: "NLEX Petron Lakeshore",
    venue_category: "GAS_STATION",
    city: "Mexico",
    province: "Pampanga",
    address: "NLEX Northbound Km 71",
    latitude: 15.0715,
    longitude: 120.7285,
    building_wing: "Main Lounge",
    floor_level: "GF",
    landmark_hint: "Beside Coffee Shop",
    location_detail: "Main Lounge GF - Beside Coffee Shop",
    gender_access: "BOTH_SEPARATE",
    bidet_status: "WEAK_PRESSURE",
    water_pressure: "WEAK",
    has_tissue: false,
    has_soap: true,
    has_working_lock: true,
    has_aircon: true,
    is_pwd_accessible: true,
    fee_php: 10,
    verification_status: "VERIFIED",
    last_verified_at: "2026-11-20T07:00:00Z",
    reviews: [
      {
        reviewer_name: "Roadtripper",
        poopability_rating: 3,
        cleanliness_rating: 4,
        water_pressure_rating: 2,
        crowd_level: "MODERATE",
        field_notes: "Pay lounge PHP 10, bidet works pero medyo mahina ang pressure.",
        visited_date: "2026-11-20"
      }
    ],
    flags: [],
    source_posts: []
  }
];

export function getSupabaseConfig() {
  const defaults = window.MAYBIDETBA_CONFIG || {};
  const url = (localStorage.getItem(STORAGE_KEYS.URL) || defaults.SUPABASE_URL || "").trim().replace(/\/+$/, "");
  const pubKey = (localStorage.getItem(STORAGE_KEYS.PUB_KEY) || defaults.SUPABASE_PUBLISHABLE_KEY || "").trim();
  return { url, pubKey };
}

export function saveSupabaseConfig(url, pubKey) {
  const cleanUrl = (url || "").trim().replace(/\/+$/, "");
  const cleanKey = (pubKey || "").trim();
  if (cleanKey.startsWith("sb_secret_")) {
    throw new Error("SECRET HYGIENE: Never enter SUPABASE_SECRET_KEY in mobile/web clients. Use SUPABASE_PUBLISHABLE_KEY only.");
  }
  localStorage.setItem(STORAGE_KEYS.URL, cleanUrl);
  localStorage.setItem(STORAGE_KEYS.PUB_KEY, cleanKey);
}

export function isSupabaseConnected() {
  const { url, pubKey } = getSupabaseConfig();
  return Boolean(url && pubKey && !pubKey.startsWith("sb_secret_"));
}

const DEFAULT_PAGE_SIZE = 1000;
const MAX_PAGINATION_PAGES = 100;

function buildHeaders(pubKey, preferMode = false, accessTokenOverride = null) {
  const key = pubKey.trim();
  const headers = {
    apikey: key,
    Accept: "application/json",
    "Content-Type": "application/json"
  };
  const session = getActiveMember();
  const token = accessTokenOverride || session?.accessToken || null;
  if (token) {
    headers.Authorization = `Bearer ${token}`;
  } else if (!key.startsWith("sb_publishable_") && key.split(".").length === 3) {
    headers.Authorization = `Bearer ${key}`;
  }
  if (preferMode === true) {
    headers.Prefer = "resolution=merge-duplicates,return=representation";
  } else if (preferMode === "insert") {
    headers.Prefer = "return=representation";
  } else if (preferMode === "ignore") {
    headers.Prefer = "resolution=ignore-duplicates,return=minimal";
  }
  return headers;
}

function isLocalMemberSession(session) {
  return Boolean(session && session.username && (session.authProvider !== "supabase" || !session.accessToken));
}

function isRlsOrAuthRejection(status, errBody) {
  const code = String(errBody?.code || "");
  const msg = String(errBody?.message || errBody?.details || errBody?.error || "").toLowerCase();
  return (
    status === 401 ||
    status === 403 ||
    code === "42501" ||
    msg.includes("row-level security") ||
    msg.includes("jwt")
  );
}

export function getAuthRedirectUrl() {
  const defaults = (typeof window !== "undefined" && window.MAYBIDETBA_CONFIG) || {};
  const publicWebUrl = (defaults.PUBLIC_WEB_URL || "").trim().replace(/\/+$/, "");

  if (typeof window !== "undefined") {
    const host = (window.location?.hostname || "").toLowerCase();
    const protocol = (window.location?.protocol || "").toLowerCase();
    // Native Android APK (WebViewAssetLoader) uses a custom deep-link scheme so tapping a link returns to the app
    if (window.MayBidetBaAndroid || host === "appassets.androidplatform.net") {
      return "maybidetba://auth-callback";
    }
    if ((protocol === "https:" || protocol === "http:") && host && host !== "localhost" && host !== "127.0.0.1") {
      return `${window.location.origin}${window.location.pathname || "/"}`;
    }
  }
  if (publicWebUrl) return publicWebUrl;
  if (typeof window !== "undefined" && window.location?.origin && window.location?.pathname) {
    return `${window.location.origin}${window.location.pathname}`;
  }
  return undefined;
}

function loadLocalOverlays() {
  const empty = { restrooms: [], reviewsByRestroom: {}, flagsByRestroom: {}, checkinsByRestroom: {} };
  const raw = localStorage.getItem(STORAGE_KEYS.LOCAL_OVERLAYS);
  if (!raw) return empty;
  try {
    const parsed = JSON.parse(raw);
    return {
      restrooms: Array.isArray(parsed?.restrooms) ? parsed.restrooms : [],
      reviewsByRestroom: parsed?.reviewsByRestroom && typeof parsed.reviewsByRestroom === "object" ? parsed.reviewsByRestroom : {},
      flagsByRestroom: parsed?.flagsByRestroom && typeof parsed.flagsByRestroom === "object" ? parsed.flagsByRestroom : {},
      checkinsByRestroom: parsed?.checkinsByRestroom && typeof parsed.checkinsByRestroom === "object" ? parsed.checkinsByRestroom : {}
    };
  } catch {
    return empty;
  }
}

function saveLocalOverlays(overlays) {
  localStorage.setItem(STORAGE_KEYS.LOCAL_OVERLAYS, JSON.stringify(overlays));
}

function mergeLocalOverlays(items) {
  const overlays = loadLocalOverlays();
  const baseList = Array.isArray(items) ? items : [];
  const seenIds = new Set(baseList.map((r) => r.id));
  const combined = [
    ...overlays.restrooms.filter((r) => r && r.id && !seenIds.has(r.id)).map((r) => ({ ...r })),
    ...baseList.map((r) => ({ ...r }))
  ];

  return combined.map((r) => {
    const localReviews = overlays.reviewsByRestroom[r.id] || [];
    const localFlags = overlays.flagsByRestroom[r.id] || [];
    const checkin = overlays.checkinsByRestroom[r.id];

    const existingRevIds = new Set((r.reviews || []).map((x) => x.id).filter(Boolean));
    const mergedReviews = [
      ...localReviews.filter((x) => !x.id || !existingRevIds.has(x.id)),
      ...(r.reviews || [])
    ];

    const existingFlagIds = new Set((r.flags || []).map((x) => x.id).filter(Boolean));
    const mergedFlags = [
      ...localFlags.filter((x) => !x.id || !existingFlagIds.has(x.id)),
      ...(r.flags || [])
    ];

    let verificationStatus = r.verification_status;
    let lastVerifiedAt = r.last_verified_at;
    if (checkin?.last_verified_at) {
      const localTs = Date.parse(checkin.last_verified_at) || 0;
      const remoteTs = Date.parse(lastVerifiedAt || "") || 0;
      if (localTs >= remoteTs) {
        lastVerifiedAt = checkin.last_verified_at;
        if (verificationStatus === "NEEDS_RECHECK") {
          verificationStatus = "VERIFIED";
        }
      }
    }

    return {
      ...r,
      verification_status: verificationStatus,
      last_verified_at: lastVerifiedAt,
      reviews: mergedReviews,
      flags: mergedFlags
    };
  });
}

function decodeJwtSubject(token) {
  try {
    const parts = String(token || "").split(".");
    if (parts.length !== 3) return null;
    const b64 = parts[1].replace(/-/g, "+").replace(/_/g, "/");
    const json = typeof atob === "function"
      ? atob(b64)
      : Buffer.from(b64, "base64").toString("utf8");
    return JSON.parse(json)?.sub || null;
  } catch {
    return null;
  }
}

async function requireCloudAuthSession(actionLabel, forceRefresh = false) {
  const session = await refreshCloudSessionIfNeeded(forceRefresh);
  const userId = decodeJwtSubject(session?.accessToken) || session?.userId || null;
  if (!session || session.authProvider !== "supabase" || !session.accessToken || !userId) {
    throw new Error(`Sign in with a cloud email account to ${actionLabel}.`);
  }
  return userId !== session.userId ? { ...session, userId } : session;
}

export async function fetchAllPaginated(endpointUrl, headers, options = {}) {
  const pageSize = Math.max(1, Number(options.pageSize || DEFAULT_PAGE_SIZE));
  const maxPages = Math.max(1, Number(options.maxPages || MAX_PAGINATION_PAGES));
  const order = options.order || "";
  const optional = Boolean(options.optional);

  const separator = endpointUrl.includes("?") ? "&" : "?";
  const orderedUrl = order
    ? `${endpointUrl}${separator}order=${encodeURIComponent(order)}`
    : endpointUrl;

  const allRows = [];
  for (let page = 0; page < maxPages; page++) {
    const start = page * pageSize;
    const end = start + pageSize - 1;
    let resp;
    try {
      resp = await fetch(orderedUrl, {
        headers: {
          ...headers,
          "Range-Unit": "items",
          Range: `${start}-${end}`
        }
      });
    } catch (err) {
      if (optional) return allRows;
      throw err;
    }

    // HTTP 416 means the previous page ended cleanly on an exact multiple of pageSize
    if (resp.status === 416) {
      break;
    }
    if (!resp.ok) {
      if (optional) return allRows;
      const err = new Error(`Supabase fetch failed (HTTP ${resp.status})`);
      err.status = resp.status;
      throw err;
    }

    const batch = await resp.json();
    if (!Array.isArray(batch) || batch.length === 0) {
      break;
    }
    allRows.push(...batch);
    if (batch.length < pageSize) {
      break;
    }
  }
  return allRows;
}

export function slugify(text) {
  return (text || "")
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

async function sha256Hex(str) {
  if (window.crypto?.subtle) {
    const data = new TextEncoder().encode(str);
    const hash = await crypto.subtle.digest("SHA-256", data);
    return Array.from(new Uint8Array(hash))
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("");
  }
  // Simple deterministic fallback for non-HTTPS local LAN testing
  let h = 2166136261;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return `fnv-${(h >>> 0).toString(16)}`;
}

export function computeMetrics(restroom) {
  const reviews = restroom.reviews || [];
  const count = reviews.length;
  const avgPoop = count ? reviews.reduce((a, r) => a + Number(r.poopability_rating || 0), 0) / count : 0;
  const avgClean = count ? reviews.reduce((a, r) => a + Number(r.cleanliness_rating || 0), 0) / count : 0;
  const avgPress = count ? reviews.reduce((a, r) => a + Number(r.water_pressure_rating || 0), 0) / count : 0;
  const weighted = Math.round((0.4 * avgPoop + 0.3 * avgClean + 0.3 * avgPress) * 100) / 100;

  let badge = "Unrated";
  if (restroom.bidet_status === "NONE" || restroom.bidet_status === "BROKEN") {
    badge = "Emergency Only";
  } else if (count > 0) {
    if (weighted >= 4.5) badge = "Elite Throne";
    else if (weighted >= 3.7) badge = "Bidet Approved";
    else if (weighted >= 2.8) badge = "Usable";
    else badge = "Emergency Only";
  }
  return { avgPoop, avgClean, avgPress, weighted, count, badge };
}

function mapSupabaseBidetToUi(status, pressure) {
  const s = (status || "").toUpperCase();
  const p = (pressure || "").toUpperCase();
  if (s === "YES") return p === "WEAK" ? "WEAK_PRESSURE" : "WORKING";
  if (s === "PARTIAL") return "PAY_LOUNGE_ONLY";
  if (s === "BROKEN") return "BROKEN";
  if (s === "NO" || s === "TABO_ONLY") return "NONE";
  return "WORKING";
}

function mapUiBidetToSupabase(status) {
  switch (status) {
    case "WORKING":
    case "WEAK_PRESSURE":
      return "YES";
    case "PAY_LOUNGE_ONLY":
      return "PARTIAL";
    case "BROKEN":
      return "BROKEN";
    default:
      return "NO";
  }
}

function mapUiGenderToSupabase(gender) {
  switch (gender) {
    case "MALE": return "MALE";
    case "FEMALE": return "FEMALE";
    case "ALL_GENDER": return "ALL_GENDER";
    case "PWD_ONLY": return "PWD";
    default: return "UNKNOWN";
  }
}

function loadLocalStore() {
  const raw = localStorage.getItem(STORAGE_KEYS.LOCAL_DATA);
  if (raw) {
    try {
      return JSON.parse(raw);
    } catch {
      // fall through to seed
    }
  }
  localStorage.setItem(STORAGE_KEYS.LOCAL_DATA, JSON.stringify(DEMO_SEED));
  return JSON.parse(JSON.stringify(DEMO_SEED));
}

function saveLocalStore(items) {
  localStorage.setItem(STORAGE_KEYS.LOCAL_DATA, JSON.stringify(items));
}

export async function fetchAllRestrooms(options = {}) {
  if (!isSupabaseConnected()) {
    return { mode: "DEMO", items: mergeLocalOverlays(loadLocalStore()) };
  }

  const { url, pubKey } = getSupabaseConfig();
  const headers = buildHeaders(pubKey, false);
  const pageSize = options.pageSize || DEFAULT_PAGE_SIZE;

  const extendedSelect = encodeURIComponent(
    "id,venue_id,location_detail,gender_access,bidet_status,water_pressure,has_tissue,has_soap," +
    "is_paid,fee_php,last_reported_at,building_wing,floor_level,landmark_hint,has_working_lock," +
    "has_aircon,is_pwd_accessible,verification_status,last_verified_at,created_at," +
    "venues!inner(id,name,category,branch,city,province_or_region,address,latitude,longitude)"
  );
  let rows;
  try {
    rows = await fetchAllPaginated(
      `${url}/rest/v1/restrooms?select=${extendedSelect}`,
      headers,
      { pageSize, order: "created_at.desc,id.desc", optional: false }
    );
  } catch (err) {
    const coreSelect = encodeURIComponent(
      "id,venue_id,location_detail,gender_access,bidet_status,water_pressure,has_tissue,has_soap," +
      "is_paid,fee_php,last_reported_at,created_at," +
      "venues!inner(id,name,category,branch,city,province_or_region,address,latitude,longitude)"
    );
    rows = await fetchAllPaginated(
      `${url}/rest/v1/restrooms?select=${coreSelect}`,
      headers,
      { pageSize, order: "created_at.desc,id.desc", optional: false }
    );
  }

  // Pull optional secondary tables with full pagination & deterministic newest-first ordering
  const [reviewsRows, flagsRows, sourceRows] = await Promise.all([
    fetchAllPaginated(`${url}/rest/v1/reviews?select=*`, headers, {
      pageSize,
      order: "created_at.desc,id.desc",
      optional: true
    }),
    fetchAllPaginated(`${url}/rest/v1/status_reports?select=*`, headers, {
      pageSize,
      order: "created_at.desc,id.desc",
      optional: true
    }),
    fetchAllPaginated(`${url}/rest/v1/source_posts?select=*`, headers, {
      pageSize,
      order: "ingested_at.desc,id.desc",
      optional: true
    })
  ]);

  const reviewsByRestroom = groupBy(reviewsRows, "restroom_id");
  const flagsByRestroom = groupBy(flagsRows, "restroom_id");
  const sourcesByRestroom = groupBy(sourceRows, "restroom_id");

  const mapped = rows.map((r) => {
    const v = r.venues || {};
    return {
      id: r.id,
      venue_id: r.venue_id,
      venue_name: v.name || "Unnamed Venue",
      venue_category: v.category || "OTHER",
      city: v.city || "Unspecified",
      province: v.province_or_region || "Philippines",
      address: v.address || "",
      latitude: v.latitude ?? null,
      longitude: v.longitude ?? null,
      building_wing: r.building_wing || v.branch || "",
      floor_level: r.floor_level || "",
      landmark_hint: r.landmark_hint || r.location_detail || "General CR",
      location_detail: r.location_detail || "General CR",
      gender_access: r.gender_access === "PWD" ? "PWD_ONLY" : r.gender_access === "UNKNOWN" ? "BOTH_SEPARATE" : r.gender_access,
      bidet_status: mapSupabaseBidetToUi(r.bidet_status, r.water_pressure),
      water_pressure: r.water_pressure || "UNKNOWN",
      has_tissue: Boolean(r.has_tissue),
      has_soap: Boolean(r.has_soap),
      has_working_lock: r.has_working_lock ?? true,
      has_aircon: Boolean(r.has_aircon),
      is_pwd_accessible: r.is_pwd_accessible ?? r.gender_access === "PWD",
      fee_php: Number(r.fee_php || 0),
      verification_status: r.verification_status || "VERIFIED",
      last_verified_at: r.last_verified_at || r.last_reported_at || null,
      created_at: r.created_at || null,
      reviews: reviewsByRestroom[r.id] || [],
      flags: flagsByRestroom[r.id] || [],
      source_posts: sourcesByRestroom[r.id] || []
    };
  });

  saveLocalStore(mapped);
  return { mode: "SUPABASE", items: mergeLocalOverlays(mapped) };
}

function groupBy(list, key) {
  const out = {};
  for (const item of list) {
    const k = item[key];
    if (!k) continue;
    if (!out[k]) out[k] = [];
    out[k].push(item);
  }
  return out;
}

async function readSupabaseErrorPayload(resp) {
  try {
    return await resp.json();
  } catch {
    return null;
  }
}

async function readSupabaseError(resp, prefix) {
  const data = await readSupabaseErrorPayload(resp);
  const detail = data?.message || data?.details || data?.error || "";
  return detail ? `${prefix}: ${detail}` : `${prefix} (HTTP ${resp.status})`;
}

async function lookupVenueByCanonicalKey(url, canonicalKey, headers) {
  const resp = await fetch(
    `${url}/rest/v1/venues?select=id,canonical_key,name,city&canonical_key=eq.${encodeURIComponent(canonicalKey)}&limit=1`,
    { headers }
  );
  if (!resp.ok) return null;
  const rows = await resp.json();
  return Array.isArray(rows) && rows.length > 0 ? rows[0] : null;
}

export async function createRestroomEntry(payload) {
  const venueName = (payload.venue_name || "").trim();
  const floorLevel = (payload.floor_level || "").trim();
  const landmarkHint = (payload.landmark_hint || "").trim();
  const buildingWing = (payload.building_wing || "").trim();
  const feePhp = Math.round(Number(payload.fee_php || 0) * 100) / 100;

  if (!venueName) throw new Error("Venue name is required.");
  if (!floorLevel) throw new Error("Floor level is required.");
  if (!landmarkHint) throw new Error("Landmark hint is required.");
  if (!Number.isFinite(feePhp) || feePhp < 0 || feePhp > 9999.99) {
    throw new Error("Entry fee must be between ₱0 and ₱9,999.99.");
  }

  const locationDetail = [buildingWing, floorLevel]
    .filter(Boolean)
    .join(" ")
    .concat(landmarkHint ? ` - ${landmarkHint}` : "")
    .trim() || "General CR";

  const cleanCity = (payload.city || "").trim();
  const cloudCity = !cleanCity || cleanCity.toLowerCase() === "unspecified" ? null : cleanCity;
  const canonicalKey = slugify(`${venueName} ${cloudCity || ""}`);
  const supabaseGender = mapUiGenderToSupabase(payload.gender_access);

  const activeMember = getActiveMember();
  if (!isSupabaseConnected() || isLocalMemberSession(activeMember)) {
    const existingAll = mergeLocalOverlays(loadLocalStore());
    const dup = existingAll.find((existing) => {
      const exCity = (existing.city || "").trim();
      const exCloudCity = !exCity || exCity.toLowerCase() === "unspecified" ? null : exCity;
      const exKey = slugify(`${existing.venue_name || ""} ${exCloudCity || ""}`);
      const exLoc = (existing.location_detail || "").trim().toLowerCase();
      const exGender = mapUiGenderToSupabase(existing.gender_access);
      return exKey === canonicalKey
        && exLoc === locationDetail.toLowerCase()
        && exGender === supabaseGender;
    });
    if (dup) {
      throw new Error(
        `Duplicate restroom: "${venueName}" already has an entry at "${locationDetail}". ` +
        `Specify a different wing, floor, or landmark, or add a review/flag on the existing restroom instead.`
      );
    }

    const created = {
      id: `local-${Date.now()}`,
      venue_id: `v-${Date.now()}`,
      venue_name: venueName,
      venue_category: payload.venue_category,
      city: cleanCity || "Unspecified",
      province: payload.province,
      address: payload.address || "",
      latitude: payload.latitude ?? null,
      longitude: payload.longitude ?? null,
      building_wing: buildingWing,
      floor_level: floorLevel,
      landmark_hint: landmarkHint,
      location_detail: locationDetail,
      gender_access: payload.gender_access,
      bidet_status: payload.bidet_status,
      water_pressure: payload.bidet_status === "WEAK_PRESSURE" ? "WEAK" : "UNKNOWN",
      has_tissue: payload.has_tissue,
      has_soap: payload.has_soap,
      has_working_lock: payload.has_working_lock,
      has_aircon: payload.has_aircon,
      is_pwd_accessible: payload.is_pwd_accessible,
      fee_php: feePhp,
      verification_status: "PENDING",
      last_verified_at: new Date().toISOString(),
      reviews: [],
      flags: [],
      source_posts: [],
      _local: true,
      _savedScope: "local"
    };
    if (isSupabaseConnected()) {
      const overlays = loadLocalOverlays();
      overlays.restrooms = [created, ...overlays.restrooms];
      saveLocalOverlays(overlays);
    } else {
      const all = loadLocalStore();
      all.unshift(created);
      saveLocalStore(all);
    }
    return created;
  }

  const session = await requireCloudAuthSession("submit a new restroom");
  const { url, pubKey } = getSupabaseConfig();
  const readHeaders = buildHeaders(pubKey, false, session.accessToken);
  const insertHeaders = buildHeaders(pubKey, "insert", session.accessToken);

  // 1. Reuse existing venue if canonical_key already exists — NEVER overwrite verified venue data
  let savedVenue = await lookupVenueByCanonicalKey(url, canonicalKey, readHeaders);
  if (!savedVenue) {
    const venueBody = [{
      canonical_key: canonicalKey,
      name: venueName,
      category: payload.venue_category === "EXPRESSWAY" ? "GAS_STATION" : payload.venue_category,
      city: cloudCity,
      province_or_region: payload.province,
      address: payload.address || null,
      latitude: payload.latitude ?? null,
      longitude: payload.longitude ?? null,
      auth_user_id: session.userId
    }];
    const vResp = await fetch(`${url}/rest/v1/venues`, {
      method: "POST",
      headers: insertHeaders,
      body: JSON.stringify(venueBody)
    });
    if (vResp.status === 409) {
      // Concurrent insert won the race — reuse the existing venue without overwriting it
      savedVenue = await lookupVenueByCanonicalKey(url, canonicalKey, readHeaders);
      if (!savedVenue) {
        throw new Error(`Venue "${venueName}" already exists and could not be resolved.`);
      }
    } else if (!vResp.ok) {
      throw new Error(await readSupabaseError(vResp, "Failed saving venue"));
    } else {
      const insertedVenues = await vResp.json();
      savedVenue = Array.isArray(insertedVenues) ? insertedVenues[0] : insertedVenues;
    }
  }

  // 2. Strict INSERT on restrooms (no merge-duplicates) so verified restrooms can NEVER be overwritten
  const nowIso = new Date().toISOString();
  const restroomBody = [{
    venue_id: savedVenue.id,
    location_detail: locationDetail,
    gender_access: supabaseGender,
    bidet_status: mapUiBidetToSupabase(payload.bidet_status),
    water_pressure: payload.bidet_status === "WEAK_PRESSURE" ? "WEAK" : "UNKNOWN",
    has_tissue: payload.has_tissue,
    has_soap: payload.has_soap,
    is_paid: feePhp > 0,
    fee_php: feePhp,
    last_reported_at: nowIso,
    building_wing: buildingWing || null,
    floor_level: floorLevel,
    landmark_hint: landmarkHint,
    has_working_lock: payload.has_working_lock,
    has_aircon: payload.has_aircon,
    is_pwd_accessible: payload.is_pwd_accessible,
    verification_status: "PENDING",
    last_verified_at: null,
    auth_user_id: session.userId
  }];
  const rResp = await fetch(`${url}/rest/v1/restrooms`, {
    method: "POST",
    headers: insertHeaders,
    body: JSON.stringify(restroomBody)
  });
  if (!rResp.ok) {
    const errBody = await readSupabaseErrorPayload(rResp);
    const isDuplicate = rResp.status === 409 || errBody?.code === "23505";
    if (isDuplicate) {
      throw new Error(
        `Duplicate restroom: "${venueName}" already has an entry at "${locationDetail}". ` +
        `To protect verified data, specify a different wing/floor/landmark or submit a review/flag on the existing entry.`
      );
    }
    const detail = errBody?.message || errBody?.details || errBody?.error || "";
    throw new Error(detail ? `Failed saving restroom: ${detail}` : `Failed saving restroom (HTTP ${rResp.status})`);
  }
  const insertedRestrooms = await rResp.json();
  return Array.isArray(insertedRestrooms) ? insertedRestrooms[0] : insertedRestrooms;
}

export async function submitReviewEntry(restroom, review, member) {
  const newReview = {
    reviewer_username: member.username,
    reviewer_name: member.displayName,
    poopability_rating: Number(review.poopability),
    cleanliness_rating: Number(review.cleanliness),
    water_pressure_rating: Number(review.pressure),
    crowd_level: review.crowd,
    field_notes: review.notes.trim(),
    visited_date: new Date().toISOString().slice(0, 10)
  };

  const activeMember = getActiveMember();
  const isLocalTarget = String(restroom.id || "").startsWith("local-") || String(restroom.id || "").startsWith("demo-");
  if (!isSupabaseConnected() || isLocalMemberSession(activeMember) || isLocalTarget) {
    const localReview = {
      ...newReview,
      id: `local-rev-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      _local: true
    };
    if (isSupabaseConnected()) {
      const overlays = loadLocalOverlays();
      const existing = overlays.reviewsByRestroom[restroom.id] || [];
      const dup = existing.some(
        (x) =>
          x.reviewer_name === localReview.reviewer_name &&
          x.visited_date === localReview.visited_date &&
          x.field_notes === localReview.field_notes
      );
      if (dup) {
        throw new Error("You already submitted this exact review today.");
      }
      overlays.reviewsByRestroom[restroom.id] = [localReview, ...existing];
      saveLocalOverlays(overlays);
    } else {
      const all = loadLocalStore();
      const target = all.find((x) => x.id === restroom.id);
      if (target) {
        target.reviews = [localReview, ...(target.reviews || [])];
        saveLocalStore(all);
      }
    }
    return { savedScope: "local", review: localReview };
  }

  let session = await requireCloudAuthSession("submit a review");
  const { url, pubKey } = getSupabaseConfig();
  const reviewKey = await sha256Hex(`${restroom.id}|${newReview.reviewer_name}|${newReview.visited_date}|${newReview.field_notes}`);

  const sendReview = (s) => fetch(`${url}/rest/v1/reviews`, {
    method: "POST",
    headers: buildHeaders(pubKey, "insert", s.accessToken),
    body: JSON.stringify([{
      ...newReview,
      restroom_id: restroom.id,
      review_key: reviewKey,
      auth_user_id: s.userId
    }])
  });

  let resp = await sendReview(session);
  if (!resp.ok && (resp.status === 401 || resp.status === 403) && session.refreshToken) {
    session = await requireCloudAuthSession("submit a review", true);
    resp = await sendReview(session);
  }
  if (!resp.ok) {
    const errBody = await readSupabaseErrorPayload(resp);
    if (resp.status === 409 || errBody?.code === "23505") {
      throw new Error("You already submitted this exact review today.");
    }
    if (isRlsOrAuthRejection(resp.status, errBody)) {
      const localReview = {
        ...newReview,
        id: `local-rev-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        _local: true
      };
      const overlays = loadLocalOverlays();
      overlays.reviewsByRestroom[restroom.id] = [localReview, ...(overlays.reviewsByRestroom[restroom.id] || [])];
      saveLocalOverlays(overlays);
      return { savedScope: "local_fallback", review: localReview };
    }
    const detail = errBody?.message || errBody?.details || errBody?.error || "";
    throw new Error(detail ? `Failed saving review: ${detail}` : `Failed saving review (HTTP ${resp.status})`);
  }
  return { savedScope: "cloud" };
}

export async function deleteReviewEntry(reviewId) {
  if (!reviewId) return;
  if (String(reviewId).startsWith("local-rev-")) {
    const overlays = loadLocalOverlays();
    for (const rid of Object.keys(overlays.reviewsByRestroom)) {
      overlays.reviewsByRestroom[rid] = (overlays.reviewsByRestroom[rid] || []).filter((x) => x.id !== reviewId);
    }
    saveLocalOverlays(overlays);
    const all = loadLocalStore();
    let changed = false;
    for (const item of all) {
      if (Array.isArray(item.reviews) && item.reviews.some((x) => x.id === reviewId)) {
        item.reviews = item.reviews.filter((x) => x.id !== reviewId);
        changed = true;
      }
    }
    if (changed) saveLocalStore(all);
    return;
  }
  if (!isSupabaseConnected()) return;
  const session = await requireCloudAuthSession("delete your review");
  const { url, pubKey } = getSupabaseConfig();
  const resp = await fetch(
    `${url}/rest/v1/reviews?id=eq.${encodeURIComponent(reviewId)}&auth_user_id=eq.${encodeURIComponent(session.userId)}`,
    {
      method: "DELETE",
      headers: buildHeaders(pubKey, false, session.accessToken)
    }
  );
  if (!resp.ok) throw new Error(await readSupabaseError(resp, "Could not delete review"));
}

export async function confirmStillWorkingEntry(restroom) {
  const nowIso = new Date().toISOString();
  const activeMember = getActiveMember();
  const isLocalTarget = String(restroom.id || "").startsWith("local-") || String(restroom.id || "").startsWith("demo-");
  if (!isSupabaseConnected() || isLocalMemberSession(activeMember) || isLocalTarget) {
    if (isSupabaseConnected()) {
      const overlays = loadLocalOverlays();
      overlays.checkinsByRestroom[restroom.id] = {
        verification_status: "VERIFIED",
        last_verified_at: nowIso
      };
      saveLocalOverlays(overlays);
    } else {
      const all = loadLocalStore();
      const target = all.find((x) => x.id === restroom.id);
      if (target) {
        target.verification_status = "VERIFIED";
        target.last_verified_at = nowIso;
        saveLocalStore(all);
      }
    }
    return { savedScope: "local" };
  }
  let session = await requireCloudAuthSession("confirm this restroom is still working");
  const { url, pubKey } = getSupabaseConfig();
  const sendCheckIn = (s) => fetch(`${url}/rest/v1/rpc/confirm_restroom_working`, {
    method: "POST",
    headers: buildHeaders(pubKey, false, s.accessToken),
    body: JSON.stringify({ p_restroom_id: restroom.id })
  });
  let resp = await sendCheckIn(session);
  if (!resp.ok && (resp.status === 401 || resp.status === 403) && session.refreshToken) {
    session = await requireCloudAuthSession("confirm this restroom is still working", true);
    resp = await sendCheckIn(session);
  }
  if (!resp.ok) {
    const errBody = await readSupabaseErrorPayload(resp);
    if (isRlsOrAuthRejection(resp.status, errBody)) {
      const overlays = loadLocalOverlays();
      overlays.checkinsByRestroom[restroom.id] = {
        verification_status: "VERIFIED",
        last_verified_at: nowIso
      };
      saveLocalOverlays(overlays);
      return { savedScope: "local_fallback" };
    }
    const detail = errBody?.message || errBody?.details || errBody?.error || "";
    throw new Error(detail ? `Check-in failed: ${detail}` : `Check-in failed (HTTP ${resp.status})`);
  }
  return { savedScope: "cloud" };
}

export async function flagIssueEntry(restroom, issueType, details, member) {
  const flag = {
    reporter_username: member.username,
    reporter_name: member.displayName,
    issue_type: issueType,
    details: details.trim(),
    status: "OPEN",
    created_at: new Date().toISOString()
  };

  const activeMember = getActiveMember();
  const isLocalTarget = String(restroom.id || "").startsWith("local-") || String(restroom.id || "").startsWith("demo-");
  if (!isSupabaseConnected() || isLocalMemberSession(activeMember) || isLocalTarget) {
    const localFlag = {
      ...flag,
      id: `local-flag-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
      _local: true
    };
    if (isSupabaseConnected()) {
      const overlays = loadLocalOverlays();
      const existing = overlays.flagsByRestroom[restroom.id] || [];
      const dup = existing.some(
        (x) =>
          x.reporter_name === localFlag.reporter_name &&
          x.issue_type === localFlag.issue_type &&
          x.details === localFlag.details
      );
      if (dup) {
        throw new Error("You already submitted this exact status report.");
      }
      overlays.flagsByRestroom[restroom.id] = [localFlag, ...existing];
      saveLocalOverlays(overlays);
    } else {
      const all = loadLocalStore();
      const target = all.find((x) => x.id === restroom.id);
      if (target) {
        target.flags = [localFlag, ...(target.flags || [])];
        saveLocalStore(all);
      }
    }
    return { savedScope: "local", flag: localFlag };
  }

  let session = await requireCloudAuthSession("flag an issue");
  const { url, pubKey } = getSupabaseConfig();
  const reportKey = await sha256Hex(`${restroom.id}|${flag.reporter_name}|${flag.issue_type}|${flag.details}`);
  const sendFlag = (s) => fetch(`${url}/rest/v1/status_reports`, {
    method: "POST",
    headers: buildHeaders(pubKey, "insert", s.accessToken),
    body: JSON.stringify([{
      report_key: reportKey,
      restroom_id: restroom.id,
      reporter_username: flag.reporter_username,
      reporter_name: flag.reporter_name,
      issue_type: flag.issue_type,
      details: flag.details,
      status: "OPEN",
      auth_user_id: s.userId
    }])
  });
  let resp = await sendFlag(session);
  if (!resp.ok && (resp.status === 401 || resp.status === 403) && session.refreshToken) {
    session = await requireCloudAuthSession("flag an issue", true);
    resp = await sendFlag(session);
  }
  if (!resp.ok) {
    const errBody = await readSupabaseErrorPayload(resp);
    if (resp.status === 409 || errBody?.code === "23505") {
      throw new Error("You already submitted this exact status report.");
    }
    if (isRlsOrAuthRejection(resp.status, errBody)) {
      const localFlag = {
        ...flag,
        id: `local-flag-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`,
        _local: true
      };
      const overlays = loadLocalOverlays();
      overlays.flagsByRestroom[restroom.id] = [localFlag, ...(overlays.flagsByRestroom[restroom.id] || [])];
      saveLocalOverlays(overlays);
      return { savedScope: "local_fallback", flag: localFlag };
    }
    const detail = errBody?.message || errBody?.details || errBody?.error || "";
    throw new Error(detail ? `Flag failed: ${detail}` : `Flag failed (HTTP ${resp.status})`);
  }
  return { savedScope: "cloud" };
}

export async function deleteFlagEntry(flagId) {
  if (!flagId) return;
  if (String(flagId).startsWith("local-flag-")) {
    const overlays = loadLocalOverlays();
    for (const rid of Object.keys(overlays.flagsByRestroom)) {
      overlays.flagsByRestroom[rid] = (overlays.flagsByRestroom[rid] || []).filter((x) => x.id !== flagId);
    }
    saveLocalOverlays(overlays);
    const all = loadLocalStore();
    let changed = false;
    for (const item of all) {
      if (Array.isArray(item.flags) && item.flags.some((x) => x.id === flagId)) {
        item.flags = item.flags.filter((x) => x.id !== flagId);
        changed = true;
      }
    }
    if (changed) saveLocalStore(all);
    return;
  }
  if (!isSupabaseConnected()) return;
  const session = await requireCloudAuthSession("delete your flag");
  const { url, pubKey } = getSupabaseConfig();
  const resp = await fetch(
    `${url}/rest/v1/status_reports?id=eq.${encodeURIComponent(flagId)}&auth_user_id=eq.${encodeURIComponent(session.userId)}`,
    {
      method: "DELETE",
      headers: buildHeaders(pubKey, false, session.accessToken)
    }
  );
  if (!resp.ok) throw new Error(await readSupabaseError(resp, "Could not delete flag"));
}

// ---------- Unified Member Accounts (Supabase Auth + Local Offline Fallback) ----------

function isEmailIdentifier(value) {
  const t = (value || "").trim();
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(t);
}

function deriveUsernameFromEmail(email) {
  const local = (email || "").split("@")[0].toLowerCase().replace(/[^a-z0-9_.-]/g, "_");
  const padded = local.length < 3 ? `${local}_user` : local;
  return padded.slice(0, 30);
}

function parseSupabaseAuthError(payload, fallback) {
  if (payload && typeof payload === "object") {
    return payload.msg || payload.error_description || payload.message || payload.error || fallback;
  }
  return fallback;
}

export function getActiveMember() {
  const raw = localStorage.getItem(STORAGE_KEYS.SESSION);
  if (!raw) return null;
  try { return JSON.parse(raw); } catch { return null; }
}

export async function refreshCloudSessionIfNeeded(forceRefresh = false) {
  const session = getActiveMember();
  if (!session || session.authProvider !== "supabase" || !session.refreshToken || !isSupabaseConnected()) {
    return session;
  }
  const nowSec = Math.floor(Date.now() / 1000);
  if (!forceRefresh && session.expiresAt && nowSec < session.expiresAt - 60) {
    return session;
  }
  try {
    const { url, pubKey } = getSupabaseConfig();
    const resp = await fetch(`${url}/auth/v1/token?grant_type=refresh_token`, {
      method: "POST",
      headers: { apikey: pubKey, "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({ refresh_token: session.refreshToken })
    });
    if (!resp.ok) return session;
    const data = await resp.json();
    const nextToken = data.access_token || session.accessToken;
    const updated = {
      ...session,
      userId: data.user?.id || decodeJwtSubject(nextToken) || session.userId,
      accessToken: nextToken,
      refreshToken: data.refresh_token || session.refreshToken,
      expiresAt: data.expires_at || (data.expires_in ? nowSec + Number(data.expires_in) : session.expiresAt)
    };
    localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(updated));
    return updated;
  } catch {
    return session;
  }
}

export async function signOutMember() {
  const session = getActiveMember();
  localStorage.removeItem(STORAGE_KEYS.SESSION);
  if (session?.authProvider === "supabase" && session?.accessToken && isSupabaseConnected()) {
    try {
      const { url, pubKey } = getSupabaseConfig();
      await fetch(`${url}/auth/v1/logout`, {
        method: "POST",
        headers: buildHeaders(pubKey, false, session.accessToken),
        body: "{}"
      });
    } catch {
      // Best-effort remote revoke
    }
  }
}

function getMemberRegistry() {
  const raw = localStorage.getItem(STORAGE_KEYS.MEMBERS);
  const base = [{ username: "contributor", displayName: "Juan Dela Cruz", password: "contrib123" }];
  if (!raw) {
    localStorage.setItem(STORAGE_KEYS.MEMBERS, JSON.stringify(base));
    return base;
  }
  try { return JSON.parse(raw); } catch { return base; }
}

export async function signInMember(identifier, password) {
  const cleanId = (identifier || "").trim();
  if (!cleanId || !password) throw new Error("Email or username and password are required.");

  if (isEmailIdentifier(cleanId) && isSupabaseConnected()) {
    const { url, pubKey } = getSupabaseConfig();
    const email = cleanId.toLowerCase();
    const resp = await fetch(`${url}/auth/v1/token?grant_type=password`, {
      method: "POST",
      headers: { apikey: pubKey, "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({ email, password })
    });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      throw new Error(parseSupabaseAuthError(data, "Invalid email or password."));
    }
    const user = data.user || {};
    const meta = user.user_metadata || {};
    const nowSec = Math.floor(Date.now() / 1000);
    const session = {
      userId: user.id || null,
      email: user.email || email,
      username: meta.username || deriveUsernameFromEmail(user.email || email),
      displayName: meta.display_name || (user.email || email).split("@")[0],
      accessToken: data.access_token || null,
      refreshToken: data.refresh_token || null,
      expiresAt: data.expires_at || (data.expires_in ? nowSec + Number(data.expires_in) : 0),
      authProvider: "supabase"
    };
    localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
    await syncCloudFavorites(session.username);
    return session;
  }

  const u = cleanId.toLowerCase();
  const found = getMemberRegistry().find((m) => m.username === u && m.password === password);
  if (!found) throw new Error("Invalid email/username or password.");
  const session = { username: found.username, displayName: found.displayName, authProvider: "local" };
  localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
  await syncCloudFavorites(session.username);
  return session;
}

export async function registerMember(displayName, identifier, password, confirm = undefined) {
  const name = (displayName || "").trim();
  const cleanId = (identifier || "").trim();
  if (!name) throw new Error("Display name is required.");
  if (!cleanId) throw new Error("Email or username is required.");
  if (!password || password.length < 6) throw new Error("Password must be at least 6 characters.");
  if (confirm !== undefined && password !== confirm) throw new Error("Passwords do not match.");

  if (isEmailIdentifier(cleanId) && isSupabaseConnected()) {
    const { url, pubKey } = getSupabaseConfig();
    const email = cleanId.toLowerCase();
    const username = deriveUsernameFromEmail(email);
    const redirectTo = getAuthRedirectUrl();
    const signupUrl = redirectTo
      ? `${url}/auth/v1/signup?redirect_to=${encodeURIComponent(redirectTo)}`
      : `${url}/auth/v1/signup`;
    const resp = await fetch(signupUrl, {
      method: "POST",
      headers: { apikey: pubKey, "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({
        email,
        password,
        data: { display_name: name, username },
        ...(redirectTo ? { email_redirect_to: redirectTo } : {})
      })
    });
    const data = await resp.json().catch(() => ({}));
    if (!resp.ok) {
      throw new Error(parseSupabaseAuthError(data, "Could not create cloud account."));
    }
    if (!data.access_token) {
      return {
        emailConfirmationRequired: true,
        email,
        username,
        displayName: name
      };
    }
    const user = data.user || {};
    const nowSec = Math.floor(Date.now() / 1000);
    const session = {
      userId: user.id || null,
      email: user.email || email,
      username,
      displayName: name,
      accessToken: data.access_token,
      refreshToken: data.refresh_token || null,
      expiresAt: data.expires_at || (data.expires_in ? nowSec + Number(data.expires_in) : 0),
      authProvider: "supabase"
    };
    localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
    return session;
  }

  const u = cleanId.toLowerCase();
  if (!/^[a-z0-9_.-]{3,30}$/.test(u)) {
    throw new Error("Enter a valid email (for cloud sync) or a 3–30 char username (letters, numbers, _, .).");
  }
  const list = getMemberRegistry();
  if (list.some((m) => m.username === u)) throw new Error(`Username '${u}' is taken — try adding numbers.`);
  list.push({ username: u, displayName: name, password });
  localStorage.setItem(STORAGE_KEYS.MEMBERS, JSON.stringify(list));

  const session = { username: u, displayName: name, authProvider: "local" };
  localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
  return session;
}

export function isLocalUsernameTaken(username) {
  const u = (username || "").trim().toLowerCase();
  if (!u || isEmailIdentifier(u)) return false;
  return getMemberRegistry().some((m) => m.username === u);
}

export async function sendMagicLink(email) {
  const cleanEmail = (email || "").trim().toLowerCase();
  if (!isEmailIdentifier(cleanEmail)) {
    throw new Error("Enter a valid email address to receive a sign-in link or code.");
  }
  if (!isSupabaseConnected()) {
    throw new Error("Cloud sync is offline right now. Use a local username or reconnect to send a sign-in code.");
  }
  const { url, pubKey } = getSupabaseConfig();
  const redirectTo = getAuthRedirectUrl();
  const resp = await fetch(`${url}/auth/v1/otp`, {
    method: "POST",
    headers: { apikey: pubKey, "Content-Type": "application/json", Accept: "application/json" },
    body: JSON.stringify({
      email: cleanEmail,
      create_user: true,
      ...(redirectTo ? { email_redirect_to: redirectTo } : {})
    })
  });
  const data = await resp.json().catch(() => ({}));
  if (!resp.ok) {
    throw new Error(parseSupabaseAuthError(data, "Could not send sign-in link. Please try again."));
  }
  return { email: cleanEmail, redirectTo };
}

export async function verifyEmailOtp(email, token) {
  const cleanEmail = (email || "").trim().toLowerCase();
  const cleanToken = (token || "").replace(/\s+/g, "").trim();
  if (!isEmailIdentifier(cleanEmail)) {
    throw new Error("Enter the email address you requested the code for.");
  }
  if (!/^\d{6,8}$/.test(cleanToken)) {
    throw new Error("Enter the 6-digit verification code from your email.");
  }
  if (!isSupabaseConnected()) {
    throw new Error("Cloud sync is offline right now.");
  }
  const { url, pubKey } = getSupabaseConfig();
  let lastErr = "Invalid or expired verification code.";
  for (const verifyType of ["email", "magiclink", "signup"]) {
    const resp = await fetch(`${url}/auth/v1/verify`, {
      method: "POST",
      headers: { apikey: pubKey, "Content-Type": "application/json", Accept: "application/json" },
      body: JSON.stringify({ email: cleanEmail, token: cleanToken, type: verifyType })
    });
    const data = await resp.json().catch(() => ({}));
    if (resp.ok && data.access_token) {
      const user = data.user || {};
      const meta = user.user_metadata || {};
      const nowSec = Math.floor(Date.now() / 1000);
      const session = {
        userId: user.id || decodeJwtSubject(data.access_token) || null,
        email: user.email || cleanEmail,
        username: meta.username || deriveUsernameFromEmail(user.email || cleanEmail),
        displayName: meta.display_name || (user.email || cleanEmail).split("@")[0],
        accessToken: data.access_token,
        refreshToken: data.refresh_token || null,
        expiresAt: data.expires_at || (data.expires_in ? nowSec + Number(data.expires_in) : nowSec + 3600),
        authProvider: "supabase"
      };
      localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
      await syncCloudFavorites(session.username);
      return session;
    }
    lastErr = parseSupabaseAuthError(data, lastErr);
  }
  throw new Error(lastErr);
}

export async function consumeAuthCallbackFromUrl() {
  if (typeof window === "undefined" || !window.location?.hash || !window.location.hash.includes("access_token=")) {
    return null;
  }
  const params = new URLSearchParams(window.location.hash.replace(/^#/, ""));
  const accessToken = params.get("access_token");
  const refreshToken = params.get("refresh_token");
  const expiresIn = Number(params.get("expires_in") || 3600);
  if (!accessToken || !isSupabaseConnected()) return null;

  try {
    const { url, pubKey } = getSupabaseConfig();
    const resp = await fetch(`${url}/auth/v1/user`, {
      headers: buildHeaders(pubKey, false, accessToken)
    });
    if (!resp.ok) return null;
    const user = await resp.json();
    const meta = user.user_metadata || {};
    const email = (user.email || "").toLowerCase();
    const session = {
      userId: user.id || null,
      email,
      username: meta.username || deriveUsernameFromEmail(email),
      displayName: meta.display_name || (email ? email.split("@")[0] : "Member"),
      accessToken,
      refreshToken: refreshToken || null,
      expiresAt: Math.floor(Date.now() / 1000) + expiresIn,
      authProvider: "supabase"
    };
    localStorage.setItem(STORAGE_KEYS.SESSION, JSON.stringify(session));
    if (window.history?.replaceState) {
      window.history.replaceState(null, "", window.location.pathname + window.location.search);
    }
    await syncCloudFavorites(session.username);
    return session;
  } catch {
    return null;
  }
}

export async function syncCloudFavorites(username) {
  if (!username || !isSupabaseConnected()) return getFavorites(username);
  try {
    const session = await refreshCloudSessionIfNeeded();
    if (!session || session.authProvider !== "supabase" || !session.accessToken || !session.userId) {
      return getFavorites(username);
    }
    const { url, pubKey } = getSupabaseConfig();
    const rows = await fetchAllPaginated(
      `${url}/rest/v1/user_favorites?select=restroom_id&auth_user_id=eq.${encodeURIComponent(session.userId)}`,
      buildHeaders(pubKey, false, session.accessToken),
      { pageSize: DEFAULT_PAGE_SIZE, order: "created_at.desc,restroom_id.desc", optional: true }
    );
    const raw = localStorage.getItem(STORAGE_KEYS.FAVORITES);
    const map = raw ? JSON.parse(raw) : {};
    const merged = new Set([...(map[username] || []), ...rows.map((r) => r.restroom_id).filter(Boolean)]);
    map[username] = Array.from(merged);
    localStorage.setItem(STORAGE_KEYS.FAVORITES, JSON.stringify(map));
    return merged;
  } catch {
    return getFavorites(username);
  }
}

export function getFavorites(username) {
  if (!username) return new Set();
  const raw = localStorage.getItem(STORAGE_KEYS.FAVORITES);
  const map = raw ? JSON.parse(raw) : {};
  return new Set(map[username] || []);
}

export async function toggleFavoriteEntry(username, restroomId) {
  const raw = localStorage.getItem(STORAGE_KEYS.FAVORITES);
  const map = raw ? JSON.parse(raw) : {};
  const set = new Set(map[username] || []);
  let added = false;
  if (set.has(restroomId)) {
    set.delete(restroomId);
  } else {
    set.add(restroomId);
    added = true;
  }
  map[username] = Array.from(set);
  localStorage.setItem(STORAGE_KEYS.FAVORITES, JSON.stringify(map));

  if (isSupabaseConnected() && !String(restroomId).startsWith("demo-") && !String(restroomId).startsWith("local-")) {
    try {
      const session = await refreshCloudSessionIfNeeded();
      if (!session || session.authProvider !== "supabase" || !session.accessToken || !session.userId) {
        return added;
      }
      const { url, pubKey } = getSupabaseConfig();
      if (added) {
        await fetch(`${url}/rest/v1/user_favorites?on_conflict=username,restroom_id`, {
          method: "POST",
          headers: buildHeaders(pubKey, "ignore", session.accessToken),
          body: JSON.stringify([{
            username,
            restroom_id: restroomId,
            auth_user_id: session.userId
          }])
        });
      } else {
        await fetch(
          `${url}/rest/v1/user_favorites?auth_user_id=eq.${encodeURIComponent(session.userId)}&restroom_id=eq.${encodeURIComponent(restroomId)}`,
          { method: "DELETE", headers: buildHeaders(pubKey, false, session.accessToken) }
        );
      }
    } catch {
      // Keep local favorite even if offline
    }
  }
  return added;
}
