import {
  computeMetrics,
  confirmStillWorkingEntry,
  consumeAuthCallbackFromUrl,
  createRestroomEntry,
  deleteFlagEntry,
  deleteReviewEntry,
  fetchAllRestrooms,
  flagIssueEntry,
  getActiveMember,
  getFavorites,
  isLocalUsernameTaken,
  refreshCloudSessionIfNeeded,
  registerMember,
  sendMagicLink,
  signInMember,
  signOutMember,
  submitReviewEntry,
  syncCloudFavorites,
  toggleFavoriteEntry,
  verifyEmailOtp
} from "./supabaseClient.js";
import { downloadRestroomGuidePdf } from "./pdfGuide.js";
import { RestroomMapController, buildAmenityMetadata } from "./mapView.js";

const EYE_SVG = `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7-10-7-10-7Z"/><circle cx="12" cy="12" r="3"/></svg>`;
const EYE_OFF_SVG = `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M9.88 9.88a3 3 0 1 0 4.24 4.24"/><path d="M10.73 5.08A10.43 10.43 0 0 1 12 5c6.5 0 10 7 10 7a13.16 13.16 0 0 1-1.67 2.68"/><path d="M6.61 6.61A13.53 13.53 0 0 0 2 12s3.5 7 10 7a9.74 9.74 0 0 0 5.39-1.61"/><line x1="2" y1="2" x2="22" y2="22"/></svg>`;
const SUN_SVG = `<svg width="19" height="19" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.41 1.41M17.66 17.66l1.41 1.41M2 12h2M20 12h2M6.34 17.66l-1.41 1.41M19.07 4.93l-1.41 1.41"/></svg>`;
const MOON_SVG = `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 12.79A9 9 0 1 1 11.21 3 7 7 0 0 0 21 12.79Z"/></svg>`;
const ICON_USER = `<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="8" r="4"/><path d="M4 20a8 8 0 0 1 16 0"/></svg>`;
const ICON_AT = `<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="4"/><path d="M16 8v5a3 3 0 0 0 6 0v-1a10 10 0 1 0-4 8"/></svg>`;
const ICON_LOCK = `<svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>`;
const ICON_CHECK = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;
const ICON_ALERT = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.3" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>`;
const ICON_MAIL_SPARK = `<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="4" width="20" height="16" rx="2"/><path d="m22 7-8.97 5.7a1.94 1.94 0 0 1-2.06 0L2 7"/></svg>`;

const state = {
  restrooms: [],
  mode: "DEMO",
  activeView: "viewFinder",
  finderViewMode: "list", // "list" | "map"
  member: getActiveMember(),
  favorites: new Set(),
  userCoords: null,
  addCoords: null,
  selectedId: null,
  filters: {
    working: true,
    favorites: false,
    free: false,
    pwd: false,
    tissue: false,
    city: "",
    query: "",
    sort: "RATING"
  }
};

const $ = (id) => document.getElementById(id);

let toastTimer = null;
function showToast(msg) {
  const el = $("toast");
  el.textContent = msg;
  el.classList.add("show");
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove("show"), 3200);
}

function escapeHtml(s) {
  return String(s ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

function haversineKm(lat1, lon1, lat2, lon2) {
  const toRad = (d) => (d * Math.PI) / 180;
  const R = 6371;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
  return R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function bidetLabel(status) {
  return {
    WORKING: "Working Bidet",
    WEAK_PRESSURE: "Weak Pressure",
    PAY_LOUNGE_ONLY: "Pay Lounge",
    BROKEN: "Broken Bidet",
    NONE: "No Bidet"
  }[status] || "Unknown";
}

function bidetPillClass(status) {
  if (status === "WORKING") return "pill-mint";
  if (status === "WEAK_PRESSURE" || status === "PAY_LOUNGE_ONLY") return "pill-amber";
  return "pill-red";
}

function scorePillClass(weighted, badge) {
  if (badge === "Unrated" || weighted <= 0) return "pill-slate";
  if (badge === "Emergency Only" || weighted < 2.5) return "pill-red";
  return "pill-indigo";
}

function bidetStripeClass(status) {
  if (status === "WORKING") return "stripe-ok";
  if (status === "WEAK_PRESSURE" || status === "PAY_LOUNGE_ONLY") return "stripe-warn";
  return "stripe-danger";
}

function genderLabel(g) {
  return {
    BOTH_SEPARATE: "Male & Female",
    ALL_GENDER: "All-Gender",
    MALE: "Male",
    FEMALE: "Female",
    PWD_ONLY: "PWD"
  }[g] || "General";
}

function formatShareVerdict(r) {
  const m = computeMetrics(r);
  const score = m.count > 0 ? `★ ${m.weighted.toFixed(2)} (${m.badge})` : "Unrated";
  const fee = r.fee_php <= 0 ? "Free" : `PHP ${Math.round(r.fee_php)}`;
  const am = [
    r.is_pwd_accessible && "PWD",
    r.has_tissue && "Tissue",
    r.has_soap && "Soap",
    r.has_working_lock && "Lock",
    r.has_aircon && "Aircon"
  ].filter(Boolean).join(", ");
  return `${r.venue_name} (${r.location_detail}, ${r.city}) — ${bidetLabel(r.bidet_status)} | ${score} | ${fee}${am ? " | " + am : ""} [May Bidet Ba?]`;
}

function openDirections(r) {
  const q = r.latitude != null && r.longitude != null
    ? `${r.latitude},${r.longitude}`
    : encodeURIComponent(`${r.venue_name} ${r.city} Philippines`);
  window.open(`https://www.google.com/maps/search/?api=1&query=${q}`, "_blank", "noopener");
}

async function shareRestroom(r) {
  const text = formatShareVerdict(r);
  if (navigator.share) {
    try {
      await navigator.share({ title: `May Bidet Ba? — ${r.venue_name}`, text });
      return;
    } catch {
      // Fall through to clipboard if cancelled/unsupported
    }
  }
  try {
    await navigator.clipboard.writeText(text);
    showToast(`Copied verdict for ${r.venue_name}!`);
  } catch {
    showToast(text);
  }
}

// ---------- Navigation & Theme ----------

function updateHeaderAuthVisibility() {
  const hideOnAccount = state.activeView === "viewAccount";
  $("btnHeaderAuth").classList.toggle("hidden", hideOnAccount);
}

function switchView(viewId) {
  state.activeView = viewId;
  document.querySelectorAll(".view-panel").forEach((el) => el.classList.remove("active"));
  $(viewId).classList.add("active");

  document.querySelectorAll(".nav-tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.nav === viewId);
  });
  updateHeaderAuthVisibility();
  window.scrollTo({ top: 0, behavior: "smooth" });
}

function applyTheme(dark, persist = true) {
  document.documentElement.setAttribute("data-theme", dark ? "dark" : "light");
  if (persist) {
    localStorage.setItem("mbb_theme", dark ? "dark" : "light");
  }
  const slot = $("themeIconSlot");
  if (slot) slot.innerHTML = dark ? SUN_SVG : MOON_SVG;
  const btn = $("btnTheme");
  if (btn) {
    const label = dark ? "Switch to light mode" : "Switch to dark mode";
    btn.setAttribute("aria-label", label);
    btn.setAttribute("title", label);
  }
  const metaTheme = $("metaThemeColor");
  if (metaTheme) {
    metaTheme.setAttribute("content", dark ? "#0B1120" : "#FFFFFF");
  }
  if (mapController) {
    mapController.setTheme(dark ? "dark" : "light");
  }
}

function extractInitials(name) {
  const parts = (name || "MB").trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return "MB";
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

function syncMemberUi() {
  state.member = getActiveMember();
  state.favorites = state.member ? getFavorites(state.member.username) : new Set();
  const isMember = Boolean(state.member);

  $("btnHeaderAuth").textContent = isMember ? state.member.displayName.split(" ")[0] : "Sign In";
  updateHeaderAuthVisibility();
  document.querySelectorAll(".nav-account-label").forEach((el) => {
    el.textContent = isMember ? "Member" : "Account";
  });
  $("chipFavorites").classList.toggle("hidden", !isMember);
  if (!isMember && state.filters.favorites) {
    state.filters.favorites = false;
    $("chipFavorites").classList.remove("active");
  }

  $("memberSignedInCard").classList.toggle("hidden", !isMember);
  $("memberAuthCard").classList.toggle("hidden", isMember);
  if (isMember) {
    $("memberNameHeading").textContent = state.member.displayName;
    const isCloud = state.member.authProvider === "supabase";
    $("memberAvatarBadge").textContent = extractInitials(state.member.displayName);
    $("memberProviderPill").textContent = isCloud ? "Cloud Member" : "Local Member";
    $("memberUserSub").textContent = isCloud
      ? `${state.member.email || "@" + state.member.username} · Synced across Desktop & Mobile`
      : `@${state.member.username} · Saved on this device (sign in with email for cloud sync)`;
    $("memberFavCount").textContent = String(state.favorites.size);
    $("memberSyncState").textContent = isCloud ? "Supabase Auth" : "Local Device";
  }

  $("addGuestGate").classList.toggle("hidden", isMember);
  $("addRestroomForm").classList.toggle("hidden", !isMember);
}

// ---------- Data Loading & Emergency Finder Rendering ----------

async function reloadData() {
  try {
    const res = await fetchAllRestrooms();
    state.mode = res.mode;
    state.restrooms = res.items;

    const isLive = res.mode === "SUPABASE";
    const sub = $("brandSubtitle");
    if (sub) {
      sub.textContent = isLive
        ? `${state.restrooms.length} community-verified CRs`
        : "Community-verified CRs · Offline cache";
    }

    populateCities();
    renderFinderCards();
    if (state.selectedId) {
      renderDetail(state.selectedId);
    }
  } catch (err) {
    const sub = $("brandSubtitle");
    if (sub) sub.textContent = "Community-verified CRs · Offline cache";
    showToast(err.message || "Could not reach Supabase");
  }
}

function populateCities() {
  const select = $("citySelect");
  const prev = select.value;
  const cities = [...new Set(state.restrooms.map((r) => r.city).filter(Boolean))].sort((a, b) =>
    a.localeCompare(b)
  );
  select.innerHTML = `<option value="">All Cities</option>` +
    cities.map((c) => `<option value="${escapeHtml(c)}">${escapeHtml(c)}</option>`).join("");
  if (cities.includes(prev)) select.value = prev;
}

function getFilteredRestrooms() {
  const f = state.filters;
  const q = f.query.trim().toLowerCase();

  let list = state.restrooms.filter((r) => {
    if (r.verification_status === "ARCHIVED") return false;
    if (f.working && r.bidet_status !== "WORKING") return false;
    if (f.favorites && !state.favorites.has(r.id)) return false;
    if (f.free && Number(r.fee_php || 0) > 0) return false;
    if (f.pwd && !r.is_pwd_accessible) return false;
    if (f.tissue && !r.has_tissue) return false;
    if (f.city && (r.city || "").toLowerCase() !== f.city.toLowerCase()) return false;
    if (q) {
      const hay = `${r.venue_name} ${r.city} ${r.province} ${r.address || ""} ${r.building_wing} ${r.floor_level} ${r.landmark_hint} ${r.location_detail}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    return true;
  });

  list = list.map((r) => {
    const metrics = computeMetrics(r);
    let distKm = null;
    if (state.userCoords && r.latitude != null && r.longitude != null) {
      distKm = haversineKm(state.userCoords.lat, state.userCoords.lon, r.latitude, r.longitude);
    }
    return { ...r, _metrics: metrics, _distKm: distKm };
  });

  if (f.sort === "NEAREST") {
    list.sort((a, b) => (a._distKm ?? 99999) - (b._distKm ?? 99999) || b._metrics.weighted - a._metrics.weighted);
  } else if (f.sort === "REVIEWS") {
    list.sort((a, b) => b._metrics.count - a._metrics.count || b._metrics.weighted - a._metrics.weighted);
  } else if (f.sort === "FEE") {
    list.sort((a, b) => (a.fee_php || 0) - (b.fee_php || 0) || b._metrics.weighted - a._metrics.weighted);
  } else if (f.sort === "AZ") {
    list.sort((a, b) => (a.venue_name || "").localeCompare(b.venue_name || ""));
  } else {
    list.sort((a, b) => b._metrics.weighted - a._metrics.weighted || b._metrics.count - a._metrics.count);
  }
  return list;
}

function renderAmenityMetaLine(r, reviewCount, includeVerification = true) {
  const meta = buildAmenityMetadata(r, reviewCount);
  const parts = [];
  parts.push(`<span class="${meta.feeKind === "free" ? "meta-fee-free" : "meta-fee-paid"}">${escapeHtml(meta.feeText)}</span>`);
  for (const item of meta.items) {
    parts.push(`<span>${escapeHtml(item)}</span>`);
  }
  parts.push(`<span class="meta-muted">${escapeHtml(meta.reviewsText)}</span>`);
  if (includeVerification) {
    const isVerified = r.verification_status === "VERIFIED";
    const verText = isVerified ? "✓ Verified" : (r.verification_status || "Pending").replace("_", " ");
    parts.push(`<span class="${isVerified ? "meta-verified" : "meta-pending"}">${escapeHtml(verText)}</span>`);
  }
  return `<div class="amenity-meta-line">${parts.join('<span class="meta-dot" aria-hidden="true">•</span>')}</div>`;
}

let mapController = null;
let selectedMapRestroom = null;

function ensureMapController() {
  if (!mapController && $("restroomMapCanvas")) {
    mapController = new RestroomMapController($("restroomMapCanvas"), {
      onSelect: (restroom) => showMapPreviewCard(restroom),
      onClearSelection: () => hideMapPreviewCard()
    });
  }
  return mapController;
}

function hideMapPreviewCard() {
  selectedMapRestroom = null;
  const card = $("mapPreviewCard");
  if (card) {
    card.classList.add("hidden");
    card.innerHTML = "";
  }
}

function showMapPreviewCard(r) {
  const card = $("mapPreviewCard");
  if (!card || !r) return;
  selectedMapRestroom = r;
  const m = r._metrics || computeMetrics(r);
  const wing = r.building_wing ? `${r.building_wing} · ` : "";
  const floorPart = r.floor_level ? `${r.floor_level} (${r.landmark_hint})` : r.location_detail;
  const scoreText = m.count > 0 ? `★ ${m.weighted.toFixed(2)} · ${m.badge}` : "Unrated";
  const distPill = r._distKm != null ? `<span class="pill pill-slate">📍 ${r._distKm.toFixed(1)} km</span>` : "";

  card.className = `map-preview-card ${bidetStripeClass(r.bidet_status)}`;
  card.innerHTML = `
    <div class="map-preview-head">
      <div>
        <h3 class="venue-title">${escapeHtml(r.venue_name)}</h3>
        <p class="venue-sub">${escapeHtml(wing + floorPart)} · ${escapeHtml(r.city)}</p>
      </div>
      <button class="map-preview-close" type="button" data-map-close aria-label="Close preview">✕</button>
    </div>
    <div class="badge-row">
      <span class="pill ${bidetPillClass(r.bidet_status)}">${escapeHtml(bidetLabel(r.bidet_status))}</span>
      <span class="pill ${scorePillClass(m.weighted, m.badge)}">${escapeHtml(scoreText)}</span>
      ${distPill}
    </div>
    ${renderAmenityMetaLine(r, m.count, true)}
    <div class="action-row">
      <button class="btn-icon" type="button" data-map-directions>📍 Directions</button>
      <button class="btn btn-primary" type="button" data-map-view-detail>View Full Details →</button>
    </div>`;
}

function setFinderViewMode(mode) {
  const next = mode === "map" ? "map" : "list";
  state.finderViewMode = next;
  $("btnViewList")?.classList.toggle("active", next === "list");
  $("btnViewList")?.setAttribute("aria-selected", String(next === "list"));
  $("btnViewMap")?.classList.toggle("active", next === "map");
  $("btnViewMap")?.setAttribute("aria-selected", String(next === "map"));

  $("cardsList")?.classList.toggle("hidden", next === "map");
  $("mapViewWrap")?.classList.toggle("hidden", next !== "map");

  if (next === "map") {
    syncMapView(getFilteredRestrooms(), true);
  }
}

function syncMapView(list, autoFit = false) {
  if (state.finderViewMode !== "map") return;
  const ctrl = ensureMapController();
  if (!ctrl) return;
  const theme = document.documentElement.getAttribute("data-theme") === "light" ? "light" : "dark";
  const stats = ctrl.updateMarkers(list, { userCoords: state.userCoords, autoFit, theme });
  ctrl.invalidateSize();

  const offlineEl = $("mapOfflineNotice");
  if (offlineEl) offlineEl.classList.toggle("hidden", !stats.offlineFallback);

  const statsEl = $("mapPinStats");
  if (statsEl) {
    statsEl.textContent = stats.unpinnedCount > 0
      ? `${stats.pinnedCount} pinned · ${stats.unpinnedCount} no GPS`
      : `${stats.pinnedCount} pinned`;
  }

  // Keep preview card synced if selected item was filtered out
  if (selectedMapRestroom) {
    const refreshed = list.find((item) => item.id === selectedMapRestroom.id);
    if (refreshed) {
      showMapPreviewCard(refreshed);
    } else {
      ctrl.setSelectedId(null);
      hideMapPreviewCard();
    }
  }
}

function renderFinderCards() {
  const list = getFilteredRestrooms();
  $("resultCount").textContent = `${list.length} restroom${list.length === 1 ? "" : "s"} found`;
  const container = $("cardsList");

  if (state.finderViewMode === "map") {
    syncMapView(list, true);
  }

  if (!list.length) {
    container.innerHTML = `
      <div class="clay-card">
        <h3 class="venue-title">No matching restrooms found</h3>
        <p class="venue-sub">Try toggling off a filter chip, choosing All Cities, or clearing your search.</p>
      </div>`;
    return;
  }

  container.innerHTML = list.map((r) => {
    const m = r._metrics;
    const isFav = state.favorites.has(r.id);
    const wing = r.building_wing ? `${r.building_wing} · ` : "";
    const floorPart = r.floor_level ? `${r.floor_level} (${r.landmark_hint})` : r.location_detail;
    const scoreText = m.count > 0 ? `★ ${m.weighted.toFixed(2)} · ${m.badge}` : "Unrated";
    const distPill = r._distKm != null ? `<span class="pill pill-slate">📍 ${r._distKm.toFixed(1)} km</span>` : "";

    return `
      <article class="clay-card restroom-card ${bidetStripeClass(r.bidet_status)}" data-open-id="${escapeHtml(r.id)}">
        <div class="card-head">
          <div>
            <h3 class="venue-title">${escapeHtml(r.venue_name)}</h3>
            <p class="venue-sub">${escapeHtml(wing + floorPart)} · ${escapeHtml(r.city)}, ${escapeHtml(r.province)}</p>
          </div>
        </div>

        <!-- Top 3 High-Contrast Anchor Badges Only: Bidet Status, Rating, Distance -->
        <div class="badge-row">
          <span class="pill ${bidetPillClass(r.bidet_status)}">${escapeHtml(bidetLabel(r.bidet_status))}</span>
          <span class="pill ${scorePillClass(m.weighted, m.badge)}">${escapeHtml(scoreText)}</span>
          ${distPill}
        </div>

        <!-- Lightweight Plain-Text Secondary Amenities (middot-separated, zero pill clutter) -->
        ${renderAmenityMetaLine(r, m.count, true)}

        <div class="action-row">
          <div class="action-group">
            <button class="btn-icon ${isFav ? "starred" : ""}" data-star-id="${escapeHtml(r.id)}" type="button" aria-label="${isFav ? "Remove from favorites" : "Save to favorites"}">${isFav ? "★" : "☆"}</button>
            <button class="btn-icon" data-maps-id="${escapeHtml(r.id)}" type="button">📍 Maps</button>
            <button class="btn-icon" data-share-id="${escapeHtml(r.id)}" type="button">Share</button>
          </div>
          <button class="btn btn-outline-accent" data-inspect-id="${escapeHtml(r.id)}" type="button">Inspect &amp; Review →</button>
        </div>
      </article>`;
  }).join("");
}

// ---------- Restroom Detail Rendering ----------

function renderDetail(id) {
  const r = state.restrooms.find((x) => x.id === id);
  if (!r) return;
  state.selectedId = id;
  const m = computeMetrics(r);
  const isMember = Boolean(state.member);
  const isFav = state.favorites.has(r.id);

  const starBtn = $("btnDetailStar");
  starBtn.classList.remove("hidden");
  starBtn.classList.toggle("starred", isFav);
  starBtn.textContent = isFav ? "★" : "☆";

  $("detailMemberActions").classList.toggle("hidden", !isMember);
  $("guestReviewPrompt").classList.toggle("hidden", isMember);
  $("reviewForm").classList.toggle("hidden", !isMember);
  $("flagForm").classList.add("hidden");

  const scoreText = m.count > 0 ? `★ ${m.weighted.toFixed(2)} · ${m.badge}` : "Unrated";
  $("detailHeaderCard").innerHTML = `
    <div>
      <h2 class="venue-title" style="font-size:19px;">${escapeHtml(r.venue_name)}</h2>
      <p class="venue-sub">${escapeHtml(r.location_detail)} · ${escapeHtml(r.city)}, ${escapeHtml(r.province)} · ${escapeHtml(genderLabel(r.gender_access))}</p>
    </div>
    <div class="badge-row">
      <span class="pill ${bidetPillClass(r.bidet_status)}">${escapeHtml(bidetLabel(r.bidet_status))}</span>
      <span class="pill ${scorePillClass(m.weighted, m.badge)}">${escapeHtml(scoreText)}</span>
    </div>
    ${renderAmenityMetaLine(r, m.count, true)}
    <div class="muted-text" style="font-weight:700;">
      Poopability: ${m.avgPoop.toFixed(2)} · Cleanliness: ${m.avgClean.toFixed(2)} · Water Pressure: ${m.avgPress.toFixed(2)} (${m.count} reviews)
    </div>`;

  const myUserId = state.member?.userId || null;
  const myUsername = state.member?.username || null;
  const feedParts = [];
  for (const fl of r.flags || []) {
    const canDelete = Boolean(
      (myUserId && fl.id && fl.auth_user_id === myUserId) ||
      (myUsername && fl._local && fl.id && fl.reporter_username === myUsername)
    );
    feedParts.push(`
      <div class="flag-item">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
          <strong>FLAG · ${escapeHtml(fl.issue_type)} (${escapeHtml(fl.status || "OPEN")}) — ${escapeHtml(fl.reporter_name || "Member")}</strong>
          ${canDelete ? `<button class="btn btn-secondary" style="padding:2px 8px; font-size:11px;" data-del-flag="${escapeHtml(fl.id)}" type="button">Delete</button>` : ""}
        </div>
        <span>${escapeHtml(fl.details || "")}</span>
      </div>`);
  }
  for (const sp of r.source_posts || []) {
    feedParts.push(`
      <div class="review-item">
        <strong style="color:var(--accent-text);">VERIFIED SOURCE POST · ${escapeHtml(sp.extraction_confidence || "MEDIUM")}</strong>
        <span>${escapeHtml(sp.raw_text)}</span>
        ${sp.source_url ? `<span class="muted-text">${escapeHtml(sp.source_url)}</span>` : ""}
      </div>`);
  }
  for (const rev of r.reviews || []) {
    const canDelete = Boolean(
      (myUserId && rev.id && rev.auth_user_id === myUserId) ||
      (myUsername && rev._local && rev.id && rev.reviewer_username === myUsername)
    );
    feedParts.push(`
      <div class="review-item">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
          <strong>${escapeHtml(rev.reviewer_name || "Member")} · ${escapeHtml(rev.visited_date || "")} · ${escapeHtml(rev.crowd_level || "MODERATE")}</strong>
          ${canDelete ? `<button class="btn btn-secondary" style="padding:2px 8px; font-size:11px;" data-del-review="${escapeHtml(rev.id)}" type="button">Delete</button>` : ""}
        </div>
        <span style="color:var(--accent-text); font-weight:700; font-size:12px;">
          Poopability ${rev.poopability_rating}/5 · Cleanliness ${rev.cleanliness_rating}/5 · Pressure ${rev.water_pressure_rating}/5
        </span>
        <span>${escapeHtml(rev.field_notes || "")}</span>
      </div>`);
  }

  $("detailFeed").innerHTML = feedParts.length
    ? feedParts.join("")
    : `<p class="muted-text" style="margin:0;">No reviews yet. Be the first Member to rate this restroom!</p>`;
}

// ---------- Reusable Auth Component & Slide-Up Mobile Bottom Sheet ----------

function evaluatePasswordStrength(pw) {
  const s = pw || "";
  if (!s) return { level: 0, cls: "", label: "Use at least 6 characters" };
  if (s.length < 6) return { level: 1, cls: "weak", label: "Too short (min 6 chars)" };
  let score = 1;
  if (s.length >= 8) score++;
  if (/[A-Z]/.test(s) && /[a-z]/.test(s)) score++;
  if (/\d/.test(s) || /[^A-Za-z0-9]/.test(s)) score++;
  if (score <= 1) return { level: 1, cls: "weak", label: "Weak" };
  if (score === 2) return { level: 2, cls: "fair", label: "Fair" };
  if (score === 3) return { level: 3, cls: "good", label: "Good" };
  return { level: 4, cls: "strong", label: "Strong" };
}

function validateIdentifierLive(rawValue, isRegister) {
  const val = (rawValue || "").trim();
  if (!val) return { state: "empty", msg: "" };
  const isEmail = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(val);
  if (isEmail) {
    return { state: "valid", msg: isRegister ? "Cloud email — syncs across Desktop & Mobile" : "Cloud email ready" };
  }
  if (val.includes("@")) {
    return { state: "invalid", msg: "Enter a full email (e.g., name@gmail.com)" };
  }
  const cleanUser = val.toLowerCase();
  if (!/^[a-z0-9_.-]{3,30}$/.test(cleanUser)) {
    return { state: "invalid", msg: "Use 3–30 letters, numbers, _, . or an email" };
  }
  if (isRegister && isLocalUsernameTaken(cleanUser)) {
    const suggestion = `${cleanUser.slice(0, 24)}${Math.floor(10 + Math.random() * 89)}`;
    return { state: "invalid", msg: `Username taken — try adding numbers (e.g., ${suggestion})` };
  }
  return { state: "valid", msg: isRegister ? "Username available on this device" : "Local username ready" };
}

function setButtonLoading(btn, isLoading, loadingText, idleText) {
  if (!btn) return;
  btn.disabled = isLoading;
  btn.innerHTML = isLoading
    ? `<span class="btn-spinner" aria-hidden="true"></span><span>${escapeHtml(loadingText)}</span>`
    : escapeHtml(idleText);
}

function mountAuthWidget(container, { idPrefix = "page", defaultMode = "signin", onAuthenticated } = {}) {
  if (!container) return null;
  const p = idPrefix;
  container.innerHTML = `
    <div class="auth-widget">
      <div class="auth-header-block">
        <h2 id="${p}AuthHeading" class="auth-heading">Welcome back</h2>
        <div class="perk-row" aria-label="Member perks">
          <span class="perk-chip">+ Add CRs</span>
          <span class="perk-chip">★ Rate Bidet Pressure</span>
          <span class="perk-chip">♥ Save Favorites</span>
        </div>
        <p class="auth-guest-note">No login needed just to search.</p>
      </div>

      <div id="${p}SegBar" class="auth-segment" data-mode="signin" role="tablist" aria-label="Account mode">
        <div class="auth-segment-thumb" aria-hidden="true"></div>
        <button id="${p}SegSignIn" class="auth-seg-btn active" role="tab" aria-selected="true" type="button">Sign In</button>
        <button id="${p}SegRegister" class="auth-seg-btn" role="tab" aria-selected="false" type="button">Create Account</button>
      </div>

      <button id="${p}BtnMagicToggle" class="btn-quick-auth" type="button">
        ${ICON_MAIL_SPARK}
        <span>Continue with Magic Link</span>
      </button>

      <form id="${p}MagicForm" class="magic-link-panel hidden" novalidate>
        <div class="field-group">
          <label class="field-label" for="${p}MagicEmail">Passwordless Email Link / Code</label>
          <div class="auth-input-wrap" id="${p}MagicEmailWrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_AT}</span>
            <input id="${p}MagicEmail" class="auth-input" type="email" inputmode="email"
              autocomplete="email" autocapitalize="none" autocorrect="off" spellcheck="false"
              enterkeyhint="send" placeholder="you@email.com" required />
            <span class="input-status-icon" id="${p}MagicEmailStatus" aria-hidden="true"></span>
          </div>
          <span class="field-hint" id="${p}MagicEmailHint">We'll email a one-tap sign-in link (or 6-digit code).</span>
        </div>
        <button id="${p}MagicSubmit" class="btn btn-primary btn-full btn-tactile" type="submit">Send Sign-In Link / Code</button>
        <div id="${p}OtpVerifyBox" class="field-group hidden" style="margin-top:10px; padding-top:10px; border-top:1px solid var(--border);">
          <label class="field-label" for="${p}OtpCode">Have a 6-digit code in the email?</label>
          <div class="auth-input-wrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_LOCK}</span>
            <input id="${p}OtpCode" class="auth-input" type="text" inputmode="numeric"
              autocomplete="one-time-code" maxlength="8" placeholder="Enter 6-digit code" />
          </div>
          <button id="${p}OtpVerifyBtn" class="btn btn-secondary btn-full btn-tactile" type="button" style="margin-top:8px;">Verify Code &amp; Sign In</button>
        </div>
      </form>

      <div class="auth-divider" aria-hidden="true"><span>or</span></div>

      <div id="${p}AuthAlert" class="auth-alert is-error hidden" role="alert"></div>

      <!-- Sign In Form -->
      <form id="${p}LoginForm" class="auth-form" novalidate>
        <div class="field-group">
          <label class="field-label" for="${p}LoginUser">Email or Username</label>
          <div class="auth-input-wrap" id="${p}LoginUserWrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_AT}</span>
            <input id="${p}LoginUser" class="auth-input" type="text"
              autocomplete="username" autocapitalize="none" autocorrect="off" spellcheck="false"
              enterkeyhint="next" placeholder="you@email.com or contributor" value="contributor" required />
            <span class="input-status-icon" id="${p}LoginUserStatus" aria-hidden="true"></span>
          </div>
          <span class="field-hint" id="${p}LoginUserHint">Demo account: contributor / contrib123</span>
        </div>

        <div class="field-group">
          <label class="field-label" for="${p}LoginPass">Password</label>
          <div class="auth-input-wrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_LOCK}</span>
            <input id="${p}LoginPass" class="auth-input" type="password"
              autocomplete="current-password" enterkeyhint="done" placeholder="Enter your password" required />
            <button class="auth-eye-btn" type="button" data-eye-target="${p}LoginPass" aria-label="Show password" aria-pressed="false"></button>
          </div>
        </div>

        <button id="${p}LoginSubmit" class="btn btn-primary btn-full btn-tactile" type="submit">Sign In</button>
      </form>

      <!-- Create Account Form (Single Password + Live Strength Bar) -->
      <form id="${p}RegForm" class="auth-form hidden" novalidate>
        <div class="field-group">
          <label class="field-label" for="${p}RegName">Display Name</label>
          <div class="auth-input-wrap" id="${p}RegNameWrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_USER}</span>
            <input id="${p}RegName" class="auth-input" type="text"
              autocomplete="name" enterkeyhint="next" placeholder="e.g., Alex Rivera" required />
            <span class="input-status-icon" id="${p}RegNameStatus" aria-hidden="true"></span>
          </div>
        </div>

        <div class="field-group">
          <label class="field-label" for="${p}RegUser">Email (Cloud Sync) or Username</label>
          <div class="auth-input-wrap" id="${p}RegUserWrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_AT}</span>
            <input id="${p}RegUser" class="auth-input" type="text"
              autocomplete="username" autocapitalize="none" autocorrect="off" spellcheck="false"
              enterkeyhint="next" placeholder="you@email.com or alex_r" required />
            <span class="input-status-icon" id="${p}RegUserStatus" aria-hidden="true"></span>
          </div>
          <span class="field-hint" id="${p}RegUserHint">Use your email to sync Favorites across Desktop &amp; Mobile.</span>
        </div>

        <div class="field-group">
          <label class="field-label" for="${p}RegPass">Password</label>
          <div class="auth-input-wrap" id="${p}RegPassWrap">
            <span class="input-lead-icon" aria-hidden="true">${ICON_LOCK}</span>
            <input id="${p}RegPass" class="auth-input" type="password"
              autocomplete="new-password" enterkeyhint="done" placeholder="At least 6 characters" required />
            <button class="auth-eye-btn" type="button" data-eye-target="${p}RegPass" aria-label="Show password" aria-pressed="false"></button>
          </div>
          <div class="pw-strength-wrap" aria-live="polite">
            <div class="pw-strength-bars" id="${p}PwBars">
              <span class="pw-bar"></span>
              <span class="pw-bar"></span>
              <span class="pw-bar"></span>
              <span class="pw-bar"></span>
            </div>
            <div class="pw-strength-meta">
              <span id="${p}PwStrengthLabel">Use at least 6 characters</span>
              <span>No confirm needed</span>
            </div>
          </div>
        </div>

        <button id="${p}RegSubmit" class="btn btn-primary btn-full btn-tactile" type="submit">Create Member Account</button>
      </form>
    </div>
  `;

  const el = (suffix) => document.getElementById(`${p}${suffix}`);

  // Eye toggles inside this widget
  container.querySelectorAll(".auth-eye-btn").forEach((btn) => {
    btn.innerHTML = EYE_SVG;
    btn.addEventListener("click", () => {
      const target = document.getElementById(btn.dataset.eyeTarget);
      if (!target) return;
      const showing = target.type === "text";
      target.type = showing ? "password" : "text";
      btn.innerHTML = showing ? EYE_SVG : EYE_OFF_SVG;
      btn.setAttribute("aria-label", showing ? "Show password" : "Hide password");
      btn.setAttribute("aria-pressed", String(!showing));
      target.focus();
    });
  });

  // Mobile virtual-keyboard safety: scroll focused inputs gently into view
  container.querySelectorAll(".auth-input").forEach((input) => {
    input.addEventListener("focus", () => {
      setTimeout(() => {
        input.scrollIntoView({ block: "nearest", behavior: "smooth" });
      }, 180);
    });
  });

  const showAlert = (msg, kind = "error") => {
    const box = el("AuthAlert");
    box.textContent = msg;
    box.classList.remove("hidden", "is-error", "is-success");
    box.classList.add(kind === "success" ? "is-success" : "is-error");
  };
  const clearAlert = () => el("AuthAlert").classList.add("hidden");

  const setMode = (mode) => {
    const isSignIn = mode !== "register";
    clearAlert();
    el("SegBar").dataset.mode = isSignIn ? "signin" : "register";
    el("SegSignIn").classList.toggle("active", isSignIn);
    el("SegSignIn").setAttribute("aria-selected", String(isSignIn));
    el("SegRegister").classList.toggle("active", !isSignIn);
    el("SegRegister").setAttribute("aria-selected", String(!isSignIn));
    el("LoginForm").classList.toggle("hidden", !isSignIn);
    el("RegForm").classList.toggle("hidden", isSignIn);
    el("AuthHeading").textContent = isSignIn ? "Welcome back" : "Create your account";
    el("MagicForm").classList.add("hidden");
    el("BtnMagicToggle").classList.remove("active");
  };

  el("SegSignIn").addEventListener("click", () => setMode("signin"));
  el("SegRegister").addEventListener("click", () => setMode("register"));

  // Magic Link quick-auth toggle & submit
  el("BtnMagicToggle").addEventListener("click", () => {
    clearAlert();
    const hidden = el("MagicForm").classList.toggle("hidden");
    el("BtnMagicToggle").classList.toggle("active", !hidden);
    if (!hidden) {
      el("MagicEmail").focus();
    }
  });

  el("MagicForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    clearAlert();
    const submitBtn = el("MagicSubmit");
    setButtonLoading(submitBtn, true, "Sending…", "Send Sign-In Link / Code");
    try {
      const res = await sendMagicLink(el("MagicEmail").value);
      el("OtpVerifyBox").classList.remove("hidden");
      showAlert(`Sign-in email sent to ${res.email}! Tap the link or enter the 6-digit code below.`, "success");
      showToast("Check your email for the sign-in link or code!");
      el("OtpCode").focus();
    } catch (err) {
      showAlert(err.message || "Could not send magic link.", "error");
    } finally {
      setButtonLoading(submitBtn, false, "Sending…", "Send Sign-In Link / Code");
    }
  });

  el("OtpVerifyBtn").addEventListener("click", async () => {
    clearAlert();
    const verifyBtn = el("OtpVerifyBtn");
    setButtonLoading(verifyBtn, true, "Verifying…", "Verify Code & Sign In");
    try {
      const m = await verifyEmailOtp(el("MagicEmail").value, el("OtpCode").value);
      el("MagicForm").reset();
      el("OtpVerifyBox").classList.add("hidden");
      el("MagicForm").classList.add("hidden");
      el("BtnMagicToggle").classList.remove("active");
      syncMemberUi();
      renderFinderCards();
      if (state.selectedId) renderDetail(state.selectedId);
      if (onAuthenticated) {
        await onAuthenticated(m);
      } else {
        switchView("viewFinder");
      }
      showToast(`Signed in (Cloud) as ${m.displayName}`);
    } catch (err) {
      showAlert(err.message || "Invalid verification code.", "error");
    } finally {
      setButtonLoading(verifyBtn, false, "Verifying…", "Verify Code & Sign In");
    }
  });

  // Live inline validation helpers
  const applyFieldValidation = (wrap, statusEl, hintEl, result, defaultHint) => {
    wrap.classList.remove("is-valid", "is-invalid");
    hintEl.classList.remove("is-ok", "is-err");
    if (result.state === "valid") {
      wrap.classList.add("is-valid");
      statusEl.innerHTML = ICON_CHECK;
      statusEl.className = "input-status-icon ok";
      hintEl.textContent = result.msg || defaultHint;
      hintEl.classList.add("is-ok");
    } else if (result.state === "invalid") {
      wrap.classList.add("is-invalid");
      statusEl.innerHTML = ICON_ALERT;
      statusEl.className = "input-status-icon err";
      hintEl.textContent = result.msg;
      hintEl.classList.add("is-err");
    } else {
      statusEl.innerHTML = "";
      statusEl.className = "input-status-icon";
      hintEl.textContent = defaultHint;
    }
  };

  el("RegName").addEventListener("input", () => {
    const ok = el("RegName").value.trim().length >= 2;
    el("RegNameWrap").classList.toggle("is-valid", ok);
    el("RegNameStatus").innerHTML = ok ? ICON_CHECK : "";
    el("RegNameStatus").className = ok ? "input-status-icon ok" : "input-status-icon";
  });

  el("RegUser").addEventListener("input", () => {
    const res = validateIdentifierLive(el("RegUser").value, true);
    applyFieldValidation(
      el("RegUserWrap"),
      el("RegUserStatus"),
      el("RegUserHint"),
      res,
      "Use your email to sync Favorites across Desktop & Mobile."
    );
  });

  el("LoginUser").addEventListener("input", () => {
    const res = validateIdentifierLive(el("LoginUser").value, false);
    applyFieldValidation(
      el("LoginUserWrap"),
      el("LoginUserStatus"),
      el("LoginUserHint"),
      res,
      "Demo account: contributor / contrib123"
    );
  });

  const updateStrengthUi = () => {
    const info = evaluatePasswordStrength(el("RegPass").value);
    const bars = el("PwBars").querySelectorAll(".pw-bar");
    bars.forEach((bar, idx) => {
      bar.className = idx < info.level ? `pw-bar ${info.cls}` : "pw-bar";
    });
    el("PwStrengthLabel").textContent = info.label;
  };
  el("RegPass").addEventListener("input", updateStrengthUi);

  // Sign In Submit
  el("LoginForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    clearAlert();
    const submitBtn = el("LoginSubmit");
    setButtonLoading(submitBtn, true, "Signing in…", "Sign In");
    try {
      const m = await signInMember(el("LoginUser").value, el("LoginPass").value);
      el("LoginPass").value = "";
      syncMemberUi();
      renderFinderCards();
      if (state.selectedId) renderDetail(state.selectedId);
      if (onAuthenticated) {
        await onAuthenticated(m);
      } else {
        switchView("viewFinder");
      }
      showToast(m.authProvider === "supabase" ? `Signed in (Cloud) as ${m.displayName}` : `Signed in as ${m.displayName}`);
    } catch (err) {
      showAlert(err.message || "Invalid email/username or password.", "error");
    } finally {
      setButtonLoading(submitBtn, false, "Signing in…", "Sign In");
    }
  });

  // Create Account Submit (single password — no Confirm Password!)
  el("RegForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    clearAlert();
    const submitBtn = el("RegSubmit");
    setButtonLoading(submitBtn, true, "Creating account…", "Create Member Account");
    try {
      const m = await registerMember(el("RegName").value, el("RegUser").value, el("RegPass").value);
      el("RegForm").reset();
      updateStrengthUi();
      if (m.emailConfirmationRequired) {
        setMode("signin");
        el("LoginUser").value = m.email || "";
        showAlert(`Account created! Check ${m.email} to confirm your email, then sign in.`, "success");
        showToast("Check your email to confirm your cloud account.");
        return;
      }
      syncMemberUi();
      renderFinderCards();
      if (state.selectedId) renderDetail(state.selectedId);
      if (onAuthenticated) {
        await onAuthenticated(m);
      } else {
        switchView("viewFinder");
      }
      showToast(`Welcome, ${m.displayName}!`);
    } catch (err) {
      showAlert(err.message || "Could not create account.", "error");
    } finally {
      setButtonLoading(submitBtn, false, "Creating account…", "Create Member Account");
    }
  });

  setMode(defaultMode);
  return { setMode, clearAlert };
}

let pendingSheetCallback = null;

function openAuthSheet(contextTitle = "Sign in to continue", { defaultMode = "signin", onSuccess = null } = {}) {
  const overlay = $("authSheetOverlay");
  $("authSheetContextTitle").textContent = contextTitle;
  pendingSheetCallback = onSuccess;
  mountAuthWidget($("authSheetMount"), {
    idPrefix: "sheet",
    defaultMode,
    onAuthenticated: async (member) => {
      closeAuthSheet();
      if (pendingSheetCallback) {
        const cb = pendingSheetCallback;
        pendingSheetCallback = null;
        await cb(member);
      }
    }
  });
  overlay.classList.remove("hidden");
  document.body.style.overflow = "hidden";
  requestAnimationFrame(() => overlay.classList.add("open"));
}

function closeAuthSheet() {
  const overlay = $("authSheetOverlay");
  overlay.classList.remove("open");
  document.body.style.overflow = "";
  setTimeout(() => {
    if (!overlay.classList.contains("open")) {
      overlay.classList.add("hidden");
    }
  }, 220);
}

// ---------- Wire All Events ----------

function wireEvents() {
  // Theme: default to user's system preference (prefers-color-scheme) on first load
  const storedTheme = localStorage.getItem("mbb_theme");
  const mediaDark = window.matchMedia ? window.matchMedia("(prefers-color-scheme: dark)") : null;
  const initialDark = storedTheme ? storedTheme === "dark" : Boolean(mediaDark?.matches);
  applyTheme(initialDark, Boolean(storedTheme));

  mediaDark?.addEventListener?.("change", (ev) => {
    if (!localStorage.getItem("mbb_theme")) {
      applyTheme(ev.matches, false);
    }
  });

  $("btnTheme").addEventListener("click", () => {
    const isDark = document.documentElement.getAttribute("data-theme") === "dark";
    applyTheme(!isDark, true);
  });

  // Brand home shortcut
  $("brandHomeBtn").addEventListener("click", () => switchView("viewFinder"));
  $("brandHomeBtn").addEventListener("keydown", (e) => {
    if (e.key === "Enter" || e.key === " ") {
      e.preventDefault();
      switchView("viewFinder");
    }
  });

  // Mount persistent Auth Widget on Account Page
  mountAuthWidget($("memberAuthMount"), {
    idPrefix: "page",
    defaultMode: "signin"
  });

  // Bottom sheet dismiss handlers
  $("btnCloseAuthSheet").addEventListener("click", closeAuthSheet);
  $("authSheetOverlay").addEventListener("click", (e) => {
    if (e.target === $("authSheetOverlay")) closeAuthSheet();
  });
  document.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && !$("authSheetOverlay").classList.contains("hidden")) {
      closeAuthSheet();
    }
  });

  // Navigation
  $("detailFeed").addEventListener("click", async (e) => {
    const revBtn = e.target.closest("[data-del-review]");
    if (revBtn) {
      revBtn.disabled = true;
      try {
        await deleteReviewEntry(revBtn.dataset.delReview);
        showToast("Review deleted.");
        await reloadData();
      } catch (err) {
        revBtn.disabled = false;
        showToast(err.message || "Could not delete review.");
      }
      return;
    }
    const flagBtn = e.target.closest("[data-del-flag]");
    if (flagBtn) {
      flagBtn.disabled = true;
      try {
        await deleteFlagEntry(flagBtn.dataset.delFlag);
        showToast("Flag deleted.");
        await reloadData();
      } catch (err) {
        flagBtn.disabled = false;
        showToast(err.message || "Could not delete flag.");
      }
    }
  });

  document.querySelectorAll(".nav-tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.dataset.nav;
      if (target === "viewAdd" && !state.member && window.innerWidth < 768) {
        openAuthSheet("Sign in to add a restroom", {
          defaultMode: "signin",
          onSuccess: () => switchView("viewAdd")
        });
        return;
      }
      switchView(target);
    });
  });
  $("btnHeaderAuth").addEventListener("click", () => switchView("viewAccount"));
  $("btnBackFinder").addEventListener("click", () => switchView("viewFinder"));
  $("btnPromptSignIn").addEventListener("click", () => {
    openAuthSheet("Sign in to rate & review", { defaultMode: "signin" });
  });
  $("btnAddSignIn").addEventListener("click", () => {
    openAuthSheet("Sign in to add a restroom", {
      defaultMode: "signin",
      onSuccess: () => switchView("viewAdd")
    });
  });

  // Search & Filters
  $("searchInput").addEventListener("input", (e) => {
    state.filters.query = e.target.value;
    $("btnClearSearch").classList.toggle("hidden", !e.target.value);
    renderFinderCards();
  });
  $("btnClearSearch").addEventListener("click", () => {
    $("searchInput").value = "";
    state.filters.query = "";
    $("btnClearSearch").classList.add("hidden");
    renderFinderCards();
  });
  $("citySelect").addEventListener("change", (e) => {
    state.filters.city = e.target.value;
    renderFinderCards();
  });
  $("sortSelect").addEventListener("change", (e) => {
    state.filters.sort = e.target.value;
    renderFinderCards();
  });

  const toggleChip = (btnId, key) => {
    $(btnId).addEventListener("click", () => {
      state.filters[key] = !state.filters[key];
      $(btnId).classList.toggle("active", state.filters[key]);
      renderFinderCards();
    });
  };
  toggleChip("chipWorking", "working");
  toggleChip("chipFavorites", "favorites");
  toggleChip("chipFree", "free");
  toggleChip("chipPwd", "pwd");
  toggleChip("chipTissue", "tissue");

  $("chipReset").addEventListener("click", () => {
    state.filters = { working: false, favorites: false, free: false, pwd: false, tissue: false, city: "", query: "", sort: "RATING" };
    $("searchInput").value = "";
    $("btnClearSearch").classList.add("hidden");
    $("citySelect").value = "";
    $("sortSelect").value = "RATING";
    ["chipWorking", "chipFavorites", "chipFree", "chipPwd", "chipTissue"].forEach((id) => $(id).classList.remove("active"));
    renderFinderCards();
  });

  // List | Map View Toggle + Map Controls
  $("btnViewList")?.addEventListener("click", () => setFinderViewMode("list"));
  $("btnViewMap")?.addEventListener("click", () => setFinderViewMode("map"));
  $("btnMapFitAll")?.addEventListener("click", () => {
    const ctrl = ensureMapController();
    if (ctrl) ctrl.fitAll(state.userCoords);
  });
  $("mapPreviewCard")?.addEventListener("click", (e) => {
    if (!selectedMapRestroom) return;
    if (e.target.closest("[data-map-close]")) {
      const ctrl = ensureMapController();
      if (ctrl) ctrl.setSelectedId(null);
      hideMapPreviewCard();
      return;
    }
    if (e.target.closest("[data-map-directions]")) {
      openDirections(selectedMapRestroom);
      return;
    }
    if (e.target.closest("[data-map-view-detail]")) {
      renderDetail(selectedMapRestroom.id);
      switchView("viewDetail");
    }
  });

  // Export Filtered PDF Field Guide
  $("btnExportPdf").addEventListener("click", () => {
    try {
      const filtered = getFilteredRestrooms();
      const parts = [];
      if (state.filters.working) parts.push("Working Bidet");
      if (state.filters.favorites) parts.push("Favorites");
      if (state.filters.free) parts.push("Free");
      if (state.filters.pwd) parts.push("PWD");
      if (state.filters.tissue) parts.push("Tissue");
      if (state.filters.city) parts.push(`City=${state.filters.city}`);
      if (state.filters.query.trim()) parts.push(`Query='${state.filters.query.trim()}'`);
      const summary = parts.length ? parts.join(", ") : "All Active Restrooms";

      downloadRestroomGuidePdf(filtered, summary, "maybidetba_guide.pdf");
      showToast(`Exported PDF guide (${filtered.length} entr${filtered.length === 1 ? "y" : "ies"})!`);
    } catch (err) {
      showToast(err.message || "PDF export failed.");
    }
  });

  // GPS Near Me
  $("btnNearMe").addEventListener("click", () => {
    if (!navigator.geolocation) {
      showToast("GPS geolocation is not supported on this browser.");
      return;
    }
    $("gpsStatus").textContent = "Locating...";
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        state.userCoords = { lat: pos.coords.latitude, lon: pos.coords.longitude };
        state.filters.sort = "NEAREST";
        $("sortSelect").value = "NEAREST";
        $("gpsStatus").textContent = "GPS active";
        showToast("Sorted by nearest restrooms!");
        renderFinderCards();
      },
      () => {
        $("gpsStatus").textContent = "";
        showToast("Location permission denied or unavailable.");
      },
      { enableHighAccuracy: false, timeout: 10000 }
    );
  });

  // Delegated clicks on cards
  $("cardsList").addEventListener("click", async (e) => {
    const starBtn = e.target.closest("[data-star-id]");
    if (starBtn) {
      e.stopPropagation();
      const targetId = starBtn.dataset.starId;
      if (!state.member) {
        openAuthSheet("Sign in to save favorites", {
          defaultMode: "signin",
          onSuccess: async (member) => {
            const added = await toggleFavoriteEntry(member.username, targetId);
            state.favorites = getFavorites(member.username);
            syncMemberUi();
            renderFinderCards();
            showToast(added ? "Saved to ★ Favorites!" : "Removed from Favorites");
          }
        });
        return;
      }
      const added = await toggleFavoriteEntry(state.member.username, targetId);
      state.favorites = getFavorites(state.member.username);
      syncMemberUi();
      showToast(added ? "Saved to ★ Favorites" : "Removed from Favorites");
      renderFinderCards();
      return;
    }
    const mapsBtn = e.target.closest("[data-maps-id]");
    if (mapsBtn) {
      e.stopPropagation();
      const r = state.restrooms.find((x) => x.id === mapsBtn.dataset.mapsId);
      if (r) openDirections(r);
      return;
    }
    const shareBtn = e.target.closest("[data-share-id]");
    if (shareBtn) {
      e.stopPropagation();
      const r = state.restrooms.find((x) => x.id === shareBtn.dataset.shareId);
      if (r) shareRestroom(r);
      return;
    }
    const openEl = e.target.closest("[data-inspect-id], [data-open-id]");
    if (openEl) {
      const id = openEl.dataset.inspectId || openEl.dataset.openId;
      renderDetail(id);
      switchView("viewDetail");
    }
  });

  // Detail Actions
  $("btnDetailMaps").addEventListener("click", () => {
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (r) openDirections(r);
  });
  $("btnDetailShare").addEventListener("click", () => {
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (r) shareRestroom(r);
  });
  $("btnDetailStar").addEventListener("click", async () => {
    if (!state.selectedId) return;
    if (!state.member) {
      const targetId = state.selectedId;
      openAuthSheet("Sign in to save favorites", {
        defaultMode: "signin",
        onSuccess: async (member) => {
          const added = await toggleFavoriteEntry(member.username, targetId);
          state.favorites = getFavorites(member.username);
          syncMemberUi();
          renderDetail(targetId);
          renderFinderCards();
          showToast(added ? "Saved to ★ Favorites!" : "Removed from Favorites");
        }
      });
      return;
    }
    const added = await toggleFavoriteEntry(state.member.username, state.selectedId);
    state.favorites = getFavorites(state.member.username);
    syncMemberUi();
    showToast(added ? "Saved to ★ Favorites" : "Removed from Favorites");
    renderDetail(state.selectedId);
    renderFinderCards();
  });
  $("btnStillWorking").addEventListener("click", async () => {
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (!r) return;
    try {
      const res = await confirmStillWorkingEntry(r);
      await reloadData();
      const isLocal = res?.savedScope === "local" || res?.savedScope === "local_fallback";
      showToast(
        isLocal
          ? `Checked in on this device! Confirmed ${r.venue_name} is still working.`
          : `Checked in! Confirmed ${r.venue_name} is still working.`
      );
    } catch (err) {
      showToast(err.message);
    }
  });
  $("btnToggleFlag").addEventListener("click", () => $("flagForm").classList.toggle("hidden"));
  $("flagForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (!r || !state.member) return;
    try {
      const res = await flagIssueEntry(r, $("flagType").value, $("flagDetails").value, state.member);
      $("flagDetails").value = "";
      $("flagForm").classList.add("hidden");
      await reloadData();
      const isLocal = res?.savedScope === "local" || res?.savedScope === "local_fallback";
      showToast(isLocal ? "Issue flagged and saved on this device." : "Issue flagged and synced.");
    } catch (err) {
      showToast(err.message);
    }
  });

  // Review Sliders + Submit
  const bindSlider = (inputId, labelId) => {
    $(inputId).addEventListener("input", (e) => { $(labelId).textContent = e.target.value; });
  };
  bindSlider("revPoop", "revPoopVal");
  bindSlider("revClean", "revCleanVal");
  bindSlider("revPress", "revPressVal");

  $("reviewForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (!r || !state.member) return;
    try {
      const res = await submitReviewEntry(r, {
        poopability: $("revPoop").value,
        cleanliness: $("revClean").value,
        pressure: $("revPress").value,
        crowd: $("revCrowd").value,
        notes: $("revNotes").value
      }, state.member);
      $("revNotes").value = "";
      await reloadData();
      const isLocal = res?.savedScope === "local" || res?.savedScope === "local_fallback";
      showToast(isLocal ? "Field review saved on this device!" : "Field review submitted!");
    } catch (err) {
      showToast(err.message);
    }
  });

  // Add Restroom
  $("btnTagGps").addEventListener("click", () => {
    if (!navigator.geolocation) return showToast("GPS not available.");
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        state.addCoords = { lat: Number(pos.coords.latitude.toFixed(6)), lon: Number(pos.coords.longitude.toFixed(6)) };
        $("addGpsLabel").textContent = `${state.addCoords.lat}, ${state.addCoords.lon}`;
        showToast("GPS coordinates attached!");
      },
      () => showToast("Could not get GPS coordinates.")
    );
  });

  $("addRestroomForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    if (!state.member) return switchView("viewAccount");
    try {
      const created = await createRestroomEntry({
        venue_name: $("addVenue").value.trim(),
        venue_category: $("addCategory").value,
        city: $("addCity").value.trim(),
        province: $("addProvince").value.trim(),
        building_wing: $("addWing").value.trim(),
        floor_level: $("addFloor").value.trim(),
        landmark_hint: $("addLandmark").value.trim(),
        bidet_status: $("addBidet").value,
        gender_access: $("addGender").value,
        fee_php: Number($("addFee").value || 0),
        is_pwd_accessible: $("addPwd").checked,
        has_tissue: $("addTissue").checked,
        has_soap: $("addSoap").checked,
        has_working_lock: $("addLock").checked,
        has_aircon: $("addAircon").checked,
        latitude: state.addCoords?.lat ?? null,
        longitude: state.addCoords?.lon ?? null
      });
      $("addRestroomForm").reset();
      $("addProvince").value = "Metro Manila";
      $("addTissue").checked = true;
      $("addSoap").checked = true;
      $("addLock").checked = true;
      state.addCoords = null;
      $("addGpsLabel").textContent = "";
      await reloadData();
      switchView("viewFinder");
      showToast(created?._savedScope === "local" ? "Restroom saved on this device!" : "Restroom saved and synced!");
    } catch (err) {
      showToast(err.message);
    }
  });

  $("btnSignOut").addEventListener("click", async () => {
    await signOutMember();
    syncMemberUi();
    renderFinderCards();
    switchView("viewFinder");
    showToast("Signed out — browsing as Emergency Finder Guest.");
  });
}

// Register PWA Service Worker
if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js").catch(() => {});
  });
}

wireEvents();
syncMemberUi();
(async () => {
  const fromCallback = await consumeAuthCallbackFromUrl();
  if (fromCallback) {
    syncMemberUi();
    showToast(`Signed in via Magic Link as ${fromCallback.displayName}!`);
  }
  const active = fromCallback || await refreshCloudSessionIfNeeded();
  if (active?.username) {
    await syncCloudFavorites(active.username);
    syncMemberUi();
  }
  await reloadData();
})();
