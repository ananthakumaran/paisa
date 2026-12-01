#!/usr/bin/env python3
"""Download the pinned Termux ARM64 Ledger package and its shared libraries."""

import hashlib
import lzma
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
from pathlib import Path


REPOSITORY = os.environ.get("TERMUX_REPOSITORY", "https://packages.termux.dev/apt/termux-main").rstrip("/")
LEDGER_VERSION = os.environ.get("TERMUX_LEDGER_VERSION", "3.4.1-5")
ANDROID_DIR = Path(__file__).resolve().parent.parent / "android"
OUTPUT = ANDROID_DIR / "app/build/generated/jniLibs/arm64-v8a"
LICENSE_OUTPUT = ANDROID_DIR / "app/build/generated/assets/ledger-licenses"
PREFIX = Path("data/data/com.termux/files/usr")
SYSTEM_LIBRARIES = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so", "libEGL.so", "libGLESv2.so"}


def download(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "Paisa-Android-build/1.0"})
    with urllib.request.urlopen(request, timeout=90) as response:
        return response.read()


def read_index() -> list[dict[str, str]]:
    base = f"{REPOSITORY}/dists/stable/main/binary-aarch64/Packages"
    raw = None
    for suffix, decoder in ((".xz", lzma.decompress), (".gz", __import__("gzip").decompress), ("", lambda value: value)):
        try:
            raw = decoder(download(base + suffix))
            break
        except (urllib.error.URLError, urllib.error.HTTPError, lzma.LZMAError, OSError):
            continue
    if raw is None:
        raise RuntimeError(f"Could not download Termux ARM64 package index from {base}")

    records: list[dict[str, str]] = []
    for paragraph in raw.decode("utf-8").split("\n\n"):
        record: dict[str, str] = {}
        current_key = None
        for line in paragraph.splitlines():
            if line.startswith((" ", "\t")) and current_key:
                record[current_key] += " " + line.strip()
            elif ": " in line:
                current_key, value = line.split(": ", 1)
                record[current_key] = value
        if "Package" in record and "Filename" in record:
            records.append(record)
    return records


def extract_dependencies(value: str) -> list[str]:
    names = []
    for group in value.split(","):
        choices = group.split("|")
        parsed = [re.match(r"\s*([A-Za-z0-9+_.-]+)", choice) for choice in choices]
        names.extend(match.group(1) for match in parsed if match)
        if parsed:
            names.append("|")
    result = []
    group: list[str] = []
    for name in names:
        if name == "|":
            if group:
                result.append("|".join(group))
                group = []
        else:
            group.append(name)
    if group:
        result.append("|".join(group))
    return result


def package_selection(records: list[dict[str, str]]) -> list[dict[str, str]]:
    by_name: dict[str, list[dict[str, str]]] = {}
    for record in records:
        by_name.setdefault(record["Package"], []).append(record)
    for candidates in by_name.values():
        candidates.sort(key=lambda record: (record.get("Architecture") == "aarch64", record.get("Version", "")), reverse=True)

    root_candidates = [item for item in by_name.get("ledger", []) if item.get("Version") == LEDGER_VERSION]
    if not root_candidates:
        available = ", ".join(item.get("Version", "?") for item in by_name.get("ledger", [])) or "none"
        raise RuntimeError(f"Pinned Ledger {LEDGER_VERSION} is unavailable (repository has: {available})")

    selected: dict[str, dict[str, str]] = {}
    pending = [root_candidates[0]]
    while pending:
        record = pending.pop()
        name = record["Package"]
        if name in selected:
            continue
        selected[name] = record
        for dependency_group in extract_dependencies(record.get("Depends", "")):
            if dependency_group == "${shlibs:Depends}":
                continue
            candidates = dependency_group.split("|")
            dependency = next((candidate for candidate in candidates if candidate in by_name), None)
            if dependency is None:
                if any(candidate in SYSTEM_LIBRARIES or candidate in {"libc", "libm", "libdl", "libz"} for candidate in candidates):
                    continue
                raise RuntimeError(f"No Termux package found for dependency {dependency_group!r} of {name}")
            if dependency not in selected:
                pending.append(by_name[dependency][0])
    return sorted(selected.values(), key=lambda item: item["Package"])


def main() -> None:
    records = read_index()
    packages = package_selection(records)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    LICENSE_OUTPUT.mkdir(parents=True, exist_ok=True)

    with tempfile.TemporaryDirectory(prefix="paisa-android-ledger-") as temporary:
        temp = Path(temporary)
        root = temp / "root"
        root.mkdir()
        manifest = []
        for package in packages:
            archive = download(f"{REPOSITORY}/{package['Filename']}")
            digest = hashlib.sha256(archive).hexdigest()
            if digest != package.get("SHA256"):
                raise RuntimeError(f"SHA256 mismatch for {package['Package']}")
            archive_path = temp / f"{package['Package']}.deb"
            archive_path.write_bytes(archive)
            subprocess.run(["dpkg-deb", "-x", str(archive_path), str(root)], check=True)
            manifest.append({"package": package["Package"], "version": package.get("Version", ""), "sha256": digest})

            docs = root / PREFIX / "share/doc" / package["Package"]
            copyright_file = docs / "copyright"
            if copyright_file.is_file():
                shutil.copyfile(copyright_file, LICENSE_OUTPUT / f"{package['Package']}.copyright")

        source_prefix = root / PREFIX
        ledger = source_prefix / "bin/ledger"
        if not ledger.is_file():
            raise RuntimeError("The Termux Ledger package did not contain usr/bin/ledger")
        ledger_header = subprocess.run(["readelf", "-h", str(ledger)], check=True, capture_output=True, text=True).stdout
        ledger_program_headers = subprocess.run(["readelf", "-l", str(ledger)], check=True, capture_output=True, text=True).stdout
        if "Entry point address: 0x0" in ledger_header or "INTERP" not in ledger_program_headers:
            raise RuntimeError("The Termux Ledger CLI is not a runnable Android executable")

        sysroot_lib = source_prefix / "lib"
        so_files = [path for path in sysroot_lib.iterdir() if path.is_file() and re.match(r"^lib.*\.so(?:\..*)?$", path.name)]
        canonical: dict[str, Path] = {}
        for path in sorted(so_files):
            name = re.sub(r"(\.so)(?:\..*)?$", r"\1", path.name)
            if name not in canonical:
                canonical[name] = path

        for name, source in canonical.items():
            shutil.copyfile(source, OUTPUT / name)
        # Keep the executable separate from Ledger's own libledger.so shared library.
        ledger_executable = OUTPUT / "libledger_cli.so"
        shutil.copyfile(ledger, ledger_executable)

        elf_files = [ledger_executable, *[OUTPUT / name for name in canonical]]
        for elf in elf_files:
            dynamic = subprocess.run(["readelf", "-d", str(elf)], check=True, capture_output=True, text=True).stdout
            needed = re.findall(r"Shared library: \[(.*?)\]", dynamic)
            soname_match = re.search(r"Library soname: \[(.*?)\]", dynamic)
            for library in needed:
                replacement = re.sub(r"(\.so)(?:\..*)?$", r"\1", library)
                if replacement != library and replacement in canonical:
                    subprocess.run(["patchelf", "--replace-needed", library, replacement, str(elf)], check=True)
            if soname_match and elf.name != "libledger.so":
                soname = soname_match.group(1)
                replacement = re.sub(r"(\.so)(?:\..*)?$", r"\1", soname)
                if replacement != soname:
                    subprocess.run(["patchelf", "--set-soname", replacement, str(elf)], check=True)

        (LICENSE_OUTPUT / "termux-packages.json").write_text(__import__("json").dumps(manifest, indent=2) + "\n", encoding="utf-8")
        notices = LICENSE_OUTPUT / "README.txt"
        notices.write_text(
            "Paisa Host bundles Ledger CLI and shared libraries from Termux packages.\n"
            "Package versions and SHA256 hashes are listed in termux-packages.json.\n"
            "License texts included here are from the corresponding package copyright files.\n",
            encoding="utf-8",
        )
        print(f"Prepared Ledger {LEDGER_VERSION} and {len(packages) - 1} runtime packages for Android ARM64.")


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print(f"Android Ledger preparation failed: {error}", file=sys.stderr)
        sys.exit(1)
