#!/usr/bin/env python3
"""Generate dark AMOLED circular launcher icons for the Huawei Watch GT 2 Pro app.

Produces pure RGBA PNGs using only the Python standard library:
- 114x114 icon.png
- 41x41 icon_small.png (required by OpenHarmony lite installer; missing it triggers error 103)
"""
from __future__ import annotations

import math
import os
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
MEDIA_DIR = ROOT / "watch-app" / "entry" / "src" / "main" / "resources" / "base" / "media"


def _png_chunk(tag: bytes, data: bytes) -> bytes:
    return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)


def write_png(path: Path, width: int, height: int, rgba: bytes) -> None:
    raw = bytearray()
    stride = width * 4
    for y in range(height):
        raw.append(0)
        start = y * stride
        raw.extend(rgba[start : start + stride])
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(raw), level=9)
    png = b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(png)


def _blend(dst: tuple[float, float, float, float], src: tuple[float, float, float, float], alpha: float) -> tuple[float, float, float, float]:
    a = max(0.0, min(1.0, alpha))
    if a <= 0.0:
        return dst
    return (
        dst[0] * (1.0 - a) + src[0] * a,
        dst[1] * (1.0 - a) + src[1] * a,
        dst[2] * (1.0 - a) + src[2] * a,
        max(dst[3], a * 255.0),
    )


def render_icon(size: int) -> bytes:
    buf = bytearray(size * size * 4)
    cx = (size - 1) / 2.0
    cy = (size - 1) / 2.0
    radius = size * 0.47
    ring_outer = size * 0.415
    ring_inner = size * 0.315
    aa = max(1.0, size / 70.0)

    bg = (11.0, 18.0, 32.0, 255.0)         # #0B1220
    ring_bg = (31.0, 41.0, 55.0, 255.0)    # #1F2937
    cyan = (56.0, 189.0, 248.0, 255.0)     # #38BDF8 (LibreGlance)
    emerald = (52.0, 211.0, 153.0, 255.0)  # #34D399 (MarstekBeyond)
    white = (248.0, 250.0, 252.0, 255.0)   # #F8FAFC

    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            dist = math.hypot(dx, dy)
            if dist > radius + aa:
                continue

            disc_cov = max(0.0, min(1.0, (radius + 0.5 - dist) / aa))
            px = (bg[0], bg[1], bg[2], 255.0 * disc_cov)

            # Subtle dark ring track
            if ring_inner - aa <= dist <= ring_outer + aa:
                ring_cov = min(
                    max(0.0, min(1.0, (dist - (ring_inner - 0.5)) / aa)),
                    max(0.0, min(1.0, (ring_outer + 0.5 - dist) / aa)),
                )
                px = _blend(px, ring_bg, ring_cov * 0.85)

                angle = math.degrees(math.atan2(dy, dx))
                # Upper arc (-165 to -15 deg): cyan; lower arc (15 to 165 deg): emerald
                if -165.0 <= angle <= -15.0:
                    arc_cov = ring_cov
                    px = _blend(px, cyan, arc_cov)
                elif 15.0 <= angle <= 165.0:
                    arc_cov = ring_cov
                    px = _blend(px, emerald, arc_cov)

            # Center horizontal divider bar + twin dots (glucose drop + solar spark motif)
            nx = dx / size
            ny = dy / size

            # Top droplet / circle
            d_top = math.hypot(nx, ny + 0.105)
            if d_top <= 0.085 + (aa / size):
                cov = max(0.0, min(1.0, (0.085 - d_top) * size / aa + 0.5))
                px = _blend(px, cyan, cov)

            # Middle subtle divider
            if abs(ny) <= 0.018 and abs(nx) <= 0.18:
                px = _blend(px, white, 0.75)

            # Bottom rounded bar
            if 0.06 <= ny <= 0.15 and abs(nx) <= 0.145:
                px = _blend(px, emerald, 0.95)

            idx = (y * size + x) * 4
            buf[idx] = int(max(0, min(255, round(px[0]))))
            buf[idx + 1] = int(max(0, min(255, round(px[1]))))
            buf[idx + 2] = int(max(0, min(255, round(px[2]))))
            buf[idx + 3] = int(max(0, min(255, round(px[3]))))

    return bytes(buf)


def render_themed_icon(size: int, primary: tuple[float, float, float, float], secondary: tuple[float, float, float, float], style: str) -> bytes:
    buf = bytearray(size * size * 4)
    cx = (size - 1) / 2.0
    cy = (size - 1) / 2.0
    radius = size * 0.47
    ring_outer = size * 0.415
    ring_inner = size * 0.315
    aa = max(1.0, size / 70.0)
    bg = (11.0, 18.0, 32.0, 255.0)
    ring_bg = (31.0, 41.0, 55.0, 255.0)

    for y in range(size):
        for x in range(size):
            dx = x - cx
            dy = y - cy
            dist = math.hypot(dx, dy)
            if dist > radius + aa:
                continue
            disc_cov = max(0.0, min(1.0, (radius + 0.5 - dist) / aa))
            px = (bg[0], bg[1], bg[2], 255.0 * disc_cov)
            if ring_inner - aa <= dist <= ring_outer + aa:
                ring_cov = min(
                    max(0.0, min(1.0, (dist - (ring_inner - 0.5)) / aa)),
                    max(0.0, min(1.0, (ring_outer + 0.5 - dist) / aa)),
                )
                px = _blend(px, ring_bg, ring_cov * 0.85)
                px = _blend(px, primary, ring_cov * 0.95)
            nx = dx / size
            ny = dy / size
            if style == "libre":
                d_drop = math.hypot(nx, ny)
                if d_drop <= 0.14 + (aa / size):
                    cov = max(0.0, min(1.0, (0.14 - d_drop) * size / aa + 0.5))
                    px = _blend(px, secondary, cov)
            elif style == "sleep":
                # Crescent moon motif (outer circle minus offset inner circle)
                d_moon = math.hypot(nx + 0.02, ny)
                d_cut = math.hypot(nx - 0.075, ny + 0.045)
                if d_moon <= 0.175 + (aa / size) and d_cut >= 0.135 - (aa / size):
                    cov_out = max(0.0, min(1.0, (0.175 - d_moon) * size / aa + 0.5))
                    cov_in = max(0.0, min(1.0, (d_cut - 0.135) * size / aa + 0.5))
                    px = _blend(px, secondary, cov_out * cov_in)
            elif style == "market":
                # Three ascending market bars motif
                if (-0.17 <= nx <= -0.09 and -0.02 <= ny <= 0.16) or \
                   (-0.04 <= nx <= 0.04 and -0.09 <= ny <= 0.16) or \
                   (0.09 <= nx <= 0.17 and -0.17 <= ny <= 0.16):
                    px = _blend(px, secondary, 0.96)
            else:
                if abs(nx) <= 0.18 and abs(ny) <= 0.11:
                    px = _blend(px, secondary, 0.95)
                elif 0.18 < nx <= 0.23 and abs(ny) <= 0.055:
                    px = _blend(px, primary, 0.95)
            idx = (y * size + x) * 4
            buf[idx] = int(max(0, min(255, round(px[0]))))
            buf[idx + 1] = int(max(0, min(255, round(px[1]))))
            buf[idx + 2] = int(max(0, min(255, round(px[2]))))
            buf[idx + 3] = int(max(0, min(255, round(px[3]))))
    return bytes(buf)


def main() -> None:
    targets = [
        (MEDIA_DIR / "icon.png", 114, render_icon),
        (MEDIA_DIR / "icon_small.png", 41, render_icon),
    ]
    for path, size, fn in targets:
        write_png(path, size, size, fn(size))
        print(f"Generated {path} ({size}x{size})")

    libre_media = ROOT / "watch-app-libre" / "entry" / "src" / "main" / "resources" / "base" / "media"
    if libre_media.parent.parent.parent.is_dir():
        for name, sz in (("icon.png", 114), ("icon_small.png", 41)):
            p = libre_media / name
            write_png(p, sz, sz, render_themed_icon(sz, (56.0, 189.0, 248.0, 255.0), (52.0, 211.0, 153.0, 255.0), "libre"))
            print(f"Generated {p} ({sz}x{sz})")

    marstek_media = ROOT / "watch-app-marstek" / "entry" / "src" / "main" / "resources" / "base" / "media"
    if marstek_media.parent.parent.parent.is_dir():
        for name, sz in (("icon.png", 114), ("icon_small.png", 41)):
            p = marstek_media / name
            write_png(p, sz, sz, render_themed_icon(sz, (251.0, 191.0, 36.0, 255.0), (52.0, 211.0, 153.0, 255.0), "marstek"))
            print(f"Generated {p} ({sz}x{sz})")

    sleep_media = ROOT / "watch-app-sleep" / "entry" / "src" / "main" / "resources" / "base" / "media"
    if sleep_media.parent.parent.parent.is_dir():
        for name, sz in (("icon.png", 114), ("icon_small.png", 41)):
            p = sleep_media / name
            write_png(p, sz, sz, render_themed_icon(sz, (129.0, 140.0, 248.0, 255.0), (56.0, 189.0, 248.0, 255.0), "sleep"))
            print(f"Generated {p} ({sz}x{sz})")

    market_media = ROOT / "watch-app-market" / "entry" / "src" / "main" / "resources" / "base" / "media"
    if market_media.parent.parent.parent.is_dir():
        for name, sz in (("icon.png", 114), ("icon_small.png", 41)):
            p = market_media / name
            write_png(p, sz, sz, render_themed_icon(sz, (52.0, 211.0, 153.0, 255.0), (56.0, 189.0, 248.0, 255.0), "market"))
            print(f"Generated {p} ({sz}x{sz})")


if __name__ == "__main__":
    main()
