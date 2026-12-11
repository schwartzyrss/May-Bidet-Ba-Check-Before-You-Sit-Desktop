"""Stage 2: Taglish/English Parsing, Noise Filtering, and Normalization.

Reads ./data/raw/posts_raw.jsonl and outputs:
  - ./data/processed/locations_normalized.json  (verified normalized location reports)
  - ./data/processed/skipped_posts.json         (noise: memes, polls, announcements, merch, giveaways)

Strictly enforces ZERO FABRICATION: absent fields remain None or "UNKNOWN".
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import unicodedata
from dataclasses import asdict, dataclass
from pathlib import Path
from typing import Any

DEFAULT_INPUT_FILE = Path("data") / "raw" / "posts_raw.jsonl"
DEFAULT_OUTPUT_FILE = Path("data") / "processed" / "locations_normalized.json"
DEFAULT_SKIPPED_FILE = Path("data") / "processed" / "skipped_posts.json"

VALID_CATEGORIES = (
    "MALL",
    "GAS_STATION",
    "CAFE",
    "RESTAURANT",
    "HOTEL",
    "HOSPITAL",
    "TERMINAL",
    "OFFICE",
    "OTHER",
)

# Noise filter patterns (memes, announcements, polls, merch, giveaways)
NOISE_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\b(giveaway|raffle|mechanics|like and share to win|tag \d+ friends)\b", re.I), "giveaway"),
    (re.compile(r"\b(merch|t-?shirt|hoodie|tote bag|sticker pack|pre-?order now|order yours|limited edition merch)\b", re.I), "merch"),
    (re.compile(r"\b(poll|vote below|comment your vote|which do you prefer|react with)\b", re.I), "poll"),
    (re.compile(r"\b(announcement|admin notice|page update|thank you for [\d,]+k? followers|milestone|we are hiring)\b", re.I), "announcement"),
    (re.compile(r"\b(meme|tag a friend who|pov:|when you realize|relatable|ctto)\b", re.I), "meme"),
]

# Explicit restroom / bidet report signals
RESTROOM_REPORT_SIGNAL_RE = re.compile(
    r"\b("
    r"bidet|tabo|timba|cr|c\.r\.|comfort room|restroom|toilet|cubicle|cubicles|stall|stalls|"
    r"washroom|banyo|water pressure|malakas|mahina|patak-patak|power wash|solid buga|"
    r"may tissue|walang tissue|may sabon|walang sabon|hand dryer|pay lounge"
    r")\b",
    re.I,
)

# Known Philippine cities (only matched when explicitly written in the post)
PH_CITY_ALIASES: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\b(quezon city|q\.?c\.?)\b", re.I), "Quezon City"),
    (re.compile(r"\bmakati(?:\s+city)?\b", re.I), "Makati"),
    (re.compile(r"\btaguig(?:\s+city)?\b", re.I), "Taguig"),
    (re.compile(r"\bmandaluyong(?:\s+city)?\b", re.I), "Mandaluyong"),
    (re.compile(r"\bpasig(?:\s+city)?\b", re.I), "Pasig"),
    (re.compile(r"\bpasay(?:\s+city)?\b", re.I), "Pasay"),
    (re.compile(r"\bpara[nñ]aque(?:\s+city)?\b", re.I), "Parañaque"),
    (re.compile(r"\blas pi[nñ]as(?:\s+city)?\b", re.I), "Las Piñas"),
    (re.compile(r"\bmuntinlupa(?:\s+city)?\b", re.I), "Muntinlupa"),
    (re.compile(r"\bmarikina(?:\s+city)?\b", re.I), "Marikina"),
    (re.compile(r"\bsan juan(?:\s+city)?\b", re.I), "San Juan"),
    (re.compile(r"\bcaloocan(?:\s+city)?\b", re.I), "Caloocan"),
    (re.compile(r"\bvalenzuela(?:\s+city)?\b", re.I), "Valenzuela"),
    (re.compile(r"\bmalabon(?:\s+city)?\b", re.I), "Malabon"),
    (re.compile(r"\bnavotas(?:\s+city)?\b", re.I), "Navotas"),
    (re.compile(r"\bmanila(?:\s+city)?\b", re.I), "Manila"),
    (re.compile(r"\bcebu(?:\s+city)?\b", re.I), "Cebu City"),
    (re.compile(r"\bdavao(?:\s+city)?\b", re.I), "Davao City"),
    (re.compile(r"\biloilo(?:\s+city)?\b", re.I), "Iloilo City"),
    (re.compile(r"\bbaguio(?:\s+city)?\b", re.I), "Baguio"),
    (re.compile(r"\bbacolod(?:\s+city)?\b", re.I), "Bacolod"),
    (re.compile(r"\b(cagayan de oro|c\.?d\.?o\.?)\b", re.I), "Cagayan de Oro"),
    (re.compile(r"\bantipolo(?:\s+city)?\b", re.I), "Antipolo"),
    (re.compile(r"\bcalamba(?:\s+city)?\b", re.I), "Calamba"),
    (re.compile(r"\bsanta rosa(?:\s+city)?\b", re.I), "Santa Rosa"),
    (re.compile(r"\bsta\.?\s*rosa(?:\s+city)?\b", re.I), "Santa Rosa"),
    (re.compile(r"\bdasmari[nñ]as(?:\s+city)?\b", re.I), "Dasmariñas"),
    (re.compile(r"\bbacoor(?:\s+city)?\b", re.I), "Bacoor"),
    (re.compile(r"\bimus(?:\s+city)?\b", re.I), "Imus"),
    (re.compile(r"\btagaytay(?:\s+city)?\b", re.I), "Tagaytay"),
    (re.compile(r"\bangeles(?:\s+city)?\b", re.I), "Angeles City"),
    (re.compile(r"\bsan fernando(?:\s+city)?\b", re.I), "San Fernando"),
    (re.compile(r"\bclark\b", re.I), "Clark"),
    (re.compile(r"\bolongapo(?:\s+city)?\b", re.I), "Olongapo"),
    (re.compile(r"\bsubic\b", re.I), "Subic"),
    (re.compile(r"\bbatangas(?:\s+city)?\b", re.I), "Batangas City"),
    (re.compile(r"\blipa(?:\s+city)?\b", re.I), "Lipa"),
    (re.compile(r"\bnaga(?:\s+city)?\b", re.I), "Naga"),
    (re.compile(r"\blegazpi(?:\s+city)?\b", re.I), "Legazpi"),
]

PH_PROVINCE_REGION_ALIASES: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\b(metro manila|ncr)\b", re.I), "Metro Manila"),
    (re.compile(r"\bcavite\b", re.I), "Cavite"),
    (re.compile(r"\blaguna\b", re.I), "Laguna"),
    (re.compile(r"\bbatangas\b", re.I), "Batangas"),
    (re.compile(r"\brizal\b", re.I), "Rizal"),
    (re.compile(r"\bbulacan\b", re.I), "Bulacan"),
    (re.compile(r"\bpampanga\b", re.I), "Pampanga"),
    (re.compile(r"\bpangasinan\b", re.I), "Pangasinan"),
    (re.compile(r"\bbenguet\b", re.I), "Benguet"),
    (re.compile(r"\bzambales\b", re.I), "Zambales"),
    (re.compile(r"\bbataan\b", re.I), "Bataan"),
    (re.compile(r"\bquezon province\b", re.I), "Quezon"),
    (re.compile(r"\bcebu province\b", re.I), "Cebu"),
    (re.compile(r"\bnegros occidental\b", re.I), "Negros Occidental"),
    (re.compile(r"\bnegros oriental\b", re.I), "Negros Oriental"),
    (re.compile(r"\bbohol\b", re.I), "Bohol"),
    (re.compile(r"\bpalawan\b", re.I), "Palawan"),
    (re.compile(r"\bcalabarzon\b", re.I), "CALABARZON"),
    (re.compile(r"\bcentral luzon\b", re.I), "Central Luzon"),
    (re.compile(r"\bvisayas\b", re.I), "Visayas"),
    (re.compile(r"\bmindanao\b", re.I), "Mindanao"),
]

CATEGORY_PATTERNS: list[tuple[re.Pattern[str], str]] = [
    (re.compile(r"\b(sm\s+(?:supermall|mall|megamall|north|aura|moa|mall of asia|southmall|fairview|bicutan|sucat|grand central|manila|san lazaro|sta\.?\s*mesa|marikina|east ortigas|city|seaside)|ayala malls?|robinsons|glorietta|greenbelt|trinoma|gateway|power plant|rockwell|shangri-la plaza|uptown mall|venice grand canal|market!? market!?|festival mall|alabang town center|atc|evia|podium|estancia|vertis north|eastwood mall|mall)\b", re.I), "MALL"),
    (re.compile(r"\b(petron|shell|caltex|seaoil|total|unioil|phoenix|cleanfuel|gas station|gasolinahan|nlex|slex|sctex|tplex|calax|service area|stopover)\b", re.I), "GAS_STATION"),
    (re.compile(r"\b(starbucks|coffee bean|cbtl|bo'?s coffee|tim hortons|zus coffee|pickup coffee|seattle'?s best|cafe|café|coffee shop|roastery)\b", re.I), "CAFE"),
    (re.compile(r"\b(jollibee|mcdonald'?s|mcdo|kfc|chowking|mang inasal|greenwich|shakey'?s|max'?s|kenny rogers|burger king|wendy'?s|popeyes|army navy|restaurant|resto|diner|bistro|eatery|samgyup)\b", re.I), "RESTAURANT"),
    (re.compile(r"\b(hotel|resort|inn|okada|solaire|city of dreams|newport|shangri-la|peninsula|marriott|hilton|hyatt|novotel|seda|crimson|marco polo|dusit)\b", re.I), "HOTEL"),
    (re.compile(r"\b(hospital|medical center|st\.?\s*luke'?s|makati med|medical city|pgh|ust hospital|chinese general|cardinal santos|clinic)\b", re.I), "HOSPITAL"),
    (re.compile(r"\b(terminal|pitx|naia|airport|lrt|mrt|pnr|bus station|port|pier|seaport|cubao terminal|one ayala terminal)\b", re.I), "TERMINAL"),
    (re.compile(r"\b(tower|corporate center|office|bldg|building|plaza|tech hub|it park|business park)\b", re.I), "OFFICE"),
]

FLOOR_DETAIL_RE = re.compile(
    r"\b("
    r"(?:upper\s+ground|lower\s+ground|ground|mezzanine|basement\s*\d*|ug/?f|lg/?f|g/?f|b\d+|\d+(?:st|nd|rd|th)?\s*(?:flr\.?|floor|/f|f))"
    r"(?:\s*(?:,|near|beside|tabi ng|malapit sa|at|sa|wing|bldg|building|main mall|annex|north wing|south wing|east wing|west wing|food court|cinema|parking|dept store)[^\n.;|]{0,70})?"
    r")",
    re.I,
)

LANDMARK_DETAIL_RE = re.compile(
    r"\b((?:near|beside|tabi ng|malapit sa|katabi ng|tapat ng|sa loob ng|inside)\s+[^\n.,;|]{3,60})",
    re.I,
)


@dataclass
class NormalizedRecord:
    venue: dict[str, Any]
    restroom: dict[str, Any]
    source_post: dict[str, Any]
    diagnostics: dict[str, Any]


@dataclass
class SkippedPost:
    post_hash: str
    source_url: str | None
    post_date: str | None
    reason: str
    raw_text: str


def normalize_abbreviations(text: str) -> str:
    """Normalize common Philippine floor/restroom abbreviations cleanly."""
    out = text
    replacements = [
        (r"\bupper\s+ground(?:\s+(?:flr\.?|floor))?\b", "UGF"),
        (r"\bug/f\b", "UGF"),
        (r"\blower\s+ground(?:\s+(?:flr\.?|floor))?\b", "LGF"),
        (r"\blg/f\b", "LGF"),
        (r"\bground\s*(?:flr\.?|floor)\b", "GF"),
        (r"\bg/f\b", "GF"),
        (r"\b(\d+)\s*(?:st|nd|rd|th)\s*(?:flr\.?|floor)\b", r"\1F"),
        (r"\b(\d+)/f\b", r"\1F"),
        (r"\b(\d+)f\b", r"\1F"),
        (r"\bbasement\s*(\d+)\b", r"B\1"),
        (r"(?<!\w)(?:comfort\s+room|restroom|c\.r\.)(?!\w)", "CR"),
        (r"\bcr\b", "CR"),
        (r"(?<!\w)p\.w\.d\.?(?!\w)", "PWD"),
        (r"\bpwd\b", "PWD"),
    ]
    for pattern, repl in replacements:
        out = re.sub(pattern, repl, out, flags=re.I)
    out = re.sub(r"\s+", " ", out).strip(" ,-|:/")
    return out


def slugify(text: str) -> str:
    normalized = unicodedata.normalize("NFKD", text).encode("ascii", "ignore").decode("ascii")
    normalized = normalized.lower()
    normalized = re.sub(r"[^a-z0-9]+", "-", normalized)
    return normalized.strip("-")


def build_canonical_key(venue_name: str, branch: str | None, city: str | None) -> str:
    parts = [venue_name]
    if branch and slugify(branch) not in slugify(venue_name):
        parts.append(branch)
    if city and slugify(city) not in slugify(" ".join(parts)):
        parts.append(city)
    return slugify(" ".join(parts))


def check_noise(text: str) -> str | None:
    """Return a skip reason if the post is noise (meme, poll, merch, giveaway, announcement)."""
    stripped = text.strip()
    if len(stripped) < 10:
        return "too_short"

    has_restroom_signal = bool(RESTROOM_REPORT_SIGNAL_RE.search(stripped))
    has_bidet_status = extract_bidet_status(stripped)[0] != "UNKNOWN"

    for pattern, label in NOISE_PATTERNS:
        if pattern.search(stripped):
            # Keep if it clearly contains a structured location + bidet report despite casual phrasing
            has_structured_loc = bool(
                re.search(r"^(?:venue|location|place|branch)\s*:", stripped, re.I | re.M)
                or FLOOR_DETAIL_RE.search(stripped)
            )
            if not (has_structured_loc and has_bidet_status):
                return f"noise:{label}"

    if not has_restroom_signal and not has_bidet_status:
        return "no_restroom_or_bidet_signal"

    return None


def extract_bidet_status(text: str) -> tuple[str, bool]:
    """Extract bidet_status and whether conflicting signals were found."""
    low = text.lower()

    has_broken = bool(
        re.search(
            r"\b("
            r"sira(?:\s+ang\s+bidet|\s+bidet|\s+na|\s+yung\s+bidet)?|"
            r"walang\s+tubig|no\s+water|tumutulo|leaking|putol|"
            r"under\s+maintenance|out\s+of\s+order|not\s+working|"
            r"hindi\s+gumagana|di\s+gumagana|broken(?:\s+bidet)?|busted"
            r")\b",
            low,
        )
    )
    has_tabo = bool(
        re.search(r"\b(tabo\s+lang|timba\s+at\s+tabo|may\s+tabo|tabo\s+only|pail\s+and\s+dipper|de-?tabo)\b", low)
    )
    has_partial = bool(
        re.search(
            r"\b("
            r"selected\s+cubicles?(?:\s+only)?|selected\s+stalls?(?:\s+only)?|"
            r"sa\s+pwd\s+lang|pwd\s+(?:cubicle\s+)?lang|sa\s+dulo\s+lang\s+meron|"
            r"some\s+cubicles?|ilan\s+lang|sa\s+isang\s+cubicle\s+lang|"
            r"not\s+all\s+cubicles|hindi\s+lahat|pay\s+lounge\s+only|"
            r"(?:male|female|men'?s|women'?s)\s+lang\s+(?:ang\s+)?(?:may|meron)"
            r")\b",
            low,
        )
    )
    has_no = bool(
        re.search(
            r"\b("
            r"walang\s+(?:bidet|hose)|wala\s+(?:pong\s+|silang\s+)?bidet|"
            r"no\s+bidet|tissue\s+lang|"
            r"bidet\s*[:\-–]\s*(?:wala|no|none|❌|✗)"
            r")\b",
            low,
        )
    ) or bool(re.search(r"^\s*wala\s*[!.:(]*\s*$", low, re.M))

    # Guard against uncertain/questioning Taglish phrases ("hindi sure kung meron", "may bidet ba?", "not sure if...")
    uncertain_positive = bool(
        re.search(
            r"\b(?:hindi\s+sure|di\s+sure|not\s+sure|unsure|ewan\s+kung|kung\s+meron|kung\s+may|"
            r"may\s+bidet\s+ba|meron\s+bang?\s+bidet|meron\s+ba\??)\b",
            low,
        )
    )

    # Positive bidet matches, avoiding negated forms like "hindi confirmed" or "walang working bidet"
    has_yes = (not uncertain_positive) and bool(
        re.search(
            r"(?<!hindi\s)(?<!di\s)(?<!walang\s)(?<!no\s)\b("
            r"may\s+(?:working\s+)?bidet|merong?\s+bidet|working\s+bidet|"
            r"with\s+bidet|confirmed(?:\s+may\s+bidet|\s+bidet)?|"
            r"bidet\s*[:\-–]\s*(?:yes|meron|may|working|confirmed|✅|✔)|"
            r"meron\b(?!\s+(?:lang\s+)?(?:tabo|tissue|sabon|bayad|fee|line|pila))|"
            r"complete\b(?=\s+(?:amenities|cr|with\s+bidet|set|bidet))"
            r")",
            low,
        )
    )

    # Precedence & conflict detection
    if has_partial:
        return "PARTIAL", bool(has_broken)
    if has_tabo:
        return "TABO_ONLY", bool(has_yes)
    if has_broken:
        # "May bidet pero sira" is a very common Taglish report -> BROKEN (not ambiguous unless also "working")
        conflict = bool(re.search(r"\bworking\s+bidet\b", low))
        return "BROKEN", conflict
    if has_no and has_yes:
        return "UNKNOWN", True
    if has_no:
        return "NO", False
    if has_yes:
        return "YES", False
    return "UNKNOWN", False


def extract_water_pressure(text: str) -> str:
    low = text.lower()
    if re.search(r"\b(malakas|super\s+lakas|lakas\s+ng\s+buga|power\s*wash|high\s+pressure|solid\s+buga|strong(?:\s+water)?\s+pressure|malakas\s+ang\s+(?:tubig|buga|pressure))\b", low):
        return "STRONG"
    if re.search(r"\b(mahina|patak-?patak|low\s+pressure|weak(?:\s+water)?\s+pressure|mahina\s+ang\s+(?:tubig|buga|pressure)|trickle)\b", low):
        return "WEAK"
    if re.search(r"\b(sakto\s+lang|okay\s+naman|ok\s+naman|moderate(?:\s+pressure)?|normal\s+(?:pressure|buga|lang))\b", low):
        return "MODERATE"
    return "UNKNOWN"


def extract_bool_amenity(text: str, positive_re: str, negative_re: str) -> bool | None:
    low = text.lower()
    neg = bool(re.search(negative_re, low))
    pos = bool(re.search(positive_re, low))
    if neg and not pos:
        return False
    if pos and not neg:
        return True
    if neg and pos:
        return None
    return None


def extract_fee(text: str) -> tuple[bool | None, float | None]:
    low = text.lower()
    # Explicit fee amount e.g. ₱10, P10, PHP 20, 10 pesos, 15php
    fee_match = re.search(
        r"(?:(?:₱|php|p\.?)\s*(\d{1,4}(?:\.\d{1,2})?)|(\d{1,4}(?:\.\d{1,2})?)\s*(?:pesos?|php|petot))",
        low,
    )
    if fee_match:
        raw_num = fee_match.group(1) or fee_match.group(2)
        val = round(float(raw_num), 2)
        if val == 0:
            return False, 0.0
        return True, val

    if re.search(r"\b(may\s+bayad|paid\s+cr|paid\s+lounge|pay\s+lounge|pay\s+cr|with\s+fee|entrance\s+fee)\b", low):
        return True, None
    if re.search(r"\b(free\s+(?:cr|use|entry|lang)|libre(?:\s+lang)?|no\s+fee|walang\s+bayad)\b", low):
        return False, None
    return None, None


def extract_gender_access(text: str) -> str:
    low = text.lower()
    has_pwd = bool(re.search(r"\b(pwd(?:\s+cr|\s+restroom|\s+cubicle|\s+only)?|accessible\s+cr)\b", low))
    has_all = bool(re.search(r"\b(all-?\s*gender|unisex|gender-?\s*neutral)\b", low))
    has_male = bool(re.search(r"\b(male(?:'s)?|men'?s|panlalaki|boys'?\s+cr|gentlemen'?s)\b", low))
    has_female = bool(re.search(r"\b(female(?:'s)?|women'?s|pambabae|ladies'?\s+cr|girls'?\s+cr)\b", low))

    if has_all:
        return "ALL_GENDER"
    if has_pwd and not (has_male or has_female):
        return "PWD"
    if has_male and not has_female:
        return "MALE"
    if has_female and not has_male:
        return "FEMALE"
    return "UNKNOWN"


def extract_cleanliness_note(text: str) -> str | None:
    matches = re.findall(
        r"\b(super\s+linis|malinis(?:\s+naman)?|mabango|amoy\s+malinis|madumi|marumi|mapanghi|mabaho|basa\s+ang\s+sahig|wet\s+floor|clean|spotless|dirty|smelly)\b",
        text,
        re.I,
    )
    if not matches:
        return None
    deduped = list(dict.fromkeys(m.strip().lower() for m in matches))
    return ", ".join(deduped[:4])


def infer_category(venue_name: str, full_text: str) -> str:
    for pattern, category in CATEGORY_PATTERNS:
        if pattern.search(venue_name):
            return category
    for pattern, category in CATEGORY_PATTERNS:
        if pattern.search(full_text):
            return category
    return "OTHER"


def extract_city_and_region(text: str) -> tuple[str | None, str | None]:
    city: str | None = None
    region: str | None = None

    city_label = re.search(r"^\s*city\s*:\s*([^\n]+)$", text, re.I | re.M)
    if city_label:
        city = city_label.group(1).strip()

    prov_label = re.search(r"^\s*(?:province|region|province_or_region)\s*:\s*([^\n]+)$", text, re.I | re.M)
    if prov_label:
        region = prov_label.group(1).strip()

    if not city:
        for pat, canonical in PH_CITY_ALIASES:
            if pat.search(text):
                city = canonical
                break

    if not region:
        for pat, canonical in PH_PROVINCE_REGION_ALIASES:
            if pat.search(text):
                region = canonical
                break

    return city, region


def _clean_venue_fragment(fragment: str) -> str:
    cleaned = re.sub(r"^[📍🚻🚽💧✅❌•\-\s]+", "", fragment).strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    return cleaned.strip(" ,-|:/()")


def extract_location_fields(text: str) -> dict[str, str | None]:
    """Extract venue_name, branch, city, province_or_region, and location_detail without fabricating."""
    city, province_or_region = extract_city_and_region(text)

    # Check explicit labeled lines first
    venue_label = re.search(r"^\s*(?:venue|place|establishment|mall|location)\s*:\s*([^\n]+)$", text, re.I | re.M)
    branch_label = re.search(r"^\s*(?:branch|wing|building)\s*:\s*([^\n]+)$", text, re.I | re.M)
    detail_label = re.search(r"^\s*(?:location_detail|floor|cr|restroom|area|specific\s+location)\s*:\s*([^\n]+)$", text, re.I | re.M)

    venue_name: str | None = None
    branch: str | None = None
    location_detail: str | None = None

    if venue_label:
        venue_name = _clean_venue_fragment(venue_label.group(1))
    if branch_label:
        branch = _clean_venue_fragment(branch_label.group(1))
    if detail_label:
        location_detail = normalize_abbreviations(detail_label.group(1))

    # Parse unstructured header / first line if venue_name not explicitly labeled
    lines = [ln.strip() for ln in text.splitlines() if ln.strip()]
    first_line = lines[0] if lines else ""

    if not venue_name and first_line:
        # Remove leading "May bidet ba sa ..." / "Update sa ..." boilerplate if present
        candidate_line = re.sub(
            r"^(?:update\s+(?:sa|at|in)\s+|report\s*[:\-]\s*|may\s+bidet\s+(?:ba\s+)?(?:sa|at|in)\s+)",
            "",
            first_line,
            flags=re.I,
        ).strip()
        candidate_line = _clean_venue_fragment(candidate_line)

        # Split on pipe, em-dash, or " - " to separate venue from branch/floor/status
        segments = [s.strip() for s in re.split(r"\s*(?:\||—|–|\s-\s)\s*", candidate_line) if s.strip()]
        if segments:
            head = segments[0]
            # Extract parenthetical city or branch e.g., "Glorietta 4 (Makati)"
            paren = re.search(r"\(([^)]+)\)", head)
            if paren:
                inside = paren.group(1).strip()
                head = re.sub(r"\([^)]+\)", "", head).strip()
                if not branch and (not city or inside.lower() != city.lower()):
                    # Check if parenthetical text is a city we already captured
                    is_known_city = any(p.search(inside) for p, _ in PH_CITY_ALIASES)
                    if not is_known_city:
                        branch = inside

            # Strip trailing floor/CR detail from venue_name
            floor_in_head = FLOOR_DETAIL_RE.search(head)
            if floor_in_head and floor_in_head.start() > 2:
                if not location_detail:
                    location_detail = normalize_abbreviations(head[floor_in_head.start():])
                head = head[:floor_in_head.start()].strip(" ,-")

            # Strip comma-separated city/province suffix from venue_name
            comma_parts = [p.strip() for p in head.split(",") if p.strip()]
            if len(comma_parts) >= 2:
                venue_name = comma_parts[0]
                for extra in comma_parts[1:]:
                    is_city = any(p.search(extra) for p, _ in PH_CITY_ALIASES)
                    is_prov = any(p.search(extra) for p, _ in PH_PROVINCE_REGION_ALIASES)
                    if FLOOR_DETAIL_RE.search(extra):
                        if not location_detail:
                            location_detail = normalize_abbreviations(extra)
                    elif not is_city and not is_prov and not branch:
                        branch = extra
            else:
                venue_name = head

            # Inspect remaining dash/pipe segments for branch or floor/location detail
            for seg in segments[1:]:
                if FLOOR_DETAIL_RE.search(seg) or re.search(r"\b(cr|restroom|comfort room|near|beside|tabi|malapit|food court|cinema)\b", seg, re.I):
                    if not location_detail:
                        # Take only the location clause before sentence breaks or bidet status statements
                        loc_clause = re.split(
                            r"[.!?]|\b(?:confirmed|may\s+bidet|walang\s+bidet|no\s+bidet|sira|tabo\s+lang|selected\s+cubicles|malakas|mahina)\b",
                            seg,
                            maxsplit=1,
                            flags=re.I,
                        )[0]
                        cleaned_loc = normalize_abbreviations(loc_clause)
                        if cleaned_loc:
                            location_detail = cleaned_loc
                elif not branch and not RESTROOM_REPORT_SIGNAL_RE.search(seg) and extract_bidet_status(seg)[0] == "UNKNOWN":
                    is_city_only = any(p.fullmatch(seg.strip()) for p, _ in PH_CITY_ALIASES)
                    if not is_city_only and len(seg) <= 50:
                        branch = _clean_venue_fragment(seg)

    # Clean trailing status phrases accidentally caught inside venue_name
    if venue_name:
        venue_name = re.split(
            r"\b(?:may\s+bidet|walang\s+bidet|no\s+bidet|meron|sira|tabo\s+lang|confirmed)\b",
            venue_name,
            maxsplit=1,
            flags=re.I,
        )[0]
        venue_name = _clean_venue_fragment(venue_name)
        if len(venue_name) < 2:
            venue_name = None

    # Extract location_detail from full text if not already found
    if not location_detail:
        floor_m = FLOOR_DETAIL_RE.search(text)
        if floor_m:
            location_detail = normalize_abbreviations(floor_m.group(1))
        else:
            lm = LANDMARK_DETAIL_RE.search(text)
            if lm:
                location_detail = normalize_abbreviations(lm.group(1))

    return {
        "venue_name": venue_name,
        "branch": branch,
        "city": city,
        "province_or_region": province_or_region,
        "location_detail": location_detail,
    }


def parse_raw_post(raw_post: dict[str, Any]) -> tuple[NormalizedRecord | None, SkippedPost | None]:
    raw_text = str(raw_post.get("raw_text") or "").strip()
    post_hash = str(raw_post.get("post_hash") or "")
    source_url = raw_post.get("source_url")
    post_date = raw_post.get("post_date")
    image_alt_text = raw_post.get("image_alt_text")

    combined_text = raw_text
    if image_alt_text and isinstance(image_alt_text, str) and image_alt_text.strip():
        combined_text = f"{raw_text}\n{image_alt_text.strip()}"

    skip_reason = check_noise(combined_text)
    if skip_reason:
        return None, SkippedPost(
            post_hash=post_hash,
            source_url=source_url,
            post_date=post_date,
            reason=skip_reason,
            raw_text=raw_text,
        )

    loc = extract_location_fields(combined_text)
    venue_name = loc["venue_name"]
    if not venue_name:
        return None, SkippedPost(
            post_hash=post_hash,
            source_url=source_url,
            post_date=post_date,
            reason="missing_venue_name",
            raw_text=raw_text,
        )

    branch = loc["branch"]
    city = loc["city"]
    province_or_region = loc["province_or_region"]
    raw_location_detail = loc["location_detail"]
    used_default_detail = raw_location_detail is None
    location_detail = raw_location_detail or "Unspecified CR"

    bidet_status, has_bidet_conflict = extract_bidet_status(combined_text)
    water_pressure = extract_water_pressure(combined_text)
    has_tissue = extract_bool_amenity(
        combined_text,
        r"\b(may\s+tissue|with\s+tissue|free\s+tissue|tissue\s+available|tissue\s*[:\-]\s*(?:yes|meron))\b",
        r"\b(walang\s+tissue|no\s+tissue|out\s+of\s+tissue|tissue\s*[:\-]\s*(?:no|wala|none))\b",
    )
    has_soap = extract_bool_amenity(
        combined_text,
        r"\b(may\s+(?:sabon|soap|hand\s+soap)|with\s+(?:sabon|soap)|soap\s+available|soap\s*[:\-]\s*(?:yes|meron))\b",
        r"\b(walang\s+(?:sabon|soap|hand\s+soap)|no\s+(?:sabon|soap)|soap\s*[:\-]\s*(?:no|wala|none))\b",
    )
    has_hand_dryer = extract_bool_amenity(
        combined_text,
        r"\b(may\s+(?:hand\s+)?dryer|with\s+(?:hand\s+)?dryer|working\s+(?:hand\s+)?dryer)\b",
        r"\b(walang\s+(?:hand\s+)?dryer|no\s+(?:hand\s+)?dryer|(?:hand\s+)?dryer\s+(?:broken|sira|not\s+working))\b",
    )
    is_paid, fee_php = extract_fee(combined_text)
    gender_access = extract_gender_access(combined_text)
    cleanliness_note = extract_cleanliness_note(combined_text)
    category = infer_category(venue_name, combined_text)
    canonical_key = build_canonical_key(venue_name, branch, city)

    # Confidence & manual review flags
    review_reasons: list[str] = []
    if has_bidet_conflict:
        review_reasons.append("conflicting_bidet_signals")
    if bidet_status == "UNKNOWN":
        review_reasons.append("bidet_status_unknown")
    if used_default_detail:
        review_reasons.append("unspecified_location_detail")
    if not city:
        review_reasons.append("city_not_in_post")

    if has_bidet_conflict or bidet_status == "UNKNOWN":
        confidence = "LOW"
    elif not used_default_detail and city:
        confidence = "HIGH"
    else:
        confidence = "MEDIUM"

    needs_manual_review = (
        confidence == "LOW"
        or has_bidet_conflict
        or used_default_detail
    )

    record = NormalizedRecord(
        venue={
            "canonical_key": canonical_key,
            "name": venue_name,
            "category": category if category in VALID_CATEGORIES else "OTHER",
            "branch": branch,
            "city": city,
            "province_or_region": province_or_region,
            "address": None,  # Never fabricated unless explicitly extracted
            "latitude": None,  # Never fabricated
            "longitude": None,  # Never fabricated
        },
        restroom={
            "location_detail": location_detail,
            "gender_access": gender_access,
            "bidet_status": bidet_status,
            "water_pressure": water_pressure,
            "has_tissue": has_tissue,
            "has_soap": has_soap,
            "has_hand_dryer": has_hand_dryer,
            "is_paid": is_paid,
            "fee_php": fee_php,
            "cleanliness_note": cleanliness_note,
            "last_reported_at": post_date,
        },
        source_post={
            "post_hash": post_hash,
            "source_url": source_url,
            "post_date": post_date,
            "raw_text": raw_text,
            "extraction_confidence": confidence,
            "needs_manual_review": needs_manual_review,
        },
        diagnostics={
            "review_reasons": review_reasons,
        },
    )
    return record, None


def parse_posts_file(
    input_file: Path = DEFAULT_INPUT_FILE,
    output_file: Path = DEFAULT_OUTPUT_FILE,
    skipped_file: Path = DEFAULT_SKIPPED_FILE,
) -> dict[str, Any]:
    if not input_file.exists():
        raise FileNotFoundError(f"Raw checkpoint file not found: {input_file}")

    records: list[dict[str, Any]] = []
    skipped: list[dict[str, Any]] = []
    seen_hashes: set[str] = set()

    with input_file.open("r", encoding="utf-8-sig") as fh:
        for line in fh:
            line = line.strip()
            if not line:
                continue
            raw_post = json.loads(line)
            post_hash = raw_post.get("post_hash")
            if post_hash and post_hash in seen_hashes:
                continue
            if post_hash:
                seen_hashes.add(post_hash)

            record, skipped_post = parse_raw_post(raw_post)
            if record is not None:
                records.append(asdict(record))
            elif skipped_post is not None:
                skipped.append(asdict(skipped_post))

    output_file.parent.mkdir(parents=True, exist_ok=True)
    skipped_file.parent.mkdir(parents=True, exist_ok=True)

    summary = {
        "input_file": str(input_file),
        "total_raw_posts": len(records) + len(skipped),
        "normalized_count": len(records),
        "skipped_count": len(skipped),
        "needs_manual_review_count": sum(1 for r in records if r["source_post"]["needs_manual_review"]),
    }

    output_payload = {
        "summary": summary,
        "records": records,
    }
    output_file.write_text(json.dumps(output_payload, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    skipped_file.write_text(
        json.dumps({"skipped_count": len(skipped), "skipped_posts": skipped}, indent=2, ensure_ascii=False) + "\n",
        encoding="utf-8",
    )
    return summary


def main(argv: list[str] | None = None) -> int:
    argp = argparse.ArgumentParser(description="Stage 2: Parse & normalize May Bidet Ba? posts.")
    argp.add_argument("--input", type=Path, default=DEFAULT_INPUT_FILE)
    argp.add_argument("--output", type=Path, default=DEFAULT_OUTPUT_FILE)
    argp.add_argument("--skipped", type=Path, default=DEFAULT_SKIPPED_FILE)
    args = argp.parse_args(argv)

    summary = parse_posts_file(args.input, args.output, args.skipped)
    print(json.dumps(summary, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
