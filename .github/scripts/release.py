import hashlib
import json
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZipFile

apk = Path(sys.argv[1])
info = Path(sys.argv[2]).read_text()
cert = Path(sys.argv[3]).read_text()
expected_version = sys.argv[4]
resources_path = Path(sys.argv[5])
dex_path = Path(sys.argv[6])
android = "{http://schemas.android.com/apk/res/android}"

package, code, name = re.search(
    r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", info
).groups()
assert package == "com.sunosave.app", package
assert name == expected_version, (name, expected_version)

manifest_path = Path(sys.argv[2]).with_name("manifest.xml")
manifest = ET.parse(manifest_path).getroot()
sdk = manifest.find("uses-sdk")
assert sdk is not None
for attr, expected in [("minSdkVersion", 26), ("targetSdkVersion", 36)]:
    actual = sdk.attrib[android + attr]
    assert re.fullmatch(str(expected) + r"(?:\.0)?", actual), (attr, actual)

permissions = {
    node.attrib[android + "name"]: node.attrib.get(android + "maxSdkVersion")
    for node in manifest.findall("uses-permission")
}
allowed = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.WAKE_LOCK",
    "android.permission.RECEIVE_BOOT_COMPLETED",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.WRITE_EXTERNAL_STORAGE",
    "com.sunosave.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
assert set(permissions) <= allowed, sorted(set(permissions) - allowed)
for required in [
    "android.permission.INTERNET",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "android.permission.REQUEST_INSTALL_PACKAGES",
]:
    assert required in permissions, required
assert permissions["android.permission.WRITE_EXTERNAL_STORAGE"] == "28"
assert "android.permission.MANAGE_EXTERNAL_STORAGE" not in permissions
assert "android.permission.READ_EXTERNAL_STORAGE" not in permissions
assert "android.permission.RECORD_AUDIO" not in permissions

application = manifest.find("application")
assert application is not None
assert application.attrib.get(android + "usesCleartextTraffic") == "false"
assert application.attrib.get(android + "allowBackup") == "false"
assert application.attrib.get(android + "networkSecurityConfig") is not None
assert application.attrib.get(android + "name", "").endswith("SunoSaveApp")

activities = {
    node.attrib.get(android + "name", "").split(".")[-1]: node
    for node in application.findall("activity")
}
assert "MainActivity" in activities
main = activities["MainActivity"]
assert main.attrib[android + "exported"] == "true"
actions = {node.attrib[android + "name"] for node in main.findall("intent-filter/action")}
assert "android.intent.action.MAIN" in actions
assert "android.intent.action.SEND" in actions

services = {
    node.attrib.get(android + "name", "").split(".")[-1]: node
    for node in application.findall("service")
}
for service_name in ["DownloadService", "PlaybackService", "UpdateDownloadService", "UpdateJobService"]:
    assert service_name in services, service_name

def has_foreground_type(node, label, bit):
    value = node.attrib.get(android + "foregroundServiceType", "")
    if label.lower() in value.lower():
        return True
    for token in re.findall(r"0x[0-9a-fA-F]+|\d+", value):
        try:
            if int(token, 0) & bit:
                return True
        except ValueError:
            pass
    return False

assert services["DownloadService"].attrib[android + "exported"] == "false"
assert has_foreground_type(services["DownloadService"], "dataSync", 1), services["DownloadService"].attrib
assert services["UpdateDownloadService"].attrib[android + "exported"] == "false"
assert has_foreground_type(services["UpdateDownloadService"], "dataSync", 1), services["UpdateDownloadService"].attrib
assert services["PlaybackService"].attrib[android + "exported"] == "false"
assert has_foreground_type(services["PlaybackService"], "mediaPlayback", 2), services["PlaybackService"].attrib
playback_actions = {
    node.attrib[android + "name"] for node in services["PlaybackService"].findall("intent-filter/action")
}
assert "androidx.media3.session.MediaSessionService" in playback_actions
assert services["UpdateJobService"].attrib[android + "permission"] == "android.permission.BIND_JOB_SERVICE"
assert services["UpdateJobService"].attrib[android + "exported"] == "true"
for node in application.findall("service"):
    assert node.attrib.get(android + "permission") != "android.permission.BIND_ACCESSIBILITY_SERVICE"
assert any(
    node.attrib.get(android + "name", "").endswith("UpdateInstallReceiver")
    for node in application.findall("receiver")
)

fingerprint = re.search(r"certificate SHA-256 digest: ([a-f0-9]{64})", cert)[1]
expected_fp = Path(".github/signing.sha256").read_text().strip()
assert fingerprint == expected_fp, (fingerprint, expected_fp)
assert Path("app/build/outputs/mapping/release/mapping.txt").stat().st_size > 0

resources = resources_path.read_text(errors="replace")
for locale in ("ru", "tg", "en"):
    assert re.search(r"\(" + locale + r"\)", resources), locale

dex_text = dex_path.read_text(errors="replace")
defined_classes = set()
for line in dex_text.splitlines():
    match = re.match(r"^\s*C\s+\S+\s+\d+\s+\d+\s+\d+\s+(\S+)\s*$", line)
    if match:
        defined_classes.add(match.group(1))

required_classes = [
    "androidx.room.RoomDatabase",
    "com.sunosave.app.data.SunoDatabase",
    "com.sunosave.app.data.SunoDatabase_Impl",
    "com.sunosave.app.data.TrackDao",
    "com.sunosave.app.data.TrackDao_Impl",
    "androidx.work.WorkManager",
    "androidx.work.CoroutineWorker",
    "com.sunosave.app.updates.UpdateCheckWorker",
    "androidx.startup.AppInitializer",
    "androidx.startup.InitializationProvider",
    "com.sunosave.app.extract.SunoExtractor",
    "com.sunosave.app.SunoPreview",
    "com.sunosave.app.media.DownloadRequest",
    "com.sunosave.app.updates.UpdateInfo",
    "androidx.media3.session.MediaSessionService",
    "androidx.media3.exoplayer.ExoPlayer",
    "androidx.media3.session.MediaSession",
    "com.sunosave.app.media.PlaybackService",
]
missing_classes = [name for name in required_classes if name not in defined_classes]
assert not missing_classes, ("missing R8 classes", missing_classes)

apkanalyzer = Path(os.environ.get("APKANALYZER", ""))
assert apkanalyzer.is_file(), "APKANALYZER is not set"
for class_name in (
    "androidx.media3.session.MediaSessionService",
    "com.sunosave.app.media.PlaybackService",
):
    result = subprocess.run(
        [str(apkanalyzer), "dex", "code", "--class", class_name, "--method", "<init>()V", str(apk)],
        capture_output=True,
        text=True,
        timeout=120,
    )
    assert result.returncode == 0 and "<init>()V" in result.stdout, (
        "missing no-arg constructor",
        class_name,
        result.returncode,
        result.stderr[-500:],
    )

with ZipFile(apk) as archive:
    names = archive.namelist()
    assert not any(name.endswith((".p12", ".jks", ".session", ".env")) for name in names)
    assert not any("Full-Source-PRIVATE" in name for name in names)
    dex = b"".join(archive.read(name) for name in names if re.fullmatch(r"classes\d*\.dex", name))
    required_tokens = [
        b"Landroidx/room/RoomDatabase;",
        b"Landroidx/work/WorkManager;",
        b"Landroidx/startup/AppInitializer;",
        b"Lcom/sunosave/app/extract/SunoExtractor;",
        b"Lcom/sunosave/app/SunoPreview;",
        b"Lcom/sunosave/app/media/DownloadRequest;",
        b"Landroidx/media3/session/MediaSessionService;",
        b"Landroidx/media3/session/MediaSession;",
        b"Landroidx/media3/exoplayer/ExoPlayer;",
        b"com.sunosave.app.action.START_DOWNLOAD",
    ]
    for token in required_tokens:
        assert token in dex, token

    abis = {name.split("/")[1] for name in names if name.startswith("lib/") and name.count("/") >= 2}
    assert abis == {"arm64-v8a"}, abis
    required_libs = [
        "lib/arm64-v8a/libffmpegkit.so",
        "lib/arm64-v8a/libavcodec.so",
        "lib/arm64-v8a/libavformat.so",
        "lib/arm64-v8a/libavutil.so",
        "lib/arm64-v8a/libswresample.so",
        "lib/arm64-v8a/libswscale.so",
    ]
    for lib in required_libs:
        assert lib in names, lib

notes = json.loads(Path("changelog.json").read_text(encoding="utf-8"))
for language in ("ru", "tg", "en"):
    assert notes.get(language, "").strip(), language

update = {
    "packageName": package,
    "versionName": name,
    "versionCode": int(code),
    "minSdk": 26,
    "targetSdk": 36,
    "size": apk.stat().st_size,
    "apkUrl": f"https://github.com/UMEDJON12/sunosave-updates/releases/download/v{name}/SunoSave-{name}.apk",
    "sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
    "certificateSha256": fingerprint,
    "changelog": notes["ru"],
    "changelogs": notes,
}
assert update["versionName"] == expected_version
assert update["apkUrl"].endswith(f"/v{expected_version}/SunoSave-{expected_version}.apk")
Path("update.json").write_text(json.dumps(update, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

print(f"Certificate SHA-256: {fingerprint}")
print("Post-R8 verified: ru/tg/en locales, arm64-v8a native libraries, Room, WorkManager,")
print("Startup, JSON models, Media3 no-arg constructors, storage permissions and signature.")
