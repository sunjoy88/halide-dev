#!/usr/bin/env python3
"""Unit tests for tools/generate_release_notes.py and tools/sync_pages_release.py."""

from __future__ import annotations

import sys
import tempfile
import unittest
from pathlib import Path

TOOLS_DIR = Path(__file__).resolve().parent
if str(TOOLS_DIR) not in sys.path:
    sys.path.insert(0, str(TOOLS_DIR))

import generate_release_notes as grn  # noqa: E402
import sync_pages_release as spr  # noqa: E402


class ReleaseNotesGeneratorTest(unittest.TestCase):
    def test_detects_generic_boilerplate_release_notes(self) -> None:
        generic = (
            "Halide Android RAW camera & 35mm cinema studio (v0.2.1). "
            "Includes arm64-v8a debug APK (minSdk 33 / Android 13+) and SHA-256 checksums."
        )
        self.assertTrue(grn.is_generic_release_notes(generic))
        self.assertTrue(grn.is_generic_release_notes(""))
        self.assertTrue(grn.is_generic_release_notes("   "))

        real_notes = (
            "## v0.2.1 — Non-RAW Fallback & Orientation Fixes\n\n"
            "### Features Added\n"
            "- **Camera**: Add Standard YUV fallback for non-RAW devices.\n"
        )
        self.assertFalse(grn.is_generic_release_notes(real_notes))

    def test_categorizes_commits_into_features_fixes_and_improvements(self) -> None:
        commits = [
            {
                "sha": "a1b2c3d",
                "subject": "feat(camera): add Standard YUV fallback for non-RAW phones and auxiliary lenses",
                "body": "Streams YUV_420_888 through the GPU film pipeline and disables DNG-only toggles.",
            },
            {
                "sha": "d4e5f60",
                "subject": "fix(camera): recover from vivo Android 17 error 4 and unknown physical device IDs",
                "body": "Skips blocked hidden physical IDs and uses HAL-advertised FPS ranges.",
            },
            {
                "sha": "1234567",
                "subject": "Fix aspect ratio crops and preserve portrait orientation in photo and video output",
                "body": "",
            },
            {
                "sha": "7654321",
                "subject": "ci(workflow): combine release and GitHub Pages workflows into one pipeline",
                "body": "",
            },
            {
                "sha": "9999999",
                "subject": "Merge pull request #12 from sunjoy88/main",
                "body": "",
            },
        ]

        title, md = grn.format_commit_release_notes("v0.2.1", commits, prev_tag="v0.2.0", include_footer=True)
        self.assertIn("Add Standard YUV fallback for non-RAW phones", title)
        self.assertFalse(title.endswith(" and"))
        self.assertIn("### Features Added", md)
        self.assertIn("### Issues Fixed", md)
        self.assertIn("### Improvements & Changes", md)
        self.assertIn("Streams YUV_420_888 through the GPU film pipeline", md)
        self.assertIn("Recover from vivo Android 17 error 4", md)
        self.assertIn("Fix aspect ratio crops and preserve portrait orientation", md)
        self.assertNotIn("Merge pull request #12", md)
        self.assertFalse(grn.is_generic_release_notes(md))

    def test_sync_pages_replaces_generic_github_body_and_renders_sections(self) -> None:
        notes_md = (
            "## v0.2.1 — Standard YUV Fallback & Orientation Fixes\n\n"
            "### Features Added\n"
            "- **Camera**: Add Standard YUV fallback for non-RAW lenses (`a1b2c3d`)\n\n"
            "### Issues Fixed\n"
            "- **Camera**: Preserve portrait orientation and selected aspect ratio crop (`d4e5f60`)\n"
        )
        with tempfile.TemporaryDirectory() as tmp:
            notes_file = Path(tmp) / "release-notes.md"
            notes_file.write_text(notes_md, encoding="utf-8")

            gh_entries = [
                {
                    "tag": "v0.2.1",
                    "title": "",
                    "summary": "",
                    "body": "",
                    "sections": [],
                    "items": [],
                    "publishedAt": "2026-06-01T12:00:00Z",
                    "url": "https://github.com/sunjoy88/halide/releases/tag/v0.2.1",
                }
            ]
            merged = spr.merge_releases(
                changelog_entries=[],
                gh_entries=gh_entries,
                repo="sunjoy88/halide",
                explicit_tag="v0.2.1",
                explicit_notes_path=notes_file,
                allow_commit_enrichment=False,
            )
            self.assertEqual(len(merged), 1)
            rel = merged[0]
            self.assertEqual(rel["title"], "Standard YUV Fallback & Orientation Fixes")
            self.assertEqual([s["heading"] for s in rel["sections"]], ["Features Added", "Issues Fixed"])

            html_out = spr.render_full_changelog_html(merged, "sunjoy88/halide")
            self.assertIn("release-section__title--feat", html_out)
            self.assertIn("release-section__title--fix", html_out)
            self.assertIn("Features Added", html_out)
            self.assertIn("Issues Fixed", html_out)
            self.assertIn("<strong>Camera</strong>", html_out)
            self.assertIn("/releases/download/v0.2.1/Halide-v0.2.1.apk", html_out)

    def test_versioned_apk_url_and_website_download_link_sync(self) -> None:
        self.assertEqual(spr.normalize_tag("0.2.2"), "v0.2.2")
        self.assertEqual(spr.normalize_tag("v0.2.2"), "v0.2.2")
        self.assertEqual(
            spr.versioned_apk_url("sunjoy88/halide", "0.2.2"),
            "https://github.com/sunjoy88/halide/releases/download/v0.2.2/Halide-v0.2.2.apk",
        )

        releases = [
            {
                "tag": "v0.2.2",
                "title": "Unified Settings & Quartz Date Stamp",
                "summary": "Consolidated settings menu and retro LED date stamp.",
                "body": "",
                "sections": [],
                "items": [{"text": "Added dark watermark and quartz date stamp.", "subitems": []}],
                "publishedAt": "2026-12-13T12:00:00Z",
                "url": "https://github.com/sunjoy88/halide/releases/tag/v0.2.2",
                "apkUrl": spr.versioned_apk_url("sunjoy88/halide", "v0.2.2"),
            }
        ]

        expected_apk = "https://github.com/sunjoy88/halide/releases/download/v0.2.2/Halide-v0.2.2.apk"
        with tempfile.TemporaryDirectory() as tmp:
            tmp_dir = Path(tmp)
            index_path = tmp_dir / "index.html"
            index_path.write_text(
                (
                    '<p><strong data-release-tag>v0.1.8</strong></p>'
                    '<a class="btn" href="https://github.com/sunjoy88/halide/releases/latest/download/Halide-latest.apk" data-release-download>Download APK</a>'
                    '<a class="btn" href="https://github.com/sunjoy88/halide/releases/latest/download/Halide-latest.apk" data-release-cta>Download v0.1.8 APK</a>'
                    '<h2 data-release-footer-heading>Download Halide v0.1.8</h2>'
                    '<!-- RELEASE_CHANGELOG_START -->old<!-- RELEASE_CHANGELOG_END -->'
                ),
                encoding="utf-8",
            )
            spr.update_index_html(index_path, releases, "sunjoy88/halide")
            updated_index = index_path.read_text(encoding="utf-8")
            self.assertNotIn("Halide-latest.apk", updated_index)
            self.assertEqual(updated_index.count(expected_apk), 2)
            self.assertIn(">Download v0.2.2 APK<", updated_index)
            self.assertIn(">Download Halide v0.2.2<", updated_index)

            changelog_path = tmp_dir / "changelog.html"
            changelog_path.write_text(
                (
                    '<strong data-release-tag>v0.1.8</strong>'
                    '<span data-release-count>1 release</span>'
                    '<a class="btn" href="https://github.com/sunjoy88/halide/releases/latest/download/Halide-latest.apk" data-release-cta>Download v0.1.8 APK</a>'
                    '<!-- CHANGELOG_INDEX_START -->old<!-- CHANGELOG_INDEX_END -->'
                    '<!-- FULL_CHANGELOG_START -->old<!-- FULL_CHANGELOG_END -->'
                ),
                encoding="utf-8",
            )
            spr.update_changelog_page(changelog_path, releases, "sunjoy88/halide")
            updated_changelog = changelog_path.read_text(encoding="utf-8")
            self.assertNotIn("Halide-latest.apk", updated_changelog)
            self.assertGreaterEqual(updated_changelog.count(expected_apk), 2)

            json_path = tmp_dir / "releases.json"
            spr.write_releases_json(json_path, releases, "sunjoy88/halide")
            json_text = json_path.read_text(encoding="utf-8")
            self.assertIn(expected_apk, json_text)
            self.assertNotIn("Halide-latest.apk", json_text)


if __name__ == "__main__":
    unittest.main()
