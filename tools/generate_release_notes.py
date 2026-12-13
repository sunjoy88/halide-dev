#!/usr/bin/env python3
"""Generate structured, human-readable Halide release notes from CHANGELOG.md or Git commits.

Priority:
1. Explicit `## <tag>` section in CHANGELOG.md (if present and non-generic).
2. Commits between the previous release tag and `<tag>` (via local git history, or
   GitHub's Compare API when running in a shallow environment with GH_TOKEN),
   grouped into:
     - ### Features Added
     - ### Issues Fixed
     - ### Improvements & Changes
"""

from __future__ import annotations

import argparse
import json
import os
import re
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any


GENERIC_NOTE_PATTERNS = (
    re.compile(r"halide\s+android\s+raw\s+camera\s*(?:&|and)\s*35mm\s+(?:cinema|film)\s+studio", re.IGNORECASE),
    re.compile(r"includes\s+arm64-v8a\s+debug\s+apk", re.IGNORECASE),
)

NOISE_SUBJECT_PATTERNS = (
    re.compile(r"^merge\s+(?:pull\s+request|branch|remote-tracking)\b", re.IGNORECASE),
    re.compile(r"^(?:chore\s*:\s*)?(?:bump|set)\s+version\b", re.IGNORECASE),
    re.compile(r"^(?:release|tag)\s+v?\d+\.\d+", re.IGNORECASE),
    re.compile(r"^update\s+changelog\s+only$", re.IGNORECASE),
    re.compile(r"^wip\b", re.IGNORECASE),
)

CONVENTIONAL_RE = re.compile(
    r"^(?P<type>[a-zA-Z]+)(?:\((?P<scope>[^)]+)\))?(?P<breaking>!)?:\s*(?P<desc>.+)$"
)

FIX_KEYWORDS = re.compile(
    r"\b(fix(?:ed|es|ing)?|bug|crash(?:es|ing)?|error\s*\d*|recover(?:y|ing)?|guard|"
    r"prevent(?:s|ing)?|repair|resolve(?:d|s)?|broken|correct(?:ed|s|ing)?|"
    r"respect(?:s|ing)?\s+.*orientation|preserve(?:s|d|ing)?|fallback\s+for\s+error|"
    r"not\s+working|didn't\s+start|unable\s+to\s+retrieve)\b",
    re.IGNORECASE,
)

FEAT_KEYWORDS = re.compile(
    r"\b(add(?:ed|s|ing)?|implement(?:ed|s|ing)?|introduc(?:e|ed|es|ing)|"
    r"support(?:ed|s|ing)?|enable(?:d|s|ing)?|create(?:d|s|ing)?|new\b|"
    r"fallback|changelog|replace\s+.*with|non-raw|yuv|lut|stock|zoom|mode)\b",
    re.IGNORECASE,
)

SCOPE_LABELS = {
    "camera": "Camera",
    "camera2": "Camera2",
    "shader": "Shaders",
    "gl": "OpenGL",
    "ndk": "Native Pipeline",
    "cpp": "Native Pipeline",
    "ui": "UI",
    "ux": "UX",
    "encoder": "Video Encoder",
    "video": "Video",
    "photo": "Photo",
    "dng": "DNG",
    "raw": "RAW",
    "yuv": "Standard YUV",
    "pages": "Website",
    "docs": "Docs",
    "ci": "CI / Release",
    "workflow": "CI / Release",
    "build": "Build",
    "darkroom": "Darkroom",
    "film": "Film Engine",
    "audio": "Audio",
    "motion": "Motion / Gyro",
    "remote": "LAN Remote",
}


def is_generic_release_notes(text: str | None) -> bool:
    """Return True when release notes are empty or only the old boilerplate message."""
    if not text or not text.strip():
        return True
    cleaned_lines: list[str] = []
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("---"):
            continue
        if re.match(r"^#{1,6}\s+", line):
            continue
        cleaned_lines.append(line)
    if not cleaned_lines:
        return True
    joined = " ".join(cleaned_lines)
    # If there are real markdown bullets, it's not generic boilerplate.
    if any(re.match(r"^[-*+]\s+\S+", ln) for ln in cleaned_lines):
        return False
    # Check if every sentence matches the old boilerplate strings.
    stripped = joined
    for pat in GENERIC_NOTE_PATTERNS:
        stripped = pat.sub("", stripped)
    stripped = re.sub(r"\(v?\d+[^)]*\)", "", stripped)
    stripped = re.sub(r"\(`?minSdk\s*\d+`?\s*/\s*Android\s*\d+\+?\)", "", stripped, flags=re.IGNORECASE)
    stripped = re.sub(r"and\s+sha-?256\s+checksums\s*(?:\(`?checksums-sha256\.txt`?\))?", "", stripped, flags=re.IGNORECASE)
    stripped = re.sub(r"[\s.,;:()\-–—]+", "", stripped)
    return len(stripped) < 12


def extract_changelog_section(changelog_path: Path, tag: str) -> str | None:
    """Return the raw `## <tag>` section from CHANGELOG.md if present."""
    if not changelog_path.is_file():
        return None
    body = changelog_path.read_text(encoding="utf-8")
    m = re.search(
        rf"^##\s+{re.escape(tag)}\b.*?(?=\n##\s+v|\Z)",
        body,
        flags=re.DOTALL | re.MULTILINE,
    )
    if not m:
        return None
    section = m.group(0).strip()
    return None if is_generic_release_notes(section) else section


def parse_semver_key(tag: str) -> tuple[int, ...]:
    nums = [int(n) for n in re.findall(r"\d+", tag)]
    return tuple(nums) if nums else (0,)


def run_git(args: list[str], cwd: Path | None = None) -> str | None:
    try:
        proc = subprocess.run(
            ["git", *args],
            cwd=str(cwd) if cwd else None,
            capture_output=True,
            text=True,
            check=False,
            timeout=15,
        )
        if proc.returncode != 0:
            return None
        return proc.stdout
    except (OSError, subprocess.TimeoutExpired):
        return None


def find_previous_tag_local(tag: str, cwd: Path | None = None) -> str | None:
    """Find the tag immediately preceding `tag` in git history or semver order."""
    # 1. Exact ancestry previous tag
    described = run_git(["describe", "--tags", "--abbrev=0", f"{tag}^"], cwd=cwd)
    if described and described.strip() and described.strip() != tag:
        return described.strip()

    # 2. Fallback: sorted v* tags list
    tags_out = run_git(["tag", "--list", "v*", "--sort=-v:refname"], cwd=cwd)
    if not tags_out:
        return None
    tags = [t.strip() for t in tags_out.splitlines() if t.strip()]
    if tag in tags:
        idx = tags.index(tag)
        if idx + 1 < len(tags):
            return tags[idx + 1]
    # If tag is not yet created locally, return the latest existing tag < tag
    target_key = parse_semver_key(tag)
    for t in tags:
        if parse_semver_key(t) < target_key:
            return t
    return tags[0] if tags else None


def get_commits_from_git(
    tag: str,
    prev_tag: str | None = None,
    cwd: Path | None = None,
    max_commits: int = 40,
) -> list[dict[str, str]]:
    """Read commits between prev_tag and tag (or HEAD if tag isn't tagged locally yet)."""
    end_ref = tag if run_git(["rev-parse", "--verify", f"{tag}^{{commit}}"], cwd=cwd) else "HEAD"
    if prev_tag is None:
        prev_tag = find_previous_tag_local(tag, cwd=cwd)

    rev_range = f"{prev_tag}..{end_ref}" if prev_tag and prev_tag != end_ref else end_ref
    sep = "\x1e"
    field_sep = "\x1f"
    out = run_git(
        [
            "log",
            rev_range,
            f"--max-count={max_commits}",
            "--no-merges",
            f"--pretty=format:%h{field_sep}%s{field_sep}%b{sep}",
        ],
        cwd=cwd,
    )
    if not out:
        return []

    commits: list[dict[str, str]] = []
    for raw_entry in out.split(sep):
        raw_entry = raw_entry.strip()
        if not raw_entry:
            continue
        parts = raw_entry.split(field_sep, 2)
        if len(parts) < 2:
            continue
        sha = parts[0].strip()
        subject = parts[1].strip()
        body = parts[2].strip() if len(parts) > 2 else ""
        if subject:
            commits.append({"sha": sha, "subject": subject, "body": body})
    return commits


def get_commits_from_github_compare(
    repo: str,
    prev_tag: str,
    tag: str,
    token: str | None,
) -> list[dict[str, str]]:
    """Fetch commits between prev_tag and tag via GitHub Compare REST API."""
    if not repo or not prev_tag or not tag or prev_tag == tag:
        return []
    url = f"https://api.github.com/repos/{repo}/compare/{prev_tag}...{tag}"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "halide-release-notes",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            payload = json.loads(resp.read().decode("utf-8"))
    except (urllib.error.URLError, TimeoutError, json.JSONDecodeError) as exc:
        print(f"Warning: could not compare {prev_tag}...{tag} on GitHub: {exc}", file=sys.stderr)
        return []

    raw_commits = payload.get("commits")
    if not isinstance(raw_commits, list):
        return []

    commits: list[dict[str, str]] = []
    for item in reversed(raw_commits):
        if not isinstance(item, dict):
            continue
        sha = str(item.get("sha") or "")[:7]
        msg = str((item.get("commit") or {}).get("message") or "").strip()
        if not msg:
            continue
        lines = msg.splitlines()
        subject = lines[0].strip()
        body = "\n".join(lines[1:]).strip()
        commits.append({"sha": sha, "subject": subject, "body": body})
    return commits


def extract_body_detail(body: str, max_len: int = 180) -> str:
    """Pull a concise first meaningful detail line from a multi-line commit body."""
    if not body:
        return ""
    for raw in body.splitlines():
        line = raw.strip()
        if not line:
            continue
        if re.match(r"^(?:signed-off-by|co-authored-by|change-id|reviewed-by):", line, re.IGNORECASE):
            continue
        line = re.sub(r"^[-*+]\s+", "", line)
        line = re.sub(r"\s+", " ", line).strip()
        if len(line) < 10:
            continue
        if len(line) > max_len:
            line = line[:max_len].rsplit(" ", 1)[0].rstrip(",;:") + "…"
        return line
    return ""


def normalize_scope(scope: str | None) -> str | None:
    if not scope:
        return None
    key = scope.strip().lower()
    if key in SCOPE_LABELS:
        return SCOPE_LABELS[key]
    return scope.strip().replace("-", " ").replace("_", " ").title()


def capitalize_sentence(text: str) -> str:
    text = text.strip()
    if not text:
        return ""
    if text[0].islower():
        return text[0].upper() + text[1:]
    return text


def classify_commit(commit: dict[str, str]) -> tuple[str, str] | None:
    """Classify a commit into ('features' | 'fixes' | 'improvements', formatted_markdown_bullet)."""
    subject = re.sub(r"\s+", " ", commit.get("subject", "")).strip()
    if not subject:
        return None
    if any(p.search(subject) for p in NOISE_SUBJECT_PATTERNS):
        return None

    # Strip trailing PR numbers like " (#42)" cleanly while keeping reference subtle
    body_detail = extract_body_detail(commit.get("body", ""))
    sha = commit.get("sha", "").strip()

    conv = CONVENTIONAL_RE.match(subject)
    category = "improvements"
    scope_label: str | None = None
    desc = subject

    if conv:
        ctype = conv.group("type").lower()
        scope_label = normalize_scope(conv.group("scope"))
        desc = conv.group("desc").strip()
        if ctype in ("feat", "feature"):
            category = "features"
        elif ctype in ("fix", "bugfix", "hotfix"):
            category = "fixes"
        else:
            category = "improvements"
    else:
        if FIX_KEYWORDS.search(subject):
            category = "fixes"
        elif FEAT_KEYWORDS.search(subject):
            category = "features"
        else:
            category = "improvements"

    desc = capitalize_sentence(desc).rstrip(".")
    if scope_label:
        bullet = f"**{scope_label}**: {desc}"
    else:
        # Bold leading phrase before a colon/em-dash if the author wrote one
        lead_match = re.match(r"^([^:]{3,48}):\s+(.+)$", desc)
        if lead_match:
            bullet = f"**{lead_match.group(1).strip()}**: {capitalize_sentence(lead_match.group(2))}"
        else:
            bullet = desc

    if body_detail and body_detail.lower() not in bullet.lower():
        bullet = f"{bullet} — {body_detail.rstrip('.')}"
    if sha:
        bullet = f"{bullet} (`{sha}`)"

    return category, bullet


def build_title_from_buckets(
    tag: str,
    features: list[str],
    fixes: list[str],
    improvements: list[str],
) -> str:
    """Build a concise descriptive headline for the release from its top changes."""
    def clean_headline(bullet: str) -> str:
        s = re.sub(r"\s*\(`[0-9a-f]{6,12}`\)\s*$", "", bullet)
        s = re.sub(r"^\*\*[^*]+\*\*:\s*", "", s)
        s = re.sub(r"\*\*([^*]+)\*\*", r"\1", s)
        s = s.split(" — ", 1)[0].strip()
        s = s.replace("`", "")
        if len(s) > 54:
            s = s[:54].rsplit(" ", 1)[0].rstrip(",;:-")
        # Strip dangling trailing conjunctions/prepositions after truncation
        s = re.sub(r"\s+(?:and|or|for|with|in|to|of|the|a|an|on|from|into|by)$", "", s, flags=re.IGNORECASE)
        return s.strip()

    picks: list[str] = []
    if features:
        picks.append(clean_headline(features[0]))
    if fixes and len(picks) < 2:
        picks.append(clean_headline(fixes[0]))
    if len(picks) < 2 and len(features) > 1:
        picks.append(clean_headline(features[1]))
    if len(picks) < 2 and len(fixes) > 1:
        picks.append(clean_headline(fixes[1]))
    if not picks and improvements:
        picks.append(clean_headline(improvements[0]))

    if not picks:
        return f"Halide {tag} Updates"
    return " & ".join(picks)


def format_commit_release_notes(
    tag: str,
    commits: list[dict[str, str]],
    prev_tag: str | None = None,
    include_footer: bool = False,
) -> tuple[str, str]:
    """Return (title, markdown_body) categorized into Features Added / Issues Fixed / Improvements."""
    features: list[str] = []
    fixes: list[str] = []
    improvements: list[str] = []
    seen_subjects: set[str] = set()

    for commit in commits:
        norm_subj = re.sub(r"\s+", " ", commit.get("subject", "")).strip().lower()
        if not norm_subj or norm_subj in seen_subjects:
            continue
        seen_subjects.add(norm_subj)
        classified = classify_commit(commit)
        if not classified:
            continue
        cat, bullet = classified
        if cat == "features":
            features.append(bullet)
        elif cat == "fixes":
            fixes.append(bullet)
        else:
            improvements.append(bullet)

    title = build_title_from_buckets(tag, features, fixes, improvements)
    lines: list[str] = [f"## {tag} — {title}", ""]

    if features:
        lines.append("### Features Added")
        for b in features:
            lines.append(f"- {b}")
        lines.append("")

    if fixes:
        lines.append("### Issues Fixed")
        for b in fixes:
            lines.append(f"- {b}")
        lines.append("")

    if improvements:
        lines.append("### Improvements & Changes")
        for b in improvements:
            lines.append(f"- {b}")
        lines.append("")

    if not (features or fixes or improvements):
        lines.append("### Changes")
        if prev_tag:
            lines.append(f"- Maintenance and build updates since `{prev_tag}`.")
        else:
            lines.append(f"- Release build `{tag}` for Android 13+ (API 33+).")
        lines.append("")

    if include_footer:
        lines.append("---")
        lines.append("Includes arm64-v8a debug APK (`minSdk 33` / Android 13+) and SHA-256 checksums (`checksums-sha256.txt`).")

    return title, "\n".join(lines).strip() + "\n"


def generate_notes_for_tag(
    tag: str,
    changelog_path: Path | None = None,
    repo: str = "",
    prev_tag: str | None = None,
    token: str | None = None,
    include_footer: bool = False,
    cwd: Path | None = None,
) -> tuple[str, str]:
    """Generate (title, markdown_notes) for `tag` using CHANGELOG.md first, then commits."""
    if changelog_path is not None:
        section = extract_changelog_section(changelog_path, tag)
        if section:
            m = re.match(rf"^##\s+{re.escape(tag)}(?:\s*[—–-]\s*([^\n]+))?", section)
            title = (m.group(1) or f"Halide {tag}").strip() if m else f"Halide {tag}"
            if include_footer:
                section = (
                    section
                    + "\n\n---\n"
                    + "Includes arm64-v8a debug APK (`minSdk 33` / Android 13+) and SHA-256 checksums (`checksums-sha256.txt`)."
                )
            return title, section + "\n"

    effective_prev = prev_tag or find_previous_tag_local(tag, cwd=cwd)
    commits = get_commits_from_git(tag, prev_tag=effective_prev, cwd=cwd)
    if not commits and repo and effective_prev:
        commits = get_commits_from_github_compare(repo, effective_prev, tag, token)
    return format_commit_release_notes(
        tag=tag,
        commits=commits,
        prev_tag=effective_prev,
        include_footer=include_footer,
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Generate categorized Halide release notes from CHANGELOG.md or commits.")
    parser.add_argument("--tag", required=True, help="Release tag (e.g. v0.2.1)")
    parser.add_argument("--prev-tag", default=None, help="Optional previous release tag")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", "sunjoy88/halide"))
    parser.add_argument("--changelog", default="CHANGELOG.md")
    parser.add_argument("--out", default="release-notes.md")
    parser.add_argument("--no-footer", action="store_true", help="Omit APK/checksum footer line")
    args = parser.parse_args()

    token = os.environ.get("GH_TOKEN") or os.environ.get("GITHUB_TOKEN")
    title, notes = generate_notes_for_tag(
        tag=args.tag.strip(),
        changelog_path=Path(args.changelog),
        repo=args.repo,
        prev_tag=args.prev_tag,
        token=token,
        include_footer=not args.no_footer,
    )
    out_path = Path(args.out)
    out_path.write_text(notes, encoding="utf-8")
    print(f"Generated release notes for {args.tag}: {title} ({len(notes.splitlines())} lines)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
