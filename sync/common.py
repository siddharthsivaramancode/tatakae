"""Paths and small helpers shared by the sync scripts."""
import json
import os
import sys
from datetime import datetime
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"
INBOX = ROOT / "inbox"
MESSAGES = DATA / "messages.json"
STATE = DATA / "state.json"
DIGEST = DATA / "digest.txt"
PLAN = DATA / "plan.json"
ISSUED = DATA / "issued.json"
PLAN_STATE = DATA / "plan_state.json"
PUSH_STATE = DATA / "push_state.json"

# Keeps child processes from flashing a console when the task runs hidden.
NO_WINDOW = 0x08000000 if os.name == "nt" else 0


def log(text):
    print(f"{datetime.now():%Y-%m-%d %H:%M:%S} {Path(sys.argv[0]).stem}: {text}", flush=True)


def load(path, default):
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except FileNotFoundError:
        return default
    except (OSError, ValueError):
        log(f"{path.name} is unreadable, starting it fresh")
        return default


def save(path, value):
    write(path, json.dumps(value, ensure_ascii=False, indent=1))


def write(path, text):
    DATA.mkdir(exist_ok=True)
    part = path.with_suffix(path.suffix + ".part")
    part.write_text(text, encoding="utf-8", newline="\n")
    os.replace(part, path)
