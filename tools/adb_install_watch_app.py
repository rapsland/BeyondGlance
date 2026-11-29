#!/usr/bin/env python3
"""Connect BeyondGlance Watch to GT 2 Pro and install the bundled BeyondGlance.bin via ADB."""
from __future__ import annotations

import queue
import subprocess
import sys
import threading
import time

ADB = r"C:\Users\Rapsland\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SERIAL = "IFD6XCNBGE9LIRTS"


def adb(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run([ADB, "-s", SERIAL, *args], text=True, capture_output=True)


def main() -> int:
    adb("logcat", "-c")
    adb(
        "shell",
        "am",
        "start",
        "-a",
        "de.rapsland.huaweiwatch.ACTION_AUTO_CONNECT",
        "-n",
        "de.rapsland.huaweiwatch/.ui.MainActivity",
    )

    proc = subprocess.Popen(
        [ADB, "-s", SERIAL, "logcat", "-v", "brief", "BeyondGlanceCLI:I", "*:S"],
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
    )
    q: queue.Queue[str | None] = queue.Queue()

    def reader() -> None:
        assert proc.stdout is not None
        for raw in proc.stdout:
            q.put(raw.rstrip())
        q.put(None)

    threading.Thread(target=reader, daemon=True).start()

    install_triggered = False
    deadline = time.monotonic() + 60.0
    exit_code = 1

    try:
        while time.monotonic() < deadline:
            try:
                line = q.get(timeout=1.0)
            except queue.Empty:
                continue
            if line is None:
                break
            if not line or line.startswith("--------- beginning"):
                continue
            print(line)
            if not install_triggered and ("App-Plattform" in line or "Installierte Apps" in line):
                install_triggered = True
                adb(
                    "shell",
                    "am",
                    "start",
                    "-a",
                    "de.rapsland.huaweiwatch.ACTION_INSTALL_BUNDLED",
                    "-n",
                    "de.rapsland.huaweiwatch/.ui.MainActivity",
                )
            if "INSTALLIERT" in line:
                exit_code = 0
                break
            if "FEHLGESCHLAGEN" in line or "App-Installation fehlgeschlagen" in line:
                exit_code = 2
                break
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=2)
        except subprocess.TimeoutExpired:
            proc.kill()

    return exit_code


if __name__ == "__main__":
    sys.exit(main())
