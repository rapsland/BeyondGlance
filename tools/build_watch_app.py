#!/usr/bin/env python3
"""Build, pack, sign (when configured), and verify the GT 2 Pro Lite Wearable app on Windows.

Uses DevEco Studio's OpenHarmony toolchain directly:
  config.json -> manifest.json -> ace-loader (webpack lite) -> restool -> haptobin_tool -> hap-sign-tool
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

from check_watch_bin import check_bin
from make_watch_icons import main as generate_icons

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_DEVECO = Path(os.environ.get("DEVECO_HOME", r"C:\Program Files\Huawei\DevEco Studio"))


def load_env_file(path: Path) -> dict[str, str]:
    values: dict[str, str] = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        k, v = line.split("=", 1)
        values[k.strip()] = v.strip().strip('"').strip("'")
    return values


def run_step(cmd: list[str], cwd: Path | None = None, env: dict[str, str] | None = None) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, cwd=cwd, env=env, text=True, capture_output=True)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app", type=Path, default=ROOT / "watch-app", help="Watch app root folder")
    parser.add_argument("--mode", choices=("debug", "release"), default="release", help="Build mode")
    parser.add_argument("--phone-package", default="de.rapsland.huaweiwatch", help="Android companion package name")
    parser.add_argument("--deveco", type=Path, default=DEFAULT_DEVECO, help="DevEco Studio directory")
    parser.add_argument("--skip-sign", action="store_true", help="Build unsigned .bin only")
    parser.add_argument("--auto-unsigned", action="store_true", help="Fallback to unsigned .bin if signing files are absent")
    parser.add_argument("--legacy-images", action="store_true", help="Strip duplicate *.png.bin images to shrink package size")
    parser.add_argument("--ohos-sdk", type=Path, help="OpenHarmony SDK root (contains js/ and toolchains/); default .sdk/ohos9 if present")
    parser.add_argument("--node", type=Path, help="Node.js executable (Node 16 for the legacy SDK)")
    parser.add_argument("--use-deveco-sdk", action="store_true", help="Force the DevEco Studio bundled SDK instead of .sdk/ohos9")
    args = parser.parse_args()

    app_dir = args.app.resolve()
    src_main = app_dir / "entry" / "src" / "main"
    if not (src_main / "config.json").is_file():
        print(f"ERROR: {src_main / 'config.json'} not found", file=sys.stderr)
        return 1

    # Ensure launcher icons exist
    media_dir = src_main / "resources" / "base" / "media"
    if not (media_dir / "icon.png").is_file() or not (media_dir / "icon_small.png").is_file():
        generate_icons()

    # The GT 2 Pro (API 3) only runs packages compiled by the legacy OpenHarmony 3.2 SDK (API 9)
    # with Node 16. DevEco 6.x output installs fine but freezes the watch at launch.
    legacy_sdk = ROOT / ".sdk" / "ohos9"
    legacy_node = ROOT / ".sdk" / "node16" / "node.exe"
    if args.ohos_sdk:
        sdk_root = args.ohos_sdk.resolve()
    elif legacy_sdk.is_dir() and not args.use_deveco_sdk:
        sdk_root = legacy_sdk
    else:
        sdk_root = args.deveco / "sdk" / "default" / "openharmony"
    ace_loader = sdk_root / "js" / "build-tools" / "ace-loader"
    webpack_js = ace_loader / "node_modules" / "webpack" / "bin" / "webpack.js"
    jerry_snapshot_exe = ace_loader / "bin" / "jerry-snapshot.exe"
    restool_exe = sdk_root / "toolchains" / "restool.exe"
    haptobin_jar = sdk_root / "js" / "build-tools" / "binary-tools" / "haptobin_tool.jar"
    sign_tool_jar = sdk_root / "toolchains" / "lib" / "hap-sign-tool.jar"
    if args.node:
        node_exe = args.node.resolve()
    elif sdk_root == legacy_sdk and legacy_node.is_file():
        node_exe = legacy_node
    else:
        node_exe = args.deveco / "tools" / "node" / "node.exe"
    java_exe = args.deveco / "jbr" / "bin" / "java.exe"
    print(f"SDK: {sdk_root}\nNode: {node_exe}")

    required_tools = [webpack_js, restool_exe, haptobin_jar, sign_tool_jar, node_exe, java_exe]
    if args.mode == "release":
        required_tools.append(jerry_snapshot_exe)
    for required in required_tools:
        if not required.is_file():
            print(f"ERROR: Required DevEco tool missing: {required}", file=sys.stderr)
            return 1

    build_dir = app_dir / "build"
    if build_dir.exists():
        shutil.rmtree(build_dir)

    main_copy = build_dir / "src" / "main"
    manifest_dir = build_dir / "manifest"
    loader_out = build_dir / "loader_out_lite" / "js" / "default"
    cache_dir = build_dir / "cache"
    lite_bin_src = build_dir / "lite_bin_source"
    res_out = build_dir / "res"
    out_dir = build_dir / "out"

    for d in (manifest_dir, loader_out, cache_dir, lite_bin_src, res_out, out_dir):
        d.mkdir(parents=True, exist_ok=True)

    shutil.copytree(src_main, main_copy)

    # Inject phone package into JS bridge
    for js_file in (main_copy / "js").rglob("*.js"):
        content = js_file.read_text(encoding="utf-8")
        if "__BEYONDGLANCE_PHONE_PACKAGE__" in content:
            js_file.write_text(content.replace("__BEYONDGLANCE_PHONE_PACKAGE__", args.phone_package), encoding="utf-8")

    cfg = json.loads((main_copy / "config.json").read_text(encoding="utf-8"))
    compatible_api = int(cfg.get("app", {}).get("apiVersion", {}).get("compatible", 3))
    jerry21_snapshot = ROOT / ".sdk" / "jerry21" / "jerry-snapshot.exe"
    if compatible_api <= 4 and jerry21_snapshot.is_file():
        jerry_snapshot_exe = jerry21_snapshot
    if args.mode == "release":
        print(f"Snapshot tool: {jerry_snapshot_exe}")
        if not jerry_snapshot_exe.is_file():
            print(f"ERROR: Required snapshot tool missing: {jerry_snapshot_exe}", file=sys.stderr)
            return 1
    bundle_name = cfg["app"]["bundleName"]
    app_name = bundle_name
    string_json = main_copy / "resources" / "base" / "element" / "string.json"
    if string_json.is_file():
        for entry in json.loads(string_json.read_text(encoding="utf-8")).get("string", []):
            if entry.get("name") == "app_name" and entry.get("value"):
                app_name = entry["value"].replace("/", "-")

    print(f"== {app_name} ({bundle_name}), mode={args.mode} ==")

    print("1/5 manifest.json")
    ability = cfg["module"]["abilities"][0]
    manifest = {
        "appID": bundle_name,
        "versionName": cfg["app"]["version"]["name"],
        "versionCode": cfg["app"]["version"]["code"],
        "minPlatformVersion": cfg["app"]["apiVersion"]["compatible"],
        "appName": ability.get("label") or ability["name"],
        "deviceType": cfg["module"]["deviceType"],
        "window": True,
        "pages": cfg["module"]["js"][0]["pages"],
        "type": ability["type"],
    }
    manifest_path = manifest_dir / "manifest.json"
    manifest_path.write_text(json.dumps(manifest, indent=2), encoding="utf-8")

    # Copy PNG/JPG resources preserving relative paths for lite image conversion
    res_copy_root = main_copy / "resources"
    for img in res_copy_root.rglob("*"):
        if img.is_file() and img.suffix.lower() in (".png", ".jpg", ".jpeg"):
            rel = img.relative_to(res_copy_root)
            dest = lite_bin_src / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(img, dest)

    print(f"2/5 ace-loader (lite, {args.mode})")
    env = os.environ.copy()
    env["aceModuleRoot"] = str(main_copy / "js" / "default")
    env["aceModuleBuild"] = str(loader_out)
    env["aceManifestPath"] = str(manifest_path)
    env["cachePath"] = str(cache_dir)
    env["img2bin"] = "true"
    env["iconPath"] = str(lite_bin_src)
    env["hapMode"] = "true" if args.mode == "release" else "false"

    res = run_step(
        [
            str(node_exe),
            str(webpack_js),
            "--config",
            "webpack.lite.config.js",
            "--env",
            f"buildMode={args.mode}",
            "--env",
            "deviceType=liteWearable",
        ],
        cwd=ace_loader,
        env=env,
    )
    compile_log = build_dir / "compile.log"
    compile_log.write_text((res.stdout or "") + "\n" + (res.stderr or ""), encoding="utf-8")
    log_text = compile_log.read_text(encoding="utf-8")
    for line in log_text.splitlines():
        if "COMPILE RESULT" in line:
            print("   ", line.strip())

    if "COMPILE RESULT:FAIL" in log_text or not (loader_out / "app.js").is_file():
        print(log_text, file=sys.stderr)
        print(f"ERROR: ace-loader compile failed ({compile_log})", file=sys.stderr)
        return 1

    if args.legacy_images:
        for png_bin in (build_dir / "loader_out_lite").rglob("*.png.bin"):
            png_bin.unlink()

    print("3/5 restool")
    res = run_step(
        [
            str(restool_exe),
            "-i",
            str(main_copy),
            "-p",
            bundle_name,
            "-o",
            str(res_out),
            "-r",
            str(res_out / "ResourceTable.txt"),
            "-j",
            str(main_copy / "config.json"),
            "-f",
        ]
    )
    if res.returncode != 0 or not (res_out / "config.json").is_file():
        print(res.stdout, res.stderr, file=sys.stderr)
        print("ERROR: restool failed", file=sys.stderr)
        return 1

    print("4/5 haptobin")
    lite_source = build_dir / "lite_source"
    lite_entry = lite_source / "assets" / "entry"
    lite_entry.mkdir(parents=True, exist_ok=True)
    shutil.copy2(res_out / "config.json", lite_source / "config.json")
    shutil.copytree(build_dir / "loader_out_lite" / "js", lite_source / "assets" / "js")
    for map_file in (lite_source / "assets" / "js").rglob("*.map"):
        map_file.unlink()
    release_map_dir = lite_source / "assets" / "js" / "default" / "_releaseMap"
    if release_map_dir.exists():
        shutil.rmtree(release_map_dir)

    if args.mode == "release":
        # Physical GT 2 Pro watches run ACE Lite in SnapshotMode (require .bc bytecode, not .js).
        # Run jerry-snapshot synchronously here to avoid ace-loader's async done.tap race.
        for js_file in sorted((lite_source / "assets" / "js").rglob("*.js")):
            lines = [line for line in js_file.read_text(encoding="utf-8").splitlines() if not line.startswith("//# sourceMappingURL=")]
            js_file.write_text("\n".join(lines) + ("\n" if lines else ""), encoding="utf-8")
            bc_file = js_file.with_suffix(".bc")
            snap_res = run_step([str(jerry_snapshot_exe), "generate", "-o", str(bc_file), str(js_file)])
            if snap_res.returncode != 0 or not bc_file.is_file() or bc_file.stat().st_size == 0:
                print(snap_res.stdout, snap_res.stderr, file=sys.stderr)
                print(f"ERROR: jerry-snapshot failed for {js_file}", file=sys.stderr)
                return 1

    shutil.copytree(res_out / "resources", lite_entry / "resources", dirs_exist_ok=True)
    shutil.copytree(lite_bin_src, lite_entry / "resources", dirs_exist_ok=True)
    shutil.copy2(res_out / "resources.index", lite_entry / "resources.index")

    unsigned_bin = out_dir / "unsigned.bin"
    res = run_step(
        [
            str(java_exe),
            "-jar",
            str(haptobin_jar),
            "--project-path",
            str(lite_source),
            "--bin-path",
            str(unsigned_bin),
        ]
    )
    if res.returncode != 0 or not unsigned_bin.is_file():
        print(res.stdout, res.stderr, file=sys.stderr)
        print("ERROR: haptobin failed", file=sys.stderr)
        return 1

    dist_dir = ROOT / "dist"
    dist_dir.mkdir(parents=True, exist_ok=True)

    signing_dir = ROOT / "signing"
    signing_env = signing_dir / "signing.env"
    profile_file = signing_dir / "profiles" / f"{bundle_name}.p7b"

    can_sign = signing_env.is_file() and profile_file.is_file()
    if args.skip_sign or (args.auto_unsigned and not can_sign):
        dist_unsigned = dist_dir / f"{app_name}-unsigned.bin"
        shutil.copy2(unsigned_bin, dist_unsigned)
        print(f"5/5 skipped signing -> {dist_unsigned}")
        _, errors, notes = check_bin(dist_unsigned, allow_unsigned=True)
        for note in notes:
            print("  note:", note)
        for err in errors:
            print("  ERROR:", err)
        print("  RESULT:", "OK" if not errors else "WILL NOT INSTALL")
        return 1 if errors else 0

    if not signing_env.is_file():
        print(f"ERROR: {signing_env} missing. Run 'python tools/setup_signing.py' or pass '--skip-sign'.", file=sys.stderr)
        return 1
    if not profile_file.is_file():
        print(f"ERROR: Debug profile missing: {profile_file}", file=sys.stderr)
        return 1

    cfg_sign = load_env_file(signing_env)
    cert_path = signing_dir / cfg_sign["SIGN_CERT"]
    keystore_path = signing_dir / cfg_sign["SIGN_KEYSTORE"]
    if not cert_path.is_file() or not keystore_path.is_file():
        print(f"ERROR: Signing cert or keystore missing ({cert_path}, {keystore_path})", file=sys.stderr)
        return 1

    if "SIGN_PASSWORD_FILE" in cfg_sign and cfg_sign["SIGN_PASSWORD_FILE"]:
        password = (signing_dir / cfg_sign["SIGN_PASSWORD_FILE"]).read_text(encoding="utf-8").strip()
    else:
        password = cfg_sign["SIGN_PASSWORD"]

    print("5/5 sign")
    signed_bin = out_dir / "signed.bin"
    res = run_step(
        [
            str(java_exe),
            "-jar",
            str(sign_tool_jar),
            "sign-app",
            "-mode",
            "localSign",
            "-keyAlias",
            cfg_sign["SIGN_KEY_ALIAS"],
            "-keyPwd",
            password,
            "-keystoreFile",
            str(keystore_path),
            "-keystorePwd",
            password,
            "-appCertFile",
            str(cert_path),
            "-profileFile",
            str(profile_file),
            "-inFile",
            str(unsigned_bin),
            "-inForm",
            "bin",
            "-signAlg",
            "SHA256withECDSA",
            "-outFile",
            str(signed_bin),
        ]
    )
    if res.returncode != 0 or not signed_bin.is_file():
        print(res.stdout, res.stderr, file=sys.stderr)
        print("ERROR: signing failed", file=sys.stderr)
        return 1

    try:
        _, errors, notes = check_bin(signed_bin, allow_unsigned=False)
    except Exception as exc:
        print(res.stdout, res.stderr, file=sys.stderr)
        print(
            f"ERROR: signed .bin is invalid ({exc}). "
            "Most likely your Huawei AppGallery Connect debug certificate (.cer) or profile (.p7b) has expired "
            "(debug certs/profiles are valid for 14 days). Renew them in AppGallery Connect and re-run.",
            file=sys.stderr,
        )
        return 1

    for note in notes:
        print("  note:", note)
    for err in errors:
        print("  ERROR:", err)
    print("  RESULT:", "OK" if not errors else "WILL NOT INSTALL")
    if errors:
        return 1

    dist_signed = dist_dir / f"{app_name}.bin"
    shutil.copy2(signed_bin, dist_signed)

    assets_dir = ROOT / "android-companion" / "app" / "src" / "main" / "assets"
    assets_dir.mkdir(parents=True, exist_ok=True)
    shutil.copy2(signed_bin, assets_dir / f"{app_name}.bin")

    print(f"Done: {dist_signed}")
    print(f"Bundled in Android assets: {assets_dir / (app_name + '.bin')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
