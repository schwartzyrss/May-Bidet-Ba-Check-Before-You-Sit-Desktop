"""Stage 1: Raw Post Collection & Local Dump Ingestion.

Checks ./data/raw/ first for existing manual exports (HTML, JSON, JSONL, CSV, TXT).
If none exist, performs a single polite, rate-limited request to
https://www.facebook.com/maybidetba without attempting to bypass login walls,
rate limits, or CAPTCHAs. If blocked, stops cleanly with the exact blocker and
manual export instructions.
"""

from __future__ import annotations

import argparse
import csv
import hashlib
import json
import re
import sys
import time
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from typing import Any, Iterable
from urllib.parse import parse_qsl, urlencode, urljoin, urlsplit, urlunsplit

import requests

try:
    from dateutil import parser as dateutil_parser
except ImportError:  # pragma: no cover
    dateutil_parser = None

TARGET_PAGE_URL = "https://www.facebook.com/maybidetba"
DEFAULT_RAW_DIR = Path("data") / "raw"
DEFAULT_OUTPUT_FILE = DEFAULT_RAW_DIR / "posts_raw.jsonl"
SUPPORTED_EXTENSIONS = {".jsonl", ".json", ".csv", ".html", ".htm", ".txt"}

TRACKING_QUERY_PREFIXES = ("fbclid", "__cft__", "__tn__", "utm_", "ref", "epa")

LOGIN_WALL_PATTERNS = [
    (r"/login\.php|/login/|/checkpoint/", "Facebook redirected to login/checkpoint page"),
    (r"you must log in to continue|log in to facebook|log into facebook", "Facebook login wall detected"),
    (r"id=[\"']login_form[\"']|name=[\"']login[\"']", "Facebook login form gate detected"),
    (r"captcha|security check|confirm your identity|are you human", "Facebook CAPTCHA / anti-bot security gate detected"),
    (r"temporarily blocked|rate limit|too many requests", "Facebook rate limit / temporary block detected"),
]

POST_PERMALINK_RE = re.compile(
    r"(?:https?://(?:www\.|m\.|mbasic\.)?facebook\.com)?/"
    r"(?:maybidetba/(?:posts|photos|videos)/[^\s\"'<>]+|"
    r"permalink\.php\?[^\s\"'<>]+|"
    r"story\.php\?[^\s\"'<>]+|"
    r"photo(?:\.php)?\?[^\s\"'<>]+)",
    re.IGNORECASE,
)


@dataclass
class RawPost:
    post_hash: str
    source_url: str
    post_date: str | None
    raw_text: str
    image_alt_text: str | None


@dataclass
class CollectionResult:
    status: str  # "OK", "BLOCKED", "NO_POSTS"
    posts_collected: int
    output_file: str
    sources_used: list[str]
    blocker_reason: str | None = None
    http_status: int | None = None


def normalize_url(url: str | None) -> str:
    if not url:
        return ""
    cleaned = url.strip()
    if not cleaned:
        return ""
    if cleaned.startswith("local_dump:"):
        return cleaned
    parts = urlsplit(cleaned)
    if not parts.scheme:
        return cleaned
    filtered_q = [
        (k, v)
        for k, v in parse_qsl(parts.query, keep_blank_values=False)
        if not any(k.lower().startswith(prefix) for prefix in TRACKING_QUERY_PREFIXES)
    ]
    path = parts.path.rstrip("/") or "/"
    return urlunsplit((parts.scheme.lower(), parts.netloc.lower(), path, urlencode(filtered_q), ""))


def compute_post_hash(source_url: str | None, raw_text: str) -> str:
    norm_url = normalize_url(source_url)
    norm_text = re.sub(r"\s+", " ", raw_text or "").strip()
    payload = f"{norm_url}\n{norm_text}".encode("utf-8")
    return hashlib.sha256(payload).hexdigest()


def parse_iso_date(value: Any) -> str | None:
    """Parse a timestamp or date string into ISO-8601 UTC. Returns None if absent/unparseable."""
    if value is None:
        return None
    if isinstance(value, (int, float)):
        if value <= 0:
            return None
        # Handle millisecond epoch timestamps
        ts = value / 1000.0 if value > 1e11 else float(value)
        try:
            return datetime.fromtimestamp(ts, tz=timezone.utc).isoformat()
        except (OverflowError, OSError, ValueError):
            return None

    text = str(value).strip()
    if not text:
        return None
    if text.isdigit():
        return parse_iso_date(int(text))

    # Avoid parsing relative strings like "2h" or "Yesterday" into fabricated exact dates
    if re.fullmatch(r"\d+\s*[smhdw]|just now|yesterday|today", text, re.IGNORECASE):
        return None

    try:
        dt = datetime.fromisoformat(text.replace("Z", "+00:00"))
        if dt.tzinfo is None:
            dt = dt.replace(tzinfo=timezone.utc)
        return dt.astimezone(timezone.utc).isoformat()
    except ValueError:
        pass

    if dateutil_parser is not None:
        try:
            # Require at least a 4-digit year so we never fabricate the current year
            if not re.search(r"\b(19|20)\d{2}\b", text):
                return None
            dt = dateutil_parser.parse(text)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=timezone.utc)
            return dt.astimezone(timezone.utc).isoformat()
        except (ValueError, OverflowError):
            return None
    return None


def make_raw_post(
    raw_text: str,
    source_url: str,
    post_date: Any = None,
    image_alt_text: str | None = None,
) -> RawPost | None:
    if not raw_text or not raw_text.strip():
        return None
    text_clean = raw_text.strip()
    url_clean = normalize_url(source_url) or source_url.strip()
    alt_clean = image_alt_text.strip() if isinstance(image_alt_text, str) and image_alt_text.strip() else None
    iso_date = parse_iso_date(post_date)
    return RawPost(
        post_hash=compute_post_hash(url_clean, text_clean),
        source_url=url_clean,
        post_date=iso_date,
        raw_text=text_clean,
        image_alt_text=alt_clean,
    )


def _extract_record_fields(item: dict[str, Any], fallback_source: str) -> RawPost | None:
    raw_text = (
        item.get("raw_text")
        or item.get("text")
        or item.get("message")
        or item.get("content")
        or item.get("post")
        or item.get("caption")
    )
    # Handle Facebook JSON export nested structure: {"data": [{"post": "..."}]}
    if not raw_text and isinstance(item.get("data"), list):
        parts = [
            entry.get("post") or entry.get("text")
            for entry in item["data"]
            if isinstance(entry, dict) and (entry.get("post") or entry.get("text"))
        ]
        if parts:
            raw_text = "\n".join(parts)

    if not isinstance(raw_text, str) or not raw_text.strip():
        return None

    source_url = (
        item.get("source_url")
        or item.get("url")
        or item.get("permalink")
        or item.get("permalink_url")
        or item.get("link")
        or fallback_source
    )
    post_date = (
        item.get("post_date")
        or item.get("date")
        or item.get("created_time")
        or item.get("created_at")
        or item.get("timestamp")
    )
    alt_text = (
        item.get("image_alt_text")
        or item.get("alt_text")
        or item.get("image_alt")
    )
    if not alt_text and isinstance(item.get("attachments"), list):
        alts = [
            a.get("alt_text") or a.get("description")
            for a in item["attachments"]
            if isinstance(a, dict) and (a.get("alt_text") or a.get("description"))
        ]
        if alts:
            alt_text = " | ".join(alts)

    return make_raw_post(
        raw_text=raw_text,
        source_url=str(source_url),
        post_date=post_date,
        image_alt_text=str(alt_text) if alt_text is not None else None,
    )


def load_jsonl_file(path: Path) -> list[RawPost]:
    posts: list[RawPost] = []
    with path.open("r", encoding="utf-8-sig") as fh:
        for idx, line in enumerate(fh, start=1):
            line = line.strip()
            if not line:
                continue
            data = json.loads(line)
            if isinstance(data, dict):
                post = _extract_record_fields(data, f"local_dump:{path.name}#{idx}")
                if post:
                    posts.append(post)
    return posts


def load_json_file(path: Path) -> list[RawPost]:
    with path.open("r", encoding="utf-8-sig") as fh:
        payload = json.load(fh)

    if isinstance(payload, list):
        items = payload
    elif isinstance(payload, dict):
        items = None
        for key in ("posts", "data", "items", "records"):
            if isinstance(payload.get(key), list):
                items = payload[key]
                break
        if items is None:
            items = [payload]
    else:
        return []

    posts: list[RawPost] = []
    for idx, item in enumerate(items, start=1):
        if isinstance(item, dict):
            post = _extract_record_fields(item, f"local_dump:{path.name}#{idx}")
            if post:
                posts.append(post)
    return posts


def load_csv_file(path: Path) -> list[RawPost]:
    posts: list[RawPost] = []
    with path.open("r", encoding="utf-8-sig", newline="") as fh:
        reader = csv.DictReader(fh)
        for idx, row in enumerate(reader, start=1):
            normalized_row = {
                (k.strip().lower() if k else ""): (v.strip() if isinstance(v, str) else v)
                for k, v in row.items()
            }
            post = _extract_record_fields(normalized_row, f"local_dump:{path.name}#{idx}")
            if post:
                posts.append(post)
    return posts


def load_txt_file(path: Path) -> list[RawPost]:
    content = path.read_text(encoding="utf-8-sig")
    if not content.strip():
        return []

    if re.search(r"^\s*---+\s*$", content, re.MULTILINE):
        blocks = re.split(r"^\s*---+\s*$", content, flags=re.MULTILINE)
    else:
        blocks = re.split(r"\r?\n\s*\r?\n", content)

    posts: list[RawPost] = []
    for idx, block in enumerate(blocks, start=1):
        block = block.strip()
        if not block:
            continue
        source_url = f"local_dump:{path.name}#{idx}"
        post_date: str | None = None
        alt_text: str | None = None
        body_lines: list[str] = []

        for line in block.splitlines():
            url_m = re.match(r"^(?:url|source_url|source|link)\s*:\s*(.+)$", line.strip(), re.IGNORECASE)
            date_m = re.match(r"^(?:date|post_date|timestamp)\s*:\s*(.+)$", line.strip(), re.IGNORECASE)
            alt_m = re.match(r"^(?:image_alt_text|image_alt|alt)\s*:\s*(.+)$", line.strip(), re.IGNORECASE)
            if url_m and not body_lines:
                source_url = url_m.group(1).strip()
            elif date_m and not body_lines:
                post_date = date_m.group(1).strip()
            elif alt_m and not body_lines:
                alt_text = alt_m.group(1).strip()
            else:
                body_lines.append(line)

        raw_text = "\n".join(body_lines).strip()
        post = make_raw_post(raw_text, source_url, post_date, alt_text)
        if post:
            posts.append(post)
    return posts


class _FacebookHTMLPostExtractor(HTMLParser):
    """Lightweight stdlib HTML parser for saved Facebook page dumps or article containers."""

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.in_ignored = 0
        self.article_depth = 0
        self.current_texts: list[str] = []
        self.current_links: list[str] = []
        self.current_alts: list[str] = []
        self.current_dates: list[str] = []
        self.articles: list[dict[str, Any]] = []
        self.fallback_blocks: list[str] = []
        self.in_auto_div = 0
        self.auto_div_buf: list[str] = []
        self.all_links: list[str] = []
        self.all_alts: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        attr_map = {k.lower(): (v or "") for k, v in attrs}
        if tag in ("script", "style", "noscript", "svg"):
            self.in_ignored += 1
            return

        role = attr_map.get("role", "").lower()
        if tag == "article" or role == "article":
            if self.article_depth == 0:
                self.current_texts = []
                self.current_links = []
                self.current_alts = []
                self.current_dates = []
            self.article_depth += 1

        if tag == "div" and attr_map.get("dir", "").lower() == "auto":
            self.in_auto_div += 1

        if tag == "a":
            href = attr_map.get("href", "")
            if href and POST_PERMALINK_RE.search(href):
                full_url = urljoin("https://www.facebook.com", href)
                self.all_links.append(full_url)
                if self.article_depth > 0:
                    self.current_links.append(full_url)

        if tag == "img":
            alt = attr_map.get("alt", "").strip()
            if alt and len(alt) > 4:
                self.all_alts.append(alt)
                if self.article_depth > 0:
                    self.current_alts.append(alt)

        if tag == "time":
            dt = attr_map.get("datetime", "").strip()
            if dt and self.article_depth > 0:
                self.current_dates.append(dt)

        if tag in ("br", "p", "div") and self.article_depth > 0:
            self.current_texts.append("\n")

    def handle_endtag(self, tag: str) -> None:
        if tag in ("script", "style", "noscript", "svg"):
            self.in_ignored = max(0, self.in_ignored - 1)
            return

        if tag == "div" and self.in_auto_div > 0:
            self.in_auto_div -= 1
            if self.in_auto_div == 0:
                text = " ".join(self.auto_div_buf).strip()
                if len(text) >= 15:
                    self.fallback_blocks.append(text)
                self.auto_div_buf = []

        if (tag == "article" or tag == "div") and self.article_depth > 0:
            if tag == "article":
                self._flush_article()

    def _flush_article(self) -> None:
        self.article_depth = max(0, self.article_depth - 1)
        if self.article_depth == 0:
            raw_text = re.sub(r"\n{3,}", "\n\n", "".join(self.current_texts)).strip()
            if len(raw_text) >= 15:
                self.articles.append(
                    {
                        "raw_text": raw_text,
                        "source_url": self.current_links[0] if self.current_links else None,
                        "post_date": self.current_dates[0] if self.current_dates else None,
                        "image_alt_text": " | ".join(dict.fromkeys(self.current_alts)) or None,
                    }
                )

    def handle_data(self, data: str) -> None:
        if self.in_ignored > 0:
            return
        cleaned = data.strip()
        if not cleaned:
            return
        if self.article_depth > 0:
            self.current_texts.append(cleaned + " ")
        if self.in_auto_div > 0:
            self.auto_div_buf.append(cleaned)


def extract_posts_from_html(html_text: str, source_label: str) -> list[RawPost]:
    parser = _FacebookHTMLPostExtractor()
    parser.feed(html_text)
    parser.close()

    posts: list[RawPost] = []
    if parser.articles:
        for idx, art in enumerate(parser.articles, start=1):
            post = make_raw_post(
                raw_text=art["raw_text"],
                source_url=art["source_url"] or f"{source_label}#{idx}",
                post_date=art["post_date"],
                image_alt_text=art["image_alt_text"],
            )
            if post:
                posts.append(post)
        return posts

    # Fallback: div[dir="auto"] text blocks from saved Facebook DOM
    for idx, block in enumerate(dict.fromkeys(parser.fallback_blocks), start=1):
        url = parser.all_links[idx - 1] if idx - 1 < len(parser.all_links) else f"{source_label}#{idx}"
        post = make_raw_post(raw_text=block, source_url=url)
        if post:
            posts.append(post)
    return posts


def load_html_file(path: Path) -> list[RawPost]:
    html_text = path.read_text(encoding="utf-8-sig", errors="replace")
    return extract_posts_from_html(html_text, f"local_dump:{path.name}")


def detect_facebook_blocker(status_code: int, final_url: str, body: str) -> str | None:
    if status_code in (401, 403):
        return f"HTTP {status_code} access denied by Facebook"
    if status_code == 429:
        return "HTTP 429 rate-limited by Facebook"
    if status_code >= 400:
        return f"HTTP {status_code} error returned by Facebook"

    combined = f"{final_url}\n{body[:25000]}"
    for pattern, reason in LOGIN_WALL_PATTERNS:
        if re.search(pattern, combined, re.IGNORECASE):
            return reason
    return None


def discover_local_raw_files(raw_dir: Path, output_file: Path) -> list[Path]:
    if not raw_dir.exists():
        return []
    files: list[Path] = []
    for path in sorted(raw_dir.iterdir()):
        if not path.is_file():
            continue
        if path.suffix.lower() in SUPPORTED_EXTENSIONS:
            files.append(path)
    # Process non-output dumps first, plus existing posts_raw.jsonl if present
    output_resolved = output_file.resolve()
    non_output = [p for p in files if p.resolve() != output_resolved]
    existing_output = [p for p in files if p.resolve() == output_resolved and p.stat().st_size > 0]
    return non_output + existing_output


def load_local_file(path: Path) -> list[RawPost]:
    ext = path.suffix.lower()
    if ext == ".jsonl":
        return load_jsonl_file(path)
    if ext == ".json":
        return load_json_file(path)
    if ext == ".csv":
        return load_csv_file(path)
    if ext in (".html", ".htm"):
        return load_html_file(path)
    if ext == ".txt":
        return load_txt_file(path)
    return []


def write_checkpoint(posts: Iterable[RawPost], output_file: Path) -> int:
    output_file.parent.mkdir(parents=True, exist_ok=True)
    deduped: dict[str, RawPost] = {}
    for post in posts:
        if post.post_hash not in deduped:
            deduped[post.post_hash] = post

    with output_file.open("w", encoding="utf-8", newline="\n") as fh:
        for post in deduped.values():
            fh.write(json.dumps(asdict(post), ensure_ascii=False) + "\n")
    return len(deduped)


def print_manual_export_instructions(raw_dir: Path, blocker: str) -> None:
    print("\n[STAGE 1 BLOCKED]", blocker)
    print("Automated collection stopped cleanly (no login/CAPTCHA bypass attempted).")
    print("\nManual export fallback instructions:")
    print(f"  1. Open {TARGET_PAGE_URL} in your regular browser.")
    print("  2. Export or save posts in any supported format into:")
    print(f"       {raw_dir.resolve()}")
    print("     Supported formats:")
    print("       - HTML : Save the loaded Facebook page DOM as .html")
    print("       - JSON / JSONL : Objects with raw_text, source_url, post_date (optional), image_alt_text (optional)")
    print("       - CSV  : Columns raw_text, source_url, post_date, image_alt_text")
    print("       - TXT  : Posts separated by '---' lines (optional URL:/Date: headers)")
    print("  3. Re-run Stage 1 & Stage 2:")
    print("       python -m pipeline.collect_posts --offline-only")
    print("       python -m pipeline.parse_posts")


def collect_posts(
    raw_dir: Path = DEFAULT_RAW_DIR,
    output_file: Path = DEFAULT_OUTPUT_FILE,
    page_url: str = TARGET_PAGE_URL,
    offline_only: bool = False,
    rate_limit_seconds: float = 2.0,
    timeout_seconds: int = 20,
) -> CollectionResult:
    raw_dir.mkdir(parents=True, exist_ok=True)
    local_files = discover_local_raw_files(raw_dir, output_file)

    if local_files:
        all_posts: list[RawPost] = []
        used: list[str] = []
        for file_path in local_files:
            loaded = load_local_file(file_path)
            all_posts.extend(loaded)
            used.append(str(file_path))
        count = write_checkpoint(all_posts, output_file)
        return CollectionResult(
            status="OK" if count > 0 else "NO_POSTS",
            posts_collected=count,
            output_file=str(output_file),
            sources_used=used,
        )

    if offline_only:
        return CollectionResult(
            status="NO_POSTS",
            posts_collected=0,
            output_file=str(output_file),
            sources_used=[],
            blocker_reason=f"No local raw export files found in {raw_dir}",
        )

    # Polite, rate-limited public page fetch (no login/CAPTCHA/anti-bot bypass)
    if rate_limit_seconds > 0:
        time.sleep(min(rate_limit_seconds, 5.0))

    headers = {
        "User-Agent": "Mozilla/5.0 (compatible; MayBidetBaDataPipeline/1.0)",
        "Accept": "text/html,application/xhtml+xml",
        "Accept-Language": "en-PH,en;q=0.9",
    }

    try:
        resp = requests.get(page_url, headers=headers, timeout=timeout_seconds, allow_redirects=True)
    except requests.RequestException as exc:
        blocker = f"Network error contacting {page_url}: {exc}"
        print_manual_export_instructions(raw_dir, blocker)
        return CollectionResult(
            status="BLOCKED",
            posts_collected=0,
            output_file=str(output_file),
            sources_used=[page_url],
            blocker_reason=blocker,
        )

    blocker = detect_facebook_blocker(resp.status_code, resp.url, resp.text)
    if blocker:
        print_manual_export_instructions(raw_dir, blocker)
        return CollectionResult(
            status="BLOCKED",
            posts_collected=0,
            output_file=str(output_file),
            sources_used=[resp.url],
            blocker_reason=blocker,
            http_status=resp.status_code,
        )

    extracted = extract_posts_from_html(resp.text, resp.url)
    if not extracted:
        blocker = (
            f"HTTP {resp.status_code} from {resp.url}, but Facebook served a JS-gated shell "
            "with zero extractable public posts (login/browser rendering required)."
        )
        print_manual_export_instructions(raw_dir, blocker)
        return CollectionResult(
            status="BLOCKED",
            posts_collected=0,
            output_file=str(output_file),
            sources_used=[resp.url],
            blocker_reason=blocker,
            http_status=resp.status_code,
        )

    count = write_checkpoint(extracted, output_file)
    return CollectionResult(
        status="OK",
        posts_collected=count,
        output_file=str(output_file),
        sources_used=[resp.url],
        http_status=resp.status_code,
    )


def main(argv: list[str] | None = None) -> int:
    argp = argparse.ArgumentParser(description="Stage 1: Collect raw May Bidet Ba? posts.")
    argp.add_argument("--raw-dir", type=Path, default=DEFAULT_RAW_DIR)
    argp.add_argument("--output", type=Path, default=DEFAULT_OUTPUT_FILE)
    argp.add_argument("--url", default=TARGET_PAGE_URL)
    argp.add_argument("--offline-only", action="store_true")
    argp.add_argument("--rate-limit", type=float, default=2.0)
    args = argp.parse_args(argv)

    result = collect_posts(
        raw_dir=args.raw_dir,
        output_file=args.output,
        page_url=args.url,
        offline_only=args.offline_only,
        rate_limit_seconds=args.rate_limit,
    )
    print(json.dumps(asdict(result), indent=2, ensure_ascii=False))
    if result.status == "BLOCKED":
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
