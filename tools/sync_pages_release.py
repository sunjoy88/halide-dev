#!/usr/bin/env python3
"""Sync latest Halide release metadata and changelog entries into docs/ for GitHub Pages.

Reads CHANGELOG.md and (when running in GitHub Actions with GH_TOKEN) merges
published GitHub Releases so every new release tag, manual release edit, or
workflow_dispatch release automatically updates docs/index.html and
docs/assets/releases.json prior to Pages deployment.
"""

from __future__ import annotations

import argparse
import html
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any


CHANGELOG_START = "<!-- RELEASE_CHANGELOG_START -->"
CHANGELOG_END = "<!-- RELEASE_CHANGELOG_END -->"
MAX_DISPLAY_RELEASES = 6


def strip_markdown_to_summary(markdown_body: str, max_chars: int = 460) -> str:
    """Convert bulleted release notes into a concise single-paragraph plain-text summary."""
    lines: list[str] = []
    for raw in markdown_body.splitlines():
        line = raw.strip()
        if not line or line.startswith("---"):
            continue
        if line.lower().startswith("includes arm64-v8a debug apk"):
            continue
        if re.match(r"^#{1,6}\s+", line):
            continue
        line = re.sub(r"^[-*+]\s+", "", line)
        # Convert markdown links [text](url) -> text
        line = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", line)
        # Remove bold/italic markers while preserving inner text
        line = re.sub(r"\*\*([^*]+)\*\*", r"\1", line)
        line = re.sub(r"__([^_]+)__", r"\1", line)
        line = re.sub(r"(?<!\w)\*([^*]+)\*(?!\w)", r"\1", line)
        # Remove backticks for clean summary text
        line = line.replace("`", "")
        line = re.sub(r"\s+", " ", line).strip()
        if line:
            lines.append(line)

    if not lines:
        return "Android Camera2 RAW16 and 35mm film studio release."

    joined = " ".join(
        part if part.endswith((".", "!", "?")) else f"{part}."
        for part in lines
    )
    if len(joined) <= max_chars:
        return joined

    # Truncate cleanly at a sentence or word boundary.
    clipped = joined[:max_chars]
    last_period = clipped.rfind(". ")
    if last_period >= int(max_chars * 0.55):
        return clipped[: last_period + 1]
    return clipped.rsplit(" ", 1)[0].rstrip(",;:") + "…"


def parse_changelog(changelog_path: Path) -> list[dict[str, str]]:
    """Parse CHANGELOG.md `## vX.Y.Z — Title` sections into structured entries."""
    if not changelog_path.is_file():
        return []
    text = changelog_path.read_text(encoding="utf-8")
    pattern = re.compile(
        r"^##\s+(v[^\s—–-]+)(?:\s*[—–-]\s*([^\n]+))?$\n(.*?)(?=\n##\s+v|\Z)",
        flags=re.MULTILINE | re.DOTALL,
    )
    entries: list[dict[str, str]] = []
    for m in pattern.finditer(text):
        tag = m.group(1).strip()
        title = (m.group(2) or f"Halide {tag}").strip()
        body = (m.group(3) or "").strip()
        entries.append(
            {
                "tag": tag,
                "title": title,
                "summary": strip_markdown_to_summary(body),
                "source": "changelog",
            }
        )
    return entries


def fetch_github_releases(repo: str, token: str | None) -> list[dict[str, str]]:
    """Fetch published GitHub Releases via REST API (best-effort)."""
    if not repo:
        return []
    url = f"https://api.github.com/repos/{repo}/releases?per_page=10"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "halide-pages-sync",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"

    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        print(f"Warning: could not fetch GitHub releases for {repo}: {exc}", file=sys.stderr)
        return []

    if not isinstance(payload, list):
        return []

    releases: list[dict[str, str]] = []
    for item in payload:
        if not isinstance(item, dict) or item.get("draft"):
            continue
        tag = str(item.get("tag_name") or "").strip()
        if not tag:
            continue
        raw_name = str(item.get("name") or "").strip()
        # Strip redundant "Halide vX.Y.Z" / "vX.Y.Z — " prefixes from GitHub release titles
        title = re.sub(
            rf"^(?:Halide\s+)?{re.escape(tag)}\s*(?:[—–:-]\s*)?",
            "",
            raw_name,
            flags=re.IGNORECASE,
        ).strip()
        body = str(item.get("body") or "").strip()
        releases.append(
            {
                "tag": tag,
                "title": title,
                "summary": strip_markdown_to_summary(body) if body else "",
                "publishedAt": str(item.get("published_at") or ""),
                "url": str(item.get("html_url") or f"https://github.com/{repo}/releases/tag/{tag}"),
                "source": "github",
            }
        )
    return releases


def merge_releases(
    changelog_entries: list[dict[str, str]],
    gh_entries: list[dict[str, str]],
    repo: str,
    explicit_tag: str | None = None,
    explicit_notes_path: Path | None = None,
) -> list[dict[str, str]]:
    """Merge GitHub Releases and CHANGELOG.md into a single deduplicated ordered list."""
    changelog_by_tag = {e["tag"]: e for e in changelog_entries}
    merged: list[dict[str, str]] = []
    seen: set[str] = set()

    def build_entry(
        tag: str,
        gh: dict[str, str] | None = None,
        cl: dict[str, str] | None = None,
        notes_override: str | None = None,
    ) -> dict[str, str]:
        # Prefer rich CHANGELOG title when GitHub release title was just "Halide vX.Y.Z".
        title = ""
        if gh and gh.get("title"):
            title = gh["title"]
        elif cl and cl.get("title"):
            title = cl["title"]
        else:
            title = f"Halide {tag} Release"

        summary = ""
        if notes_override:
            summary = strip_markdown_to_summary(notes_override)
        elif cl and cl.get("summary"):
            summary = cl["summary"]
        elif gh and gh.get("summary"):
            summary = gh["summary"]
        else:
            summary = f"Halide Android RAW camera & 35mm film studio ({tag})."

        return {
            "tag": tag,
            "title": title,
            "summary": summary,
            "publishedAt": (gh or {}).get("publishedAt", ""),
            "url": (gh or {}).get("url") or f"https://github.com/{repo}/releases/tag/{tag}",
        }

    # If the workflow just published a specific tag, ensure it appears first even if API lags.
    if explicit_tag:
        explicit_notes = None
        explicit_cl = changelog_by_tag.get(explicit_tag)
        if explicit_notes_path and explicit_notes_path.is_file():
            explicit_notes = explicit_notes_path.read_text(encoding="utf-8")
            heading_match = re.search(
                rf"^##\s+{re.escape(explicit_tag)}\s*[—–-]\s*([^\n]+)$",
                explicit_notes,
                flags=re.MULTILINE,
            )
            if heading_match and explicit_cl is None:
                explicit_cl = {"tag": explicit_tag, "title": heading_match.group(1).strip(), "summary": ""}
        gh_match = next((g for g in gh_entries if g["tag"] == explicit_tag), None)
        merged.append(build_entry(explicit_tag, gh=gh_match, cl=explicit_cl, notes_override=explicit_notes))
        seen.add(explicit_tag)

    for gh in gh_entries:
        tag = gh["tag"]
        if tag in seen:
            continue
        merged.append(build_entry(tag, gh=gh, cl=changelog_by_tag.get(tag)))
        seen.add(tag)

    for cl in changelog_entries:
        tag = cl["tag"]
        if tag in seen:
            continue
        merged.append(build_entry(tag, gh=None, cl=cl))
        seen.add(tag)

    return merged


def render_changelog_html(releases: list[dict[str, str]]) -> str:
    """Render the <ul class=\"changelog\"> items for docs/index.html."""
    items: list[str] = []
    for idx, rel in enumerate(releases[:MAX_DISPLAY_RELEASES]):
        tag_esc = html.escape(rel["tag"])
        title_esc = html.escape(rel["title"])
        summary_esc = html.escape(rel["summary"])
        ver_label = f"{tag_esc} &middot; Latest" if idx == 0 else tag_esc
        items.append(
            "        <li>\n"
            "          <div class=\"changelog__head\">\n"
            f"            <span class=\"changelog__title\">{title_esc}</span>\n"
            f"            <span class=\"changelog__ver\">{ver_label}</span>\n"
            "          </div>\n"
            f"          <p>{summary_esc}</p>\n"
            "        </li>"
        )
    return (
        f"{CHANGELOG_START}\n"
        "      <ul class=\"changelog\" aria-label=\"Recent Halide releases\" data-release-list>\n"
        + "\n".join(items)
        + "\n      </ul>\n"
        f"      {CHANGELOG_END}"
    )


def update_index_html(index_path: Path, releases: list[dict[str, str]], repo: str) -> None:
    """Patch release version labels and changelog entries in docs/index.html."""
    if not releases:
        return
    latest = releases[0]
    oldest = releases[-1]
    latest_tag = html.escape(latest["tag"])
    oldest_tag = html.escape(oldest["tag"])

    content = index_path.read_text(encoding="utf-8")

    # 1. Hero kicker tag
    content = re.sub(
        r"<strong data-release-tag>[^<]*</strong>",
        f"<strong data-release-tag>{latest_tag}</strong>",
        content,
    )
    # 2. Primary download buttons
    content = re.sub(
        r"(<a\b[^>]*\bdata-release-cta\b[^>]*>)[^<]*(</a>)",
        rf"\1Download {latest_tag} APK\2",
        content,
    )
    # 3. Releases spec metadata
    content = re.sub(
        r"<small data-release-apk-meta>[^<]*</small>",
        f"<small data-release-apk-meta>{latest_tag} prebuilt Android 13+ package</small>",
        content,
    )
    content = re.sub(
        r"<small data-release-history-meta>[^<]*</small>",
        f"<small data-release-history-meta>{latest_tag} through {oldest_tag} engineering notes</small>",
        content,
    )
    # 4. Footer CTA heading
    content = re.sub(
        r"<h2 data-release-footer-heading>[^<]*</h2>",
        f"<h2 data-release-footer-heading>Download Halide {latest_tag}</h2>",
        content,
    )
    # 5. Changelog list block
    block_pattern = re.compile(
        rf"{re.escape(CHANGELOG_START)}.*?{re.escape(CHANGELOG_END)}",
        flags=re.DOTALL,
    )
    if block_pattern.search(content):
        content = block_pattern.sub(render_changelog_html(releases), content, count=1)

    index_path.write_text(content, encoding="utf-8")


def write_releases_json(json_path: Path, releases: list[dict[str, str]], repo: str) -> None:
    """Write docs/assets/releases.json for static inspection and tooling."""
    latest_tag = releases[0]["tag"] if releases else "v0.1.8"
    data: dict[str, Any] = {
        "repository": repo,
        "latestTag": latest_tag,
        "downloadUrl": f"https://github.com/{repo}/releases/latest/download/Halide-latest.apk",
        "releaseUrl": f"https://github.com/{repo}/releases/tag/{latest_tag}",
        "releases": releases[:MAX_DISPLAY_RELEASES],
    }
    json_path.parent.mkdir(parents=True, exist_ok=True)
    json_path.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description="Sync release updates into docs/ for GitHub Pages.")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "sunjoy88/halide"))
    parser.add_argument("--tag", default=os.environ.get("RELEASE_TAG", "").strip() or None)
    parser.add_argument("--notes-file", default=None, help="Optional release-notes.md generated by release job")
    parser.add_argument("--changelog", default="CHANGELOG.md")
    parser.add_argument("--index", default="docs/index.html")
    parser.add_argument("--out-json", default="docs/assets/releases.json")
    parser.add_argument("--offline", action="store_true", help="Skip GitHub API call and read CHANGELOG.md only")
    args = parser.parse_args()

    changelog_entries = parse_changelog(Path(args.changelog))
    gh_entries: list[dict[str, str]] = []
    if not args.offline:
        token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
        if token or os.environ.get("GITHUB_ACTIONS") == "true":
            gh_entries = fetch_github_releases(args.repo, token)

    notes_path = Path(args.notes_file) if args.notes_file else None
    releases = merge_releases(
        changelog_entries=changelog_entries,
        gh_entries=gh_entries,
        repo=args.repo,
        explicit_tag=args.tag,
        explicit_notes_path=notes_path,
    )
    if not releases:
        print("No release entries found; leaving docs untouched.")
        return 0

    update_index_html(Path(args.index), releases, args.repo)
    write_releases_json(Path(args.out_json), releases, args.repo)
    print(f"Synced GitHub Pages release info: latest={releases[0]['tag']} ({len(releases)} total entries)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
