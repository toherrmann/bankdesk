#!/usr/bin/env python3
"""
Erzeugt die winget-Manifeste von BankDesk (Feature 44) aus den Vorlagen in diesem Ordner.

    manifest.py --msi BankDesk-1.2.0-windows-x64.msi --version 1.2.0 --out build/winget [--url URL] [--date JJJJ-MM-TT]

Produktcode und Upgrade-Code kommen aus der Property-Tabelle des MSI (gelesen mit 7-Zip, unter Linux und auf den
Windows-Runnern vorhanden), die SHA256 aus der Datei. Ohne --url gilt die Adresse im GitHub-Release. Ausgabe:
<out>/<version>/TorstenHerrmann.BankDesk*.yaml, der Aufbau, den `winget validate` und winget-pkgs erwarten.
"""
import argparse
import datetime
import hashlib
import shutil
import struct
import subprocess
import sys
import tempfile
from pathlib import Path
from string import Template

HERE = Path(__file__).resolve().parent
IDENTIFIER = "TorstenHerrmann.BankDesk"
UPGRADE_CODE = "{6F0F3C55-5A2E-4F3B-9D43-1B6C1C9A7E31}"  # --win-upgrade-uuid in build.gradle.kts
SCHEMA = {
    "": "version",
    ".installer": "installer",
    ".locale.en-US": "defaultLocale",
    ".locale.de-DE": "locale",
}


def msi_properties(msi: Path) -> dict:
    """Property-Tabelle eines MSI (Strings aus _StringPool/_StringData, Spalten nacheinander gespeichert)."""
    seven = shutil.which("7z") or shutil.which("7z.exe") or r"C:\Program Files\7-Zip\7z.exe"
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run([seven, "x", "-y", "-tCompound", f"-o{tmp}", str(msi),
                        "!Property", "!_StringPool", "!_StringData"],
                       check=True, stdout=subprocess.DEVNULL)
        pool = (Path(tmp) / "!_StringPool").read_bytes()
        data = (Path(tmp) / "!_StringData").read_bytes()
        table = (Path(tmp) / "!Property").read_bytes()
    header = struct.unpack_from("<I", pool, 0)[0]
    size = 3 if header & 0x80000000 else 2  # Breite eines String-Verweises
    codepage = header & 0x7FFFFFFF  # Zeichensatz der Zeichenketten, 0 = neutral (ASCII)
    encoding = f"cp{codepage}" if codepage else "ascii"
    strings, offset, i = [None], 0, 4
    while i < len(pool):
        length, refs = struct.unpack_from("<HH", pool, i)
        i += 4
        if length == 0 and refs != 0:  # lange Zeichenkette: Länge im nächsten Eintrag
            length = struct.unpack_from("<I", pool, i)[0]
            i += 4
        strings.append(data[offset:offset + length].decode(encoding, "replace"))
        offset += length
    rows = len(table) // (2 * size)

    def column(c):
        return [int.from_bytes(table[(c * rows + r) * size:(c * rows + r + 1) * size], "little") for r in range(rows)]

    return {strings[k]: strings[v] for k, v in zip(column(0), column(1))}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--msi", required=True, type=Path)
    parser.add_argument("--version", required=True)
    parser.add_argument("--out", required=True, type=Path)
    parser.add_argument("--url")
    parser.add_argument("--date", default=datetime.date.today().isoformat())
    args = parser.parse_args()

    props = msi_properties(args.msi)
    if props.get("ProductVersion") != args.version:
        sys.exit(f"MSI hat Version {props.get('ProductVersion')}, erwartet {args.version}")
    if props.get("UpgradeCode", "").upper() != UPGRADE_CODE:
        sys.exit(f"MSI hat Upgrade-Code {props.get('UpgradeCode')}, erwartet {UPGRADE_CODE}")
    values = {
        "version": args.version,
        "product_code": props["ProductCode"],
        "upgrade_code": props["UpgradeCode"],
        "sha256": hashlib.sha256(args.msi.read_bytes()).hexdigest().upper(),
        "url": args.url or ("https://github.com/toherrmann/bankdesk/releases/download/"
                            f"v{args.version}/BankDesk-{args.version}-windows-x64.msi"),
        "release_date": args.date,
    }

    target = args.out / args.version
    target.mkdir(parents=True, exist_ok=True)
    for suffix, kind in SCHEMA.items():
        name = f"{IDENTIFIER}{suffix}.yaml"
        body = (HERE / name).read_text(encoding="utf-8")
        body = "\n".join(line for line in body.splitlines() if not line.startswith("#"))  # Vorlagen-Hinweis
        header = ("# Created with BankDesk src/packaging/winget/manifest.py\n"
                  "# yaml-language-server: $schema=https://aka.ms/winget-manifest."
                  f"{kind}.1.10.0.schema.json\n\n")
        (target / name).write_text(header + Template(body).substitute(values) + "\n", encoding="utf-8")
    print(f"{target}: Produktcode {values['product_code']}, SHA256 {values['sha256']}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
