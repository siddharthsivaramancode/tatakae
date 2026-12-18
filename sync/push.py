"""Delivers data/plan.json to the app over adb. Sends no input and opens nothing on the phone.

Writes files/sync.json through run-as (debug builds only), then asks the app to import it.
--force sends the plan again even if it was already delivered.
"""
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

from common import NO_WINDOW, PLAN, PUSH_STATE, load, log, save

PACKAGE = "com.paths.tatakae"
ACTION = f"{PACKAGE}.SYNC"
RECEIVER = f"{PACKAGE}/.service.SyncReceiver"
MAX_BYTES = 64 * 1024
IMPORTED, REFUSED, PAUSED = 1, 2, 3
WRITE = (
    f"run-as {PACKAGE} sh -c "
    "'mkdir -p files && cat > files/sync.json.part && mv files/sync.json.part files/sync.json'"
)


def find_adb():
    places = [
        Path(os.environ.get(name, "")) / "platform-tools" / "adb.exe"
        for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT") if os.environ.get(name)
    ]
    local = Path(os.environ.get("LOCALAPPDATA", ""))
    places.append(local / "Android" / "Sdk" / "platform-tools" / "adb.exe")
    places += (local / "Microsoft" / "WinGet" / "Packages").glob("Google.PlatformTools_*/platform-tools/adb.exe")
    return shutil.which("adb") or next((str(p) for p in places if p.is_file()), None)


def run(command, data=None):
    return subprocess.run(
        command, input=data, stdin=subprocess.DEVNULL if data is None else None,
        capture_output=True, timeout=60, creationflags=NO_WINDOW,
    )


def physical(listing):
    """Serials of ready phones from `adb devices`, USB before wireless, emulators left out."""
    serials = []
    for row in listing.splitlines()[1:]:
        parts = row.split()
        if len(parts) >= 2 and parts[1] == "device":
            serials.append(parts[0])
    real = [s for s in serials if not re.match(r"emulator-|localhost:|127\.", s)]
    return sorted(real, key=lambda s: ":" in s or "._adb" in s)


def pick(adb, serials):
    for serial in serials:
        emulated = run([adb, "-s", serial, "shell", "getprop ro.kernel.qemu; getprop ro.boot.qemu"]).stdout
        if b"1" not in emulated and run([adb, "-s", serial, "shell", f"pm path {PACKAGE}"]).stdout.startswith(b"package:"):
            return serial
    return None


def deliver(adb, serial, payload):
    """True when the file is on the phone, along with the app's answer to the broadcast."""
    wrote = run([adb, "-s", serial, "shell", "-T", WRITE], payload)
    if wrote.returncode:
        return False, None
    sent = run([adb, "-s", serial, "shell", f"am broadcast -a {ACTION} -n {RECEIVER}"])
    answer = re.search(rb"result=(-?\d+)", sent.stdout)
    return True, int(answer.group(1)) if answer else None


def paused():
    """Asks the phone. When it cannot be reached, the last answer still counts."""
    mark = Path(__file__).resolve().parent / "data" / "paused"
    try:
        adb = find_adb()
        serial = adb and pick(adb, physical(run([adb, "devices"]).stdout.decode(errors="replace")))
        if not serial:
            return mark.exists()
        sent = run([adb, "-s", serial, "shell", f"am broadcast -a {ACTION} -n {RECEIVER}"])
        if b"result=" not in sent.stdout:
            return mark.exists()
        if f"result={PAUSED}".encode() in sent.stdout:
            mark.touch()
            return True
        mark.unlink(missing_ok=True)
        return False
    except (OSError, subprocess.TimeoutExpired):
        return mark.exists()


def main():
    if "--paused" in sys.argv:
        return 0 if paused() else 1
    plan = load(PLAN, None)
    if not plan:
        return 0
    if "--force" not in sys.argv and load(PUSH_STATE, {}).get("delivered") == plan["generatedAt"]:
        return 0
    payload = PLAN.read_bytes()
    if len(payload) > MAX_BYTES:
        log("plan.json is too large, not sent")
        return 1
    adb = find_adb()
    if not adb:
        log("adb not found")
        return 1
    try:
        serial = pick(adb, physical(run([adb, "devices"]).stdout.decode(errors="replace")))
        if not serial:
            return 0
        written, answer = deliver(adb, serial, payload)
    except (OSError, subprocess.TimeoutExpired) as e:
        log(f"phone did not respond ({type(e).__name__}), will retry")
        return 0
    if not written:
        log("could not write to the app, is the debug build installed? Will retry")
        return 1
    if answer == REFUSED:
        log("the app refused the plan, see `adb logcat -s Sync`")
        return 1
    if answer == PAUSED:
        log("the app is paused, the plan waits on the phone")
        return 0
    # The app also reads the file when it starts, so an unanswered broadcast only delays the import.
    save(PUSH_STATE, {"delivered": plan["generatedAt"]})
    log("plan imported" if answer == IMPORTED else "plan is on the phone, the app will import it when it next starts")
    return 0


if __name__ == "__main__":
    sys.exit(main())
