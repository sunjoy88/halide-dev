#!/usr/bin/env python3
"""Sync latest Halide release metadata and changelog entries into docs/ for GitHub Pages.

Reads CHANGELOG.md and (when running in GitHub Actions with GH_TOKEN) merges
published GitHub Releases so every new release tag, manual release edit, or
workflow_dispatch release automatically updates docs/index.html,
docs/changelog.html, and docs/assets/releases.json prior to Pages deployment.

When a release has no explicit CHANGELOG.md section and its GitHub Release body
is empty or generic boilerplate, commits since the previous tag are inspected
(via local git history or GitHub Compare API) and grouped into Features Added,
Issues Fixed, and Improvements & Changes.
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

# Allow importing sibling module whether executed as `python3 tools/sync_pages_release.py`
# or imported directly by unit tests.
TOOLS_DIR = Path(__file__).resolve().parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

from generate_release_notes import (  # noqa: E402
    generate_notes_for_tag,
    is_generic_release_notes,
)


CHANGELOG_START = "<!-- RELEASE_CHANGELOG_START -->"
CHANGELOG_END = "<!-- RELEASE_CHANGELOG_END -->"
FULL_CHANGELOG_START = "<!-- FULL_CHANGELOG_START -->"
FULL_CHANGELOG_END = "<!-- FULL_CHANGELOG_END -->"
CHANGELOG_INDEX_START = "<!-- CHANGELOG_INDEX_START -->"
CHANGELOG_INDEX_END = "<!-- CHANGELOG_INDEX_END -->"
MAX_DISPLAY_RELEASES = 6


def normalize_tag(tag: str) -> str:
    """Normalize a release version string so it always begins with a single lowercase 'v'."""
    cleaned = tag.strip()
    if not cleaned:
        return ""
    return cleaned if cleaned.startswith("v") else f"v{cleaned}"


def versioned_apk_url(repo: str, tag: str) -> str:
    """Return the canonical GitHub Release download URL for Halide-vx.x.x.apk."""
    norm = normalize_tag(tag)
    return f"https://github.com/{repo}/releases/download/{norm}/Halide-{norm}.apk"


def rewrite_download_hrefs(html_text: str, apk_url: str) -> str:
    """Rewrite all release download anchor hrefs to the exact versioned Halide-vx.x.x.apk URL."""
    escaped_url = html.escape(apk_url, quote=True)

    def patch_anchor(match: re.Match[str]) -> str:
        tag_html = match.group(0)
        if re.search(r'\bdata-release-(?:cta|download)\b', tag_html):
            return re.sub(r'href="[^"]*"', f'href="{escaped_url}"', tag_html, count=1)
        return tag_html

    updated = re.sub(r"<a\b[^>]*>", patch_anchor, html_text)
    updated = re.sub(
        r'href="https://github\.com/[^"]+/releases/latest/download/Halide-latest\.apk"',
        f'href="{escaped_url}"',
        updated,
    )
    return updated


def strip_markdown_to_summary(markdown_body: str, max_chars: int = 460) -> str:
    """Convert bulleted/categorized release notes into a concise plain-text summary."""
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
        line = re.sub(r"\[([^\]]+)\]\([^)]+\)", r"\1", line)
        line = re.sub(r"\*\*([^*]+)\*\*", r"\1", line)
        line = re.sub(r"__([^_]+)__", r"\1", line)
        line = re.sub(r"(?<!\w)\*([^*]+)\*(?!\w)", r"\1", line)
        line = re.sub(r"\s*\(`[0-9a-f]{6,12}`\)\s*$", "", line)
        line = line.replace("`", "")
        line = re.sub(r"\s+", " ", line).strip()
        if line:
            lines.append(line)

    if not lines:
        return "See the full release changelog for detailed changes and fixes."

    joined = " ".join(
        part if part.endswith((".", "!", "?")) else f"{part}."
        for part in lines
    )
    if len(joined) <= max_chars:
        return joined

    clipped = joined[:max_chars]
    last_period = clipped.rfind(". ")
    if last_period >= int(max_chars * 0.55):
        return clipped[: last_period + 1]
    return clipped.rsplit(" ", 1)[0].rstrip(",;:") + "…"


def format_inline_markdown(text: str) -> str:
    """Safely convert inline markdown (**bold**, *italic*, `code`, links) into escaped HTML."""
    code_tokens: list[str] = []

    def stash_code(match: re.Match[str]) -> str:
        idx = len(code_tokens)
        code_tokens.append(f"<code>{html.escape(match.group(1))}</code>")
        return f"\x00CODE{idx}\x00"

    protected = re.sub(r"`([^`]+)`", stash_code, text)
    escaped = html.escape(protected)
    escaped = re.sub(
        r"\[([^\]]+)\]\((https?://[^)\s]+)\)",
        r'<a class="text-link" href="\2" target="_blank" rel="noopener noreferrer">\1</a>',
        escaped,
    )
    escaped = re.sub(r"\*\*([^*]+)\*\*", r"<strong>\1</strong>", escaped)
    escaped = re.sub(r"__([^_]+)__", r"<strong>\1</strong>", escaped)
    escaped = re.sub(r"(?<!\w)\*([^*]+)\*(?!\w)", r"<em>\1</em>", escaped)

    for idx, code_html in enumerate(code_tokens):
        escaped = escaped.replace(f"\x00CODE{idx}\x00", code_html)
    return escaped


def parse_markdown_sections(markdown_body: str) -> list[dict[str, Any]]:
    """Parse markdown body into grouped sections (`### Heading` + bullet/sub-bullet items).

    Returns a list of `{"heading": str, "items": [{"text": str, "subitems": list[str]}]}`.
    Flat release bodies without `###` subheadings produce a single section with `heading=""`.
    """
    sections: list[dict[str, Any]] = []
    current_heading = ""
    current_items: list[dict[str, Any]] = []

    def flush() -> None:
        nonlocal current_items
        if current_items:
            sections.append({"heading": current_heading, "items": current_items})
            current_items = []

    for raw in markdown_body.splitlines():
        stripped = raw.strip()
        if not stripped or stripped.startswith("---"):
            continue
        if stripped.lower().startswith("includes arm64-v8a debug apk"):
            continue
        # Skip top-level release title lines (`## v0.2.1 — ...`)
        if re.match(r"^#{1,2}\s+", stripped):
            continue
        sub_h = re.match(r"^#{3,6}\s+(.+)$", stripped)
        if sub_h:
            flush()
            current_heading = sub_h.group(1).strip()
            continue

        indent = len(raw) - len(raw.lstrip(" \t"))
        bullet_match = re.match(r"^[-*+]\s+(.*)$", stripped)
        if bullet_match:
            text = bullet_match.group(1).strip()
            if indent >= 2 and current_items:
                current_items[-1]["subitems"].append(text)
            else:
                current_items.append({"text": text, "subitems": []})
        else:
            if current_items and indent >= 2:
                current_items[-1]["text"] = f"{current_items[-1]['text']} {stripped}".strip()
            else:
                current_items.append({"text": stripped, "subitems": []})

    flush()
    return sections


def flatten_section_items(sections: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """Flatten categorized sections into a single item list for backwards compatibility."""
    flat: list[dict[str, Any]] = []
    for sec in sections:
        flat.extend(sec.get("items") or [])
    return flat


def parse_changelog(changelog_path: Path) -> list[dict[str, Any]]:
    """Parse CHANGELOG.md `## vX.Y.Z — Title` sections into structured entries."""
    if not changelog_path.is_file():
        return []
    text = changelog_path.read_text(encoding="utf-8")
    pattern = re.compile(
        r"^##\s+(v[^\s—–-]+)(?:\s*[—–-]\s*([^\n]+))?$\n(.*?)(?=\n##\s+v|\Z)",
        flags=re.MULTILINE | re.DOTALL,
    )
    entries: list[dict[str, Any]] = []
    for m in pattern.finditer(text):
        tag = m.group(1).strip()
        title = (m.group(2) or f"Halide {tag}").strip()
        body = (m.group(3) or "").strip()
        sections = parse_markdown_sections(body)
        entries.append(
            {
                "tag": tag,
                "title": title,
                "summary": strip_markdown_to_summary(body),
                "body": body,
                "sections": sections,
                "items": flatten_section_items(sections),
                "source": "changelog",
            }
        )
    return entries


def fetch_github_releases(repo: str, token: str | None) -> list[dict[str, Any]]:
    """Fetch published GitHub Releases via REST API (best-effort)."""
    if not repo:
        return []
    url = f"https://api.github.com/repos/{repo}/releases?per_page=30"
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

    releases: list[dict[str, Any]] = []
    for item in payload:
        if not isinstance(item, dict) or item.get("draft"):
            continue
        tag = str(item.get("tag_name") or "").strip()
        if not tag:
            continue
        raw_name = str(item.get("name") or "").strip()
        title = re.sub(
            rf"^(?:Halide\s+)?{re.escape(tag)}\s*(?:[—–:-]\s*)?",
            "",
            raw_name,
            flags=re.IGNORECASE,
        ).strip()
        body = str(item.get("body") or "").strip()
        generic = is_generic_release_notes(body)
        sections = [] if generic else parse_markdown_sections(body)
        assets = item.get("assets") or []
        expected_name = f"Halide-{normalize_tag(tag)}.apk"
        apk_url = ""
        for asset in assets:
            if not isinstance(asset, dict):
                continue
            name = str(asset.get("name") or "")
            dl = str(asset.get("browser_download_url") or "")
            if name == expected_name and dl:
                apk_url = dl
                break
        if not apk_url:
            for asset in assets:
                if not isinstance(asset, dict):
                    continue
                name = str(asset.get("name") or "")
                dl = str(asset.get("browser_download_url") or "")
                if name.endswith(".apk") and dl:
                    apk_url = dl
                    break
        releases.append(
            {
                "tag": tag,
                "title": title,
                "summary": "" if generic else strip_markdown_to_summary(body),
                "body": "" if generic else body,
                "sections": sections,
                "items": flatten_section_items(sections),
                "publishedAt": str(item.get("published_at") or ""),
                "url": str(item.get("html_url") or f"https://github.com/{repo}/releases/tag/{tag}"),
                "apkUrl": apk_url or versioned_apk_url(repo, tag),
                "source": "github",
            }
        )
    return releases


def merge_releases(
    changelog_entries: list[dict[str, Any]],
    gh_entries: list[dict[str, Any]],
    repo: str,
    explicit_tag: str | None = None,
    explicit_notes_path: Path | None = None,
    token: str | None = None,
    allow_commit_enrichment: bool = True,
) -> list[dict[str, Any]]:
    """Merge GitHub Releases and CHANGELOG.md into a single deduplicated ordered list.

    Any release lacking non-generic notes is automatically enriched from commits
    between the previous tag and that release's tag.
    """
    changelog_by_tag = {e["tag"]: e for e in changelog_entries}
    ordered_tags: list[str] = []
    gh_by_tag: dict[str, dict[str, Any]] = {}

    if explicit_tag:
        explicit_tag = normalize_tag(explicit_tag)
        ordered_tags.append(explicit_tag)
    for gh in gh_entries:
        t = gh["tag"]
        gh_by_tag[t] = gh
        if t not in ordered_tags:
            ordered_tags.append(t)
    for cl in changelog_entries:
        t = cl["tag"]
        if t not in ordered_tags:
            ordered_tags.append(t)

    merged: list[dict[str, Any]] = []
    for idx, tag in enumerate(ordered_tags):
        prev_tag = ordered_tags[idx + 1] if idx + 1 < len(ordered_tags) else None
        gh = gh_by_tag.get(tag)
        cl = changelog_by_tag.get(tag)

        notes_override: str | None = None
        override_title: str | None = None
        if explicit_tag and tag == explicit_tag and explicit_notes_path and explicit_notes_path.is_file():
            raw_override = explicit_notes_path.read_text(encoding="utf-8")
            if not is_generic_release_notes(raw_override):
                notes_override = raw_override
                hm = re.search(
                    rf"^##\s+{re.escape(tag)}\s*[—–-]\s*([^\n]+)$",
                    raw_override,
                    flags=re.MULTILINE,
                )
                if hm:
                    override_title = hm.group(1).strip()

        title = ""
        if override_title:
            title = override_title
        elif cl and cl.get("title"):
            title = cl["title"]
        elif gh and gh.get("title"):
            title = gh["title"]

        sections: list[dict[str, Any]] = []
        summary = ""
        if notes_override:
            sections = parse_markdown_sections(notes_override)
            summary = strip_markdown_to_summary(notes_override)
        elif cl and cl.get("sections"):
            sections = cl["sections"]
            summary = cl["summary"]
        elif gh and gh.get("sections"):
            sections = gh["sections"]
            summary = gh["summary"]
        elif allow_commit_enrichment:
            gen_title, gen_md = generate_notes_for_tag(
                tag=tag,
                changelog_path=None,
                repo=repo,
                prev_tag=prev_tag,
                token=token,
                include_footer=False,
            )
            sections = parse_markdown_sections(gen_md)
            summary = strip_markdown_to_summary(gen_md)
            if not title:
                title = gen_title

        if not title:
            title = f"Halide {tag} Updates"
        if not sections:
            fallback_line = f"Release {tag} updates and maintenance improvements."
            sections = [{"heading": "Changes", "items": [{"text": fallback_line, "subitems": []}]}]
            summary = fallback_line

        resolved_apk_url = (
            versioned_apk_url(repo, tag)
            if (explicit_tag and tag == explicit_tag)
            else ((gh or {}).get("apkUrl") or versioned_apk_url(repo, tag))
        )
        merged.append(
            {
                "tag": tag,
                "title": title,
                "summary": summary,
                "sections": sections,
                "items": flatten_section_items(sections),
                "publishedAt": (gh or {}).get("publishedAt", ""),
                "url": (gh or {}).get("url") or f"https://github.com/{repo}/releases/tag/{tag}",
                "apkUrl": resolved_apk_url,
            }
        )

    return merged


def render_changelog_html(releases: list[dict[str, Any]]) -> str:
    """Render the <ul class=\"changelog\"> summary items for docs/index.html."""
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
            f"          <a class=\"changelog__link\" href=\"changelog.html#{tag_esc}\">Read {tag_esc} changelog &rarr;</a>\n"
            "        </li>"
        )
    return (
        f"{CHANGELOG_START}\n"
        "      <ul class=\"changelog\" aria-label=\"Recent Halide releases\" data-release-list>\n"
        + "\n".join(items)
        + "\n      </ul>\n"
        f"      {CHANGELOG_END}"
    )


def format_date_label(iso_ts: str) -> str:
    """Format an ISO timestamp (e.g. 2026-04-12T10:20:00Z) as YYYY-MM-DD."""
    if not iso_ts:
        return ""
    m = re.match(r"^(\d{4}-\d{2}-\d{2})", iso_ts.strip())
    return m.group(1) if m else ""


def render_changelog_index_html(releases: list[dict[str, Any]]) -> str:
    """Render the version sidebar navigation list for docs/changelog.html."""
    lines: list[str] = []
    for idx, rel in enumerate(releases):
        tag_esc = html.escape(rel["tag"])
        badge = '<span class="version-nav__badge">Latest</span>' if idx == 0 else ""
        active_cls = " is-active" if idx == 0 else ""
        lines.append(
            f'        <li><a class="version-nav__link{active_cls}" href="#{tag_esc}"><span>{tag_esc}</span>{badge}</a></li>'
        )
    return (
        f"{CHANGELOG_INDEX_START}\n"
        "      <ul class=\"version-nav__list\">\n"
        + "\n".join(lines)
        + "\n      </ul>\n"
        f"      {CHANGELOG_INDEX_END}"
    )


def render_notes_list_html(items: list[dict[str, Any]]) -> str:
    note_lines: list[str] = []
    for item in items:
        main_html = format_inline_markdown(str(item.get("text") or ""))
        subitems = item.get("subitems") or []
        if subitems:
            sub_html = "\n".join(
                f"                <li>{format_inline_markdown(str(sub))}</li>"
                for sub in subitems
            )
            note_lines.append(
                "            <li>\n"
                f"              {main_html}\n"
                "              <ul class=\"release-subnotes\">\n"
                f"{sub_html}\n"
                "              </ul>\n"
                "            </li>"
            )
        else:
            note_lines.append(f"            <li>{main_html}</li>")
    return "\n".join(note_lines)


def render_full_changelog_html(releases: list[dict[str, Any]], repo: str) -> str:
    """Render full per-release cards with categorized sections for docs/changelog.html."""
    cards: list[str] = []
    for idx, rel in enumerate(releases):
        tag_esc = html.escape(rel["tag"])
        title_esc = html.escape(rel["title"])
        release_url = html.escape(rel.get("url") or f"https://github.com/{repo}/releases/tag/{rel['tag']}")
        apk_url = html.escape(rel.get("apkUrl") or versioned_apk_url(repo, rel["tag"]))
        date_str = format_date_label(rel.get("publishedAt", ""))
        latest_badge = '            <span class="release-card__latest">Latest</span>\n' if idx == 0 else ""
        date_html = f'            <span class="release-card__date">{html.escape(date_str)}</span>\n' if date_str else ""

        sections = rel.get("sections") or [{"heading": "", "items": rel.get("items") or []}]
        section_blocks: list[str] = []
        for sec in sections:
            sec_items = sec.get("items") or []
            if not sec_items:
                continue
            heading = str(sec.get("heading") or "").strip()
            notes_html = render_notes_list_html(sec_items)
            if heading:
                heading_cls = "release-section__title"
                low = heading.lower()
                if "fix" in low or "issue" in low:
                    heading_cls += " release-section__title--fix"
                elif "feature" in low or "added" in low:
                    heading_cls += " release-section__title--feat"
                section_blocks.append(
                    "          <div class=\"release-section\">\n"
                    f"            <h3 class=\"{heading_cls}\">{html.escape(heading)}</h3>\n"
                    "            <ul class=\"release-notes\">\n"
                    f"{notes_html}\n"
                    "            </ul>\n"
                    "          </div>"
                )
            else:
                section_blocks.append(
                    "          <ul class=\"release-notes\">\n"
                    f"{notes_html}\n"
                    "          </ul>"
                )

        body_sections_html = "\n".join(section_blocks) if section_blocks else (
            "          <ul class=\"release-notes\">\n"
            f"            <li>{html.escape(rel['summary'])}</li>\n"
            "          </ul>"
        )

        cards.append(
            f'      <article class="release-card" id="{tag_esc}">\n'
            f'        <header class="release-card__head">\n'
            f'          <div class="release-card__meta">\n'
            f'            <a class="release-card__tag" href="#{tag_esc}">{tag_esc}</a>\n'
            f'{latest_badge}'
            f'{date_html}'
            f'          </div>\n'
            f'          <h2 class="release-card__title">{title_esc}</h2>\n'
            f'        </header>\n'
            f'        <div class="release-card__body">\n'
            f'{body_sections_html}\n'
            f'          <footer class="release-card__foot">\n'
            f'            <div class="release-card__links">\n'
            f'              <a class="text-link" href="{apk_url}">Download {tag_esc} APK</a>\n'
            f'              <a class="text-link" href="{release_url}" target="_blank" rel="noopener noreferrer">Release assets &amp; checksums</a>\n'
            f'            </div>\n'
            f'            <a class="text-link" href="#{tag_esc}">Permalink</a>\n'
            f'          </footer>\n'
            f'        </div>\n'
            f'      </article>'
        )

    return (
        f"{FULL_CHANGELOG_START}\n"
        + "\n".join(cards)
        + f"\n      {FULL_CHANGELOG_END}"
    )


def update_index_html(index_path: Path, releases: list[dict[str, Any]], repo: str) -> None:
    """Patch release version labels, download hrefs, and changelog entries in docs/index.html."""
    if not releases or not index_path.is_file():
        return
    latest = releases[0]
    oldest = releases[-1]
    latest_tag = html.escape(latest["tag"])
    oldest_tag = html.escape(oldest["tag"])
    latest_apk_url = latest.get("apkUrl") or versioned_apk_url(repo, latest["tag"])

    content = index_path.read_text(encoding="utf-8")
    content = rewrite_download_hrefs(content, latest_apk_url)

    content = re.sub(
        r"<strong data-release-tag>[^<]*</strong>",
        f"<strong data-release-tag>{latest_tag}</strong>",
        content,
    )
    content = re.sub(
        r"(<a\b[^>]*\bdata-release-cta\b[^>]*>)[^<]*(</a>)",
        rf"\1Download {latest_tag} APK\2",
        content,
    )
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
    content = re.sub(
        r"<h2 data-release-footer-heading>[^<]*</h2>",
        f"<h2 data-release-footer-heading>Download Halide {latest_tag}</h2>",
        content,
    )
    block_pattern = re.compile(
        rf"{re.escape(CHANGELOG_START)}.*?{re.escape(CHANGELOG_END)}",
        flags=re.DOTALL,
    )
    if block_pattern.search(content):
        content = block_pattern.sub(render_changelog_html(releases), content, count=1)

    index_path.write_text(content, encoding="utf-8")


def update_changelog_page(changelog_page_path: Path, releases: list[dict[str, Any]], repo: str) -> None:
    """Patch release metadata, download hrefs, sidebar index, and full release cards in docs/changelog.html."""
    if not releases or not changelog_page_path.is_file():
        return
    latest = releases[0]
    latest_tag = html.escape(latest["tag"])
    latest_apk_url = latest.get("apkUrl") or versioned_apk_url(repo, latest["tag"])
    count_label = f"{len(releases)} release" if len(releases) == 1 else f"{len(releases)} releases"

    content = changelog_page_path.read_text(encoding="utf-8")
    content = rewrite_download_hrefs(content, latest_apk_url)
    content = re.sub(
        r"<strong data-release-tag>[^<]*</strong>",
        f"<strong data-release-tag>{latest_tag}</strong>",
        content,
    )
    content = re.sub(
        r"<span data-release-count>[^<]*</span>",
        f"<span data-release-count>{count_label}</span>",
        content,
    )
    content = re.sub(
        r"(<a\b[^>]*\bdata-release-cta\b[^>]*>)[^<]*(</a>)",
        rf"\1Download {latest_tag} APK\2",
        content,
    )

    index_pattern = re.compile(
        rf"{re.escape(CHANGELOG_INDEX_START)}.*?{re.escape(CHANGELOG_INDEX_END)}",
        flags=re.DOTALL,
    )
    if index_pattern.search(content):
        content = index_pattern.sub(render_changelog_index_html(releases), content, count=1)

    full_pattern = re.compile(
        rf"{re.escape(FULL_CHANGELOG_START)}.*?{re.escape(FULL_CHANGELOG_END)}",
        flags=re.DOTALL,
    )
    if full_pattern.search(content):
        content = full_pattern.sub(render_full_changelog_html(releases, repo), content, count=1)

    changelog_page_path.write_text(content, encoding="utf-8")


def write_releases_json(json_path: Path, releases: list[dict[str, Any]], repo: str) -> None:
    """Write docs/assets/releases.json for static inspection and tooling."""
    latest_tag = releases[0]["tag"] if releases else "v0.1.8"
    latest_apk_url = (releases[0].get("apkUrl") if releases else None) or versioned_apk_url(repo, latest_tag)
    serializable_releases = [
        {
            "tag": r["tag"],
            "title": r["title"],
            "summary": r["summary"],
            "sections": r.get("sections", []),
            "items": r.get("items", []),
            "publishedAt": r.get("publishedAt", ""),
            "url": r.get("url", f"https://github.com/{repo}/releases/tag/{r['tag']}"),
            "apkUrl": r.get("apkUrl") or versioned_apk_url(repo, r["tag"]),
        }
        for r in releases
    ]
    data: dict[str, Any] = {
        "repository": repo,
        "latestTag": latest_tag,
        "downloadUrl": latest_apk_url,
        "releaseUrl": f"https://github.com/{repo}/releases/tag/{latest_tag}",
        "releases": serializable_releases,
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
    parser.add_argument("--changelog-page", default="docs/changelog.html")
    parser.add_argument("--out-json", default="docs/assets/releases.json")
    parser.add_argument("--offline", action="store_true", help="Skip GitHub API call and read CHANGELOG.md only")
    args = parser.parse_args()

    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    changelog_entries = parse_changelog(Path(args.changelog))
    gh_entries: list[dict[str, Any]] = []
    if not args.offline:
        if token or os.environ.get("GITHUB_ACTIONS") == "true":
            gh_entries = fetch_github_releases(args.repo, token)

    notes_path = Path(args.notes_file) if args.notes_file else None
    releases = merge_releases(
        changelog_entries=changelog_entries,
        gh_entries=gh_entries,
        repo=args.repo,
        explicit_tag=args.tag,
        explicit_notes_path=notes_path,
        token=None if args.offline else token,
        allow_commit_enrichment=not args.offline,
    )
    if not releases:
        print("No release entries found; leaving docs untouched.")
        return 0

    update_index_html(Path(args.index), releases, args.repo)
    update_changelog_page(Path(args.changelog_page), releases, args.repo)
    write_releases_json(Path(args.out_json), releases, args.repo)
    print(f"Synced GitHub Pages release info: latest={releases[0]['tag']} ({len(releases)} total entries)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
