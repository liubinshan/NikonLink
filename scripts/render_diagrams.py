#!/usr/bin/env python3
"""Render HTML architecture diagrams to PNGs."""

from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "docs" / "assets" / "src" / "diagrams.html"
OUT = ROOT / "docs" / "assets" / "diagrams"

FIGURES = [
    ("ia", "fig-01-ia.png"),
    ("arch", "fig-02-architecture.png"),
    ("states", "fig-03-states.png"),
]


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        browser = p.chromium.launch()
        page = browser.new_page(
            viewport={"width": 1700, "height": 5000},
            device_scale_factor=2,
        )
        page.goto(SOURCE.as_uri(), wait_until="networkidle")
        page.evaluate("document.fonts.ready")
        page.wait_for_timeout(300)
        for element_id, filename in FIGURES:
            box = page.locator(f"#{element_id}").bounding_box()
            if not box:
                raise RuntimeError(f"Element #{element_id} has no bounding box")
            page.screenshot(
                path=str(OUT / filename),
                clip={
                    "x": max(0, box["x"]),
                    "y": max(0, box["y"]),
                    "width": box["width"],
                    "height": box["height"],
                },
            )
            print(f"rendered {filename} ({box['width']}×{box['height']})")
        browser.close()


if __name__ == "__main__":
    main()
