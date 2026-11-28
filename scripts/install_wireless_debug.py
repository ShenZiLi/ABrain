"""Install the ABrain debug APK and provision the Windows user's local Bailian key."""

import argparse
import ctypes
import json
import os
from pathlib import Path
import re
import shutil
import subprocess


ROOT = Path(__file__).resolve().parents[1]
APK = ROOT / "app/build/outputs/apk/debug/app-debug.apk"
KEY_CACHE = ROOT / ".abrain-local/bailian.dpapi"
WORKSPACE_CACHE = ROOT / ".abrain-local/bailian-workspace"
PACKAGE = "app.abrain"


def load_local_key():
    class Blob(ctypes.Structure):
        _fields_ = [
            ("size", ctypes.c_uint32),
            ("data", ctypes.POINTER(ctypes.c_ubyte)),
        ]

    encoded = bytes.fromhex(KEY_CACHE.read_text(encoding="ascii").strip())
    buffer = (ctypes.c_ubyte * len(encoded)).from_buffer_copy(encoded)
    encrypted, plaintext = Blob(len(encoded), buffer), Blob()
    crypt = ctypes.WinDLL("crypt32", use_last_error=True)
    unprotect = crypt.CryptUnprotectData
    unprotect.argtypes = [
        ctypes.POINTER(Blob), ctypes.c_void_p, ctypes.c_void_p, ctypes.c_void_p,
        ctypes.c_void_p, ctypes.c_uint32, ctypes.POINTER(Blob),
    ]
    unprotect.restype = ctypes.c_int
    if not unprotect(ctypes.byref(encrypted), None, None, None, None, 1, ctypes.byref(plaintext)):
        raise ctypes.WinError(ctypes.get_last_error())
    try:
        raw = ctypes.string_at(plaintext.data, plaintext.size)
        key = raw.decode("utf-16-le").strip("\0 \r\n")
        if not re.fullmatch(r"(?:sk|st)-[A-Za-z0-9_-]{13,253}", key):
            raise ValueError("Invalid Bailian key format in the local cache.")
        return key.encode("ascii")
    finally:
        ctypes.memset(plaintext.data, 0, plaintext.size)
        free = ctypes.WinDLL("kernel32").LocalFree
        free.argtypes = [ctypes.c_void_p]
        free.restype = ctypes.c_void_p
        free(plaintext.data)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--device", required=True, help="ADB wireless serial shown in adb devices.")
    parser.add_argument("--provision-only", action="store_true", help="Seed credentials into an already installed APK.")
    args = parser.parse_args()
    if os.name != "nt":
        parser.error("The local credential uses Windows DPAPI.")
    if not re.fullmatch(r"\d{1,3}(?:\.\d{1,3}){3}:\d{1,5}", args.device):
        parser.error("Use the wireless ADB IPv4 address and debug port.")
    sdk = Path(os.environ.get("ANDROID_HOME") or Path(os.environ["LOCALAPPDATA"]) / "Android/Sdk")
    sdk_adb = sdk / "platform-tools/adb.exe"
    adb = str(sdk_adb) if sdk_adb.is_file() else shutil.which("adb")
    if not adb:
        parser.error("Could not find Android platform-tools adb.")
    command = [adb, "-s", args.device]
    if not args.provision_only:
        subprocess.run([*command, "install", "-r", str(APK)], check=True)
    saved = subprocess.run([*command, "shell", "run-as", PACKAGE, "test", "-s", "no_backup/model-service.v1"], timeout=15)
    seed = {}
    if WORKSPACE_CACHE.is_file():
        workspace = WORKSPACE_CACHE.read_text(encoding="ascii").strip()
        if not re.fullmatch(r"[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?", workspace):
            parser.error("Invalid Bailian workspace ID in the local cache.")
        seed["workspace"] = workspace
    if saved.returncode != 0:
        if not KEY_CACHE.is_file():
            parser.error("The Windows user has no ABrain key cache.")
        seed["key"] = load_local_key().decode("ascii")
    if not seed:
        print("The existing Bailian settings were kept.")
        return
    payload = json.dumps(seed).encode("ascii")
    stage = f"run-as {PACKAGE} sh -c 'umask 077; mkdir -p files && cat > files/.bailian-bootstrap.tmp'"
    publish = (
        f"run-as {PACKAGE} sh -c 'test \"$(wc -c < files/.bailian-bootstrap.tmp)\" -eq {len(payload)} && "
        "mv files/.bailian-bootstrap.tmp files/.bailian-bootstrap'"
    )
    # Pipe the key to the app sandbox. The process arguments and output carry no credential.
    try:
        subprocess.run([*command, "shell", "-T", stage], input=payload, check=True, timeout=15)
        subprocess.run([*command, "shell", publish], check=True, timeout=15)
    finally:
        subprocess.run([*command, "shell", "run-as", PACKAGE, "rm", "-f", "files/.bailian-bootstrap.tmp"], timeout=15)
    subprocess.run([*command, "shell", "am", "force-stop", PACKAGE], check=True)
    print("Local Bailian settings are ready for the next launch.")


if __name__ == "__main__":
    main()
