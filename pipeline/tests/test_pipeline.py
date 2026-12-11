"""Unit tests for the May Bidet Ba? verified data ingestion pipeline.

All fixtures below are synthetic in-memory / tempdir test cases strictly for verifying
Stage 1, Stage 2, Stage 3 (SQL migration), and Stage 4 logic. They are never written
into ./data/raw/ or ./data/processed/.
"""

from __future__ import annotations

import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from pipeline.collect_posts import (
    collect_posts,
    compute_post_hash,
    detect_facebook_blocker,
    normalize_url,
    parse_iso_date,
)
from pipeline.parse_posts import (
    build_canonical_key,
    normalize_abbreviations,
    parse_posts_file,
    parse_raw_post,
)
from pipeline.seed_supabase import (
    build_supabase_headers,
    load_secret_config,
    prepare_upsert_batches,
    seed_supabase,
)


class Stage1CollectorTests(unittest.TestCase):
    def test_url_normalization_and_hash_determinism(self) -> None:
        u1 = "https://www.facebook.com/maybidetba/posts/12345/?fbclid=abc123&__tn__=R"
        u2 = "https://www.facebook.com/maybidetba/posts/12345"
        self.assertEqual(normalize_url(u1), normalize_url(u2))
        self.assertEqual(
            compute_post_hash(u1, "SM Megamall   may bidet"),
            compute_post_hash(u2, "SM Megamall may bidet"),
        )

    def test_date_parser_never_fabricates_missing_or_relative_dates(self) -> None:
        self.assertIsNone(parse_iso_date(None))
        self.assertIsNone(parse_iso_date(""))
        self.assertIsNone(parse_iso_date("2h"))
        self.assertIsNone(parse_iso_date("Yesterday"))
        self.assertIsNone(parse_iso_date("March 5"))  # Missing year -> must not fabricate
        self.assertEqual(parse_iso_date("2025-08-14T10:30:00Z"), "2025-08-14T10:30:00+00:00")
        self.assertEqual(parse_iso_date(1700000000), "2023-11-14T22:13:20+00:00")

    def test_login_wall_and_captcha_detection(self) -> None:
        self.assertIsNotNone(
            detect_facebook_blocker(200, "https://www.facebook.com/login/?next=...", "<html></html>")
        )
        self.assertIsNotNone(
            detect_facebook_blocker(200, "https://www.facebook.com/maybidetba", "You must log in to continue")
        )
        self.assertIsNotNone(detect_facebook_blocker(429, "https://www.facebook.com/maybidetba", ""))
        self.assertIsNotNone(
            detect_facebook_blocker(200, "https://www.facebook.com/checkpoint/", "Security check captcha")
        )

    def test_local_dump_readers_all_formats_and_deduplication(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            raw_dir = Path(tmp) / "raw"
            raw_dir.mkdir()
            out_file = raw_dir / "posts_raw.jsonl"

            # 1. JSON
            (raw_dir / "dump.json").write_text(
                json.dumps(
                    [
                        {
                            "url": "https://www.facebook.com/maybidetba/posts/101?fbclid=xyz",
                            "date": "2025-05-01T08:00:00Z",
                            "text": "SM Megamall, Mandaluyong - 2F near Food Court. Confirmed may bidet, malakas!",
                        }
                    ]
                ),
                encoding="utf-8",
            )
            # 2. CSV (includes duplicate of #101 to verify dedup)
            (raw_dir / "dump.csv").write_text(
                "source_url,post_date,raw_text,image_alt_text\n"
                '"https://www.facebook.com/maybidetba/posts/101","2025-05-01T08:00:00Z","SM Megamall, Mandaluyong - 2F near Food Court. Confirmed may bidet, malakas!",""\n'
                '"https://www.facebook.com/maybidetba/posts/102","2025-05-02","Glorietta 4 (Makati) 3rd Floor CR - walang bidet, tissue lang","CR photo"\n',
                encoding="utf-8",
            )
            # 3. TXT
            (raw_dir / "dump.txt").write_text(
                "URL: https://www.facebook.com/maybidetba/posts/103\n"
                "Date: 2025-05-03\n"
                "Petron NLEX Marilao - Ground Floor Male CR, tabo lang at timba.\n"
                "---\n"
                "Starbucks Katipunan, QC - GF CR sira ang bidet, walang tubig.\n",
                encoding="utf-8",
            )
            # 4. HTML
            (raw_dir / "dump.html").write_text(
                """<html><body>
                <article>
                  <a href="/maybidetba/posts/104">Permalink</a>
                  <time datetime="2025-05-04T12:00:00Z">May 4, 2025</time>
                  <div>Trinoma, Quezon City - LGF CR near Cinema, selected cubicles only ang may bidet.</div>
                  <img alt="Restroom sign" />
                </article>
                </body></html>""",
                encoding="utf-8",
            )

            result = collect_posts(raw_dir=raw_dir, output_file=out_file, offline_only=True)
            self.assertEqual(result.status, "OK")
            self.assertEqual(result.posts_collected, 5)
            lines = [json.loads(ln) for ln in out_file.read_text(encoding="utf-8").splitlines() if ln.strip()]
            self.assertEqual(len(lines), 5)
            # Fourth post (from TXT without URL) must retain local_dump provenance
            local_posts = [p for p in lines if p["source_url"].startswith("local_dump:dump.txt#")]
            self.assertEqual(len(local_posts), 1)
            self.assertIsNone(local_posts[0]["post_date"])


class Stage2ParserTests(unittest.TestCase):
    def test_abbreviation_normalization_and_canonical_key(self) -> None:
        self.assertEqual(
            normalize_abbreviations("2nd Floor Main Mall Comfort Room near P.W.D."),
            "2F Main Mall CR near PWD",
        )
        self.assertEqual(normalize_abbreviations("Lower Ground Floor near Food Court"), "LGF near Food Court")
        self.assertEqual(normalize_abbreviations("UG/F Annex C.R."), "UGF Annex CR")
        self.assertEqual(build_canonical_key("SM Megamall", "Building B", "Mandaluyong"), "sm-megamall-building-b-mandaluyong")

    def test_taglish_bidet_status_water_pressure_and_amenities(self) -> None:
        cases = [
            (
                "SM Megamall - Building B, Mandaluyong\n2nd Floor near Food Court Male CR. Confirmed may bidet, solid buga! May tissue, may sabon, may hand dryer, free CR. Malinis at mabango.",
                "YES",
                "STRONG",
                "MALE",
                True,
                True,
                True,
                False,
                None,
                "HIGH",
                False,
            ),
            (
                "Glorietta 4 (Makati) - 3F near Cinema\nWomen's CR: walang bidet, tissue lang. Walang sabon. Paid CR ₱10.",
                "NO",
                "UNKNOWN",
                "FEMALE",
                None,
                False,
                None,
                True,
                10.0,
                "HIGH",
                False,
            ),
            (
                "Ayala Malls Manila Bay, Parañaque - LGF CR\nMay bidet pero sira at tumutulo, patak-patak lang tubig.",
                "BROKEN",
                "WEAK",
                "UNKNOWN",
                None,
                None,
                None,
                None,
                None,
                "HIGH",
                False,
            ),
            (
                "PITX Terminal, Parañaque - Ground Floor CR\nTabo lang at timba, walang bidet, 20 pesos entrance fee.",
                "TABO_ONLY",
                "UNKNOWN",
                "UNKNOWN",
                None,
                None,
                None,
                True,
                20.0,
                "HIGH",
                False,
            ),
            (
                "Greenbelt 3, Makati - 2F CR\nSa PWD lang may bidet, sakto lang pressure.",
                "PARTIAL",
                "MODERATE",
                "PWD",
                None,
                None,
                None,
                None,
                None,
                "HIGH",
                False,
            ),
        ]

        for idx, (text, b_stat, wp, gender, tissue, soap, dryer, is_paid, fee, conf, review) in enumerate(cases):
            rec, skipped = parse_raw_post(
                {
                    "post_hash": f"hash-{idx}",
                    "source_url": f"https://www.facebook.com/maybidetba/posts/{idx}",
                    "post_date": "2025-06-01T00:00:00+00:00",
                    "raw_text": text,
                    "image_alt_text": None,
                }
            )
            self.assertIsNone(skipped, f"Unexpectedly skipped case {idx}: {skipped}")
            assert rec is not None
            self.assertEqual(rec.restroom["bidet_status"], b_stat, f"Case {idx} bidet_status")
            self.assertEqual(rec.restroom["water_pressure"], wp, f"Case {idx} water_pressure")
            self.assertEqual(rec.restroom["gender_access"], gender, f"Case {idx} gender")
            self.assertEqual(rec.restroom["has_tissue"], tissue, f"Case {idx} tissue")
            self.assertEqual(rec.restroom["has_soap"], soap, f"Case {idx} soap")
            self.assertEqual(rec.restroom["has_hand_dryer"], dryer, f"Case {idx} dryer")
            self.assertEqual(rec.restroom["is_paid"], is_paid, f"Case {idx} is_paid")
            self.assertEqual(rec.restroom["fee_php"], fee, f"Case {idx} fee")
            self.assertEqual(rec.source_post["extraction_confidence"], conf, f"Case {idx} confidence")
            self.assertEqual(rec.source_post["needs_manual_review"], review, f"Case {idx} review")
            # Zero fabrication: latitude/longitude/address must remain None
            self.assertIsNone(rec.venue["latitude"])
            self.assertIsNone(rec.venue["longitude"])
            self.assertIsNone(rec.venue["address"])

    def test_noise_filtering_and_ambiguous_review_flag(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            raw_file = Path(tmp) / "posts_raw.jsonl"
            out_file = Path(tmp) / "locations_normalized.json"
            skip_file = Path(tmp) / "skipped_posts.json"

            sample_posts = [
                {
                    "post_hash": "noise-1",
                    "source_url": "https://www.facebook.com/maybidetba/posts/201",
                    "post_date": "2025-07-01T00:00:00+00:00",
                    "raw_text": "GIVEAWAY ALERT! Like and share to win our limited edition merch sticker pack!",
                    "image_alt_text": None,
                },
                {
                    "post_hash": "noise-2",
                    "source_url": "https://www.facebook.com/maybidetba/posts/202",
                    "post_date": "2025-07-02T00:00:00+00:00",
                    "raw_text": "POLL: Vote below! Which do you prefer? React with Like or Heart!",
                    "image_alt_text": None,
                },
                {
                    "post_hash": "ambig-1",
                    "source_url": "https://www.facebook.com/maybidetba/posts/203",
                    "post_date": None,
                    "raw_text": "Coffee Bean Katipunan CR check - malinis naman pero hindi sure kung meron.",
                    "image_alt_text": None,
                },
            ]
            raw_file.write_text("\n".join(json.dumps(p) for p in sample_posts) + "\n", encoding="utf-8")

            summary = parse_posts_file(raw_file, out_file, skip_file)
            self.assertEqual(summary["skipped_count"], 2)
            self.assertEqual(summary["normalized_count"], 1)
            self.assertEqual(summary["needs_manual_review_count"], 1)

            norm = json.loads(out_file.read_text(encoding="utf-8"))
            rec = norm["records"][0]
            self.assertEqual(rec["restroom"]["bidet_status"], "UNKNOWN")
            self.assertTrue(rec["source_post"]["needs_manual_review"])
            self.assertEqual(rec["source_post"]["extraction_confidence"], "LOW")
            self.assertIsNone(rec["venue"]["city"])  # Zero fabrication


class Stage3And4Tests(unittest.TestCase):
    def test_sql_migration_has_required_tables_rls_and_readonly_policies(self) -> None:
        migration = Path("supabase") / "migrations" / "001_maybidetba_schema.sql"
        self.assertTrue(migration.exists())
        sql = migration.read_text(encoding="utf-8").lower()

        for expected in (
            "create extension if not exists pgcrypto",
            "create table if not exists public.venues",
            "create table if not exists public.restrooms",
            "create table if not exists public.source_posts",
            "unique (venue_id, location_detail, gender_access)",
            "alter table public.venues enable row level security",
            "alter table public.restrooms enable row level security",
            "alter table public.source_posts enable row level security",
            'create policy "public read venues" on public.venues for select using (true)',
            'create policy "public read restrooms" on public.restrooms for select using (true)',
            'create policy "public read source_posts" on public.source_posts for select using (true)',
            "create trigger trg_venues_set_updated_at",
            "create trigger trg_restrooms_set_updated_at",
        ):
            self.assertIn(expected, sql)

        # Ensure no public write policies exist
        import re

        self.assertIsNone(re.search(r"create\s+policy\b[^;]*\bfor\s+(insert|update|delete)\b", sql))

    def test_secret_hygiene_and_headers(self) -> None:
        # New opaque sb_secret_ key must use apikey ONLY (no Authorization Bearer)
        h_secret = build_supabase_headers("sb_secret_test123", upsert=True)
        self.assertEqual(h_secret["apikey"], "sb_secret_test123")
        self.assertNotIn("Authorization", h_secret)
        self.assertIn("resolution=merge-duplicates", h_secret["Prefer"])

        # Reject publishable key in SUPABASE_SECRET_KEY
        with mock.patch.dict(
            os.environ,
            {"SUPABASE_URL": "https://example.supabase.co", "SUPABASE_SECRET_KEY": "sb_publishable_wrong"},
            clear=True,
        ):
            with self.assertRaises(RuntimeError):
                load_secret_config()

    def test_deduplication_preserves_multiple_dated_reports_for_same_restroom(self) -> None:
        rec_old, _ = parse_raw_post(
            {
                "post_hash": "hash-jan",
                "source_url": "https://www.facebook.com/maybidetba/posts/301",
                "post_date": "2025-01-10T00:00:00+00:00",
                "raw_text": "SM North EDSA, QC - 2F Main Mall CR. Confirmed may bidet, malakas, may tissue.",
            }
        )
        rec_new, _ = parse_raw_post(
            {
                "post_hash": "hash-mar",
                "source_url": "https://www.facebook.com/maybidetba/posts/302",
                "post_date": "2025-03-15T00:00:00+00:00",
                "raw_text": "SM North EDSA, QC - 2F Main Mall CR. Sira na ang bidet, walang tubig.",
            }
        )
        assert rec_old is not None and rec_new is not None
        from dataclasses import asdict

        venues, restrooms, posts = prepare_upsert_batches([asdict(rec_new), asdict(rec_old)])
        self.assertEqual(len(venues), 1)
        self.assertEqual(len(restrooms), 1)
        self.assertEqual(len(posts), 2)

        only_restroom = next(iter(restrooms.values()))
        # Latest dated report (March) updates current restroom status to BROKEN
        self.assertEqual(only_restroom["bidet_status"], "BROKEN")
        self.assertEqual(only_restroom["last_reported_at"], "2025-03-15T00:00:00+00:00")
        # Earlier amenity info (has_tissue=True) preserved since newer post didn't mention tissue
        self.assertTrue(only_restroom["has_tissue"])

        # Dry-run seeder validation
        with tempfile.TemporaryDirectory() as tmp:
            norm_path = Path(tmp) / "locations_normalized.json"
            norm_path.write_text(
                json.dumps({"records": [asdict(rec_old), asdict(rec_new)]}), encoding="utf-8"
            )
            res = seed_supabase(norm_path, dry_run=True)
            self.assertEqual(res["mode"], "DRY_RUN")
            self.assertEqual(res["venues_prepared"], 1)
            self.assertEqual(res["restrooms_prepared"], 1)
            self.assertEqual(res["source_posts_prepared"], 2)


if __name__ == "__main__":
    unittest.main()
