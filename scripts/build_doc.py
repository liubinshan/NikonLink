#!/usr/bin/env python3
"""Build the self-contained HTML and PDF versions of the NikonLink design doc.

Requires: mistune, playwright (Chromium), pypdf.
Run: PYTHONPATH=/tmp/nikonlink_pydeps python3 scripts/build_doc.py
"""

from __future__ import annotations

import base64
import html
import re
import shutil
import sys
import unicodedata
from pathlib import Path

import mistune
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
TITLE = "NikonLink"
SUBTITLE = "为尼康 Z 30 打造的手机影像伴侣"
TAGLINE = "取景在手机，原片不将就。"
VERSION = "v0.2"
DATE = "2026-12-21"
MD_PATH = DOCS / f"NikonLink-设计文档-{VERSION}.md"
BUILD = DOCS / "_build"
PDF_PATH = DOCS / f"NikonLink-设计文档-{VERSION}.pdf"
HTML_PATH = DOCS / f"NikonLink-设计文档-{VERSION}.html"

TOC_ENTRIES = [
    {
        "id": "summary",
        "num": "00",
        "title": "一页读懂",
        "desc": "已确认的四个决定、关键判断与下一步",
        "search": "要做什么",
    },
    {
        "id": "sec-1",
        "num": "01",
        "title": "背景与机会",
        "desc": "Z 30 的真实边界、用户要完成的工作与竞争格局",
        "search": "1.1为什么是Z30",
    },
    {
        "id": "sec-2",
        "num": "02",
        "title": "产品定义",
        "desc": "定位、范围、北极星指标与竞争位置",
        "search": "2.1定位与设计原则",
    },
    {
        "id": "sec-3",
        "num": "03",
        "title": "用一条“拍摄会话”串起来",
        "desc": "连接、收新片、遥控拍摄与断线恢复",
        "search": "3.1核心概念",
    },
    {
        "id": "sec-4",
        "num": "04",
        "title": "关键界面与交互",
        "desc": "7 张关键界面、页面状态、错误文案与边界",
        "search": "4.1界面总览",
    },
    {
        "id": "sec-5",
        "num": "05",
        "title": "视觉与体验规范",
        "desc": "暗房与纸面、设计 tokens、无障碍与平台适配",
        "search": "5.1设计方向",
    },
    {
        "id": "sec-6",
        "num": "06",
        "title": "技术设计",
        "desc": "事实基线、路线、架构、协议、数据、传输与安全",
        "search": "本章的原则",
    },
    {
        "id": "sec-7",
        "num": "07",
        "title": "实施计划与验证",
        "desc": "单人 Phase 0 门槛、个人版路线图与验收脚本",
        "search": "7.1Phase0",
    },
    {
        "id": "sec-8",
        "num": "08",
        "title": "风险、个人自用边界与剩余待确认",
        "desc": "个人自用风险、红线和剩余待确认问题",
        "search": "R1第三方Wi",
    },
    {
        "id": "app-a",
        "num": "A",
        "title": "附录 A：术语表",
        "desc": "AP/STA、PTP/IP、原片、安全偏移等",
        "search": "术语含义",
    },
    {
        "id": "app-b",
        "num": "B",
        "title": "附录 B：参考资料",
        "desc": "官方资料、平台文档、开源实现与竞品来源",
        "search": "所有URL访问日期",
    },
    {
        "id": "app-c",
        "num": "C",
        "title": "附录 C：常见问题（个人自用版）",
        "desc": "为什么做、合法吗、G2 失败怎么办",
        "search": "Q1:SnapBridge",
    },
    {
        "id": "end",
        "num": "—",
        "title": "交付与版本记录",
        "desc": "本稿范围、配套底稿与下一步",
        "search": "初稿",
    },
]


# ---------------------------------------------------------------------------
# Asset helpers
# ---------------------------------------------------------------------------


def data_uri(rel: str) -> str:
    p = DOCS / rel
    mime = {
        ".png": "image/png",
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".svg": "image/svg+xml",
    }.get(p.suffix.lower(), "application/octet-stream")
    return f"data:{mime};base64," + base64.b64encode(p.read_bytes()).decode("ascii")


def embed_assets(html_text: str) -> str:
    def repl(match: re.Match[str]) -> str:
        rel = match.group(1)
        return f'src="{data_uri(rel)}"'

    return re.sub(r'src="(assets/[^"]+)"', repl, html_text)


# ---------------------------------------------------------------------------
# Markdown -> HTML
# ---------------------------------------------------------------------------

MD = MD_PATH.read_text(encoding="utf-8")
BODY_START = MD.index('<a id="summary"></a>')
BODY_MD = MD[BODY_START:]
# Remove the hand-written Markdown TOC; the PDF/HTML use a generated TOC.
BODY_MD = re.sub(
    r'<a id="toc"></a>\s*## 目录\s*.*?(?=<a id="sec-1"></a>)',
    "",
    BODY_MD,
    count=1,
    flags=re.S,
)

MARKDOWN = mistune.create_markdown(plugins=["table", "url"], escape=False)


def md_to_html(md_text: str) -> str:
    h = MARKDOWN(md_text)
    # Move section anchors onto their following heading, so headings carry IDs.
    h = re.sub(
        r'<p><a id="([^"]+)"></a></p>\s*<(h[23])>',
        r'<\2 id="\1">',
        h,
    )
    # Wrap reference list for slightly smaller typography.
    h = re.sub(
        r'(<h2 id="app-b">.*?)(<h2 id="app-c">)',
        r'<div class="refs">\1</div>\2',
        h,
        count=1,
        flags=re.S,
    )
    return embed_assets(h)


def shot_sets(html_text: str) -> str:
    """Turn the single screen grid into 3-phone landscape print pages."""
    m = re.search(r'<div class="shot-grid">\s*(.*?)\s*</div>', html_text, flags=re.S)
    if not m:
        raise RuntimeError("shot-grid not found")
    figures = re.findall(r'<figure class="shot">.*?</figure>', m.group(1), flags=re.S)
    if len(figures) != 7:
        raise RuntimeError(f"expected 7 shots, got {len(figures)}")
    groups = []
    for i in range(0, len(figures), 3):
        groups.append('<div class="shot-set">' + "\n".join(figures[i : i + 3]) + "</div>")
    return html_text[: m.start()] + "\n".join(groups) + html_text[m.end() :]


# ---------------------------------------------------------------------------
# Cover, TOC, wrappers
# ---------------------------------------------------------------------------


def cover_markup(for_screen: bool = False) -> str:
    img = data_uri("assets/wireframes/02-home.png")
    return f"""
<section class="cover" aria-label="封面">
  <div class="cover-top">
    <span class="cover-brand"><i></i>NIKONLINK</span>
    <span class="cover-doc">产品与技术设计文档 · {VERSION}</span>
  </div>
  <div class="cover-main">
    <div class="cover-copy">
      <div class="cover-kicker">PRODUCT &amp; TECHNICAL DESIGN</div>
      <h1>NikonLink</h1>
      <div class="cover-sub">为尼康 Z 30 打造的<br>手机影像伴侣</div>
      <p class="cover-tag">{TAGLINE}</p>
      <div class="cover-meta">
        <span><b>状态</b> 个人自用版 · 决策已确认</span>
        <span><b>规模</b> Android 单端 · 1 人开发</span>
        <span><b>日期</b> {DATE}</span>
        <span><b>基线</b> Z 30 固件 C 1.20 · 公开资料截至 2026-12-21</span>
      </div>
    </div>
    <div class="cover-art" aria-hidden="true">
      <div class="cover-halo"></div>
      <div class="cover-ring r1"></div>
      <div class="cover-ring r2"></div>
      <img src="{img}" alt="">
    </div>
  </div>
  <div class="cover-bottom">
    <span>个人自用项目 · 非尼康官方产品 · NikonLink 仅为项目代号</span>
    <span>PERSONAL BUILD · ANDROID · v0.2</span>
  </div>
</section>
"""


def toc_markup(mode: str, pages: dict[str, int]) -> str:
    rows = []
    for e in TOC_ENTRIES:
        pg = str(pages.get(e["id"], "—")) if mode == "pdf" else ""
        rows.append(
            f"""
<a class="toc-row" href="#{e['id']}">
  <span class="toc-num">{html.escape(e['num'])}</span>
  <span class="toc-main"><span class="toc-title">{html.escape(e['title'])}</span><span class="toc-desc">{html.escape(e['desc'])}</span></span>
  <span class="toc-dots"></span>
  <span class="toc-pg">{pg}</span>
</a>"""
        )
    return f"""
<section class="toc-page" id="toc">
  <div class="toc-kicker">CONTENTS · {VERSION}</div>
  <div class="toc-heading"><h1>目录</h1><p>从“为什么做”到“怎么验证”：<br>先读结论，再决定是否投入 Phase 0。</p></div>
  <div class="toc-list">
    {''.join(rows)}
  </div>
  <div class="toc-notes">
    <div class="toc-note"><b>证据标记</b>本文用「事实」「设计决策」「待实测」「推断」区分证据强度。带编号的引用均指向附录 B；未标注的结论是本稿建议，不应被当作既成事实或法律意见。</div>
    <div class="toc-note"><b>独立性声明</b>NikonLink 是独立第三方项目，与尼康株式会社没有关联、合作或背书关系。Nikon、Z 30、SnapBridge、NX MobileAir 等名称是其各自权利人的商标；项目代号不构成最终品牌名。</div>
  </div>
  <div class="toc-paths"><b>阅读路径</b><span>决策：00 → 02 → 07.1 → 08.3</span><span>设计/产品：01–05</span><span>工程/测试：06 → 07</span></div>
  <div class="toc-folio">正文页码自目录起算；封面不编号。</div>
</section>
"""


# ---------------------------------------------------------------------------
# CSS
# ---------------------------------------------------------------------------


COVER_CSS = """
* { box-sizing: border-box; }
html, body { margin: 0; padding: 0; }
body { font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Helvetica Neue", "Noto Sans SC", Arial, sans-serif; }
.cover {
  width: 210mm; height: 297mm; position: relative; overflow: hidden;
  background: #0d0f0c; color: #f7f4eb;
  padding: 19mm 18mm 15mm 20mm;
  background-image:
    radial-gradient(60% 55% at 86% 34%, rgba(221,251,103,.12) 0%, rgba(221,251,103,0) 70%),
    radial-gradient(85% 85% at 0% 100%, rgba(68,88,42,.46) 0%, rgba(68,88,42,0) 65%),
    linear-gradient(145deg, #11140e 0%, #0b0d0a 58%, #11150d 100%);
}
.cover::after {
  content: ""; position: absolute; inset: 0; pointer-events: none; opacity: .3;
  background-image: repeating-linear-gradient(0deg, rgba(255,255,255,.035) 0, rgba(255,255,255,.035) 1px, transparent 1px, transparent 4px);
  mix-blend-mode: soft-light;
}
.cover-top { display: flex; justify-content: space-between; align-items: center; font-size: 8pt; letter-spacing: .18em; color: rgba(255,255,255,.52); position: relative; z-index: 2; }
.cover-brand { color: #f4f1e8; font-weight: 800; letter-spacing: .16em; display: inline-flex; align-items: center; gap: 7px; }
.cover-brand i { width: 8px; height: 8px; border-radius: 50%; background: #ddfb67; display: inline-block; }
.cover-doc { font-weight: 500; }
.cover-main { display: grid; grid-template-columns: minmax(0, 1.08fr) minmax(0, .82fr); gap: 2mm; position: relative; z-index: 2; margin-top: 37mm; align-items: start; }
.cover-copy { position: relative; z-index: 3; }
.cover-kicker { font-size: 8pt; letter-spacing: .22em; color: #ddfb67; font-weight: 700; margin-bottom: 10mm; }
.cover h1 { margin: 0; font-size: 49pt; font-weight: 850; letter-spacing: -.06em; line-height: .95; color: #fbf8ee; }
.cover-sub { margin-top: 8mm; font-size: 26pt; font-weight: 700; letter-spacing: -.04em; line-height: 1.3; color: #f5f2e9; }
.cover-tag { margin: 7mm 0 0; font-size: 12.5pt; letter-spacing: .01em; color: #ddfb67; font-weight: 600; }
.cover-meta { margin-top: 18mm; display: flex; flex-direction: column; gap: 3mm; font-size: 8.5pt; line-height: 1.45; color: rgba(255,255,255,.62); }
.cover-meta b { color: rgba(255,255,255,.9); font-weight: 600; margin-right: 8px; letter-spacing: .02em; }
.cover-art { position: relative; height: 182mm; }
.cover-art img { position: absolute; right: 1mm; top: 4mm; width: 85mm; border-radius: 11mm; transform: rotate(4.1deg); box-shadow: 0 18mm 34mm rgba(0,0,0,.55), 0 0 0 .32mm rgba(255,255,255,.23); }
.cover-halo { position: absolute; width: 120mm; height: 120mm; border-radius: 50%; right: -15mm; top: -27mm; background: radial-gradient(circle, rgba(170,192,100,.34) 0%, rgba(71,84,40,.23) 35%, rgba(20,22,16,0) 69%); filter: blur(1mm); }
.cover-ring { position: absolute; border: .35mm solid rgba(221,251,103,.25); border-radius: 50%; }
.cover-ring.r1 { width: 105mm; height: 105mm; right: -6mm; top: -18mm; }
.cover-ring.r2 { width: 146mm; height: 146mm; right: -29mm; top: -40mm; border-color: rgba(221,251,103,.11); }
.cover-bottom { position: absolute; left: 20mm; right: 18mm; bottom: 13mm; display: flex; justify-content: space-between; gap: 8mm; font-size: 7pt; letter-spacing: .09em; color: rgba(255,255,255,.36); }
"""


BASE_CSS = """
* { box-sizing: border-box; }
html { scroll-behavior: smooth; }
body {
  font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Helvetica Neue", "Noto Sans SC", Arial, sans-serif;
  color: #191a16; line-height: 1.78; font-size: 10.4pt;
  -webkit-font-smoothing: antialiased; text-rendering: optimizeLegibility;
}
.content { counter-reset: none; }
.content p { margin: 0 0 3.2mm; text-align: justify; text-justify: inter-ideograph; orphans: 2; widows: 2; }
.content h2 {
  font-size: 23pt; line-height: 1.18; letter-spacing: -.04em; font-weight: 800;
  margin: 0 0 6mm; color: #111310; position: relative; padding-top: 7mm;
}
.content h2::before { content: ""; position: absolute; left: 0; top: 0; width: 14mm; height: 4px; border-radius: 2px; background: #b9dc4f; }
.content h3 { font-size: 14.2pt; line-height: 1.35; letter-spacing: -.022em; font-weight: 800; margin: 8mm 0 2.6mm; color: #171914; }
.content h4 { font-size: 11pt; font-weight: 800; margin: 5mm 0 1.5mm; }
.content a { color: #39551d; text-decoration: underline; text-decoration-color: rgba(72, 100, 35, .35); text-underline-offset: 2px; }
.content a:hover { text-decoration-color: #39551d; }
.content strong { font-weight: 750; color: #11130f; }
.content em { font-style: italic; }
.content ul, .content ol { margin: 0 0 3.5mm; padding-left: 5.6mm; }
.content li { margin: 1.15mm 0; orphans: 2; widows: 2; }
.content li::marker { color: #7d8e43; }
.content blockquote {
  margin: 4mm 0 5mm; padding: 3.6mm 5mm 3.6mm 5.4mm;
  background: #f0ede3; border-left: 3.2px solid #b9dc4f; border-radius: 0 9px 9px 0;
  color: #44443d; font-size: 9.5pt; line-height: 1.7; break-inside: avoid;
}
.content blockquote p { margin: 0; text-align: left; }
.content blockquote p + p { margin-top: 2mm; }
.content hr { border: 0; border-top: 1px solid #d9d4c7; margin: 6mm 0; }
.content code { font-family: "SF Mono", "JetBrains Mono", "Roboto Mono", ui-monospace, monospace; font-size: .86em; background: #ece8dc; padding: 1px 4px; border-radius: 4px; word-break: break-word; }
.content pre {
  margin: 3mm 0 5mm; padding: 4mm 5mm; background: #181b16; color: #e9eddf;
  border-radius: 10px; overflow: auto; font-size: 8.2pt; line-height: 1.62;
  break-inside: avoid; box-shadow: inset 0 0 0 1px rgba(255,255,255,.05);
}
.content pre code { background: transparent; padding: 0; color: inherit; font-size: inherit; word-break: normal; white-space: pre-wrap; }
.content table {
  width: 100%; border-collapse: collapse; margin: 3mm 0 5.5mm;
  font-size: 8.8pt; line-height: 1.58; border-top: 1.2px solid #b8b3a6; border-bottom: 1.2px solid #b8b3a6;
  table-layout: auto;
}
.content th {
  text-align: left; vertical-align: bottom; padding: 5px 6px; background: #eeeadf;
  border-bottom: 1px solid #c6c1b3; color: #1a1c16; font-weight: 750;
}
.content td { padding: 5px 6px; border-bottom: .5px solid #ded9cd; vertical-align: top; overflow-wrap: anywhere; }
.content tr:nth-child(even) td { background: rgba(238, 234, 223, .35); }
.content thead { display: table-header-group; }
.content tr { break-inside: avoid; }
.content table code { font-size: .88em; }
.content img { max-width: 100%; height: auto; }
.figure-wrap { margin: 0; }
.figure-wrap img { display: block; width: 100%; border-radius: 12px; box-shadow: 0 10px 35px rgba(27, 27, 19, .12); }
.figure-wrap figcaption { font-size: 9pt; line-height: 1.6; color: #6d6a60; margin-top: 3mm; }
.figure-wrap figcaption b { color: #1c1e18; }
.refs p { font-size: 8.7pt; line-height: 1.65; margin-bottom: 3mm; text-align: left; }
.refs p strong { color: #1b1e17; }
""".strip()


SCREEN_CSS = """
html, body { background: #e9e4d8; }
body { padding: 26px 18px 60px; }
.web-bar { max-width: 1080px; margin: 0 auto 14px; display: flex; align-items: center; justify-content: space-between; gap: 16px; color: #4f4c43; font-size: 12px; letter-spacing: .08em; text-transform: uppercase; }
.web-bar .wb-left { display: flex; align-items: center; gap: 9px; font-weight: 800; letter-spacing: .12em; }
.web-bar .wb-left i { width: 9px; height: 9px; border-radius: 50%; background: #9fbc38; }
.web-bar .wb-right { display: flex; align-items: center; gap: 18px; font-weight: 600; letter-spacing: .03em; text-transform: none; }
.web-bar a { color: #33471d; text-decoration: none; border-bottom: 1px solid rgba(51,71,29,.35); }
.screen-shell { max-width: 1080px; margin: 0 auto; background: #fcfaf5; border-radius: 30px; overflow: hidden; box-shadow: 0 30px 90px rgba(38, 35, 24, .18), 0 0 0 1px rgba(19, 21, 16, .06); }
.cover { position: relative; overflow: hidden; background: #0d0f0c; color: #f7f4eb; padding: 56px 56px 40px; min-height: 690px; background-image: radial-gradient(60% 55% at 86% 34%, rgba(221,251,103,.12) 0%, rgba(221,251,103,0) 70%), radial-gradient(85% 85% at 0% 100%, rgba(68,88,42,.46) 0%, rgba(68,88,42,0) 65%), linear-gradient(145deg, #11140e 0%, #0b0d0a 58%, #11150d 100%); }
.cover-top { display: flex; justify-content: space-between; align-items: center; font-size: 11px; letter-spacing: .18em; color: rgba(255,255,255,.52); position: relative; z-index: 2; }
.cover-brand { color: #f4f1e8; font-weight: 800; letter-spacing: .16em; display: inline-flex; align-items: center; gap: 8px; }
.cover-brand i { width: 9px; height: 9px; border-radius: 50%; background: #ddfb67; display: inline-block; }
.cover-main { display: grid; grid-template-columns: 1.04fr .92fr; gap: 12px; align-items: center; position: relative; z-index: 2; margin-top: 72px; }
.cover-copy { position: relative; z-index: 3; }
.cover-kicker { font-size: 11px; letter-spacing: .22em; color: #ddfb67; font-weight: 700; margin-bottom: 28px; }
.cover h1 { margin: 0; font-size: clamp(58px, 8.2vw, 100px); font-weight: 850; letter-spacing: -.065em; line-height: .93; color: #fbf8ee; }
.cover-sub { margin-top: 26px; font-size: clamp(26px, 3.4vw, 40px); font-weight: 700; letter-spacing: -.04em; line-height: 1.28; color: #f5f2e9; }
.cover-tag { margin: 22px 0 0; font-size: 18px; letter-spacing: .01em; color: #ddfb67; font-weight: 600; }
.cover-meta { margin-top: 54px; display: flex; flex-direction: column; gap: 7px; font-size: 12px; line-height: 1.45; color: rgba(255,255,255,.6); }
.cover-meta b { color: rgba(255,255,255,.9); font-weight: 600; margin-right: 8px; letter-spacing: .02em; }
.cover-art { position: relative; height: 596px; }
.cover-art img { position: absolute; right: 2px; top: 3px; width: 286px; max-width: 86%; border-radius: 36px; transform: rotate(4.1deg); box-shadow: 0 52px 80px rgba(0,0,0,.55), 0 0 0 1px rgba(255,255,255,.23); }
.cover-halo { position: absolute; width: 480px; height: 480px; border-radius: 50%; right: -110px; top: -100px; background: radial-gradient(circle, rgba(170,192,100,.34) 0%, rgba(71,84,40,.23) 35%, rgba(20,22,16,0) 69%); filter: blur(4px); }
.cover-ring { position: absolute; border: 1px solid rgba(221,251,103,.25); border-radius: 50%; }
.cover-ring.r1 { width: 400px; height: 400px; right: -28px; top: -55px; }
.cover-ring.r2 { width: 560px; height: 560px; right: -106px; top: -135px; border-color: rgba(221,251,103,.11); }
.cover-bottom { display: flex; justify-content: space-between; gap: 24px; margin-top: 40px; position: relative; z-index: 2; font-size: 10px; letter-spacing: .08em; color: rgba(255,255,255,.36); }
.toc-page { padding: 70px 76px 56px; background: #fcfaf5; }
.toc-kicker { font-size: 11px; font-weight: 800; letter-spacing: .19em; color: #77883d; margin-bottom: 10px; }
.toc-heading { display: flex; align-items: flex-end; justify-content: space-between; gap: 24px; border-bottom: 1px solid #d9d4c7; padding-bottom: 22px; margin-bottom: 12px; }
.toc-heading h1 { margin: 0; font-size: 46px; letter-spacing: -.05em; line-height: 1; }
.toc-heading p { margin: 0; text-align: right; font-size: 13px; color: #77736a; line-height: 1.6; }
.toc-row { display: flex; align-items: baseline; gap: 14px; text-decoration: none; color: #1a1c16; padding: 15px 0; border-bottom: 1px solid #e6e1d5; }
.toc-row:hover .toc-title { color: #4a6622; }
.toc-num { width: 27px; flex: 0 0 27px; font-family: "SF Mono", ui-monospace, monospace; font-size: 11px; color: #8b9a5a; font-weight: 700; }
.toc-main { display: flex; flex-direction: column; gap: 4px; }
.toc-title { font-size: 18px; font-weight: 750; letter-spacing: -.025em; }
.toc-desc { font-size: 11.5px; color: #817e74; }
.toc-dots { display: none; }
.toc-pg { display: none; }
.toc-notes { display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-top: 26px; }
.toc-note { background: #f0ede4; border: 1px solid #e0dbce; border-radius: 13px; padding: 14px 16px; font-size: 11px; line-height: 1.65; color: #625f56; }
.toc-note b { display: block; font-size: 11px; color: #24261f; margin-bottom: 4px; letter-spacing: .02em; }
.toc-paths { display: flex; flex-wrap: wrap; gap: 10px 22px; margin-top: 20px; font-size: 11.5px; color: #6f6c63; }
.toc-paths b { color: #20221b; margin-right: 2px; }
.toc-folio { display: none; }
.content { padding: 20px 72px 86px; }
.shot-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 26px 18px; margin: 28px 0 34px; }
.shot { margin: 0; }
.shot img { display: block; width: 100%; border-radius: 16px; box-shadow: 0 14px 32px rgba(24, 22, 15, .13), 0 0 0 1px rgba(20,20,15,.05); }
.shot figcaption { font-size: 11px; line-height: 1.62; color: #69665c; margin-top: 12px; padding: 0 2px; }
.shot figcaption b { display: block; font-size: 11.5px; color: #1d1f19; margin-bottom: 2px; letter-spacing: -.01em; }
.content h2 { margin-top: 16mm; }
.content h2:first-of-type { margin-top: 0; }
.content table { font-size: 12px; }
.content blockquote { font-size: 13px; }
.content .figure-wrap { margin: 24px 0 36px; }
@media (max-width: 900px) {
  .cover { padding: 34px 26px 26px; min-height: 0; }
  .cover-main { grid-template-columns: 1fr; margin-top: 40px; }
  .cover-art { display: none; }
  .cover-bottom { flex-direction: column; gap: 8px; margin-top: 36px; }
  .toc-page { padding: 38px 24px 32px; }
  .toc-heading { flex-direction: column; align-items: flex-start; gap: 12px; }
  .toc-heading p { text-align: left; }
  .toc-notes { grid-template-columns: 1fr; }
  .content { padding: 8px 20px 54px; }
  .shot-grid { grid-template-columns: repeat(2, 1fr); gap: 20px 12px; }
  .content h2 { font-size: 26px; }
  .content table { display: block; overflow-x: auto; font-size: 12px; }
  .web-bar { flex-direction: column; align-items: flex-start; gap: 6px; }
  .web-bar .wb-right { flex-wrap: wrap; gap: 12px; }
}
@media (max-width: 560px) {
  body { padding: 12px 8px 30px; }
  .screen-shell { border-radius: 18px; }
  .shot-grid { grid-template-columns: 1fr; }
  .toc-row { gap: 8px; }
  .toc-title { font-size: 16px; }
  .content { padding: 4px 16px 40px; }
}
""".strip()


PRINT_CSS = """
@page { size: A4; margin: 19mm 17mm 17mm 17mm; }
@page landscape { size: A4 landscape; margin: 12mm 14mm 12mm 14mm; }
@page :first { margin-top: 19mm; }
html, body { background: #fcfaf5 !important; }
body { font-size: 10.2pt; line-height: 1.72; margin: 0; }
.toc-page { break-after: page; padding: 2mm 0 0; background: transparent; }
.toc-kicker { font-size: 8pt; letter-spacing: .19em; color: #76863b; margin-bottom: 2mm; font-weight: 800; }
.toc-heading { display: flex; align-items: flex-end; justify-content: space-between; gap: 10mm; border-bottom: .4mm solid #d4cfc1; padding-bottom: 4mm; margin-bottom: 1.5mm; }
.toc-heading h1 { margin: 0; font-size: 32pt; letter-spacing: -.05em; line-height: 1; }
.toc-heading p { margin: 0; text-align: right; font-size: 9pt; color: #77736a; line-height: 1.55; }
.toc-row { display: flex; align-items: baseline; gap: 3mm; padding: 3.1mm 0; border-bottom: .25mm solid #e2ddd0; text-decoration: none; color: #191b15; }
.toc-num { width: 7mm; flex: 0 0 7mm; font-family: "SF Mono", ui-monospace, monospace; font-size: 7.5pt; color: #85964e; font-weight: 700; }
.toc-main { display: flex; flex-direction: column; gap: .7mm; min-width: 0; }
.toc-title { font-size: 12.2pt; font-weight: 750; letter-spacing: -.025em; }
.toc-desc { font-size: 8.2pt; color: #807c72; }
.toc-dots { display: block; flex: 1 1 auto; min-width: 6mm; border-bottom: .3mm dotted #bdb7a8; margin: 0 1.8mm 1.1mm; }
.toc-pg { display: block; flex: 0 0 8mm; text-align: right; font-family: "SF Mono", ui-monospace, monospace; font-size: 9pt; font-weight: 700; color: #3d4e22; }
.toc-notes { display: grid; grid-template-columns: 1fr 1fr; gap: 3.5mm; margin-top: 5mm; }
.toc-note { background: #f0ede4; border: .25mm solid #dfd9cb; border-radius: 2.5mm; padding: 3mm 3.5mm; font-size: 7.6pt; line-height: 1.62; color: #5f5c53; }
.toc-note b { display: block; font-size: 8pt; color: #22241d; margin-bottom: 1mm; }
.toc-paths { display: flex; flex-wrap: wrap; gap: 2mm 6mm; margin-top: 4.5mm; font-size: 8pt; color: #6e6b61; }
.toc-paths b { color: #1f211b; }
.toc-folio { margin-top: 3mm; font-size: 7pt; color: #99958a; }
.content { padding: 0; }
.content h2 { break-before: auto; break-after: avoid; margin: 12mm 0 5.5mm; padding-top: 6mm; font-size: 21pt; }
.content h2:first-of-type { margin-top: 0; }
.content h2::before { width: 12mm; height: 3.2px; }
.content h3 { font-size: 13.6pt; margin: 7mm 0 2.2mm; break-after: avoid; }
.content p { margin-bottom: 2.8mm; }
.content table { font-size: 8.2pt; line-height: 1.56; margin: 2.6mm 0 5mm; }
.content th { padding: 4px 5px; }
.content td { padding: 4px 5px; }
.content blockquote { font-size: 8.9pt; margin: 3.5mm 0 4.5mm; padding: 3mm 4.2mm; break-inside: avoid; }
.content pre { font-size: 7.4pt; margin: 2.5mm 0 4mm; padding: 3.2mm 4mm; }
.content .refs p { font-size: 7.9pt; line-height: 1.62; margin-bottom: 2.3mm; }
.content img { max-width: 100%; }
.figure-wrap {
  page: landscape; break-before: page; break-after: page;
  margin: 0; padding: 0; display: flex; flex-direction: column; justify-content: center;
  height: 174mm;
}
.figure-wrap img { width: 100%; max-height: 151mm; object-fit: contain; border-radius: 0; box-shadow: none; }
.figure-wrap figcaption { font-size: 8pt; margin-top: 2.5mm; color: #646157; }
.shot-set {
  page: landscape; break-before: page; break-after: page;
  display: flex; justify-content: center; align-items: flex-start; gap: 6mm;
  height: 175mm; padding-top: 2mm;
}
.shot { flex: 1 1 0; max-width: 31%; margin: 0; }
.shot img { display: block; height: 149mm; width: auto; max-width: 100%; margin: 0 auto; border-radius: 4.5mm; box-shadow: 0 5mm 11mm rgba(24, 22, 15, .16); }
.shot figcaption { font-size: 7.7pt; line-height: 1.55; color: #5f5c53; margin-top: 3mm; padding: 0 2mm; }
.shot figcaption b { display: block; font-size: 8.3pt; color: #1c1e18; margin-bottom: .8mm; }
a { color: #38511c; text-decoration: none; }
.content a { text-decoration: underline; text-decoration-color: rgba(72,100,35,.35); }
""".strip()


# ---------------------------------------------------------------------------
# Document wrappers
# ---------------------------------------------------------------------------


def screen_html() -> str:
    body = md_to_html(BODY_MD)
    # For browser reading, keep a single responsive grid; no page numbers.
    toc = toc_markup("screen", {})
    return f"""<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>NikonLink · 为尼康 Z 30 打造的手机影像伴侣 · 设计文档 v0.2</title>
<meta name="description" content="NikonLink 产品与技术设计文档 v0.2：为尼康 Z 30 打造的本地优先手机影像伴侣，个人自用 Android 单端方案。">
<style>{BASE_CSS}
{SCREEN_CSS}</style>
</head>
<body>
<div class="web-bar">
  <div class="wb-left"><i></i>NikonLink · 产品与技术设计文档</div>
  <div class="wb-right"><span>v0.2 · 个人自用版 · 2026-12-21</span><a href="#toc">目录</a><a href="#summary">一页读懂</a></div>
</div>
<div class="screen-shell">
{cover_markup(True)}
{toc}
<main class="content">
{body}
</main>
</div>
</body>
</html>"""


def body_print_html(pages: dict[str, int]) -> str:
    body = md_to_html(BODY_MD)
    body = shot_sets(body)
    toc = toc_markup("pdf", pages)
    return f"""<!doctype html>
<html lang="zh-CN">
<head><meta charset="utf-8"><title>NikonLink 设计文档 v0.2</title>
<style>{BASE_CSS}
{PRINT_CSS}</style></head>
<body>
{toc}
<main class="content">
{body}
</main>
</body></html>"""


def cover_print_html() -> str:
    return f"""<!doctype html>
<html lang="zh-CN"><head><meta charset="utf-8"><title>NikonLink 设计文档 v0.2 · 封面</title>
<style>{COVER_CSS}</style></head><body>{cover_markup(False)}</body></html>"""


HEADER_TEMPLATE = f"""
<div style="width:100%;font-size:7px;line-height:1;color:#969286;padding:0 17mm;font-family:-apple-system,BlinkMacSystemFont,'PingFang SC','Noto Sans SC',sans-serif;display:flex;justify-content:space-between;align-items:center;">
  <span style="letter-spacing:.08em;">NIKONLINK&nbsp;&nbsp;·&nbsp;&nbsp;产品与技术设计文档&nbsp;&nbsp;·&nbsp;&nbsp;{VERSION}</span>
  <span>2026-12-21&nbsp;&nbsp;·&nbsp;&nbsp;个人自用版</span>
</div>
"""

FOOTER_TEMPLATE = f"""
<div style="width:100%;font-size:7px;line-height:1;color:#969286;padding:0 17mm;font-family:-apple-system,BlinkMacSystemFont,'PingFang SC','Noto Sans SC',sans-serif;display:flex;justify-content:space-between;align-items:center;">
  <span>个人自用项目&nbsp;&nbsp;·&nbsp;&nbsp;非尼康官方产品</span>
  <span><span class="pageNumber"></span>&nbsp;&nbsp;/&nbsp;&nbsp;<span class="totalPages"></span></span>
</div>
"""


# ---------------------------------------------------------------------------
# Build / page mapping
# ---------------------------------------------------------------------------


def normalize_text(text: str) -> str:
    t = unicodedata.normalize("NFKC", text or "")
    t = re.sub(r"\s+", "", t)
    return t


def extract_pages(pdf_path: Path) -> list[str]:
    from pypdf import PdfReader

    reader = PdfReader(str(pdf_path))
    return [normalize_text(p.extract_text() or "") for p in reader.pages]


def map_pages(pdf_path: Path) -> dict[str, int]:
    pages = extract_pages(pdf_path)
    mapping: dict[str, int] = {}
    start = 1
    for entry in TOC_ENTRIES:
        needle = normalize_text(entry["search"])
        for i in range(start, len(pages)):
            if needle and needle in pages[i]:
                mapping[entry["id"]] = i + 1
                start = i
                break
    return mapping


def render_cover(browser, out_path: Path) -> None:
    page = browser.new_page(viewport={"width": 794, "height": 1123})
    page.set_content(cover_print_html(), wait_until="load")
    page.evaluate("document.fonts.ready")
    page.wait_for_timeout(150)
    page.pdf(
        path=str(out_path),
        format="A4",
        print_background=True,
        margin={"top": "0", "bottom": "0", "left": "0", "right": "0"},
        prefer_css_page_size=False,
    )
    page.close()


def render_body(browser, html_text: str, out_path: Path) -> None:
    page = browser.new_page(viewport={"width": 1200, "height": 1600})
    page.set_content(html_text, wait_until="load")
    page.evaluate("document.fonts.ready")
    page.wait_for_timeout(250)
    page.pdf(
        path=str(out_path),
        prefer_css_page_size=True,
        print_background=True,
        display_header_footer=True,
        header_template=HEADER_TEMPLATE,
        footer_template=FOOTER_TEMPLATE,
    )
    page.close()


def merge_pdfs(cover_pdf: Path, body_pdf: Path, mapping: dict[str, int], final_pdf: Path) -> None:
    from pypdf import PdfReader, PdfWriter
    from pypdf.constants import PageLabelStyle

    writer = PdfWriter()
    writer.append(str(cover_pdf))
    writer.append(str(body_pdf))
    # Cover is unnumbered; body folios match the printed/TOC page numbers.
    writer.set_page_label(0, 0, prefix="Cover")
    writer.set_page_label(1, len(writer.pages) - 1, style=PageLabelStyle.DECIMAL, start=1)
    writer.add_metadata(
        {
            "/Title": f"NikonLink：为尼康 Z 30 打造的手机影像伴侣 — 产品与技术设计文档 {VERSION}",
            "/Author": "NikonLink · 个人自用项目",
            "/Subject": f"Nikon Z 30 SnapBridge 替代方案 · 产品与技术设计文档 {VERSION}",
            "/Keywords": "Nikon Z 30, SnapBridge, NX MobileAir, PTP/IP, 设计文档, NikonLink",
            "/Creator": "NikonLink design doc build",
        }
    )
    # Add top-level bookmarks. The cover is page 0; body printed page N is index N.
    for entry in TOC_ENTRIES:
        pg = mapping.get(entry["id"])
        if pg:
            writer.add_outline_item(title=entry["title"], page_number=pg)
    with final_pdf.open("wb") as f:
        writer.write(f)


def main() -> None:
    BUILD.mkdir(parents=True, exist_ok=True)
    try:
        import pypdf  # noqa: F401
    except Exception as exc:  # pragma: no cover
        raise SystemExit(
            "pypdf is required for page numbers/merge. "
            "Install it (e.g. pip install pypdf) or set PYTHONPATH."
        ) from exc

    print("building screen html …")
    HTML_PATH.write_text(screen_html(), encoding="utf-8")
    print(f"wrote {HTML_PATH} ({HTML_PATH.stat().st_size / 1024:.0f} KB)")

    with sync_playwright() as p:
        browser = p.chromium.launch()

        cover_pdf = BUILD / "cover.pdf"
        body_pdf = BUILD / "body.pdf"
        body_pass2 = BUILD / "body-pass2.pdf"

        print("rendering cover …")
        render_cover(browser, cover_pdf)

        print("rendering body (pass 1) …")
        render_body(browser, body_print_html({}), body_pdf)
        mapping = map_pages(body_pdf)
        print("mapped pages:", mapping)
        missing = [e["id"] for e in TOC_ENTRIES if e["id"] not in mapping]
        if missing:
            print("WARNING: pages not mapped:", missing, file=sys.stderr)

        print("rendering body (pass 2, with TOC page numbers) …")
        render_body(browser, body_print_html(mapping), body_pass2)
        mapping2 = map_pages(body_pass2)
        if mapping2 != mapping:
            print("page mapping changed after adding folios:", mapping2)
            mapping = mapping2
            print("rendering body (pass 3) …")
            render_body(browser, body_print_html(mapping), body_pdf)
        else:
            shutil.copyfile(body_pass2, body_pdf)

        browser.close()

    merge_pdfs(cover_pdf, body_pdf, mapping, PDF_PATH)
    print(f"wrote {PDF_PATH} ({PDF_PATH.stat().st_size / 1024:.0f} KB)")

    # Post-build assertions.
    from pypdf import PdfReader

    r = PdfReader(str(PDF_PATH))
    print(f"final pdf pages: {len(r.pages)}, outline items: {len(r.outline)}")
    sizes = [round(float(p.mediabox.width)) for p in r.pages]
    print("page widths:", {w: sizes.count(w) for w in sorted(set(sizes))})


if __name__ == "__main__":
    main()
