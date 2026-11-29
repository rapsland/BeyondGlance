#!/usr/bin/env python3
"""Trigger BeyondGlance Watch BLE auto-connect via ADB and capture the GT 2 Pro UDID."""
from __future__ import annotations

import argparse
import queue
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_ADB = r"C:\Users\Rapsland\AppData\Local\Android\Sdk\platform-tools\adb.exe"
DEFAULT_SERIAL = "IFD6XCNBGE9LIRTS"
UDID_RE = re.compile(r"WATCH_UDID=([0-9A-Fa-f]{64})")


def run_adb(adb: str, serial: str, *args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run([adb, "-s", serial, *args], text=True, capture_output=True)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default=DEFAULT_ADB)
    parser.add_argument("--serial", default=DEFAULT_SERIAL)
    parser.add_argument("--timeout", type=int, default=35)
    parser.add_argument("--address", default="")
    args = parser.parse_args()

    run_adb(args.adb, args.serial, "logcat", "-c")

    start_cmd = [
        args.adb,
        "-s",
        args.serial,
        "shell",
        "am",
        "start",
        "-a",
        "de.rapsland.huaweiwatch.ACTION_AUTO_CONNECT",
        "-n",
        "de.rapsland.huaweiwatch/.ui.MainActivity",
    ]
    if args.address:
        start_cmd.extend(["--es", "address", args.address])

    res = subprocess.run(start_cmd, text=True, capture_output=True)
    if res.returncode != 0:
        print(res.stdout, res.stderr, file=sys.stderr)
        return 1

    proc = subprocess.Popen(
        [args.adb, "-s", args.serial, "logcat", "-v", "brief", "BeyondGlanceCLI:I", "*:S"],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    )

    line_q: queue.Queue[str | None] = queue.Queue()

    def reader() -> None:
        assert proc.stdout is not None
        for raw in proc.stdout:
            line_q.put(raw.rstrip())
        line_q.put(None)

    threading.Thread(target=reader, daemon=True).start()

    udid: str | None = None
    paired = False
    deadline = time.monotonic() + args.timeout

    try:
        while True:
            rem = deadline - time.monotonic()
            if rem <= 0:
                break
            try:
                line = line_q.get(timeout=min(1.0, rem))
            except queue.Empty:
                continue
            if line is None:
                break
            if not line or line.startswith("--------- beginning"):
                continue
            print(line)
            m = UDID_RE.search(line)
            if m:
                udid = m.group(1)
                udid_path = ROOT / "signing" / "watch_udid.txt"
                udid_path.parent.mkdir(parents=True, exist_ok=True)
                udid_path.write_text(udid + "\n", encoding="utf-8")
            if "Verbindung verschlüsselt" in line or "HiChain-Pairing aktiv" in line:
                paired = True
                break
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=2)
        except subprocess.TimeoutExpired:
            proc.kill()

    print(f"SUMMARY: udid={udid or 'NONE'} paired={paired}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
