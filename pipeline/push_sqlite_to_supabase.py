"""Push all existing local SQLite tables (data/maybidetba.db) idempotently into Supabase.

Migrates:
  - venues
  - restrooms
  - reviews
  - status_reports
  - user_favorites (if table exists)
  - audit_logs

Loads SUPABASE_URL and SUPABASE_SECRET_KEY strictly from .env / environment variables.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sqlite3
import sys
import unicodedata
from pathlib import Path
from typing import Any

import requests

from pipeline.seed_supabase import _postgrest_upsert, build_supabase_headers, load_secret_config

DEFAULT_SQLITE_DB = Path("data") / "maybidetba.db"


def slugify(text: str) -> str:
    ascii_text = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode("ascii").lower()
    out = []
    prev_dash = False
    for ch in ascii_text:
        if ch.isalnum():
            out.append(ch)
            prev_dash = False
        elif not prev_dash:
            out.append("-")
            prev_dash = True
    return "".join(out).strip("-")


def sha256(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def map_category(cat: str | None) -> str:
    c = (cat or "").upper()
    if c in ("MALL", "GAS_STATION", "CAFE", "RESTAURANT", "HOTEL", "HOSPITAL", "TERMINAL", "OFFICE", "OTHER"):
        return c
    if c == "EXPRESSWAY":
        return "GAS_STATION"
    return "OTHER"


def map_gender(g: str | None) -> str:
    return {
        "MALE": "MALE",
        "FEMALE": "FEMALE",
        "ALL_GENDER": "ALL_GENDER",
        "PWD_ONLY": "PWD",
    }.get((g or "").upper(), "UNKNOWN")


def map_bidet(b: str | None) -> str:
    return {
        "WORKING": "YES",
        "WEAK_PRESSURE": "YES",
        "PAY_LOUNGE_ONLY": "PARTIAL",
        "BROKEN": "BROKEN",
        "NONE": "NO",
    }.get((b or "").upper(), "UNKNOWN")


def map_pressure(b: str | None) -> str:
    if (b or "").upper() == "WEAK_PRESSURE":
        return "WEAK"
    return "UNKNOWN"


def build_location_detail(wing: str | None, floor: str | None, landmark: str | None) -> str:
    parts = []
    if wing and wing.strip():
        parts.append(wing.strip())
    if floor and floor.strip():
        parts.append(floor.strip())
    head = " ".join(parts)
    if landmark and landmark.strip():
        return f"{head} - {landmark.strip()}" if head else landmark.strip()
    return head or "General CR"


def read_sqlite_snapshot(db_path: Path) -> dict[str, list[dict[str, Any]]]:
    if not db_path.exists():
        raise FileNotFoundError(f"SQLite database not found: {db_path}")
    conn = sqlite3.connect(str(db_path))
    conn.row_factory = sqlite3.Row
    try:
        tables = {
            row[0]
            for row in conn.execute("SELECT name FROM sqlite_master WHERE type='table'").fetchall()
        }
        snapshot: dict[str, list[dict[str, Any]]] = {}
        for name in ("users", "venues", "restrooms", "source_posts", "reviews", "status_reports", "user_favorites", "audit_logs"):
            if name in tables:
                snapshot[name] = [dict(r) for r in conn.execute(f"SELECT * FROM {name}").fetchall()]
            else:
                snapshot[name] = []
        return snapshot
    finally:
        conn.close()


def push_sqlite_to_supabase(db_path: Path = DEFAULT_SQLITE_DB, dry_run: bool = False) -> dict[str, Any]:
    snap = read_sqlite_snapshot(db_path)
    users_by_id = {u["id"]: u for u in snap["users"]}

    venue_rows = []
    venue_key_by_local_id: dict[int, str] = {}
    for v in snap["venues"]:
        raw_city = (v.get("city_municipality") or "").strip()
        cloud_city = None if not raw_city or raw_city.lower() == "unspecified" else raw_city
        ck = slugify(f"{v['name']} {cloud_city or ''}")
        venue_key_by_local_id[v["id"]] = ck
        venue_rows.append(
            {
                "canonical_key": ck,
                "name": v["name"],
                "category": map_category(v.get("category")),
                "city": cloud_city,
                "province_or_region": v.get("province_region"),
                "address": v.get("address_notes") or None,
                "latitude": v.get("latitude"),
                "longitude": v.get("longitude"),
            }
        )

    if dry_run:
        return {
            "mode": "DRY_RUN",
            "db_path": str(db_path),
            "venues": len(venue_rows),
            "restrooms": len(snap["restrooms"]),
            "source_posts": len(snap["source_posts"]),
            "reviews": len(snap["reviews"]),
            "status_reports": len(snap["status_reports"]),
            "user_favorites": len(snap["user_favorites"]),
            "audit_logs": len(snap["audit_logs"]),
        }

    base_url, secret_key = load_secret_config()
    headers = build_supabase_headers(secret_key, upsert=True)

    with requests.Session() as session:
        # 1. Venues
        up_venues = _postgrest_upsert(session, base_url, "venues", "canonical_key", venue_rows, headers)
        venue_uuid_by_ck = {row["canonical_key"]: row["id"] for row in up_venues}
        venue_uuid_by_local_id = {
            lid: venue_uuid_by_ck[ck]
            for lid, ck in venue_key_by_local_id.items()
            if ck in venue_uuid_by_ck
        }

        # 2. Restrooms
        restroom_payloads = []
        local_restroom_key_map: dict[tuple[str, str, str], int] = {}
        for r in snap["restrooms"]:
            v_uuid = venue_uuid_by_local_id.get(r["venue_id"])
            if not v_uuid:
                continue
            loc = build_location_detail(r.get("building_wing"), r.get("floor_level"), r.get("landmark_hint"))
            gender = map_gender(r.get("gender_access"))
            fee = float(r.get("access_fee_php") or 0.0)
            local_restroom_key_map[(v_uuid, loc, gender)] = r["id"]
            restroom_payloads.append(
                {
                    "venue_id": v_uuid,
                    "location_detail": loc,
                    "gender_access": gender,
                    "bidet_status": map_bidet(r.get("bidet_status")),
                    "water_pressure": map_pressure(r.get("bidet_status")),
                    "has_tissue": bool(r.get("has_tissue")),
                    "has_soap": bool(r.get("has_soap")),
                    "is_paid": fee > 0.0,
                    "fee_php": fee,
                    "last_reported_at": r.get("last_verified_at") or r.get("updated_at") or None,
                    "building_wing": r.get("building_wing") or None,
                    "floor_level": r.get("floor_level"),
                    "landmark_hint": r.get("landmark_hint"),
                    "bidet_type": r.get("bidet_type") or ("NONE" if (r.get("bidet_status") or "").upper() == "NONE" else None),
                    "has_working_lock": bool(r.get("has_working_lock", 1)),
                    "has_aircon": bool(r.get("has_aircon")),
                    "is_pwd_accessible": bool(r.get("is_pwd_accessible")),
                    "verification_status": r.get("verification_status") or "VERIFIED",
                    "last_verified_at": r.get("last_verified_at") or None,
                }
            )

        up_restrooms = _postgrest_upsert(
            session, base_url, "restrooms", "venue_id,location_detail,gender_access", restroom_payloads, headers
        )
        restroom_uuid_by_local_id: dict[int, str] = {}
        for row in up_restrooms:
            key = (row["venue_id"], row["location_detail"], row["gender_access"])
            lid = local_restroom_key_map.get(key)
            if lid is not None:
                restroom_uuid_by_local_id[lid] = row["id"]

        # 2b. Source Posts (provenance)
        source_post_payloads = []
        for sp in snap["source_posts"]:
            source_post_payloads.append(
                {
                    "post_hash": sp["post_hash"],
                    "restroom_id": restroom_uuid_by_local_id.get(sp.get("restroom_id")),
                    "source_url": sp.get("source_url"),
                    "post_date": sp.get("post_date"),
                    "raw_text": sp["raw_text"],
                    "extraction_confidence": sp.get("extraction_confidence") or "MEDIUM",
                    "needs_manual_review": bool(sp.get("needs_manual_review")),
                }
            )
        up_source_posts = (
            _postgrest_upsert(session, base_url, "source_posts", "post_hash", source_post_payloads, headers)
            if source_post_payloads
            else []
        )

        # 3. Reviews (requires 002_desktop_full_sync.sql)
        review_payloads = []
        for rev in snap["reviews"]:
            r_uuid = restroom_uuid_by_local_id.get(rev["restroom_id"])
            if not r_uuid:
                continue
            user = users_by_id.get(rev.get("user_id"))
            reviewer_name = user["display_name"] if user else "Community"
            review_payloads.append(
                {
                    "review_key": sha256(f"{r_uuid}|{reviewer_name}|{rev['visited_date']}|{rev['field_notes']}"),
                    "restroom_id": r_uuid,
                    "reviewer_username": user["username"] if user else None,
                    "reviewer_name": reviewer_name,
                    "water_pressure_rating": rev.get("water_pressure_rating"),
                    "cleanliness_rating": rev.get("cleanliness_rating"),
                    "poopability_rating": rev.get("poopability_rating"),
                    "crowd_level": rev.get("crowd_level") or "MODERATE",
                    "field_notes": rev["field_notes"],
                    "visited_date": rev["visited_date"],
                }
            )
        up_reviews = (
            _postgrest_upsert(session, base_url, "reviews", "review_key", review_payloads, headers)
            if review_payloads
            else []
        )

        # 4. Status Reports
        report_payloads = []
        for sr in snap["status_reports"]:
            r_uuid = restroom_uuid_by_local_id.get(sr["restroom_id"])
            if not r_uuid:
                continue
            user = users_by_id.get(sr.get("reported_by"))
            reporter_name = user["display_name"] if user else "Anonymous"
            report_payloads.append(
                {
                    "report_key": sha256(f"{r_uuid}|{reporter_name}|{sr['issue_type']}|{sr.get('details') or ''}"),
                    "restroom_id": r_uuid,
                    "reporter_username": user["username"] if user else None,
                    "reporter_name": reporter_name,
                    "issue_type": sr["issue_type"],
                    "details": sr.get("details"),
                    "status": sr.get("status") or "OPEN",
                }
            )
        up_reports = (
            _postgrest_upsert(session, base_url, "status_reports", "report_key", report_payloads, headers)
            if report_payloads
            else []
        )

        # 5. User Favorites
        fav_payloads = []
        for fav in snap["user_favorites"]:
            user = users_by_id.get(fav["user_id"])
            r_uuid = restroom_uuid_by_local_id.get(fav["restroom_id"])
            if user and r_uuid:
                fav_payloads.append({"username": user["username"], "restroom_id": r_uuid})
        up_favs = (
            _postgrest_upsert(session, base_url, "user_favorites", "username,restroom_id", fav_payloads, headers)
            if fav_payloads
            else []
        )

        # 6. Audit Logs
        audit_payloads = []
        for log in snap["audit_logs"]:
            user = users_by_id.get(log.get("actor_id"))
            actor = user["display_name"] if user else "SYSTEM"
            audit_payloads.append(
                {
                    "log_key": sha256(
                        f"{actor}|{log['action']}|{log['target_table']}|{log['target_id']}|{log.get('summary') or ''}|{log.get('created_at') or ''}"
                    ),
                    "actor_name": actor,
                    "action": log["action"],
                    "target_table": log["target_table"],
                    "target_ref": str(log["target_id"]),
                    "summary": log.get("summary"),
                }
            )
        up_audits = (
            _postgrest_upsert(session, base_url, "audit_logs", "log_key", audit_payloads, headers)
            if audit_payloads
            else []
        )

    return {
        "mode": "LIVE",
        "venues_upserted": len(up_venues),
        "restrooms_upserted": len(up_restrooms),
        "source_posts_upserted": len(up_source_posts),
        "reviews_upserted": len(up_reviews),
        "status_reports_upserted": len(up_reports),
        "user_favorites_upserted": len(up_favs),
        "audit_logs_upserted": len(up_audits),
    }


def main(argv: list[str] | None = None) -> int:
    argp = argparse.ArgumentParser(description="Push all existing SQLite data idempotently into Supabase.")
    argp.add_argument("--db", type=Path, default=DEFAULT_SQLITE_DB)
    argp.add_argument("--dry-run", action="store_true")
    args = argp.parse_args(argv)
    result = push_sqlite_to_supabase(args.db, dry_run=args.dry_run)
    print(json.dumps(result, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
