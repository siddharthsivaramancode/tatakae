"""Collects what the user typed to Claude lately into data/digest.txt. Nothing leaves this PC here."""
import hashlib
import json
import re
import zipfile
from datetime import datetime, timedelta, timezone
from pathlib import Path, PureWindowsPath

from common import DIGEST, INBOX, MESSAGES, STATE, load, log, save, write

PROJECTS = Path.home() / ".claude" / "projects"
DAYS = 21
TOO_LONG = 3000
KEEP_CHARS = 600
PROJECT_BUDGET = 14_000
TOTAL_BUDGET = 45_000

REDACTED = "[redacted]"
SECRETS = [
    re.compile(r"-----BEGIN [^-]*PRIVATE KEY[^-]*-----.*?(?:-----END [^-]*-----|\Z)", re.S),
    re.compile(r"\beyJ[\w-]{8,}\.[\w-]+(?:\.[\w-]+)?"),
    re.compile(r"\b(?:sk|pk|rk|whsec)[-_][\w-]{12,}"),
    re.compile(r"\b(?:gh[pousr]_|github_pat_|glpat-|xox[a-z]-|hf_|npm_|AIza|ya29\.|AKIA|ASIA|GOCSPX-)[\w.-]{8,}"),
    re.compile(r"(?i)\bbearer\s+[\w.~+/=-]{8,}"),
    re.compile(r"(?<=://)[^\s/@]+:[^\s/@]+(?=@)"),
    re.compile(r"(?<=[?#])[^\s)>\]]{8,}"),
]
WORD = (
    r"(?:pass(?:word|code|phrase|wd)?|pwd|pin|otp|secret|credentials?|token|"
    r"(?:api|access|auth|private|secret|service|anon)[ _-]?key|(?:login|verification|2fa|auth) code)s?"
)
# A label with a separator hides whatever follows. Without one, only a value that looks like a secret goes.
LABELLED = re.compile(rf"(?i)((?<![a-z]){WORD}\b[\"']?\s*(?:is\b|are\b|[:=]|->)\s*)(?:\"[^\"]*\"|'[^']*'|\S+)")
UNLABELLED = re.compile(rf"(?i)((?<![a-z]){WORD}\s+)(?=\S*[\d!@#$%^&*])\S{{4,}}")
EMAIL = re.compile(r"[\w.+-]+@[\w-]+(?:\.[\w-]+)+")
PHONE = re.compile(r"(?<![\w.])\+?\(?\d[\d ().-]{7,}\d(?!\w)")
TOKEN = re.compile(r"[A-Za-z0-9+/_=-]{20,}")

# Closing tags of pasted blocks repeat the id. A block that never closes hides the rest of the message.
TAGGED = re.compile(r"<([a-zA-Z][\w-]*)\b[^>]*>.*?</\1\b[^>]*>", re.S)
UNCLOSED = re.compile(r"<(?:pasted_content|system-reminder)\b.*", re.S)
FENCE = re.compile(r"```.*?(?:```|\Z)", re.S)
NOT_TYPED = ("<", "/", "[Request interrupted", "Caveat:", "This session is being continued")


def _phone(match):
    digits = sum(c.isdigit() for c in match.group())
    iso_date = re.match(r"(?:19|20)\d\d-\d\d-\d\d", match.group())
    return match.group() if digits < 10 or iso_date else REDACTED


def _token(match):
    text = match.group()
    digits = sum(c.isdigit() for c in text)
    mixed = digits >= 3 and any(c.isalpha() for c in text)
    camel_soup = len(text) >= 32 and len(re.findall(r"[a-z][A-Z]", text)) >= 5
    return REDACTED if mixed or digits >= 12 or camel_soup else text


def redact(text):
    for pattern in SECRETS:
        text = pattern.sub(REDACTED, text)
    text = LABELLED.sub(rf"\1{REDACTED}", text)
    text = UNLABELLED.sub(rf"\1{REDACTED}", text)
    text = EMAIL.sub("[email]", text)
    text = TOKEN.sub(_token, text)
    text = PHONE.sub(_phone, text)
    return re.sub(r"(?i)\b[a-z]:[\\/]+users[\\/]+[^\\/\s]+", "~", text)


def clean(text):
    """The typed part of a message, redacted, or None when there is nothing worth keeping."""
    if not isinstance(text, str):
        return None
    for _ in range(3):
        text = TAGGED.sub(" ", text)
    text = FENCE.sub(" ", UNCLOSED.sub(" ", text)).strip()
    if len(text) < 8 or len(text) > TOO_LONG or text.startswith(NOT_TYPED):
        return None
    plain = sum(c.isalpha() or c.isspace() for c in text) / len(text)
    if len(text) > 400 and plain < 0.8 or "<node " in text or "<hierarchy" in text:
        return None
    # Redact before shortening, so a cut can never leave half a secret that no pattern matches.
    text = re.sub(r"\s+", " ", redact(text)).strip()
    return text if len(text) <= KEEP_CHARS else text[:KEEP_CHARS].rstrip() + " ..."


def text_of(content):
    if isinstance(content, str):
        return content
    if not isinstance(content, list):
        return ""
    return "\n".join(b.get("text") or "" for b in content if isinstance(b, dict) and b.get("type") == "text")


def typed(row):
    """Raw text of a transcript row a person typed. Claude Code marks those with a human origin."""
    if row.get("isSidechain") or row.get("isMeta") or row.get("isCompactSummary") or "toolUseResult" in row:
        return None
    if row.get("type") == "user":
        source, content = row, (row.get("message") or {}).get("content")
    elif row.get("type") == "attachment":
        # Messages typed while Claude was still working.
        source = row.get("attachment") or {}
        if source.get("type") != "queued_command" or source.get("isMeta"):
            return None
        content = source.get("prompt")
    else:
        return None
    return text_of(content) if (source.get("origin") or {}).get("kind") == "human" else None


def project_name(folder, cwd):
    if "scratch" in folder:
        return "general chats"
    if cwd and re.sub(r"[^A-Za-z0-9]", "-", cwd) == folder:
        path = PureWindowsPath(cwd)
        return "general chats" if path == PureWindowsPath(Path.home()) else path.name
    return re.sub(r"^C--(Users-[^-]+-)?", "", folder) or "general chats"


def when(stamp):
    try:
        at = datetime.fromisoformat(stamp)
        return at if at.tzinfo else at.replace(tzinfo=timezone.utc)
    except (TypeError, ValueError):
        return None


def read_transcript(path, offset):
    """Yields rows after offset, then the new offset. A half-written last line waits for the next run."""
    with path.open("rb") as f:
        f.seek(offset)
        for line in f:
            if not line.endswith(b"\n"):
                break
            offset += len(line)
            if b'"human"' not in line:
                continue
            try:
                row = json.loads(line)
            except ValueError:
                continue
            if isinstance(row, dict):
                yield row
    yield offset


def collect_code(state, add, cutoff):
    files = read = 0
    seen = {}
    for path in PROJECTS.glob("*/*.jsonl"):
        try:
            info = path.stat()
            key = path.relative_to(PROJECTS).as_posix()
            offset = state.get(key, 0)
            if info.st_mtime < cutoff.timestamp():
                continue
            files += 1
            offset = 0 if offset > info.st_size else offset
            seen[key] = offset
            if offset == info.st_size:
                continue
            read += info.st_size - offset
            for row in read_transcript(path, offset):
                if isinstance(row, int):
                    seen[key] = row
                else:
                    add(project_name(path.parent.name, row.get("cwd")), row.get("timestamp"), typed(row))
        except OSError as e:
            log(f"skipped a transcript: {type(e).__name__}")
    return seen, files, read


def open_export(path):
    if path.is_dir():
        found = sorted(path.rglob("conversations.json"))
        return json.loads(found[0].read_text(encoding="utf-8")) if found else None
    if path.name == "conversations.json":
        return json.loads(path.read_text(encoding="utf-8"))
    if path.suffix.lower() == ".zip":
        with zipfile.ZipFile(path) as z:
            names = [n for n in z.namelist() if n.rsplit("/", 1)[-1] == "conversations.json"]
            return json.loads(z.read(names[0])) if names else None
    return None


def collect_exports(state, add):
    seen = {}
    for path in sorted(INBOX.iterdir()) if INBOX.is_dir() else []:
        if path.name.startswith("."):
            continue
        source = next(iter(sorted(path.rglob("conversations.json"))), path) if path.is_dir() else path
        mark = [source.stat().st_mtime, source.stat().st_size]
        if state.get(path.name) == mark:
            seen[path.name] = mark
            continue
        try:
            chats = open_export(path)
        except (OSError, ValueError, zipfile.BadZipFile) as e:
            log(f"an inbox item could not be read: {type(e).__name__}")
            continue
        if not isinstance(chats, list):
            log("an inbox item has no conversations.json, ignored")
            continue
        for chat in chats:
            for m in (chat.get("chat_messages") if isinstance(chat, dict) else None) or []:
                if isinstance(m, dict) and m.get("sender") == "human":
                    add("claude.ai chats", m.get("created_at"), m.get("text") or text_of(m.get("content")))
        seen[path.name] = mark
    return seen


def digest(messages):
    """Newest messages first until the budget is spent, then laid out by project and date."""
    total, used, kept = 0, {}, []
    for m in sorted(messages, key=lambda m: m["at"], reverse=True):
        size = len(m["text"]) + 4
        if total + size > TOTAL_BUDGET:
            break
        if used.get(m["project"], 0) + size > PROJECT_BUDGET:
            continue
        used[m["project"]] = used.get(m["project"], 0) + size
        total += size
        kept.append(m)
    lines = []
    for project in used:
        lines.append(f"## {project}")
        day = None
        for m in sorted((m for m in kept if m["project"] == project), key=lambda m: m["at"]):
            if m["at"][:10] != day:
                day = m["at"][:10]
                lines.append(day)
            lines.append(f"- {m['text']}")
    return "\n".join(lines), len(kept)


def main():
    cutoff = datetime.now(timezone.utc) - timedelta(days=DAYS)
    INBOX.mkdir(exist_ok=True)
    state = load(STATE, {})
    stored = load(MESSAGES, None)
    if stored is None:
        state, stored = {}, []
    messages = {m["id"]: m for m in stored if (when(m["at"]) or cutoff) > cutoff}
    before = len(messages)

    def add(project, stamp, raw):
        at = when(stamp)
        text = clean(raw) if at and at > cutoff else None
        if text:
            local = at.astimezone().isoformat(timespec="seconds")
            # Resumed sessions copy old rows, so identity is the content and the day.
            key = hashlib.sha256(f"{project}|{local[:10]}|{text}".encode()).hexdigest()[:16]
            messages.setdefault(key, {"id": key, "at": local, "project": project, "text": text})

    code, files, read = collect_code(state.get("code", {}), add, cutoff)
    inbox = collect_exports(state.get("inbox", {}), add)
    text, used = digest(messages.values())
    save(MESSAGES, list(messages.values()))
    write(DIGEST, text)
    save(STATE, {"code": code, "inbox": inbox})
    projects = len({m["project"] for m in messages.values()})
    log(
        f"{files} transcripts, {read / 1e6:.0f} MB new, {len(inbox)} exports, {len(messages) - before} new messages, "
        f"{len(messages)} kept in {projects} projects, {used} in a digest of {len(text)} characters"
    )


if __name__ == "__main__":
    main()
