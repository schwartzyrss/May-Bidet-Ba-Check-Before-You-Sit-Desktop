// Interactive Leaflet Map View + pin classification & shared lightweight metadata helpers
// Uses zero-API-key OpenStreetMap tiles (with Esri World Street Map fallback) and CSS dark-mode tile styling.

export const MAP_TILE_CONFIG = {
  primaryUrl: "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
  primaryAttr: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors',
  fallbackUrl: "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}",
  fallbackAttr: '&copy; <a href="https://www.esri.com/" target="_blank" rel="noopener">Esri</a> &copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a>'
};

const DEFAULT_CENTER = [14.5847, 121.0404]; // Metro Manila
const DEFAULT_ZOOM = 11;

export function getPinTier(restroom) {
  const status = (restroom?.bidet_status || "").toUpperCase();
  const metrics = restroom?._metrics || {};
  const weighted = Number(metrics.weighted || 0);
  const badge = metrics.badge || "";

  if (status === "WORKING") {
    if (badge === "Elite Throne" || weighted >= 4.5) {
      return {
        key: "elite",
        label: "Elite Working Bidet",
        color: "#14B8A6",
        ringColor: "#FACC15",
        isElite: true
      };
    }
    return {
      key: "working",
      label: "Working Bidet",
      color: "#0D9488",
      ringColor: "#5EEAD4",
      isElite: false
    };
  }
  if (status === "WEAK_PRESSURE" || status === "PAY_LOUNGE_ONLY") {
    return {
      key: "caution",
      label: status === "WEAK_PRESSURE" ? "Weak Pressure" : "Pay Lounge",
      color: "#F59E0B",
      ringColor: "#FDE68A",
      isElite: false
    };
  }
  return {
    key: "alert",
    label: status === "BROKEN" ? "Broken Bidet" : "No Bidet",
    color: "#F43F5E",
    ringColor: "#FECDD3",
    isElite: false
  };
}

export function filterMappableRestrooms(list) {
  const pinned = [];
  let unpinnedCount = 0;
  for (const r of list || []) {
    const lat = r?.latitude != null ? Number(r.latitude) : NaN;
    const lon = r?.longitude != null ? Number(r.longitude) : NaN;
    if (Number.isFinite(lat) && Number.isFinite(lon) && Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && (lat !== 0 || lon !== 0)) {
      pinned.push(r);
    } else {
      unpinnedCount++;
    }
  }
  return { pinned, unpinnedCount };
}

export function buildAmenityMetadata(restroom, reviewCount = 0) {
  const feeNum = Number(restroom?.fee_php || 0);
  const feeText = feeNum <= 0 ? "Free" : `₱${Math.round(feeNum)}`;
  const feeKind = feeNum <= 0 ? "free" : "paid";

  const items = [];
  if (restroom?.is_pwd_accessible) items.push("PWD");
  if (restroom?.has_tissue) items.push("Tissue");
  if (restroom?.has_soap) items.push("Soap");
  if (restroom?.has_working_lock) items.push("Lock");
  if (restroom?.has_aircon) items.push("AC");

  const reviewsText = `${reviewCount} ${reviewCount === 1 ? "review" : "reviews"}`;
  return { feeText, feeKind, items, reviewsText };
}

function buildPinIconHtml(tier, isSelected) {
  const size = tier.isElite ? 30 : 24;
  const starSvg = tier.isElite
    ? `<path d="M12 6.8l1.2 2.4 2.7.4-1.95 1.9.46 2.7L12 12.9l-2.41 1.3.46-2.7-1.95-1.9 2.7-.4z" fill="#0F172A"/>`
    : `<circle cx="12" cy="10.5" r="3.2" fill="#FFFFFF"/>`;

  return `
    <div class="mbb-pin mbb-pin-${tier.key} ${isSelected ? "mbb-pin-selected" : ""}" style="--pin-fill:${tier.color}; --pin-ring:${tier.ringColor};">
      <svg width="${size}" height="${Math.round(size * 1.25)}" viewBox="0 0 24 30" fill="none" aria-hidden="true">
        <path d="M12 1.5C6.48 1.5 2 5.98 2 11.5C2 18.6 12 28.5 12 28.5C12 28.5 22 18.6 22 11.5C22 5.98 17.52 1.5 12 1.5Z"
              fill="${tier.color}" stroke="${isSelected ? "#FFFFFF" : tier.ringColor}" stroke-width="${isSelected ? "2.2" : "1.5"}"/>
        ${starSvg}
      </svg>
    </div>`;
}

export class RestroomMapController {
  constructor(containerEl, { onSelect, onClearSelection } = {}) {
    this.containerEl = containerEl;
    this.onSelect = onSelect || (() => {});
    this.onClearSelection = onClearSelection || (() => {});
    this.map = null;
    this.tileLayer = null;
    this.markersLayer = null;
    this.userMarker = null;
    this.markerById = new Map();
    this.selectedId = null;
    this.currentList = [];
    this.currentTheme = "dark";
    this.hasFittedOnce = false;
    this.usingFallbackTiles = false;
    this.primaryTileErrors = 0;
  }

  isLibraryReady() {
    return typeof window !== "undefined" && Boolean(window.L);
  }

  ensureInit(theme = "dark") {
    if (!this.isLibraryReady() || !this.containerEl) return false;
    this.currentTheme = theme === "light" ? "light" : "dark";

    if (!this.map) {
      const L = window.L;
      this.map = L.map(this.containerEl, {
        center: DEFAULT_CENTER,
        zoom: DEFAULT_ZOOM,
        zoomControl: true,
        attributionControl: true
      });
      this.markersLayer = L.layerGroup().addTo(this.map);
      this.map.on("click", () => {
        if (this.selectedId != null) {
          this.setSelectedId(null);
          this.onClearSelection();
        }
      });
      this.applyTileLayer(this.currentTheme);
    } else {
      this.applyTileLayer(this.currentTheme);
    }
    return true;
  }

  applyTileLayer(theme) {
    if (!this.map || !this.isLibraryReady()) return;
    const L = window.L;
    this.currentTheme = theme === "light" ? "light" : "dark";
    if (this.tileLayer) return;

    const url = this.usingFallbackTiles ? MAP_TILE_CONFIG.fallbackUrl : MAP_TILE_CONFIG.primaryUrl;
    const attribution = this.usingFallbackTiles ? MAP_TILE_CONFIG.fallbackAttr : MAP_TILE_CONFIG.primaryAttr;

    this.tileLayer = L.tileLayer(url, {
      attribution,
      maxZoom: 19
    }).addTo(this.map);

    if (!this.usingFallbackTiles) {
      this.tileLayer.on("tileerror", () => {
        this.primaryTileErrors += 1;
        if (this.primaryTileErrors >= 3 && !this.usingFallbackTiles && this.map) {
          this.usingFallbackTiles = true;
          this.map.removeLayer(this.tileLayer);
          this.tileLayer = null;
          this.applyTileLayer(this.currentTheme);
        }
      });
    }
  }

  setTheme(theme) {
    if (this.map) {
      this.applyTileLayer(theme);
    } else {
      this.currentTheme = theme === "light" ? "light" : "dark";
    }
  }

  invalidateSize() {
    if (this.map) {
      setTimeout(() => this.map && this.map.invalidateSize(), 60);
    }
  }

  updateMarkers(list, { userCoords = null, autoFit = false, theme = null } = {}) {
    const { pinned, unpinnedCount } = filterMappableRestrooms(list);
    this.currentList = pinned;

    if (theme) this.currentTheme = theme;
    if (!this.ensureInit(this.currentTheme)) {
      return { pinnedCount: pinned.length, unpinnedCount, offlineFallback: true };
    }

    const L = window.L;
    this.markersLayer.clearLayers();
    this.markerById.clear();

    // Render lower-priority pins first so working/elite pins stay on top
    const zOrder = { alert: 100, caution: 200, working: 300, elite: 400 };
    const sortedForPaint = [...pinned].sort((a, b) => {
      const ta = getPinTier(a).key;
      const tb = getPinTier(b).key;
      return (zOrder[ta] || 0) - (zOrder[tb] || 0);
    });

    for (const r of sortedForPaint) {
      const tier = getPinTier(r);
      const isSelected = r.id === this.selectedId;
      const size = tier.isElite ? 30 : 24;
      const icon = L.divIcon({
        className: "mbb-pin-wrapper",
        html: buildPinIconHtml(tier, isSelected),
        iconSize: [size, Math.round(size * 1.25)],
        iconAnchor: [size / 2, Math.round(size * 1.25)]
      });

      const marker = L.marker([Number(r.latitude), Number(r.longitude)], {
        icon,
        zIndexOffset: (zOrder[tier.key] || 0) + (isSelected ? 500 : 0),
        title: `${r.venue_name} (${tier.label})`
      });

      marker.on("click", (ev) => {
        L.DomEvent.stopPropagation(ev);
        this.setSelectedId(r.id);
        this.onSelect(r);
      });

      marker.addTo(this.markersLayer);
      this.markerById.set(r.id, { marker, restroom: r, tier });
    }

    // User GPS dot
    if (this.userMarker) {
      this.map.removeLayer(this.userMarker);
      this.userMarker = null;
    }
    if (userCoords && Number.isFinite(userCoords.lat) && Number.isFinite(userCoords.lon)) {
      const userIcon = L.divIcon({
        className: "mbb-user-dot-wrap",
        html: `<div class="mbb-user-dot" title="Your location"></div>`,
        iconSize: [18, 18],
        iconAnchor: [9, 9]
      });
      this.userMarker = L.marker([userCoords.lat, userCoords.lon], {
        icon: userIcon,
        zIndexOffset: 900,
        interactive: false
      }).addTo(this.map);
    }

    if (autoFit || !this.hasFittedOnce) {
      this.fitAll(userCoords);
      this.hasFittedOnce = true;
    }

    return { pinnedCount: pinned.length, unpinnedCount, offlineFallback: false };
  }

  setSelectedId(id) {
    const prevId = this.selectedId;
    this.selectedId = id;
    if (!this.isLibraryReady()) return;
    const L = window.L;

    for (const targetId of [prevId, id]) {
      if (!targetId || !this.markerById.has(targetId)) continue;
      const entry = this.markerById.get(targetId);
      const isSelected = targetId === this.selectedId;
      const size = entry.tier.isElite ? 30 : 24;
      entry.marker.setIcon(
        L.divIcon({
          className: "mbb-pin-wrapper",
          html: buildPinIconHtml(entry.tier, isSelected),
          iconSize: [size, Math.round(size * 1.25)],
          iconAnchor: [size / 2, Math.round(size * 1.25)]
        })
      );
      entry.marker.setZIndexOffset(isSelected ? 1000 : (entry.tier.isElite ? 400 : 200));
    }
  }

  fitAll(userCoords = null) {
    if (!this.map || !this.isLibraryReady()) return;
    const L = window.L;
    const coords = this.currentList.map((r) => [Number(r.latitude), Number(r.longitude)]);
    if (userCoords && Number.isFinite(userCoords.lat) && Number.isFinite(userCoords.lon)) {
      coords.push([userCoords.lat, userCoords.lon]);
    }
    if (coords.length === 0) {
      this.map.setView(DEFAULT_CENTER, DEFAULT_ZOOM);
    } else if (coords.length === 1) {
      this.map.setView(coords[0], 15);
    } else {
      const bounds = L.latLngBounds(coords);
      this.map.fitBounds(bounds, { padding: [36, 36], maxZoom: 15 });
    }
  }

  focusUser(userCoords) {
    if (!this.map || !userCoords) return;
    this.map.setView([userCoords.lat, userCoords.lon], 14, { animate: true });
  }
}
