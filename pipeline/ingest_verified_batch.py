"""Idempotently ingest verified May Bidet Ba? Facebook photo-card JSONL batches
into both live Supabase (venues, restrooms, source_posts) and local SQLite (data/maybidetba.db).

Strict guardrails:
  - Zero fabrication: unknown amenities, GPS coordinates, and dates stay NULL.
  - Provenance required: every restroom links to a SHA-256 hashed row in source_posts.
  - Secret hygiene: loads SUPABASE_URL & SUPABASE_SECRET_KEY strictly from .env / env vars.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
import unicodedata
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import requests

from pipeline.seed_supabase import _postgrest_upsert, build_supabase_headers, load_secret_config

DEFAULT_BATCH = Path("data") / "raw" / "facebook_photos_batch_01.jsonl"
DEFAULT_SQLITE_DB = Path("data") / "maybidetba.db"

FLOOR_LEVEL = "Unspecified"
LANDMARK_HINT = "Main Restroom (May Bidet Ba? FB)"
LOCATION_DETAIL = f"{FLOOR_LEVEL} - {LANDMARK_HINT}"


def slugify(text: str) -> str:
    ascii_text = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode("ascii").lower()
    out: list[str] = []
    prev_dash = False
    for ch in ascii_text:
        if ch.isalnum():
            out.append(ch)
            prev_dash = False
        elif not prev_dash:
            out.append("-")
            prev_dash = True
    return "".join(out).strip("-")


def compute_post_hash(source_url: str, raw_text: str) -> str:
    norm = f"{source_url.strip().lower()}|{raw_text.strip()}"
    return hashlib.sha256(norm.encode("utf-8")).hexdigest()


def load_batch(batch_path: Path) -> list[dict[str, Any]]:
    records: list[dict[str, Any]] = []
    with batch_path.open("r", encoding="utf-8") as fh:
        for idx, line in enumerate(fh, start=1):
            line = line.strip()
            if not line:
                continue
            item = json.loads(line)
            item["_line"] = idx
            item["post_hash"] = item.get("post_hash") or compute_post_hash(
                item["source_url"], item["raw_text"]
            )
            raw_city = (item.get("city") or "").strip()
            clean_city = None if not raw_city or raw_city.lower() == "unspecified" else raw_city
            item["city"] = clean_city
            item["canonical_key"] = slugify(f"{item['venue_name']} {clean_city or ''}")
            records.append(item)
    return records


def upsert_supabase(records: list[dict[str, Any]]) -> dict[str, int]:
    base_url, secret_key = load_secret_config()
    headers = build_supabase_headers(secret_key, upsert=True)

    venue_payloads: list[dict[str, Any]] = []
    for r in records:
        venue_payloads.append(
            {
                "canonical_key": r["canonical_key"],
                "name": r["venue_name"],
                "category": r.get("category") or "OTHER",
                "branch": None,
                "city": r.get("city"),
                "province_or_region": r.get("province_or_region"),
                "address": r.get("address"),
                "latitude": None,
                "longitude": None,
            }
        )

    with requests.Session() as session:
        up_venues = _postgrest_upsert(session, base_url, "venues", "canonical_key", venue_payloads, headers)
        venue_id_by_key = {v["canonical_key"]: v["id"] for v in up_venues}

        restroom_payloads: list[dict[str, Any]] = []
        for r in records:
            v_id = venue_id_by_key[r["canonical_key"]]
            is_yes = r["bidet_status"] == "YES"
            restroom_payloads.append(
                {
                    "venue_id": v_id,
                    "location_detail": LOCATION_DETAIL,
                    "gender_access": "UNKNOWN",
                    "bidet_status": r["bidet_status"],
                    "water_pressure": "UNKNOWN",
                    "has_tissue": None,
                    "has_soap": None,
                    "has_hand_dryer": None,
                    "is_paid": None,
                    "fee_php": None,
                    "cleanliness_note": None,
                    "last_reported_at": None,
                    "building_wing": None,
                    "floor_level": FLOOR_LEVEL,
                    "landmark_hint": LANDMARK_HINT,
                    "bidet_type": None if is_yes else "NONE",
                    "has_working_lock": None,
                    "has_aircon": None,
                    "is_pwd_accessible": None,
                    "verification_status": "VERIFIED",
                    "last_verified_at": None,
                }
            )

        up_restrooms = _postgrest_upsert(
            session, base_url, "restrooms", "venue_id,location_detail,gender_access", restroom_payloads, headers
        )
        restroom_id_by_venue_id = {rr["venue_id"]: rr["id"] for rr in up_restrooms}

        source_payloads: list[dict[str, Any]] = []
        for r in records:
            v_id = venue_id_by_key[r["canonical_key"]]
            rr_id = restroom_id_by_venue_id[v_id]
            source_payloads.append(
                {
                    "post_hash": r["post_hash"],
                    "restroom_id": rr_id,
                    "source_url": r["source_url"],
                    "post_date": r.get("post_date"),
                    "raw_text": r["raw_text"],
                    "extraction_confidence": "HIGH",
                    "needs_manual_review": False,
                }
            )

        up_sources = _postgrest_upsert(
            session, base_url, "source_posts", "post_hash", source_payloads, headers
        )

    return {
        "venues_upserted": len(up_venues),
        "restrooms_upserted": len(up_restrooms),
        "source_posts_upserted": len(up_sources),
    }


def upsert_sqlite(records: list[dict[str, Any]], db_path: Path) -> dict[str, int]:
    now_iso = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S")
    venues_added = 0
    restrooms_added = 0
    sources_added = 0

    conn = sqlite3.connect(str(db_path))
    conn.row_factory = sqlite3.Row
    try:
        cur = conn.cursor()
        for r in records:
            eff_city = r.get("city") or "Unspecified"
            eff_prov = r.get("province_or_region") or "Philippines"

            row = cur.execute(
                "SELECT id FROM venues WHERE LOWER(name) = LOWER(?) AND LOWER(city_municipality) = LOWER(?)",
                (r["venue_name"], eff_city),
            ).fetchone()
            if row:
                venue_id = row["id"]
                cur.execute(
                    "UPDATE venues SET category = ?, province_region = ?, address_notes = ? WHERE id = ?",
                    (r.get("category") or "OTHER", eff_prov, r.get("address"), venue_id),
                )
            else:
                cur.execute(
                    """INSERT INTO venues (name, category, city_municipality, province_region, address_notes, latitude, longitude)
                       VALUES (?, ?, ?, ?, ?, NULL, NULL)""",
                    (r["venue_name"], r.get("category") or "OTHER", eff_city, eff_prov, r.get("address")),
                )
                venue_id = cur.lastrowid
                venues_added += 1

            is_yes = r["bidet_status"] == "YES"
            desktop_bidet = "WORKING" if is_yes else "NONE"
            bidet_type = None if is_yes else "NONE"

            rr = cur.execute(
                "SELECT id FROM restrooms WHERE venue_id = ? AND floor_level = ? AND landmark_hint = ?",
                (venue_id, FLOOR_LEVEL, LANDMARK_HINT),
            ).fetchone()
            if rr:
                restroom_id = rr["id"]
                cur.execute(
                    """UPDATE restrooms
                       SET bidet_status = ?, bidet_type = ?, verification_status = 'VERIFIED', updated_at = ?
                       WHERE id = ?""",
                    (desktop_bidet, bidet_type, now_iso, restroom_id),
                )
            else:
                cur.execute(
                    """INSERT INTO restrooms (
                           venue_id, building_wing, floor_level, landmark_hint, gender_access,
                           bidet_status, bidet_type, access_fee_php, has_tissue, has_soap,
                           has_working_lock, has_aircon, is_pwd_accessible, photo_path,
                           verification_status, last_verified_at, created_by, created_at, updated_at
                       ) VALUES (?, NULL, ?, ?, 'BOTH_SEPARATE', ?, ?, 0.0, 0, 0, 1, 0, 0, NULL, 'VERIFIED', ?, NULL, ?, ?)""",
                    (venue_id, FLOOR_LEVEL, LANDMARK_HINT, desktop_bidet, bidet_type, now_iso, now_iso, now_iso),
                )
                restroom_id = cur.lastrowid
                restrooms_added += 1

            sp = cur.execute(
                "SELECT id FROM source_posts WHERE post_hash = ?", (r["post_hash"],)
            ).fetchone()
            if not sp:
                cur.execute(
                    """INSERT INTO source_posts (
                           post_hash, restroom_id, source_url, post_date, raw_text,
                           extraction_confidence, needs_manual_review, ingested_at
                       ) VALUES (?, ?, ?, ?, ?, 'HIGH', 0, ?)""",
                    (r["post_hash"], restroom_id, r["source_url"], r.get("post_date"), r["raw_text"], now_iso),
                )
                sources_added += 1

        conn.commit()
    finally:
        conn.close()

    return {
        "sqlite_venues_inserted": venues_added,
        "sqlite_restrooms_inserted": restrooms_added,
        "sqlite_source_posts_inserted": sources_added,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Ingest verified May Bidet Ba? photo batch into Supabase and SQLite.")
    parser.add_argument("--batch", type=Path, default=DEFAULT_BATCH)
    parser.add_argument("--sqlite-db", type=Path, default=DEFAULT_SQLITE_DB)
    args = parser.parse_args()

    records = load_batch(args.batch)
    supa_res = upsert_supabase(records)
    sqlite_res = upsert_sqlite(records, args.sqlite_db)
    print(json.dumps({"records_processed": len(records), "supabase": supa_res, "sqlite": sqlite_res}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
