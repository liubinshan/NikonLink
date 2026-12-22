#!/usr/bin/env python3
"""Render the wireframe phone mockups to PNGs for the design document."""

from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "docs" / "assets" / "src" / "wireframes.html"
OUT = ROOT / "docs" / "assets" / "wireframes"

SCREENS = [
    ("onboarding", "01-connect.png"),
    ("home", "02-home.png"),
    ("remote", "03-remote.png"),
    ("gallery", "04-camera-gallery.png"),
    ("transfer", "05-transfer.png"),
    ("paused", "05b-transfer-paused.png"),
    ("inbox", "06-inbox.png"),
]


def main() -> None:
    OUT.mkdir(parents=True, exist_ok=True)
    with sync_playwright() as p:
        browser = p.chromium.launch()
        page = browser.new_page(
            viewport={"width": 500, "height": 7200},
            device_scale_factor=2,
        )
        page.goto(SOURCE.as_uri(), wait_until="networkidle")
        page.evaluate("document.fonts.ready")
        # One phone per row so screen clips never overlap.
        page.add_style_tag(content=".frame { display: block; } .cap { display: none; }")
        page.wait_for_timeout(300)
        for element_id, filename in SCREENS:
            box = page.locator(f"#{element_id}").bounding_box()
            if not box:
                raise RuntimeError(f"Element #{element_id} has no bounding box")
            pad = 22
            page.screenshot(
                path=str(OUT / filename),
                clip={
                    "x": max(0, box["x"] - pad),
                    "y": max(0, box["y"] - pad),
                    "width": box["width"] + pad * 2,
                    "height": box["height"] + pad * 2,
                },
            )
            print(f"rendered {filename} ({box['width']}×{box['height']})")
        browser.close()


if __name__ == "__main__":
    main()
