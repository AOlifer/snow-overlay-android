"""Check release identity, tamper detection and the draft-to-public boundary."""

import contextlib
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import tempfile
import unittest


def load(name, filename):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).parent / filename)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


packager = load("p0_package", "package-p0.py")
publisher = load("p0_publish", "publish-p0-release.py")
SHA = "a" * 40


class FakeGitHub:
    repository = "AOlifer/snow-overlay-android"

    def __init__(self, release=None, tag_sha=None, fail_upload=False):
        self.release = release
        self.tag_sha = tag_sha
        self.fail_upload = fail_upload
        self.calls = []

    def request(self, method, path, payload=None, **kwargs):
        self.calls.append((method, path, payload))
        if method == "GET" and "/git/ref/tags/" in path:
            return {"object": {"type": "commit", "sha": self.tag_sha}} if self.tag_sha else None
        if method == "GET" and "/commits/" in path:
            return {"sha": self.tag_sha} if self.tag_sha else None
        if method == "GET":
            return self.release
        if method == "POST" and path.endswith("/releases"):
            return {"id": 12, "assets": [], "draft": True}
        if method == "POST" and "/assets?" in path:
            if self.fail_upload:
                raise RuntimeError("Upload failed")
            return {"id": 100}
        if method == "PATCH":
            return {"html_url": "https://github.com/AOlifer/snow-overlay-android/releases/tag/p0-7"}
        return None


class DistributionTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.apk = self.root / "app-debug.apk"
        self.apk.write_bytes(b"diagnostic test APK fixture")
        self.cert = self.root / "certificate.txt"
        self.cert.write_text("Verified signer certificate fixture", encoding="utf-8")
        self.metadata = self.root / "output-metadata.json"
        self.output = self.root / "dist"
        self.build = {
            "applicationId": "ru.sugroby.p0.debug",
            "elements": [{"versionCode": 7, "versionName": "0.1-p0.7", "outputFile": "app-debug.apk"}],
        }

    def package(self):
        self.metadata.write_text(json.dumps(self.build), encoding="utf-8")
        with contextlib.redirect_stdout(io.StringIO()):
            return packager.package(self.apk, self.metadata, self.cert, self.output,
                                    SHA, 7, 1, 123, "AOlifer/snow-overlay-android")

    def test_metadata_and_checksums_describe_the_exact_apk(self):
        info = self.package()
        self.assertEqual(info["sha256"], hashlib.sha256(self.apk.read_bytes()).hexdigest())
        self.assertEqual(info["size"], self.apk.stat().st_size)
        self.assertEqual(info["apkName"], "Sugroby-P0-7-aaaaaaaa-debug.apk")
        verified, files = publisher.verify_distribution(self.output, SHA, 7)
        self.assertEqual(verified, info)
        self.assertEqual(len(files), 4)

    def test_production_or_unrelated_application_is_rejected(self):
        self.build["applicationId"] = "ru.sugroby"
        with self.assertRaisesRegex(ValueError, "applicationId"):
            self.package()

    def test_version_number_must_match_the_workflow(self):
        self.build["elements"][0]["versionCode"] = 6
        with self.assertRaisesRegex(ValueError, "metadata"):
            self.package()

    def test_tampered_apk_is_rejected_before_publication(self):
        info = self.package()
        (self.output / info["apkName"]).write_bytes(b"replacement")
        github = FakeGitHub()
        with self.assertRaisesRegex(ValueError, "SHA256 mismatch"):
            publisher.publish(github, self.output, SHA, 7)
        self.assertEqual(github.calls, [])

    def test_an_existing_tag_for_another_commit_is_not_modified(self):
        self.package()
        github = FakeGitHub(tag_sha="b" * 40)
        with self.assertRaisesRegex(ValueError, "another commit"):
            publisher.publish(github, self.output, SHA, 7)
        self.assertTrue(all(call[0] == "GET" for call in github.calls))

    def test_release_becomes_public_only_after_all_assets_are_uploaded(self):
        self.package()
        github = FakeGitHub()
        with contextlib.redirect_stdout(io.StringIO()):
            publisher.publish(github, self.output, SHA, 7)
        mutations = [call for call in github.calls if call[0] != "GET"]
        self.assertTrue(mutations[0][2]["draft"])
        self.assertEqual(len([call for call in mutations if "/assets?" in call[1]]), 4)
        self.assertEqual(mutations[-1][0], "PATCH")
        self.assertFalse(mutations[-1][2]["draft"])
        self.assertTrue(mutations[-1][2]["prerelease"])
        self.assertEqual(mutations[-1][2]["make_latest"], "false")

    def test_failed_upload_does_not_publish_a_partial_release(self):
        self.package()
        github = FakeGitHub(fail_upload=True)
        with self.assertRaisesRegex(RuntimeError, "Upload failed"):
            publisher.publish(github, self.output, SHA, 7)
        self.assertFalse(any(call[0] == "PATCH" for call in github.calls))

    def test_successful_rerun_keeps_the_published_release_immutable(self):
        info = self.package()
        release = {
            "draft": False,
            "prerelease": True,
            "assets": [{"name": name} for name in [info["apkName"], "build-info.json", "SHA256SUMS", "signing-certificate.txt"]],
            "html_url": "https://github.com/AOlifer/snow-overlay-android/releases/tag/p0-7",
        }
        github = FakeGitHub(release=release, tag_sha=SHA)
        with contextlib.redirect_stdout(io.StringIO()):
            publisher.publish(github, self.output, SHA, 7)
        self.assertTrue(all(call[0] == "GET" for call in github.calls))


if __name__ == "__main__":
    unittest.main()
