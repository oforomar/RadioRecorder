#!/usr/bin/env python3
"""Fetch and parse the daily Cairo Holy Quran Radio schedule from misrquran.gov.eg."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import sys
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

SOURCE_URL = "https://misrquran.gov.eg/"
CAIRO_TZ = ZoneInfo("Africa/Cairo")

ARABIC_TO_ASCII = str.maketrans("٠١٢٣٤٥٦٧٨٩", "0123456789")
DURATION_RE = re.compile(r"^(\d+)\s*ق$")
TIME_RE = re.compile(r"^(\d{1,2}):(\d{2})\s*([صم])$")
IGNORED_LINES = {
    "فقرات اليوم",
    "جدول الترددات",
    "يعرض الآن",
    "كل الحلقات",
}


def to_ascii_digits(text: str) -> str:
    """Convert Arabic-Indic digits to standard ASCII digits."""
    return text.translate(ARABIC_TO_ASCII)


def to_24h(hour: int, minute: int, meridiem: str) -> str:
    """Convert 12-hour Arabic time (ص/م) to 24-hour HH:MM string."""
    if meridiem == "ص":
        hour_24 = 0 if hour == 12 else hour
    else:
        hour_24 = 12 if hour == 12 else hour + 12
    return f"{hour_24:02d}:{minute:02d}"


def make_program_id(title: str) -> str:
    """Create a stable short ID from the normalized Arabic program title."""
    normalized = " ".join(title.split())
    digest = hashlib.sha1(normalized.encode("utf-8")).hexdigest()[:10]
    return f"prog_{digest}"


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

        title = lines[i + 2]
        if title in IGNORED_LINES:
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


def fetch_rendered_text(url: str, timeout_ms: int = 30000) -> str:
    """Render the page with Playwright Chromium and return visible body text."""
    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True)
        try:
            page = browser.new_page(locale="ar-EG", timezone_id="Africa/Cairo")
            page.goto(url, wait_until="networkidle", timeout=timeout_ms)
            page.wait_for_selector("text=فقرات اليوم", timeout=timeout_ms)
            return page.inner_text("body")
        finally:
            browser.close()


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
        "--from-text",
        type=Path,
        default=None,
        help="Optional local text file to parse instead of launching a browser (for testing).",
    )
    args = parser.parse_args()

    if args.from_text is not None:
        page_text = args.from_text.read_text(encoding="utf-8")
    else:
        page_text = fetch_rendered_text(SOURCE_URL)

    programs = parse_schedule_text(page_text)
    if not programs:
        print("Error: parsed 0 programs; refusing to overwrite output.", file=sys.stderr)
        return 1

    now_cairo = datetime.now(CAIRO_TZ)
    payload = {
        "date": now_cairo.strftime("%Y-%m-%d"),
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
