"""Fetch the pinned device and simulator slices for Xcode and xtool."""
import hashlib
import pathlib
import plistlib
import sys
import tempfile
import urllib.request
import zipfile

version = "150.7871.10"
digest = "932388d130d5ff97adcee4a03f217a66f5ed24826d498e41bf4f45875e3bd572"
vendor = pathlib.Path(__file__).resolve().parent / "Vendor"
target = vendor / "WebRTC.xcframework"
vendor.mkdir(exist_ok=True)
if target.exists():
    if all((target / name).is_file() for name in ("Info.plist", ".version")) and (target / ".version").read_text().strip() == digest:
        sys.exit(0)
    sys.exit("Move the existing WebRTC.xcframework out of Vendor before installing the pinned version")
with tempfile.TemporaryDirectory(dir=vendor) as tmp:
    path = pathlib.Path(tmp) / "WebRTC.zip"
    if len(sys.argv) > 1:
        path = pathlib.Path(sys.argv[1])
    else:
        urllib.request.urlretrieve(f"https://github.com/webrtc-sdk/Specs/releases/download/{version}/WebRTC.xcframework.zip", path)
    with path.open("rb") as src:
        sha = hashlib.sha256()
        for block in iter(lambda: src.read(1048576), b""):
            sha.update(block)
    if sha.hexdigest() != digest:
        raise ValueError("Unexpected WebRTC archive digest")
    with zipfile.ZipFile(path) as archive:
        info = plistlib.loads(archive.read("WebRTC.xcframework/Info.plist"))
        libs = [lib for lib in info["AvailableLibraries"] if lib["SupportedPlatform"] == "ios"
                and lib.get("SupportedPlatformVariant") in (None, "simulator")]
        if len(libs) != 2:
            raise ValueError("Unexpected iOS platforms")
        for lib in libs:
            prefix = "WebRTC.xcframework/" + lib["LibraryIdentifier"] + "/WebRTC.framework/"
            for name in archive.namelist():
                if name.startswith(prefix):
                    archive.extract(name, tmp)
            (pathlib.Path(tmp) / prefix / "WebRTC").chmod(0o755)
            lib.pop("DebugSymbolsPath", None)
        info["AvailableLibraries"] = libs
        directory = pathlib.Path(tmp) / "WebRTC.xcframework"
        (directory / "Info.plist").write_bytes(plistlib.dumps(info))
        (directory / ".version").write_text(digest)
        directory.rename(target)
