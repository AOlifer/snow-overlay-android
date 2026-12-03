"""Package only the diagnostic APK and public build metadata for phone downloads."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import shutil

APPLICATION_ID = "ru.sugroby.p0.debug"


def positive_int(value):
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("Expected a positive integer")
    return number


def package(apk, metadata, signing_certificate, output, sha, run_number,
            run_attempt, run_id, repository):
    if not re.fullmatch(r"[0-9a-f]{40}", sha):
        raise ValueError("A full lowercase source commit SHA is required")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
        raise ValueError("Invalid repository name")
    if not 1 <= run_number <= 2_100_000_000 or run_attempt < 1 or run_id < 1:
        raise ValueError("Invalid build number, attempt or run ID")
    build = json.loads(metadata.read_text(encoding="utf-8"))
    expected_version = f"0.1-p0.{run_number}"
    if build.get("applicationId") != APPLICATION_ID:
        raise ValueError("Only the dedicated diagnostic applicationId may be published")
    elements = build.get("elements", [])
    if len(elements) != 1:
        raise ValueError("A single universal diagnostic APK is required")
    element = elements[0]
    if (element.get("versionCode") != run_number
            or element.get("versionName") != expected_version
            or element.get("outputFile") != apk.name):
        raise ValueError("APK output metadata does not match the requested build")
    if not apk.is_file() or apk.stat().st_size == 0:
        raise ValueError("APK is missing or empty")
    if not signing_certificate.is_file() or signing_certificate.stat().st_size == 0:
        raise ValueError("Verified public signing certificate information is required")

    output.mkdir(parents=True, exist_ok=True)
    apk_name = f"Sugroby-P0-{run_number}-{sha[:8]}-debug.apk"
    copied_apk = output / apk_name
    shutil.copyfile(apk, copied_apk)
    checksum = hashlib.sha256(copied_apk.read_bytes()).hexdigest()
    info = {
        "schemaVersion": 1,
        "applicationId": APPLICATION_ID,
        "versionCode": run_number,
        "versionName": expected_version,
        "apkName": apk_name,
        "sha256": checksum,
        "size": copied_apk.stat().st_size,
        "sourceSha": sha,
        "runNumber": run_number,
        "runAttempt": run_attempt,
        "runUrl": f"https://github.com/{repository}/actions/runs/{run_id}",
    }
    (output / "build-info.json").write_text(
        json.dumps(info, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    shutil.copyfile(signing_certificate, output / "signing-certificate.txt")
    public_files = [copied_apk, output / "build-info.json", output / "signing-certificate.txt"]
    (output / "SHA256SUMS").write_text(
        "".join(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n"
                for path in public_files), encoding="utf-8")
    print(f"Prepared {apk_name}: {info['size']} bytes, SHA256 {checksum}")
    return info


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--metadata", type=Path, required=True)
    parser.add_argument("--signing-certificate", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--sha", required=True)
    parser.add_argument("--run-number", type=positive_int, required=True)
    parser.add_argument("--run-attempt", type=positive_int, required=True)
    parser.add_argument("--run-id", type=positive_int, required=True)
    parser.add_argument("--repository", required=True)
    package(**vars(parser.parse_args()))


if __name__ == "__main__":
    main()
