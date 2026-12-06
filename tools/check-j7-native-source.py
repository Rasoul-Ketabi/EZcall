"""Guard the exact proven C source, normalizing only integration-specific names."""
import hashlib
from pathlib import Path

path = Path(__file__).resolve().parents[1] / "android/app/src/main/cpp/exynos_pcm.c"
raw = path.read_bytes()
header, content = raw.split(b"\n", 1)
assert header == b"/* Derived from Tether (MIT) via android-gsm-gateway 39d390c. See assets/licenses/Tether-LICENSE.txt. */"
content = content.replace(
    b"Java_app_ezcall_android_LegacyExynosPcm_",
    b"Java_org_persisca_gsmgateway_ExynosPcmWorker_",
)
blob = b"blob " + str(len(content)).encode("ascii") + b"\0" + content
actual = hashlib.sha1(blob).hexdigest()
expected = "0506984ec368f7cb78a817ca76b4eaea42191786"
assert actual == expected, f"Native implementation differs from Gateway: {actual}"
print("Native source matches tested GSM Gateway Git blob:", actual)
