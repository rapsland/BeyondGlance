#!/usr/bin/env python3
"""Generate ECC NIST-P-256 keystore (.p12) and CSR (.csr) using DevEco Studio's hap-sign-tool."""
from __future__ import annotations

import argparse
import os
import secrets
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_DEVECO = Path(os.environ.get("DEVECO_HOME", r"C:\Program Files\Huawei\DevEco Studio"))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--deveco", type=Path, default=DEFAULT_DEVECO, help="DevEco Studio installation path")
    parser.add_argument("--alias", default="beyondglance", help="Key alias")
    parser.add_argument("--subject", default="C=DE,O=Rapsland,OU=BeyondGlance,CN=beyondglance", help="X.509 CSR subject")
    parser.add_argument("--password", default="", help="Keystore password (auto-generated if omitted)")
    parser.add_argument("--force", action="store_true", help="Overwrite existing .p12/.csr")
    args = parser.parse_args()

    java_exe = args.deveco / "jbr" / "bin" / "java.exe"
    sign_tool = args.deveco / "sdk" / "default" / "openharmony" / "toolchains" / "lib" / "hap-sign-tool.jar"
    if not java_exe.is_file() or not sign_tool.is_file():
        print(f"ERROR: DevEco Studio tools not found under {args.deveco}", file=sys.stderr)
        return 1

    signing_dir = ROOT / "signing"
    profiles_dir = signing_dir / "profiles"
    profiles_dir.mkdir(parents=True, exist_ok=True)

    p12_path = signing_dir / f"{args.alias}.p12"
    csr_path = signing_dir / f"{args.alias}.csr"
    pwd_path = signing_dir / "password.txt"
    env_path = signing_dir / "signing.env"

    if p12_path.exists() and not args.force:
        print(f"Keystore already exists: {p12_path} (use --force to regenerate)")
    else:
        password = args.password or secrets.token_urlsafe(16)
        pwd_path.write_text(password, encoding="utf-8")

        subprocess.run(
            [
                str(java_exe),
                "-jar",
                str(sign_tool),
                "generate-keypair",
                "-keyAlias",
                args.alias,
                "-keyAlg",
                "ECC",
                "-keySize",
                "NIST-P-256",
                "-keystoreFile",
                str(p12_path),
                "-keyPwd",
                password,
                "-keystorePwd",
                password,
            ],
            check=True,
        )
        subprocess.run(
            [
                str(java_exe),
                "-jar",
                str(sign_tool),
                "generate-csr",
                "-keyAlias",
                args.alias,
                "-keyPwd",
                password,
                "-keystoreFile",
                str(p12_path),
                "-keystorePwd",
                password,
                "-subject",
                args.subject,
                "-signAlg",
                "SHA256withECDSA",
                "-outFile",
                str(csr_path),
            ],
            check=True,
        )
        print(f"Generated keystore: {p12_path}")
        print(f"Generated CSR:      {csr_path}")

    if not env_path.exists() or args.force:
        env_path.write_text(
            "\n".join(
                [
                    f"SIGN_KEY_ALIAS={args.alias}",
                    f"SIGN_KEYSTORE={args.alias}.p12",
                    f"SIGN_CERT={args.alias}-debug.cer",
                    "SIGN_PASSWORD_FILE=password.txt",
                    "",
                ]
            ),
            encoding="utf-8",
        )
        print(f"Wrote {env_path}")

    print("\nNächste Schritte in Huawei AppGallery Connect (https://developer.huawei.com):")
    print(f"1. Certificates -> New -> Debug -> {csr_path.name} hochladen -> herunterladen als: signing/{args.alias}-debug.cer")
    print("2. Devices -> Add -> Sports watch -> UDID aus der Android-App 'BeyondGlance Watch' (Tab 'GT 2 Pro') einfügen")
    print("3. My projects -> Add app -> HarmonyOS app (Sports watch) -> Package Name: de.rapsland.beyondglance")
    print("4. Profiles -> Add -> Debug -> Zertifikat + Uhr wählen -> speichern als: signing/profiles/de.rapsland.beyondglance.p7b")
    print("5. Danach ausführen: python tools/build_watch_app.py")
    return 0


if __name__ == "__main__":
    sys.exit(main())
