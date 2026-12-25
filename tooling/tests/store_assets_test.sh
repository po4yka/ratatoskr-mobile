#!/usr/bin/env bash

set -u

repository_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

python3 - "$repository_root" <<'PYTHON'
import json
import plistlib
import re
import struct
import sys
import xml.etree.ElementTree as ElementTree
from pathlib import Path

root = Path(sys.argv[1])
ios = root / "iosApp"
resources = root / "androidApp/src/main/res"
project = (ios / "Ratatoskr.xcodeproj/project.pbxproj").read_text()
ANDROID = "{http://schemas.android.com/apk/res/android}"
MARK = re.search(r'<path d="([^"]+)"', (root / "tooling/icon/mark.svg").read_text()).group(1) \
    if (root / "tooling/icon/mark.svg").exists() else None


def entry(identifier):
    match = re.search(rf"^\t\t{identifier} /\*[^\n]*?\*/ = \{{(.*?)\}};$", project, re.S | re.M)
    return match.group(1)


def resources_of(target):
    """The paths in the resources phase of a target, as the project file links them."""
    native = re.search(
        rf"isa = PBXNativeTarget;(?:(?!isa = ).)*?buildPhases = \(([^()]*)\);(?:(?!isa = ).)*?\n\t\t\tname = {target};",
        project,
        re.S,
    ).group(1)
    phase = entry(re.search(r"(\w{24}) /\* Resources \*/", native).group(1))
    paths = []
    for build_file in re.findall(r"(\w{24}) /\*", phase):
        reference = re.search(r"fileRef = (\w{24})", entry(build_file)).group(1)
        name = re.search(r"path = ([^;]+);", entry(reference)).group(1)
        for group, children, folder in re.findall(
            r"(\w{24}) /\*[^\n]*\*/ = \{\n\t\t\tisa = PBXGroup;\n\t\t\tchildren = \(([^()]*)\);\n\t\t\tpath = (\w+);",
            project,
            re.S,
        ):
            if reference in children:
                paths.append(f"{folder}/{name}")
    return paths


def manifest(folder):
    value = plistlib.loads((ios / folder / "PrivacyInfo.xcprivacy").read_bytes())
    reasons = {
        item["NSPrivacyAccessedAPIType"].removeprefix("NSPrivacyAccessedAPICategory"):
            item["NSPrivacyAccessedAPITypeReasons"]
        for item in value["NSPrivacyAccessedAPITypes"]
    }
    return value, reasons


def ios_icon_is_one_opaque_square_in_the_app():
    catalog = ios / "Ratatoskr/Assets.xcassets/AppIcon.appiconset"
    images = json.loads((catalog / "Contents.json").read_text())["images"]
    assert len(images) == 1 and images[0]["size"] == "1024x1024" and images[0]["platform"] == "ios"
    header = (catalog / images[0]["filename"]).read_bytes()
    assert header[:8] == b"\x89PNG\r\n\x1a\n"
    width, height, depth, color = struct.unpack(">IIBB", header[16:26])
    assert (width, height, depth, color) == (1024, 1024, 8, 2), "1024 px, 8 bit, RGB without alpha"
    assert b"tRNS" not in header
    assert "Ratatoskr/Assets.xcassets" in resources_of("Ratatoskr")
    assert project.count("ASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;") == 2
    assert 'ASSETCATALOG_COMPILER_APPICON_NAME = "";' not in project


def android_icon_is_adaptive_and_draws_the_same_mark():
    manifest_root = ElementTree.parse(root / "androidApp/src/main/AndroidManifest.xml").getroot()
    assert manifest_root.find("application").get(f"{ANDROID}icon") == "@mipmap/ic_launcher"
    icon = ElementTree.parse(resources / "mipmap-anydpi-v26/ic_launcher.xml").getroot()
    assert icon.tag == "adaptive-icon"
    assert [layer.tag for layer in icon] == ["background", "foreground", "monochrome"]
    layer = ElementTree.parse(resources / "drawable/ic_launcher_foreground.xml").getroot()
    paths = [path.get(f"{ANDROID}pathData") for path in layer.iter("path")]
    assert MARK and paths == [MARK]


def app_manifest_declares_what_the_app_and_its_libraries_use():
    value, reasons = manifest("Ratatoskr")
    assert value["NSPrivacyTracking"] is False
    assert value["NSPrivacyTrackingDomains"] == [] and value["NSPrivacyCollectedDataTypes"] == []
    assert reasons == {"FileTimestamp": ["C617.1"], "SystemBootTime": ["35F9.1"], "UserDefaults": ["CA92.1"]}
    assert "Ratatoskr/PrivacyInfo.xcprivacy" in resources_of("Ratatoskr")


def extension_manifest_declares_nothing_because_its_sources_use_nothing():
    value, reasons = manifest("RatatoskrShare")
    assert value["NSPrivacyTracking"] is False and reasons == {}
    assert "RatatoskrShare/PrivacyInfo.xcprivacy" in resources_of("RatatoskrShare")
    listed = re.compile(
        r"UserDefaults|ModificationDate|[cC]reationDate|systemUptime|mach_absolute_time|\bl?f?stat\(|statv?fs|"
        r"getattrlist|volume(Available|Total)Capacity|system(Free)?Size|activeInputModes|import Shared"
    )
    for source in [*(ios / "RatatoskrShare").glob("*.swift"), ios / "ShareSupport/ShareEnvelope.swift"]:
        assert not listed.search(source.read_text()), source.name


failures = 0
for check in [
    ios_icon_is_one_opaque_square_in_the_app,
    android_icon_is_adaptive_and_draws_the_same_mark,
    app_manifest_declares_what_the_app_and_its_libraries_use,
    extension_manifest_declares_nothing_because_its_sources_use_nothing,
]:
    try:
        check()
        print(f"ok - {check.__name__}")
    except (AssertionError, AttributeError, KeyError, OSError) as error:
        failures += 1
        print(f"not ok - {check.__name__}: {type(error).__name__} {error}")
sys.exit(failures)
PYTHON
