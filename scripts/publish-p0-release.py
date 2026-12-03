"""Publish a verified distribution atomically as a numbered GitHub prerelease."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import Request, urlopen

APPLICATION_ID = "ru.sugroby.p0.debug"


def verify_distribution(directory, source_sha, run_number):
    info = json.loads((directory / "build-info.json").read_text(encoding="utf-8"))
    apk_name = f"Sugroby-P0-{run_number}-{source_sha[:8]}-debug.apk"
    if (info.get("schemaVersion") != 1
            or info.get("applicationId") != APPLICATION_ID
            or info.get("sourceSha") != source_sha
            or info.get("runNumber") != run_number
            or info.get("versionCode") != run_number
            or info.get("versionName") != f"0.1-p0.{run_number}"
            or info.get("apkName") != apk_name):
        raise ValueError("Distribution does not match this workflow run")
    apk = directory / apk_name
    if (not apk.is_file() or info.get("size") != apk.stat().st_size
            or info.get("sha256") != hashlib.sha256(apk.read_bytes()).hexdigest()):
        raise ValueError("APK size or SHA256 mismatch")
    files = [apk, directory / "build-info.json", directory / "signing-certificate.txt"]
    expected_sums = "".join(
        f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {path.name}\n" for path in files)
    sums = directory / "SHA256SUMS"
    if sums.read_text(encoding="utf-8") != expected_sums:
        raise ValueError("Distribution checksum file mismatch")
    return info, files + [sums]


class GitHub:
    def __init__(self, repository, token):
        if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
            raise ValueError("Invalid GitHub repository")
        self.repository = repository
        self.token = token

    def request(self, method, path, payload=None, missing_ok=False,
                content_type="application/json", upload=False):
        host = "https://uploads.github.com" if upload else "https://api.github.com"
        data = payload if isinstance(payload, bytes) else (
            json.dumps(payload).encode("utf-8") if payload is not None else None)
        request = Request(host + path, data=data, method=method, headers={
            "Authorization": "Bearer " + self.token,
            "Accept": "application/vnd.github+json",
            "Content-Type": content_type,
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "snow-overlay-android-p0-publisher",
        })
        try:
            with urlopen(request, timeout=120) as response:
                body = response.read()
                return json.loads(body) if body else None
        except HTTPError as error:
            if missing_ok and error.code == 404:
                return None
            raise RuntimeError(f"GitHub {method} {path.split('?')[0]} returned HTTP {error.code}") from None


def release_notes(info):
    return (
        "Диагностическая debug-сборка для этапа P0 приложения «Сугробы».\n\n"
        "Прямоугольники и опоры вместо снега. Совместимость с S26+ и другими "
        "устройствами ещё предстоит проверить; это не выпуск основной версии.\n\n"
        f"- Версия: `{info['versionName']}`, versionCode `{info['versionCode']}`\n"
        f"- Приложение: `{info['applicationId']}`\n"
        f"- Исходный коммит: `{info['sourceSha']}`\n"
        f"- [Сборка и проверки]({info['runUrl']})\n"
        f"- APK SHA256: `{info['sha256']}`\n\n"
        "Скачайте файл APK из Assets непосредственно на телефон. Установку и "
        "включение службы специальных возможностей выполняет сам пользователь. "
        "Для последующих сборок используется тот же отдельный ключ P0; "
        "приложение не предназначено для публикации в Google Play.\n"
    )


def publish(github, directory, source_sha, run_number):
    info, files = verify_distribution(directory, source_sha, run_number)
    repo_path = f"/repos/{github.repository}"
    tag = f"p0-{run_number}"
    tag_ref = github.request("GET", f"{repo_path}/git/ref/tags/{quote(tag)}", missing_ok=True)
    tag_commit = None
    if tag_ref is not None:
        target = tag_ref["object"]
        for _ in range(8):
            if target.get("type") == "commit":
                tag_commit = {"sha": target["sha"]}
                break
            if target.get("type") != "tag":
                raise ValueError("P0 tag does not resolve to a commit")
            annotated = github.request("GET", f"{repo_path}/git/tags/{quote(target['sha'])}")
            target = annotated["object"]
        else:
            raise ValueError("Too many nested P0 tag objects")
    if tag_commit is not None and tag_commit.get("sha") != source_sha:
        raise ValueError("Refusing to publish over a P0 tag for another commit")
    release = github.request("GET", f"{repo_path}/releases/tags/{quote(tag)}", missing_ok=True)
    if release is not None:
        if tag_commit is None:
            target = quote(release["target_commitish"], safe="")
            commit = github.request("GET", f"{repo_path}/commits/{target}")
            if commit.get("sha") != source_sha:
                raise ValueError("Existing draft targets another source commit")
        if not release.get("draft"):
            required_names = {path.name for path in files}
            actual_names = {asset["name"] for asset in release.get("assets", [])}
            if not release.get("prerelease") or not required_names <= actual_names:
                raise ValueError("Existing published P0 release is incomplete or has a different type")
            print(f"P0 prerelease already published; keeping it immutable: {release['html_url']}")
            return release["html_url"]
    else:
        release = github.request("POST", f"{repo_path}/releases", {
            "tag_name": tag,
            "target_commitish": source_sha,
            "name": f"Сугробы P0 debug {run_number}",
            "body": release_notes(info),
            "draft": True,
            "prerelease": True,
            "make_latest": "false",
        })

    # Only failed, unpublished drafts can have their assets replaced on a rerun.
    for asset in release.get("assets", []):
        github.request("DELETE", f"{repo_path}/releases/assets/{asset['id']}")
    for path in files:
        github.request("POST", f"{repo_path}/releases/{release['id']}/assets?"
                       + urlencode({"name": path.name}), payload=path.read_bytes(),
                       content_type="application/vnd.android.package-archive"
                       if path.suffix == ".apk" else "application/octet-stream", upload=True)
    release = github.request("PATCH", f"{repo_path}/releases/{release['id']}", {
        "body": release_notes(info), "draft": False, "prerelease": True, "make_latest": "false",
    })
    print("Published " + release["html_url"])
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as stream:
            stream.write(f"### P0 diagnostic APK\n\n[Download APK and checksums]({release['html_url']})\n")
    return release["html_url"]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--directory", type=Path, required=True)
    args = parser.parse_args()
    if os.environ.get("GITHUB_REF") != "refs/heads/develop":
        raise ValueError("P0 publication is allowed only from develop")
    source_sha = os.environ["GITHUB_SHA"]
    if not re.fullmatch(r"[0-9a-f]{40}", source_sha):
        raise ValueError("Invalid source SHA")
    run_number = int(os.environ["GITHUB_RUN_NUMBER"])
    publish(GitHub(os.environ["GITHUB_REPOSITORY"], os.environ["GH_TOKEN"]),
            args.directory, source_sha, run_number)


if __name__ == "__main__":
    main()
