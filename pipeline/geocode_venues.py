"""
Polite, rate-limited OpenStreetMap Nominatim geocoder for Philippine venues in
data/maybidetba.db and Supabase public.venues.

Zero-fabrication guarantee:
  - Only writes coordinates returned by Nominatim inside Philippine bounds
    (lat 4.5..21.5, lon 116.5..127.0).
  - Leaves unmatched venues as NULL.
"""

import argparse
import json
import os
import sqlite3
import time
import urllib.parse
import urllib.request
from pathlib import Path

PH_LAT_MIN, PH_LAT_MAX = 4.5, 21.5
PH_LON_MIN, PH_LON_MAX = 116.5, 127.0
USER_AGENT = "MayBidetBa-Philippines-Geocoder/1.0 (https://github.com/schwartzyrss/May-Bidet-Ba-Check-Before-You-Sit-Desktop)"


def load_env(env_path: Path) -> dict[str, str]:
    out: dict[str, str] = {}
    if not env_path.exists():
        return out
    for line in env_path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            out[k.strip()] = v.strip().strip('"').strip("'")
    return out


def nominatim_lookup(query: str) -> tuple[float, float] | None:
    params = urllib.parse.urlencode({
        "q": query,
        "format": "jsonv2",
        "limit": 1,
        "countrycodes": "ph",
    })
    url = f"https://nominatim.openstreetmap.org/search?{params}"
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            data = json.loads(resp.read().decode("utf-8"))
        if not data:
            return None
        lat = round(float(data[0]["lat"]), 6)
        lon = round(float(data[0]["lon"]), 6)
        if PH_LAT_MIN <= lat <= PH_LAT_MAX and PH_LON_MIN <= lon <= PH_LON_MAX:
            return lat, lon
    except Exception:
        return None
    return None


def build_queries(name: str, city: str | None, province: str | None, address: str | None) -> list[str]:
    clean_name = (name or "").strip()
    clean_city = (city or "").strip()
    clean_prov = (province or "").strip()
    clean_addr = (address or "").strip()
    if clean_city.lower() in ("", "unspecified"):
        clean_city = ""
    if clean_prov.lower() in ("", "unspecified", "philippines"):
        clean_prov = ""

    queries: list[str] = []
    if clean_city:
        queries.append(f"{clean_name}, {clean_city}, Philippines")
    if clean_addr and clean_addr.lower() != clean_name.lower():
        queries.append(f"{clean_name}, {clean_addr}, Philippines")
    if clean_prov and clean_prov.lower() != clean_city.lower():
        queries.append(f"{clean_name}, {clean_prov}, Philippines")
    queries.append(f"{clean_name}, Philippines")

    # Deduplicate while preserving order
    seen: set[str] = set()
    uniq: list[str] = []
    for q in queries:
        k = q.lower()
        if k not in seen:
            seen.add(k)
            uniq.append(q)
    return uniq[:2]  # At most 2 attempts per venue to stay polite & fast


def patch_supabase_venue(base_url: str, sec_key: str, cloud_id: str, lat: float, lon: float) -> bool:
    if not base_url or not sec_key or not cloud_id:
        return False
    req = urllib.request.Request(
        f"{base_url}/rest/v1/venues?id=eq.{urllib.parse.quote(cloud_id)}",
        data=json.dumps({"latitude": lat, "longitude": lon}).encode("utf-8"),
        headers={
            "apikey": sec_key,
            "Content-Type": "application/json",
            "Prefer": "return=minimal",
        },
        method="PATCH",
    )
    try:
        with urllib.request.urlopen(req, timeout=12) as resp:
            return 200 <= resp.status < 300
    except Exception:
        return False


def main() -> None:
    parser = argparse.ArgumentParser(description="Geocode Philippine venues missing coordinates.")
    parser.add_argument("--province", type=str, default="", help="Optional province filter (e.g., Batangas)")
    parser.add_argument("--limit", type=int, default=0, help="Optional max venues to process")
    args = parser.parse_args()

    root = Path(__file__).resolve().parent.parent
    db_path = root / "data" / "maybidetba.db"
    env = load_env(root / ".env")
    base_url = env.get("SUPABASE_URL", "").rstrip("/")
    sec_key = env.get("SUPABASE_SECRET_KEY", "")

    con = sqlite3.connect(db_path)
    cur = con.cursor()
    sql = (
        "SELECT id, name, city_municipality, province_region, address_notes, cloud_id "
        "FROM venues WHERE (latitude IS NULL OR longitude IS NULL)"
    )
    params: list[object] = []
    if args.province.strip():
        sql += " AND LOWER(province_region) = LOWER(?)"
        params.append(args.province.strip())
    sql += " ORDER BY CASE WHEN LOWER(province_region) = 'batangas' THEN 0 ELSE 1 END, id ASC"
    if args.limit > 0:
        sql += " LIMIT ?"
        params.append(args.limit)
    rows = cur.execute(sql, params).fetchall()

    print(f"[Geocode] Checking {len(rows)} venues missing coordinates...")
    matched = 0
    cloud_updated = 0
    unmatched: list[str] = []

    for idx, (vid, name, city, prov, addr, cloud_id) in enumerate(rows, start=1):
        coords = None
        for q in build_queries(name, city, prov, addr):
            coords = nominatim_lookup(q)
            time.sleep(1.05)  # Respect Nominatim 1 req/sec policy
            if coords:
                break

        if coords:
            lat, lon = coords
            cur.execute("UPDATE venues SET latitude = ?, longitude = ? WHERE id = ?", (lat, lon, vid))
            con.commit()
            matched += 1
            if cloud_id and patch_supabase_venue(base_url, sec_key, cloud_id, lat, lon):
                cloud_updated += 1
            print(f"  [{idx}/{len(rows)}] OK   {name} -> ({lat}, {lon})")
        else:
            unmatched.append(name)
            print(f"  [{idx}/{len(rows)}] SKIP {name}")

    con.close()
    print(f"[Geocode] DONE: matched={matched}/{len(rows)}, supabase_updated={cloud_updated}, unmatched={len(unmatched)}")


if __name__ == "__main__":
    main()
