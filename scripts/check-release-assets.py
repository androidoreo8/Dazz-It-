#!/usr/bin/env python3
"""Dry-run and staging validation for Dazz It! GitHub release APK assets.

Covers the release naming contract:
  DazzIt.-v<version>-armv7-Android8+.apk
  DazzIt.-v<version>-armv8-Android8+.apk

The default `dry-run` command uses synthetic in-memory/tempdir fixtures only.
It performs no network access, downloads no APKs and publishes nothing.
"""

from __future__ import annotations

import argparse
import copy
import functools
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Iterable, Mapping, Sequence
from urllib.parse import unquote, urlsplit

_VERSION_BODY = r"(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*)(?:-(?:nightly|beta)\.[1-9])?"
TAG_RE = re.compile(rf"v(?P<version>{_VERSION_BODY})")
ASSET_RE = re.compile(
    rf"DazzIt\.-v(?P<version>{_VERSION_BODY})-(?P<abi>armv7|armv8)-Android8\+\.apk"
)
# The optional YouTube add-on has its own version and no CPU-specific part.
ADDON_RE = re.compile(r"DazzIt\.-YouTube-AddOn-v(?P<version>\d+\.\d+\.\d+)\.apk")
_SIGNER_SHA256_RE = re.compile(r"certificate SHA-256 digest:\s*([0-9A-Fa-f:]+)")

ABI_ANDROID = {
    "armv7": "armeabi-v7a",
    "armv8": "arm64-v8a",
}
EXPECTED_ABIS = ("armv7", "armv8")
RELEASE_PAGE_BASE = "https://github.com/androidoreo8/Dazz-It-/releases/tag"


class ValidationError(Exception):
    pass


@dataclass(frozen=True)
class ReleaseAssetName:
    tag: str
    version: str
    abi: str
    name: str


def validate_tag(tag: str) -> str:
    match = TAG_RE.fullmatch(tag)
    if not match:
        raise ValidationError(
            f"invalid release tag {tag!r}; expected "
            "v<major>.<minor>.<patch>[-nightly.<1..9>|-beta.<1..9>]"
        )
    return match.group("version")


def release_filename(tag: str, abi: str) -> str:
    if abi not in ABI_ANDROID:
        raise ValidationError(
            f"unknown ABI label {abi!r}; expected one of {', '.join(EXPECTED_ABIS)}"
        )
    version = validate_tag(tag)
    return f"DazzIt.-v{version}-{abi}-Android8+.apk"


def parse_release_filename(name: str) -> ReleaseAssetName:
    match = ASSET_RE.fullmatch(name)
    if not match:
        raise ValidationError(f"invalid release asset name {name!r}")
    version = match.group("version")
    return ReleaseAssetName(
        tag=f"v{version}",
        version=version,
        abi=match.group("abi"),
        name=name,
    )


def _parse_version(raw: str) -> tuple[list[int], list[str]]:
    # Mirrors GitHubReleaseUpdater.parseVersion in Kotlin.
    stripped = raw.strip()
    if stripped.startswith("v"):
        stripped = stripped[1:]
    if stripped.startswith("V"):
        stripped = stripped[1:]
    stripped = stripped.split("+", 1)[0]
    core_text, _, pre_text = stripped.partition("-")
    core: list[int] = []
    for part in core_text.split("."):
        digits = "".join(ch for ch in part if ch.isdigit())
        core.append(int(digits) if digits else 0)
    pre = [part for part in pre_text.split(".") if part] if "-" in stripped else []
    return core, pre


def compare_semver(candidate: str, current: str) -> int:
    """Mirror GitHubReleaseUpdater.compareSemver: >0 if candidate is newer."""
    a_core, a_pre = _parse_version(candidate)
    b_core, b_pre = _parse_version(current)
    for index in range(max(len(a_core), len(b_core))):
        a = a_core[index] if index < len(a_core) else 0
        b = b_core[index] if index < len(b_core) else 0
        if a != b:
            return 1 if a > b else -1
    if not a_pre or not b_pre:
        return int(not a_pre) - int(not b_pre)
    for index in range(max(len(a_pre), len(b_pre))):
        ap = a_pre[index] if index < len(a_pre) else None
        bp = b_pre[index] if index < len(b_pre) else None
        if ap is None:
            return -1
        if bp is None:
            return 1
        a_num = int(ap) if ap.isdigit() else None
        b_num = int(bp) if bp.isdigit() else None
        if a_num is not None and b_num is not None:
            cmp = (a_num > b_num) - (a_num < b_num)
        elif a_num is not None:
            cmp = -1
        elif b_num is not None:
            cmp = 1
        else:
            a_fold, b_fold = ap.casefold(), bp.casefold()
            cmp = (a_fold > b_fold) - (a_fold < b_fold)
        if cmp != 0:
            return cmp
    return 0


def latest_semver(tags: Iterable[str]) -> str:
    return max(tags, key=functools.cmp_to_key(compare_semver))


def select_updater_asset(
    tag: str, assets: Sequence[Mapping[str, Any]], is_arm64: bool
) -> Mapping[str, Any] | None:
    """Mirror compatibleApk for devices advertising one ARM architecture."""
    name = release_filename(tag, "armv8" if is_arm64 else "armv7")
    matches = [asset for asset in assets if asset.get("name") == name]
    return matches[0] if len(matches) == 1 else None


def validate_release_assets(
    tag: str, assets: Sequence[Mapping[str, Any]]
) -> list[str]:
    errors: list[str] = []
    version = validate_tag(tag)
    expected = {abi: release_filename(tag, abi) for abi in EXPECTED_ABIS}
    found: dict[str, Mapping[str, Any]] = {}

    for asset in assets:
        name = str(asset.get("name", ""))
        if not name.lower().endswith(".apk"):
            continue
        if ADDON_RE.fullmatch(name):
            continue
        try:
            parsed = parse_release_filename(name)
        except ValidationError as exc:
            errors.append(f"{tag}: {exc}")
            continue
        if parsed.version != version:
            errors.append(
                f"{tag}: asset {name!r} has version {parsed.version!r}, expected {version!r}"
            )
            continue
        if parsed.abi in found:
            errors.append(f"{tag}: duplicate {parsed.abi} asset {name!r}")
            continue
        found[parsed.abi] = asset

    for abi in EXPECTED_ABIS:
        if abi not in found:
            errors.append(f"{tag}: missing {abi} asset {expected[abi]!r}")

    for abi, asset in found.items():
        name = str(asset.get("name", ""))
        state = asset.get("state")
        if state is not None and state != "uploaded":
            errors.append(f"{tag}: {name} is not uploaded (state={state!r})")
        size = asset.get("size")
        if isinstance(size, (int, float)) and size <= 0:
            errors.append(f"{tag}: {name} has non-positive size {size!r}")
        browser_url = str(asset.get("browser_download_url") or "").strip()
        if browser_url:
            tail = unquote(urlsplit(browser_url).path.rsplit("/", 1)[-1])
            if tail != name:
                errors.append(
                    f"{tag}: {name} browser_download_url does not end with "
                    f"the exact filename: {browser_url!r}"
                )
        else:
            fallback = str(asset.get("url") or asset.get("apiUrl") or "").strip()
            if not fallback:
                errors.append(f"{tag}: {name} has no downloadable URL")
    return errors


def apk_abi(path: Path) -> str:
    if not path.is_file():
        raise ValidationError(f"APK not found: {path}")
    try:
        with zipfile.ZipFile(path) as apk:
            bad = apk.testzip()
            if bad is not None:
                raise ValidationError(f"{path}: corrupt ZIP entry {bad!r}")
            names = apk.namelist()
    except zipfile.BadZipFile as exc:
        raise ValidationError(f"{path}: not a valid APK/ZIP ({exc})") from exc

    libs = [name for name in names if name.startswith("lib/") and name.endswith(".so")]
    parts = [name.split("/") for name in libs]
    abis = {part[1] for part in parts if len(part) >= 3 and part[1]}
    malformed = [
        name for name in libs if len(name.split("/")) < 3 or not name.split("/")[1]
    ]
    if malformed or len(abis) != 1:
        raise ValidationError(
            f"{path}: expected exactly one ABI under lib/, found "
            f"{sorted(abis) if abis else 'none'}"
        )
    if not any(part[-1] == "libdazzit_core.so" for part in parts):
        raise ValidationError(f"{path}: missing libdazzit_core.so")
    return next(iter(abis))


def parse_signer_digests(output: str) -> tuple[str, ...]:
    return tuple(digest.lower() for digest in _SIGNER_SHA256_RE.findall(output))


def validate_signer_identity(digests_by_abi: Mapping[str, Sequence[str]]) -> str:
    identities: dict[str, tuple[str, ...]] = {}
    for abi in EXPECTED_ABIS:
        digests = tuple(sorted(digests_by_abi.get(abi, ())))
        if not digests:
            raise ValidationError(f"{abi} APK has no signer certificate SHA-256 digest")
        identities[abi] = digests
    if len(set(identities.values())) != 1:
        detail = "; ".join(
            f"{abi}={list(identities[abi])}" for abi in EXPECTED_ABIS
        )
        raise ValidationError(f"APK signing identities differ: {detail}")
    return identities["armv8"][0]


# Every published APK carries this certificate. Android refuses updates signed with another one.
RELEASE_SIGNER_SHA256 = "7083a06cdeb4582571d9d97d7edf7bf6f9c70a4d0ddbd786ea695b5ec18acf9b"


def require_release_signer(identity: str) -> None:
    if identity.replace(":", "").lower() != RELEASE_SIGNER_SHA256:
        raise ValidationError(f"APKs are signed with {identity}, not the established release key")


def apk_signer_digests(apk_path: Path, apksigner: str) -> tuple[str, ...]:
    try:
        proc = subprocess.run(
            [apksigner, "verify", "--print-certs", str(apk_path)],
            capture_output=True,
            text=True,
            check=False,
        )
    except OSError as exc:
        raise ValidationError(
            f"could not run apksigner {apksigner!r}: {exc}"
        ) from exc
    if proc.returncode != 0:
        detail = (proc.stderr or proc.stdout).strip()
        raise ValidationError(
            f"apksigner verification failed for {apk_path}: {detail}"
        )
    return parse_signer_digests(proc.stdout)


def stage_apks(
    tag: str,
    sources: Mapping[str, Path],
    out_dir: Path,
    apksigner: str | None = None,
) -> tuple[dict[str, Path], str | None]:
    validate_tag(tag)
    for abi in EXPECTED_ABIS:
        src = sources[abi]
        if not src.is_file():
            raise ValidationError(f"missing {abi} APK artifact: {src}")
        actual = apk_abi(src)
        expected = ABI_ANDROID[abi]
        if actual != expected:
            raise ValidationError(
                f"{abi} source {src} contains ABI {actual!r}; expected {expected!r}"
            )

    signer_identity: str | None = None
    if apksigner:
        digests = {
            abi: apk_signer_digests(sources[abi], apksigner)
            for abi in EXPECTED_ABIS
        }
        signer_identity = validate_signer_identity(digests)
        require_release_signer(signer_identity)

    out_dir.mkdir(parents=True, exist_ok=True)
    staged: dict[str, Path] = {}
    for abi in EXPECTED_ABIS:
        dest = out_dir / release_filename(tag, abi)
        tmp = dest.with_name(dest.name + ".tmp")
        shutil.copyfile(sources[abi], tmp)
        tmp.replace(dest)
        staged[abi] = dest
    return staged, signer_identity


def stage_addon(version: str, source: Path, out_dir: Path, apksigner: str) -> Path:
    name = f"DazzIt.-YouTube-AddOn-v{version}.apk"
    if not ADDON_RE.fullmatch(name):
        raise ValidationError(f"invalid add-on version {version!r}")
    if not source.is_file():
        raise ValidationError(f"missing add-on APK artifact: {source}")
    digests = apk_signer_digests(source, apksigner)
    if len(digests) != 1:
        raise ValidationError(f"add-on APK has {len(digests)} signers, expected 1")
    require_release_signer(digests[0])
    out_dir.mkdir(parents=True, exist_ok=True)
    return Path(shutil.copyfile(source, out_dir / name))


def _read_json_objects(path: Path) -> list[dict[str, Any]]:
    try:
        text = path.read_text(encoding="utf-8-sig")
    except OSError as exc:
        raise ValidationError(f"cannot read manifest {path}: {exc}") from exc
    decoder = json.JSONDecoder()
    index = 0
    releases: list[dict[str, Any]] = []
    while index < len(text):
        while index < len(text) and text[index].isspace():
            index += 1
        if index >= len(text):
            break
        try:
            obj, index = decoder.raw_decode(text, index)
        except json.JSONDecodeError as exc:
            raise ValidationError(f"{path}: invalid JSON ({exc})") from exc
        if isinstance(obj, list):
            releases.extend(item for item in obj if isinstance(item, dict))
        elif isinstance(obj, dict):
            releases.append(obj)
        else:
            raise ValidationError(f"{path}: expected JSON object or array")
    if not releases:
        raise ValidationError(f"{path}: manifest contains no releases")
    return releases


def check_release_manifest(tag: str, manifest_path: Path) -> int:
    validate_tag(tag)
    releases = _read_json_objects(manifest_path)
    matches = [
        release
        for release in releases
        if (release.get("tag_name") or release.get("tagName")) == tag
    ]
    if not matches:
        print(f"[FAIL] release {tag} not found in {manifest_path}", file=sys.stderr)
        return 1
    if len(matches) > 1:
        print(f"[FAIL] found {len(matches)} releases for tag {tag}", file=sys.stderr)
        return 1
    release = matches[0]
    assets = release.get("assets") or []
    errors = validate_release_assets(tag, assets)
    if errors:
        for error in errors:
            print(f"[FAIL] {error}", file=sys.stderr)
        return 1
    state = "draft" if release.get("draft") else "published-or-unspecified"
    print(f"[PASS] release {tag} ({state}) has both exact APK assets:")
    for abi in EXPECTED_ABIS:
        name = release_filename(tag, abi)
        asset = next(asset for asset in assets if asset.get("name") == name)
        print(
            f"  - {name} (state={asset.get('state', 'uploaded')}, "
            f"size={asset.get('size', 'unknown')})"
        )
    return 0


def run_dry_run() -> int:
    passed = 0

    def ok(label: str) -> None:
        nonlocal passed
        passed += 1
        print(f"[PASS] {label}")

    def expect_validation_error(fn: Any, needle: str, label: str) -> None:
        try:
            fn()
        except ValidationError as exc:
            if needle.lower() not in str(exc).lower():
                raise AssertionError(
                    f"{label}: expected error containing {needle!r}, got {str(exc)!r}"
                ) from exc
            ok(label)
            return
        raise AssertionError(f"{label}: expected ValidationError")

    tag = "v1.0.13-nightly.7"
    armv7_name = release_filename(tag, "armv7")
    armv8_name = release_filename(tag, "armv8")
    assert armv7_name == "DazzIt.-v1.0.13-nightly.7-armv7-Android8+.apk"
    assert armv8_name == "DazzIt.-v1.0.13-nightly.7-armv8-Android8+.apk"
    parsed7 = parse_release_filename(armv7_name)
    parsed8 = parse_release_filename(armv8_name)
    assert parsed7.abi == "armv7" and parsed7.tag == tag and parsed7.version == "1.0.13-nightly.7"
    assert parsed8.abi == "armv8" and parsed8.tag == tag and parsed8.version == "1.0.13-nightly.7"
    ok("exact release filenames for armv7 and armv8")

    for sample_tag, abi in (
        ("v1.0.13", "armv8"),
        ("v2.0.0-beta.1", "armv7"),
        ("v3.4.5-nightly.9", "armv8"),
    ):
        parsed = parse_release_filename(release_filename(sample_tag, abi))
        assert parsed.tag == sample_tag and parsed.abi == abi
    ok("stable, beta and nightly filenames round-trip")

    malformed_names = [
        "DazzIt.-1.0.13-armv8-Android8+.apk",
        "DazzIt.-v1.0.13-arm64-Android8+.apk",
        "DazzIt.-v1.0.13-armv8-Android8.apk",
        "DazzIt.-v1.0.13-armv8-Android7+.apk",
        "DazzIt.-v1.0.13-armv8-android8+.apk",
        "DazzIt.-v1.0.13-nightly.10-armv8-Android8+.apk",
        "DazzIt.-v1.0.13-nightly.0-armv8-Android8+.apk",
        "DazzIt.-v1.0.13-beta.10-armv8-Android8+.apk",
        "DazzIt.-v1.0.13-rc.1-armv8-Android8+.apk",
        "DazzIt.-v1.0.13-armv8-Android8+.apk.bak",
        "DazzIt-v1.0.13-armv8-Android8+.apk",
        "DazzIt.-v01.0.13-armv8-Android8+.apk",
    ]
    for bad_name in malformed_names:
        try:
            parse_release_filename(bad_name)
        except ValidationError:
            continue
        raise AssertionError(f"malformed filename accepted: {bad_name}")
    ok(f"rejected {len(malformed_names)} malformed asset filenames")

    malformed_tags = [
        "1.0.13",
        "v1.0.13-nightly.10",
        "v1.0.13-nightly.0",
        "v1.0.13-beta.10",
        "v1.0.13-rc.1",
        "v1.0.13 ",
        "v1.0.13+meta",
    ]
    for bad_tag in malformed_tags:
        try:
            validate_tag(bad_tag)
        except ValidationError:
            continue
        raise AssertionError(f"malformed tag accepted: {bad_tag}")
    ok(f"rejected {len(malformed_tags)} malformed release tags")

    ordering_cases = [
        ("v1.2.0", "1.0.9", 1),
        ("v1.0.13-nightly.7", "v1.0.13-nightly.6", 1),
        ("v1.0.13-nightly.6", "v1.0.13-nightly.7", -1),
        ("v1.0.13-nightly.7", "v1.0.12-nightly.9", 1),
        ("v1.0.13", "v1.0.13-nightly.9", 1),
        ("v1.0.13-nightly.9", "v1.0.13", -1),
        ("v1.0.13-beta.1", "v1.0.13-nightly.9", -1),
        ("v1.0.13-nightly.9", "v1.0.13-beta.1", 1),
        ("v1.0.13-nightly.9", "v1.0.13-nightly.2", 1),
        ("v1.0.13-nightly.10", "v1.0.13-nightly.9", 1),
        ("v1.0.13", "1.0.13", 0),
    ]
    for candidate, current, expected_sign in ordering_cases:
        result = compare_semver(candidate, current)
        sign = (result > 0) - (result < 0)
        if sign != expected_sign:
            raise AssertionError(
                f"compareSemver({candidate!r}, {current!r}) gave {sign}, expected {expected_sign}"
            )
    ok(f"SemVer ordering passed {len(ordering_cases)} cases (including prereleases)")

    releases = [
        "v1.0.13-nightly.6",
        "v1.0.12-nightly.9",
        "v1.0.13-nightly.7",
        "v1.0.13-beta.1",
        "v1.0.13",
    ]
    nightly_tags = [
        release
        for release in releases
        if any(token in release.lower() for token in ("nightly", "canary", "dev"))
    ]
    assert latest_semver(nightly_tags) == "v1.0.13-nightly.7"
    assert latest_semver(releases) == "v1.0.13"
    ok("updater picks highest SemVer release regardless of API list order")

    assert ABI_ANDROID == {"armv7": "armeabi-v7a", "armv8": "arm64-v8a"}
    ok("ABI mapping: armv7->armeabi-v7a, armv8->arm64-v8a")
    expect_validation_error(
        lambda: release_filename(tag, "arm64"),
        "unknown abi",
        "rejected non-canonical ABI label arm64",
    )

    def write_fake_apk(path: Path, abis: Sequence[str]) -> Path:
        with zipfile.ZipFile(path, "w") as apk:
            apk.writestr("AndroidManifest.xml", b"fixture")
            for abi in abis:
                apk.writestr(f"lib/{abi}/libdazzit_core.so", b"\x7fELF" + b"\0" * 16)
                apk.writestr(f"lib/{abi}/libjnidispatch.so", b"\x7fELF" + b"\0" * 16)
        return path

    with tempfile.TemporaryDirectory() as temp_dir:
        root = Path(temp_dir)
        armv8_apk = write_fake_apk(root / "arm64.apk", ["arm64-v8a"])
        armv7_apk = write_fake_apk(root / "armv7.apk", ["armeabi-v7a"])
        assert apk_abi(armv8_apk) == "arm64-v8a"
        assert apk_abi(armv7_apk) == "armeabi-v7a"
        staged, signer = stage_apks(
            tag,
            {"armv7": armv7_apk, "armv8": armv8_apk},
            root / "upload",
        )
        assert signer is None
        assert staged["armv7"] == root / "upload" / armv7_name
        assert staged["armv8"] == root / "upload" / armv8_name
        assert staged["armv7"].read_bytes() == armv7_apk.read_bytes()
        assert staged["armv8"].read_bytes() == armv8_apk.read_bytes()
        ok("synthetic APK staging emits exact filenames and ABI mapping")

        expect_validation_error(
            lambda: stage_apks(
                tag,
                {"armv7": armv7_apk, "armv8": armv7_apk},
                root / "swapped",
            ),
            "contains abi",
            "staging rejected armv7 APK staged as armv8",
        )
        multi_abi_apk = write_fake_apk(
            root / "multi.apk", ["arm64-v8a", "armeabi-v7a"]
        )
        expect_validation_error(
            lambda: apk_abi(multi_abi_apk),
            "expected exactly one abi",
            "rejected multi-ABI APK artifact",
        )

    signer_output = (
        "Signer #1 certificate DN: CN=Android Debug,O=Android,C=US\n"
        "Signer #1 certificate SHA-256 digest: aa:bb:cc\n"
        "Signer #1 certificate SHA-1 digest: 11:22:33\n"
    )
    assert parse_signer_digests(signer_output) == ("aa:bb:cc",)
    assert (
        validate_signer_identity({"armv7": ("aa:bb:cc",), "armv8": ("aa:bb:cc",)})
        == "aa:bb:cc"
    )
    ok("signer fingerprint parsing and matching identity accepted")
    require_release_signer(RELEASE_SIGNER_SHA256)
    expect_validation_error(
        lambda: require_release_signer("aa:bb:cc"),
        "not the established release key",
        "rejected APKs signed with a different key",
    )
    expect_validation_error(
        lambda: validate_signer_identity(
            {"armv7": ("aa:bb:cc",), "armv8": ("dd:ee:ff",)}
        ),
        "signing identities differ",
        "rejected mismatched APK signing identities",
    )
    expect_validation_error(
        lambda: validate_signer_identity({"armv7": (), "armv8": ("aa:bb:cc",)}),
        "no signer certificate",
        "rejected missing APK signer digest",
    )

    def fixture_asset(asset_tag: str, abi: str) -> dict[str, Any]:
        name = release_filename(asset_tag, abi)
        return {
            "name": name,
            "size": 26_000_000,
            "state": "uploaded",
            "browser_download_url": (
                "https://github.com/androidoreo8/Dazz-It-/releases/download/"
                f"{asset_tag}/{name}"
            ),
        }

    release_page = f"{RELEASE_PAGE_BASE}/{tag}"
    fixtures = {
        "both": {
            "tag_name": tag,
            "draft": True,
            "assets": [fixture_asset(tag, "armv7"), fixture_asset(tag, "armv8")],
        },
        "missing_armv8": {
            "tag_name": tag,
            "draft": True,
            "assets": [fixture_asset(tag, "armv7")],
        },
        "missing_armv7": {
            "tag_name": tag,
            "draft": True,
            "assets": [fixture_asset(tag, "armv8")],
        },
        "missing_both": {
            "tag_name": tag,
            "draft": True,
            "assets": [],
        },
    }

    def updater_link(
        release: Mapping[str, Any], is_arm64: bool
    ) -> tuple[str, Mapping[str, Any] | None]:
        selected = select_updater_asset(release["tag_name"], release["assets"], is_arm64)
        if selected is None:
            return release_page, None
        return str(selected.get("browser_download_url", "")) or release_page, selected

    both_errors = validate_release_assets(tag, fixtures["both"]["assets"])
    assert both_errors == []
    link64, selected64 = updater_link(fixtures["both"], True)
    link32, selected32 = updater_link(fixtures["both"], False)
    assert selected64 is not None and selected64["name"] == armv8_name
    assert link64 == selected64["browser_download_url"]
    assert selected32 is not None and selected32["name"] == armv7_name
    assert link32 == selected32["browser_download_url"]
    ok("fixture with both architectures selects exact armv7/armv8 assets and URLs")

    addon = {"name": "DazzIt.-YouTube-AddOn-v0.2.0.apk", "size": 1, "state": "uploaded"}
    assert validate_release_assets(tag, [*fixtures["both"]["assets"], addon]) == []
    assert select_updater_asset(tag, [addon, *fixtures["both"]["assets"]], True)["name"] == armv8_name
    assert validate_release_assets(
        tag, [*fixtures["both"]["assets"], {**addon, "name": "DazzIt.-YouTube-AddOn.apk"}]
    )
    ok("YouTube add-on may sit beside the app APKs and is never picked as the app")

    missing_armv8_errors = validate_release_assets(
        tag, fixtures["missing_armv8"]["assets"]
    )
    assert len(missing_armv8_errors) == 1
    assert "missing armv8 asset" in missing_armv8_errors[0]
    assert armv8_name in missing_armv8_errors[0]
    link64, selected64 = updater_link(fixtures["missing_armv8"], True)
    link32, selected32 = updater_link(fixtures["missing_armv8"], False)
    assert selected64 is None and link64 == release_page
    assert selected32 is not None and selected32["name"] == armv7_name
    assert link32 == selected32["browser_download_url"]
    ok(
        "fixture missing armv8: validation flags missing armv8; arm64 falls back "
        "to release page, armv7 selects armv7"
    )

    missing_armv7_errors = validate_release_assets(
        tag, fixtures["missing_armv7"]["assets"]
    )
    assert len(missing_armv7_errors) == 1
    assert "missing armv7 asset" in missing_armv7_errors[0]
    assert armv7_name in missing_armv7_errors[0]
    link64, selected64 = updater_link(fixtures["missing_armv7"], True)
    link32, selected32 = updater_link(fixtures["missing_armv7"], False)
    assert selected64 is not None and selected64["name"] == armv8_name
    assert selected32 is None and link32 == release_page
    ok(
        "fixture missing armv7: validation flags missing armv7; arm64 selects "
        "armv8, armv7 falls back to the release page"
    )

    missing_both_errors = validate_release_assets(
        tag, fixtures["missing_both"]["assets"]
    )
    assert len(missing_both_errors) == 2
    assert any("missing armv7 asset" in error for error in missing_both_errors)
    assert any("missing armv8 asset" in error for error in missing_both_errors)
    for is_arm64 in (True, False):
        link, selected = updater_link(fixtures["missing_both"], is_arm64)
        assert selected is None and link == release_page
    ok(
        "fixture missing both architectures: validation flags both; arm64 and "
        "armv7 fall back to release page"
    )

    broken = copy.deepcopy(fixtures["both"])
    for asset in broken["assets"]:
        if asset["name"] == armv8_name:
            asset["state"] = "open"
            asset["size"] = 0
            asset["browser_download_url"] = (
                "https://github.com/androidoreo8/Dazz-It-/releases/download/"
                f"{tag}/wrong-name.apk"
            )
    broken_errors = validate_release_assets(tag, broken["assets"])
    assert any("not uploaded" in error for error in broken_errors)
    assert any("non-positive size" in error for error in broken_errors)
    assert any("does not end with the exact filename" in error for error in broken_errors)
    ok("fixture validation rejects incomplete or non-downloadable asset metadata")

    print(
        f"All {passed} release asset dry-run checks passed "
        "(no network, no uploads, no APK downloads)."
    )
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Validate Dazz It! release APK asset naming and fixtures."
    )
    subparsers = parser.add_subparsers(dest="command")
    subparsers.add_parser(
        "dry-run", help="Run built-in fixture checks (default, no network)."
    )

    stage = subparsers.add_parser(
        "stage", help="Validate and rename CI-built APKs to exact release names."
    )
    stage.add_argument("--tag", required=True)
    stage.add_argument("--armv7-apk", required=True, type=Path)
    stage.add_argument("--armv8-apk", required=True, type=Path)
    stage.add_argument("--out", required=True, type=Path)
    stage.add_argument(
        "--apksigner",
        help="Optional apksigner executable; verifies both APKs share one signing identity.",
    )

    addon = subparsers.add_parser(
        "stage-addon", help="Validate and rename the CI-built YouTube add-on APK."
    )
    addon.add_argument("--version", required=True)
    addon.add_argument("--apk", required=True, type=Path)
    addon.add_argument("--out", required=True, type=Path)
    addon.add_argument("--apksigner", required=True)

    check = subparsers.add_parser(
        "check-release", help="Validate a GitHub Releases API JSON manifest."
    )
    check.add_argument("--tag", required=True)
    check.add_argument("--manifest", required=True, type=Path)

    args = parser.parse_args(argv)
    try:
        if args.command in (None, "dry-run"):
            return run_dry_run()
        if args.command == "stage":
            staged, signer = stage_apks(
                args.tag,
                {"armv7": args.armv7_apk, "armv8": args.armv8_apk},
                args.out,
                args.apksigner,
            )
            print(f"[PASS] staged release assets for {args.tag}:")
            for abi in EXPECTED_ABIS:
                print(f"  - {staged[abi]}")
            if signer:
                print(f"[PASS] both APKs share signing certificate SHA-256 {signer}")
            return 0
        if args.command == "stage-addon":
            print(f"[PASS] staged {stage_addon(args.version, args.apk, args.out, args.apksigner)}")
            return 0
        if args.command == "check-release":
            return check_release_manifest(args.tag, args.manifest)
    except (ValidationError, AssertionError) as exc:
        print(f"[FAIL] {exc}", file=sys.stderr)
        return 1
    parser.print_help()
    return 2


if __name__ == "__main__":
    raise SystemExit(main())
