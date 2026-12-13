import {
  computeMetrics,
  confirmStillWorkingEntry,
  createRestroomEntry,
  deleteFlagEntry,
  deleteReviewEntry,
  fetchAllRestrooms,
  flagIssueEntry,
  getActiveMember,
  getFavorites,
  refreshCloudSessionIfNeeded,
  registerMember,
  signInMember,
  signOutMember,
  submitReviewEntry,
  syncCloudFavorites,
  toggleFavoriteEntry
} from "./supabaseClient.js";

const EYE_SVG = `<svg width="17" height="17" viewBox="0 0 24 24" fill="currentColor"><path d="M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17a5 5 0 1 1 0-10 5 5 0 0 1 0 10zm0-8a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"/></svg>`;
const EYE_OFF_SVG = `<svg width="17" height="17" viewBox="0 0 24 24" fill="currentColor"><path d="M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46A11.8 11.8 0 0 0 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78l3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z"/></svg>`;

const state = {
  restrooms: [],
  mode: "DEMO",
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

function switchView(viewId) {
  document.querySelectorAll(".view-panel").forEach((el) => el.classList.remove("active"));
  $(viewId).classList.add("active");

  document.querySelectorAll(".nav-tab").forEach((btn) => {
    btn.classList.toggle("active", btn.dataset.nav === viewId);
  });
  window.scrollTo({ top: 0, behavior: "smooth" });
}

function applyTheme(dark) {
  document.documentElement.setAttribute("data-theme", dark ? "dark" : "light");
  localStorage.setItem("mbb_theme", dark ? "dark" : "light");
  $("themeLabel").textContent = dark ? "Light" : "Dark";
}

function syncMemberUi() {
  state.member = getActiveMember();
  state.favorites = state.member ? getFavorites(state.member.username) : new Set();
  const isMember = Boolean(state.member);

  $("btnHeaderAuth").textContent = isMember ? state.member.displayName.split(" ")[0] : "Sign In";
  $("navAccountLabel").textContent = isMember ? "Member" : "Account";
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
    $("memberUserSub").textContent = isCloud
      ? `${state.member.email || "@" + state.member.username} · Cloud Account (Synced)`
      : `@${state.member.username} · Member Account`;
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
    $("syncDot").classList.toggle("offline", !isLive);
    $("syncModeText").textContent = isLive ? `Live · ${state.restrooms.length} CRs` : "Offline Mode";

    populateCities();
    renderFinderCards();
    if (state.selectedId) {
      renderDetail(state.selectedId);
    }
  } catch (err) {
    $("syncDot").classList.add("offline");
    $("syncModeText").textContent = "Sync Error (Local)";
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

function renderFinderCards() {
  const list = getFilteredRestrooms();
  $("resultCount").textContent = `${list.length} restroom${list.length === 1 ? "" : "s"} found`;
  const container = $("cardsList");

  if (!list.length) {
    container.innerHTML = `
      <div class="clay-card">
        <h3 class="venue-title">No matching restrooms found</h3>
        <p class="venue-sub">Try toggling off a filter chip, choosing All Cities, or clearing your search.</p>
      </div>`;
    return;
  }

  const isMember = Boolean(state.member);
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
          ${distPill}
        </div>

        <div class="badge-row">
          <span class="pill ${bidetPillClass(r.bidet_status)}">${escapeHtml(bidetLabel(r.bidet_status))}</span>
          <span class="pill ${scorePillClass(m.weighted, m.badge)}">${escapeHtml(scoreText)}</span>
          <span class="pill ${r.verification_status === "VERIFIED" ? "pill-mint" : "pill-amber"}">${escapeHtml(r.verification_status === "VERIFIED" ? "Verified" : r.verification_status.replace("_", " "))}</span>
        </div>

        <div class="amenity-row">
          <span class="amenity-chip ${r.fee_php <= 0 ? "free" : "paid"}">${r.fee_php <= 0 ? "Free" : `PHP ${Math.round(r.fee_php)}`}</span>
          ${r.is_pwd_accessible ? `<span class="amenity-chip">✓ PWD</span>` : ""}
          ${r.has_tissue ? `<span class="amenity-chip">✓ Tissue</span>` : ""}
          ${r.has_soap ? `<span class="amenity-chip">✓ Soap</span>` : ""}
          ${r.has_working_lock ? `<span class="amenity-chip">✓ Lock</span>` : ""}
          ${r.has_aircon ? `<span class="amenity-chip">✓ AC</span>` : ""}
          <span class="amenity-chip muted">${m.count} ${m.count === 1 ? "review" : "reviews"}</span>
        </div>

        <div class="action-row">
          <div class="action-group">
            ${isMember ? `<button class="btn-icon ${isFav ? "starred" : ""}" data-star-id="${escapeHtml(r.id)}" type="button">${isFav ? "★" : "☆"}</button>` : ""}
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
  starBtn.classList.toggle("hidden", !isMember);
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
      <span class="pill ${r.verification_status === "VERIFIED" ? "pill-mint" : "pill-amber"}">${escapeHtml(r.verification_status)}</span>
    </div>
    <div class="amenity-row">
      <span class="amenity-chip ${r.fee_php <= 0 ? "free" : "paid"}">${r.fee_php <= 0 ? "Free Entry" : `PHP ${Math.round(r.fee_php)}`}</span>
      ${r.is_pwd_accessible ? `<span class="amenity-chip">✓ PWD</span>` : ""}
      ${r.has_tissue ? `<span class="amenity-chip">✓ Tissue</span>` : ""}
      ${r.has_soap ? `<span class="amenity-chip">✓ Soap</span>` : ""}
      ${r.has_working_lock ? `<span class="amenity-chip">✓ Lock</span>` : ""}
      ${r.has_aircon ? `<span class="amenity-chip">✓ Aircon</span>` : ""}
    </div>
    <div class="muted-text" style="font-weight:700;">
      Poopability: ${m.avgPoop.toFixed(2)} · Cleanliness: ${m.avgClean.toFixed(2)} · Water Pressure: ${m.avgPress.toFixed(2)} (${m.count} reviews)
    </div>`;

  const myUserId = state.member?.userId || null;
  const feedParts = [];
  for (const fl of r.flags || []) {
    const canDelete = Boolean(myUserId && fl.id && fl.auth_user_id === myUserId);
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
    const canDelete = Boolean(myUserId && rev.id && rev.auth_user_id === myUserId);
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

// ---------- Wire All Events ----------

function wireEyeButtons() {
  document.querySelectorAll(".eye-btn").forEach((btn) => {
    btn.innerHTML = EYE_SVG;
    btn.addEventListener("click", () => {
      const target = $(btn.dataset.eyeTarget);
      if (!target) return;
      const showing = target.type === "text";
      target.type = showing ? "password" : "text";
      btn.innerHTML = showing ? EYE_SVG : EYE_OFF_SVG;
      btn.setAttribute("aria-label", showing ? "Show password" : "Hide password");
      target.focus();
    });
  });
}

function wireEvents() {
  wireEyeButtons();

  // Theme
  const savedTheme = localStorage.getItem("mbb_theme") === "dark";
  applyTheme(savedTheme);
  $("btnTheme").addEventListener("click", () => {
    const isDark = document.documentElement.getAttribute("data-theme") === "dark";
    applyTheme(!isDark);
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
    btn.addEventListener("click", () => switchView(btn.dataset.nav));
  });
  $("btnHeaderAuth").addEventListener("click", () => switchView("viewAccount"));
  $("btnBackFinder").addEventListener("click", () => switchView("viewFinder"));
  $("btnPromptSignIn").addEventListener("click", () => switchView("viewAccount"));
  $("btnAddSignIn").addEventListener("click", () => switchView("viewAccount"));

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
      if (!state.member) return;
      const added = await toggleFavoriteEntry(state.member.username, starBtn.dataset.starId);
      state.favorites = getFavorites(state.member.username);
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
    if (!state.member || !state.selectedId) return;
    const added = await toggleFavoriteEntry(state.member.username, state.selectedId);
    state.favorites = getFavorites(state.member.username);
    showToast(added ? "Saved to ★ Favorites" : "Removed from Favorites");
    renderDetail(state.selectedId);
    renderFinderCards();
  });
  $("btnStillWorking").addEventListener("click", async () => {
    const r = state.restrooms.find((x) => x.id === state.selectedId);
    if (!r) return;
    try {
      await confirmStillWorkingEntry(r);
      await reloadData();
      showToast(`Checked in! Confirmed ${r.venue_name} is still working.`);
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
      await flagIssueEntry(r, $("flagType").value, $("flagDetails").value, state.member);
      $("flagDetails").value = "";
      $("flagForm").classList.add("hidden");
      await reloadData();
      showToast("Issue flagged and saved.");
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
      await submitReviewEntry(r, {
        poopability: $("revPoop").value,
        cleanliness: $("revClean").value,
        pressure: $("revPress").value,
        crowd: $("revCrowd").value,
        notes: $("revNotes").value
      }, state.member);
      $("revNotes").value = "";
      await reloadData();
      showToast("Field review submitted!");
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
      await createRestroomEntry({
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
      showToast("Restroom saved and synced!");
    } catch (err) {
      showToast(err.message);
    }
  });

  // Auth Tabs & Forms
  const setAuthTab = (isSignIn) => {
    $("authError").classList.add("hidden");
    $("segSignIn").classList.toggle("active", isSignIn);
    $("segRegister").classList.toggle("active", !isSignIn);
    $("loginForm").classList.toggle("hidden", !isSignIn);
    $("registerForm").classList.toggle("hidden", isSignIn);
    $("authTitle").textContent = isSignIn ? "Member Sign In" : "Create Member Account";
  };
  $("segSignIn").addEventListener("click", () => setAuthTab(true));
  $("segRegister").addEventListener("click", () => setAuthTab(false));

  $("loginForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    $("authError").classList.add("hidden");
    const submitBtn = $("loginForm").querySelector('button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
    try {
      const m = await signInMember($("loginUser").value, $("loginPass").value);
      $("loginPass").value = "";
      syncMemberUi();
      renderFinderCards();
      switchView("viewFinder");
      showToast(m.authProvider === "supabase" ? `Signed in (Cloud) as ${m.displayName}` : `Signed in as ${m.displayName}`);
    } catch (err) {
      $("authError").textContent = err.message;
      $("authError").classList.remove("hidden");
    } finally {
      if (submitBtn) submitBtn.disabled = false;
    }
  });

  $("registerForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    $("authError").classList.add("hidden");
    const submitBtn = $("registerForm").querySelector('button[type="submit"]');
    if (submitBtn) submitBtn.disabled = true;
    try {
      const m = await registerMember($("regName").value, $("regUser").value, $("regPass").value, $("regConfirm").value);
      $("registerForm").reset();
      if (m.emailConfirmationRequired) {
        setAuthTab(true);
        $("loginUser").value = m.email || "";
        $("authError").textContent = `Account created! Check ${m.email} to confirm your email, then sign in.`;
        $("authError").classList.remove("hidden");
        showToast("Check your email to confirm your cloud account.");
        return;
      }
      syncMemberUi();
      renderFinderCards();
      switchView("viewFinder");
      showToast(`Welcome, ${m.displayName}!`);
    } catch (err) {
      $("authError").textContent = err.message;
      $("authError").classList.remove("hidden");
    } finally {
      if (submitBtn) submitBtn.disabled = false;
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
  const active = await refreshCloudSessionIfNeeded();
  if (active?.username) {
    await syncCloudFavorites(active.username);
    syncMemberUi();
  }
  await reloadData();
})();
