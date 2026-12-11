"""Unified CLI orchestrator for the May Bidet Ba? ingestion pipeline.

Runs:
  Stage 1: Raw post collection / local dump ingestion (./data/raw/posts_raw.jsonl)
  Stage 2: Taglish/English parsing & normalization (./data/processed/locations_normalized.json + skipped_posts.json)
  Stage 4: Idempotent Supabase upsert (supports --dry-run or --skip-seed)
"""

from __future__ import annotations

import argparse
import json
import sys
from dataclasses import asdict
from pathlib import Path

from pipeline.collect_posts import DEFAULT_OUTPUT_FILE, DEFAULT_RAW_DIR, TARGET_PAGE_URL, collect_posts
from pipeline.parse_posts import DEFAULT_OUTPUT_FILE as DEFAULT_NORMALIZED_FILE
from pipeline.parse_posts import DEFAULT_SKIPPED_FILE, parse_posts_file
from pipeline.seed_supabase import seed_supabase


def main(argv: list[str] | None = None) -> int:
    argp = argparse.ArgumentParser(description="Run the May Bidet Ba? data ingestion pipeline.")
    argp.add_argument("--raw-dir", type=Path, default=DEFAULT_RAW_DIR)
    argp.add_argument("--raw-checkpoint", type=Path, default=DEFAULT_OUTPUT_FILE)
    argp.add_argument("--normalized-out", type=Path, default=DEFAULT_NORMALIZED_FILE)
    argp.add_argument("--skipped-out", type=Path, default=DEFAULT_SKIPPED_FILE)
    argp.add_argument("--url", default=TARGET_PAGE_URL)
    argp.add_argument("--offline-only", action="store_true", help="Only read local files in ./data/raw/.")
    argp.add_argument("--dry-run", action="store_true", help="Run Stage 4 seeder in dry-run mode.")
    argp.add_argument("--skip-seed", action="store_true", help="Stop after Stage 2 parsing.")
    args = argp.parse_args(argv)

    print("=== Stage 1: Raw Post Collection ===")
    stage1 = collect_posts(
        raw_dir=args.raw_dir,
        output_file=args.raw_checkpoint,
        page_url=args.url,
        offline_only=args.offline_only,
    )
    print(json.dumps(asdict(stage1), indent=2, ensure_ascii=False))
    if stage1.status == "BLOCKED":
        return 2
    if stage1.posts_collected == 0:
        print("No raw posts available to parse. Place local exports in ./data/raw/ and re-run.")
        return 1

    print("\n=== Stage 2: Parsing & Normalization ===")
    stage2 = parse_posts_file(
        input_file=args.raw_checkpoint,
        output_file=args.normalized_out,
        skipped_file=args.skipped_out,
    )
    print(json.dumps(stage2, indent=2, ensure_ascii=False))

    if args.skip_seed:
        print("\n=== Stage 4: Skipped (--skip-seed) ===")
        return 0

    print("\n=== Stage 4: Supabase Idempotent Upsert ===")
    stage4 = seed_supabase(normalized_file=args.normalized_out, dry_run=args.dry_run)
    print(json.dumps(stage4, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
