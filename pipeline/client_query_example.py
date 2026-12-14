"""Read-only Supabase client example using ONLY SUPABASE_PUBLISHABLE_KEY.

Client/desktop applications MUST NEVER load or embed SUPABASE_SECRET_KEY.
RLS policies on venues, restrooms, and source_posts allow public SELECT queries only.
"""

from __future__ import annotations

import json
import os
import sys

import requests
from dotenv import load_dotenv

from pipeline.seed_supabase import build_supabase_headers


def query_restrooms_with_bidet(city: str | None = None, page_size: int = 1000) -> list[dict]:
    load_dotenv(override=False)
    url = os.environ.get("SUPABASE_URL", "").strip().rstrip("/")
    pub_key = os.environ.get("SUPABASE_PUBLISHABLE_KEY", "").strip()

    if not url or not pub_key:
        raise RuntimeError("Set SUPABASE_URL and SUPABASE_PUBLISHABLE_KEY in your environment.")
    if pub_key.startswith("sb_secret_"):
        raise RuntimeError("SECRET HYGIENE ERROR: Client code must ONLY use SUPABASE_PUBLISHABLE_KEY.")

    base_headers = build_supabase_headers(pub_key, upsert=False)
    params = {
        "select": "id,location_detail,gender_access,bidet_status,water_pressure,last_reported_at,created_at,venues!inner(name,branch,city,category)",
        "bidet_status": "eq.YES",
        "order": "created_at.desc,id.desc",
    }
    if city:
        params["venues.city"] = f"ilike.*{city}*"

    all_rows: list[dict] = []
    offset = 0
    for _ in range(100):
        headers = {
            **base_headers,
            "Range-Unit": "items",
            "Range": f"{offset}-{offset + page_size - 1}",
        }
        resp = requests.get(f"{url}/rest/v1/restrooms", headers=headers, params=params, timeout=20)
        if resp.status_code == 416:
            break
        resp.raise_for_status()
        batch = resp.json()
        if not batch:
            break
        all_rows.extend(batch)
        if len(batch) < page_size:
            break
        offset += page_size
    return all_rows


if __name__ == "__main__":
    city_filter = sys.argv[1] if len(sys.argv) > 1 else None
    print(json.dumps(query_restrooms_with_bidet(city=city_filter), indent=2, ensure_ascii=False))
