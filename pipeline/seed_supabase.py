"""Stage 4: Idempotent Supabase (PostgreSQL) Seeder via PostgREST.

Reads ./data/processed/locations_normalized.json and idempotently upserts:
  1. public.venues       (on conflict: canonical_key)
  2. public.restrooms    (on conflict: venue_id,location_detail,gender_access)
  3. public.source_posts (on conflict: post_hash)

Strictly enforces SECRET HYGIENE:
  - Loads SUPABASE_URL and SUPABASE_SECRET_KEY from environment variables only.
  - Rejects publishable keys for write ingestion.
  - Uses `apikey` header properly for opaque `sb_secret_...` keys (no invalid Bearer JWT header).
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from pathlib import Path
from typing import Any

import requests
from dotenv import load_dotenv

DEFAULT_NORMALIZED_FILE = Path("data") / "processed" / "locations_normalized.json"
DEFAULT_BATCH_SIZE = 100
PIPELINE_USER_AGENT = "maybidetba-ingestion-pipeline/1.0"


def build_supabase_headers(api_key: str, *, upsert: bool = False) -> dict[str, str]:
    """Build PostgREST headers compatible with Supabase `sb_secret_` / `sb_publishable_` and legacy JWT keys."""
    if not api_key or not api_key.strip():
        raise ValueError("Supabase API key must not be empty.")
    key = api_key.strip()
    headers = {
        "apikey": key,
        "Content-Type": "application/json",
        "Accept": "application/json",
        "User-Agent": PIPELINE_USER_AGENT,
    }
    # New opaque Supabase keys (`sb_secret_...`, `sb_publishable_...`) are NOT JWTs and must NOT
    # be passed as `Authorization: Bearer ...`. Legacy JWT keys (3 dot-separated base64 segments) still use Bearer.
    if not (key.startswith("sb_secret_") or key.startswith("sb_publishable_")) and key.count(".") == 2:
        headers["Authorization"] = f"Bearer {key}"

    if upsert:
        headers["Prefer"] = "resolution=merge-duplicates,return=representation"
    return headers


def load_secret_config() -> tuple[str, str]:
    load_dotenv(override=False)
    url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    secret_key = os.environ.get("SUPABASE_SECRET_KEY", "").strip()

    if not url:
        raise RuntimeError(
            "Missing SUPABASE_URL environment variable. Set it in your shell or local .env file."
        )
    if not secret_key:
        raise RuntimeError(
            "Missing SUPABASE_SECRET_KEY environment variable. Set your sb_secret_... key in your shell or local .env file."
        )
    if secret_key.startswith("sb_publishable_"):
        raise RuntimeError(
            "SECRET HYGIENE ERROR: SUPABASE_SECRET_KEY is set to a publishable key (sb_publishable_...). "
            "Ingestion scripts must use SUPABASE_SECRET_KEY (sb_secret_...)."
        )
    return url, secret_key


def _merge_venue(existing: dict[str, Any], incoming: dict[str, Any]) -> dict[str, Any]:
    merged = dict(existing)
    for field in ("branch", "city", "province_or_region", "address", "latitude", "longitude"):
        if merged.get(field) is None and incoming.get(field) is not None:
            merged[field] = incoming[field]
    if merged.get("category") == "OTHER" and incoming.get("category") not in (None, "OTHER"):
        merged["category"] = incoming["category"]
    return merged


def _sort_date_key(record: dict[str, Any]) -> tuple[int, str]:
    dt = record.get("source_post", {}).get("post_date")
    if not dt:
        return (0, "")
    return (1, str(dt))


def prepare_upsert_batches(
    records: list[dict[str, Any]],
) -> tuple[list[dict[str, Any]], dict[tuple[str, str, str], dict[str, Any]], list[dict[str, Any]]]:
    """Deduplicate venues, aggregate multi-dated restroom reports, and preserve every source_post."""
    venues_by_key: dict[str, dict[str, Any]] = {}
    restrooms_by_key: dict[tuple[str, str, str], dict[str, Any]] = {}
    posts_by_hash: dict[str, dict[str, Any]] = {}

    # Sort chronologically so newer reports win for latest restroom state while older reports are preserved in source_posts
    ordered = sorted(records, key=_sort_date_key)

    for rec in ordered:
        v = rec["venue"]
        r = rec["restroom"]
        sp = rec["source_post"]

        canonical_key = v["canonical_key"]
        venue_row = {
            "canonical_key": canonical_key,
            "name": v["name"],
            "category": v.get("category") or "OTHER",
            "branch": v.get("branch"),
            "city": v.get("city"),
            "province_or_region": v.get("province_or_region"),
            "address": v.get("address"),
            "latitude": v.get("latitude"),
            "longitude": v.get("longitude"),
        }
        if canonical_key in venues_by_key:
            venues_by_key[canonical_key] = _merge_venue(venues_by_key[canonical_key], venue_row)
        else:
            venues_by_key[canonical_key] = venue_row

        r_key = (canonical_key, r["location_detail"], r.get("gender_access") or "UNKNOWN")
        incoming_restroom = {
            "venue_canonical_key": canonical_key,
            "location_detail": r["location_detail"],
            "gender_access": r.get("gender_access") or "UNKNOWN",
            "bidet_status": r.get("bidet_status") or "UNKNOWN",
            "water_pressure": r.get("water_pressure") or "UNKNOWN",
            "has_tissue": r.get("has_tissue"),
            "has_soap": r.get("has_soap"),
            "has_hand_dryer": r.get("has_hand_dryer"),
            "is_paid": r.get("is_paid"),
            "fee_php": r.get("fee_php"),
            "cleanliness_note": r.get("cleanliness_note"),
            "last_reported_at": r.get("last_reported_at"),
        }
        if r_key in restrooms_by_key:
            prev = restrooms_by_key[r_key]
            merged_r = dict(prev)
            # Update status/pressure from newer report unless newer is UNKNOWN
            if incoming_restroom["bidet_status"] != "UNKNOWN":
                merged_r["bidet_status"] = incoming_restroom["bidet_status"]
            if incoming_restroom["water_pressure"] != "UNKNOWN":
                merged_r["water_pressure"] = incoming_restroom["water_pressure"]
            for opt_field in ("has_tissue", "has_soap", "has_hand_dryer", "is_paid", "fee_php", "cleanliness_note"):
                if incoming_restroom[opt_field] is not None:
                    merged_r[opt_field] = incoming_restroom[opt_field]
            if incoming_restroom["last_reported_at"]:
                if not prev.get("last_reported_at") or str(incoming_restroom["last_reported_at"]) >= str(prev["last_reported_at"]):
                    merged_r["last_reported_at"] = incoming_restroom["last_reported_at"]
            restrooms_by_key[r_key] = merged_r
        else:
            restrooms_by_key[r_key] = incoming_restroom

        post_hash = sp["post_hash"]
        posts_by_hash[post_hash] = {
            "post_hash": post_hash,
            "restroom_key": r_key,
            "source_url": sp.get("source_url"),
            "post_date": sp.get("post_date"),
            "raw_text": sp["raw_text"],
            "extraction_confidence": sp.get("extraction_confidence") or "MEDIUM",
            "needs_manual_review": bool(sp.get("needs_manual_review", False)),
        }

    return list(venues_by_key.values()), restrooms_by_key, list(posts_by_hash.values())


def _chunked(items: list[dict[str, Any]], size: int) -> list[list[dict[str, Any]]]:
    return [items[i : i + size] for i in range(0, len(items), size)]


def _postgrest_upsert(
    session: requests.Session,
    base_url: str,
    table: str,
    on_conflict: str,
    rows: list[dict[str, Any]],
    headers: dict[str, str],
    batch_size: int = DEFAULT_BATCH_SIZE,
) -> list[dict[str, Any]]:
    endpoint = f"{base_url}/rest/v1/{table}"
    returned: list[dict[str, Any]] = []
    for batch in _chunked(rows, batch_size):
        resp = session.post(
            endpoint,
            params={"on_conflict": on_conflict},
            headers=headers,
            json=batch,
            timeout=30,
        )
        if not resp.ok:
            raise RuntimeError(
                f"Supabase upsert failed on table '{table}' (HTTP {resp.status_code}): {resp.text[:500]}"
            )
        data = resp.json()
        if isinstance(data, list):
            returned.extend(data)
    return returned


def seed_supabase(
    normalized_file: Path = DEFAULT_NORMALIZED_FILE,
    dry_run: bool = False,
    batch_size: int = DEFAULT_BATCH_SIZE,
) -> dict[str, Any]:
    if not normalized_file.exists():
        raise FileNotFoundError(f"Normalized data file not found: {normalized_file}")

    payload = json.loads(normalized_file.read_text(encoding="utf-8-sig"))
    records = payload.get("records", []) if isinstance(payload, dict) else payload

    venue_rows, restrooms_by_key, post_rows = prepare_upsert_batches(records)

    if dry_run:
        return {
            "mode": "DRY_RUN",
            "venues_prepared": len(venue_rows),
            "restrooms_prepared": len(restrooms_by_key),
            "source_posts_prepared": len(post_rows),
            "needs_manual_review_count": sum(1 for p in post_rows if p["needs_manual_review"]),
        }

    if not venue_rows:
        return {
            "mode": "LIVE",
            "venues_upserted": 0,
            "restrooms_upserted": 0,
            "source_posts_upserted": 0,
            "note": "No normalized records to upsert.",
        }

    base_url, secret_key = load_secret_config()
    headers = build_supabase_headers(secret_key, upsert=True)

    with requests.Session() as session:
        # 1. Upsert venues
        upserted_venues = _postgrest_upsert(
            session, base_url, "venues", "canonical_key", venue_rows, headers, batch_size
        )
        venue_id_by_key = {row["canonical_key"]: row["id"] for row in upserted_venues}

        # 2. Upsert restrooms
        restroom_payloads: list[dict[str, Any]] = []
        for (canonical_key, location_detail, gender_access), r_data in restrooms_by_key.items():
            venue_id = venue_id_by_key.get(canonical_key)
            if not venue_id:
                raise RuntimeError(f"Missing upserted venue UUID for canonical_key='{canonical_key}'")
            restroom_payloads.append(
                {
                    "venue_id": venue_id,
                    "location_detail": location_detail,
                    "gender_access": gender_access,
                    "bidet_status": r_data["bidet_status"],
                    "water_pressure": r_data["water_pressure"],
                    "has_tissue": r_data["has_tissue"],
                    "has_soap": r_data["has_soap"],
                    "has_hand_dryer": r_data["has_hand_dryer"],
                    "is_paid": r_data["is_paid"],
                    "fee_php": r_data["fee_php"],
                    "cleanliness_note": r_data["cleanliness_note"],
                    "last_reported_at": r_data["last_reported_at"],
                }
            )

        upserted_restrooms = _postgrest_upsert(
            session,
            base_url,
            "restrooms",
            "venue_id,location_detail,gender_access",
            restroom_payloads,
            headers,
            batch_size,
        )
        canonical_by_venue_id = {vid: ck for ck, vid in venue_id_by_key.items()}
        restroom_id_by_key = {
            (canonical_by_venue_id[row["venue_id"]], row["location_detail"], row["gender_access"]): row["id"]
            for row in upserted_restrooms
            if row["venue_id"] in canonical_by_venue_id
        }

        # 3. Upsert source_posts (preserving multiple dated reports per restroom)
        source_post_payloads: list[dict[str, Any]] = []
        for p in post_rows:
            restroom_id = restroom_id_by_key.get(p["restroom_key"])
            source_post_payloads.append(
                {
                    "post_hash": p["post_hash"],
                    "restroom_id": restroom_id,
                    "source_url": p["source_url"],
                    "post_date": p["post_date"],
                    "raw_text": p["raw_text"],
                    "extraction_confidence": p["extraction_confidence"],
                    "needs_manual_review": p["needs_manual_review"],
                }
            )

        upserted_posts = _postgrest_upsert(
            session, base_url, "source_posts", "post_hash", source_post_payloads, headers, batch_size
        )

    return {
        "mode": "LIVE",
        "venues_upserted": len(upserted_venues),
        "restrooms_upserted": len(upserted_restrooms),
        "source_posts_upserted": len(upserted_posts),
        "needs_manual_review_count": sum(1 for p in source_post_payloads if p["needs_manual_review"]),
    }


def main(argv: list[str] | None = None) -> int:
    argp = argparse.ArgumentParser(description="Stage 4: Idempotently upsert normalized records into Supabase.")
    argp.add_argument("--input", type=Path, default=DEFAULT_NORMALIZED_FILE)
    argp.add_argument("--dry-run", action="store_true", help="Validate deduplication and payloads without writing to Supabase.")
    argp.add_argument("--batch-size", type=int, default=DEFAULT_BATCH_SIZE)
    args = argp.parse_args(argv)

    summary = seed_supabase(args.input, dry_run=args.dry_run, batch_size=args.batch_size)
    print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
