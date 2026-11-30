#!/usr/bin/env python3
"""Fetch and parse the full 24-hour Cairo Holy Quran Radio schedule from misrquran.gov.eg."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
import urllib.request
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

SOURCE_URL = "https://misrquran.gov.eg/"
API_URL = "https://api.misrquran.gov.eg/api/RadioProgrammeSchedule/GetByDay"
CAIRO_TZ = ZoneInfo("Africa/Cairo")

ARABIC_TO_ASCII = str.maketrans("٠١٢٣٤٥٦٧٨٩", "0123456789")
DURATION_RE = re.compile(r"^(\d+)\s*ق$")
TIME_RE = re.compile(r"^(\d{1,2}):(\d{2})\s*([صم])$")
API_TIME_RE = re.compile(r"^(\d{1,2}):(\d{2})\s*(AM|PM)$", re.IGNORECASE)
IGNORED_LINES = {
    "فقرات اليوم",
    "جدول الترددات",
    "يعرض الآن",
    "كل الحلقات",
}


def to_ascii_digits(text: str) -> str:
    """Convert Arabic-Indic digits to standard ASCII digits."""
    return text.translate(ARABIC_TO_ASCII)


def to_24h_minutes(hour: int, minute: int, is_pm: bool) -> int:
    """Convert 12-hour clock time to minutes since midnight."""
    if is_pm:
        hour_24 = 12 if hour == 12 else hour + 12
    else:
        hour_24 = 0 if hour == 12 else hour
    return hour_24 * 60 + minute


def to_24h(hour: int, minute: int, meridiem: str) -> str:
    """Convert 12-hour Arabic time (ص/م) to 24-hour HH:MM string."""
    total_min = to_24h_minutes(hour, minute, is_pm=(meridiem != "ص"))
    return f"{total_min // 60:02d}:{total_min % 60:02d}"


def parse_api_time_minutes(value: str) -> int | None:
    """Parse API time string like '03:05 PM' or '12:00 AM' to minutes since midnight."""
    match = API_TIME_RE.match(value.strip())
    if not match:
        return None
    hour = int(match.group(1))
    minute = int(match.group(2))
    if not (1 <= hour <= 12 and 0 <= minute <= 59):
        return None
    return to_24h_minutes(hour, minute, is_pm=(match.group(3).upper() == "PM"))


def make_program_id(title: str) -> str:
    """Create a stable short ID from the normalized Arabic program title."""
    normalized = " ".join(title.split())
    digest = hashlib.sha1(normalized.encode("utf-8")).hexdigest()[:10]
    return f"prog_{digest}"


def parse_api_schedule(payload: dict[str, object]) -> tuple[str | None, list[dict[str, object]]]:
    """Parse JSON returned by GetByDay into chronologically sorted 24-hour program records."""
    data = payload.get("data")
    if not isinstance(data, list):
        raise ValueError("API response missing 'data' list.")

    api_date: str | None = None
    rows: list[tuple[int, dict[str, object]]] = []
    seen_keys: set[tuple[str, int]] = set()

    for item in data:
        if not isinstance(item, dict):
            continue
        if api_date is None:
            raw_day = str(item.get("day", "")).strip()
            if len(raw_day) >= 10 and raw_day[4:5] == "-" and raw_day[7:8] == "-":
                api_date = raw_day[:10]

        title = " ".join(str(item.get("title", "")).split())
        if not title or title in IGNORED_LINES:
            continue

        start_min = parse_api_time_minutes(str(item.get("fromTime", "")))
        end_min = parse_api_time_minutes(str(item.get("toTime", "")))
        if start_min is None or end_min is None:
            continue

        duration_minutes = (end_min - start_min) % 1440
        if duration_minutes <= 0:
            duration_minutes = 1

        prog_id = make_program_id(title)
        dedup_key = (prog_id, start_min)
        if dedup_key in seen_keys:
            continue
        seen_keys.add(dedup_key)

        rows.append(
            (
                start_min,
                {
                    "id": prog_id,
                    "title": title,
                    "start": f"{start_min // 60:02d}:{start_min % 60:02d}",
                    "durationMinutes": duration_minutes,
                },
            )
        )

    rows.sort(key=lambda pair: pair[0])
    return api_date, [program for _, program in rows]


def fetch_api_payload(url: str = API_URL, timeout_s: int = 30) -> dict[str, object]:
    """Fetch the full 24-hour schedule JSON directly from misrquran.gov.eg API."""
    req = urllib.request.Request(
        url,
        data=b"{}",
        method="POST",
        headers={
            "Content-Type": "application/json",
            "Accept": "application/json",
            "Origin": "https://misrquran.gov.eg",
            "Referer": "https://misrquran.gov.eg/",
            "User-Agent": "Mozilla/5.0 (compatible; RadioRecorder/1.0)",
        },
    )
    with urllib.request.urlopen(req, timeout=timeout_s) as resp:
        if resp.status != 200:
            raise RuntimeError(f"Unexpected HTTP status {resp.status} from {url}")
        payload = json.loads(resp.read().decode("utf-8"))
    if not isinstance(payload, dict) or not payload.get("isSuccess"):
        raise ValueError("API response did not report isSuccess=true.")
    return payload


def parse_schedule_text(page_text: str) -> list[dict[str, object]]:
    """Parse the 'فقرات اليوم' section from rendered page text into program records."""
    start_idx = page_text.find("فقرات اليوم")
    if start_idx == -1:
        raise ValueError("Could not find 'فقرات اليوم' section in page text.")

    section = page_text[start_idx:]
    end_markers = ["روائع إذاعية", "مواقيت الصلاة"]
    end_positions = [section.find(marker) for marker in end_markers if section.find(marker) != -1]
    if end_positions:
        section = section[: min(end_positions)]

    lines = [line.strip() for line in section.splitlines() if line.strip()]
    programs: list[dict[str, object]] = []
    i = 0

    while i < len(lines):
        line_ascii = to_ascii_digits(lines[i])
        dur_match = DURATION_RE.match(line_ascii)
        if not dur_match:
            i += 1
            continue

        if i + 2 >= len(lines):
            break

        time_ascii = to_ascii_digits(lines[i + 1])
        time_match = TIME_RE.match(time_ascii)
        if not time_match:
            i += 1
            continue

        title = " ".join(lines[i + 2].split())
        if not title or title in IGNORED_LINES:
            i += 3
            continue

        duration_minutes = int(dur_match.group(1))
        hour = int(time_match.group(1))
        minute = int(time_match.group(2))
        meridiem = time_match.group(3)

        programs.append(
            {
                "id": make_program_id(title),
                "title": title,
                "start": to_24h(hour, minute, meridiem),
                "durationMinutes": duration_minutes,
            }
        )
        i += 3

    return programs


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Fetch and parse the daily Cairo Holy Quran Radio schedule."
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("schedule.json"),
        help="Path to write the output JSON file (default: schedule.json).",
    )
    parser.add_argument(
        "--from-json",
        type=Path,
        default=None,
        help="Optional local GetByDay API JSON file to parse instead of making an HTTP request.",
    )
    parser.add_argument(
        "--from-text",
        type=Path,
        default=None,
        help="Optional local rendered page text file to parse (legacy DOM format).",
    )
    args = parser.parse_args()

    api_date: str | None = None
    if args.from_text is not None:
        programs = parse_schedule_text(args.from_text.read_text(encoding="utf-8"))
    elif args.from_json is not None:
        raw_json = json.loads(args.from_json.read_text(encoding="utf-8"))
        api_date, programs = parse_api_schedule(raw_json)
    else:
        api_payload = fetch_api_payload(API_URL)
        api_date, programs = parse_api_schedule(api_payload)

    if not programs:
        print("Error: parsed 0 programs; refusing to overwrite output.", file=sys.stderr)
        return 1

    now_cairo = datetime.now(CAIRO_TZ)
    payload = {
        "date": api_date or now_cairo.strftime("%Y-%m-%d"),
        "updatedAt": now_cairo.isoformat(timespec="seconds"),
        "timezone": "Africa/Cairo",
        "source": SOURCE_URL,
        "programs": programs,
    }

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"Wrote {len(programs)} programs to {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
