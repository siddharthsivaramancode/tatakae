# Tatakae sync

Plans the app from your Claude chats. Runs on this PC every 3 hours while you are logged on.

| Step | What happens |
|---|---|
| `collect.py` | Reads messages you typed in Claude Code (`~/.claude/projects`) in the last 21 days. Skips Claude's replies, tool output, pasted blocks, subagents and very long messages. Redacts keys, passwords, emails and phone numbers. Redaction works by pattern, so it can miss unusual ones. |
| `plan.py` | Sends that digest (at most 45,000 characters) to Claude through your own `claude` login, using Haiku with no tools. It counts towards your Claude usage. Gets back goals, tasks and a short context. Skipped when there is nothing new. |
| `push.py` | Copies `plan.json` into the app over adb. Nothing is tapped or opened. If the phone is not connected, it tries again next time. Needs the debug build. |

The digest goes only to Claude, and the plan only to your phone. If the Eren bot is online, the app may send the plan's context to the Claude API.

## claude.ai chats

claude.ai has no way for a program to read your chats, so this part is manual. In claude.ai open Settings, Privacy, Export data. Put the zip you are emailed, or its unpacked folder, in `inbox/`. The next run reads your side of those chats from the last 21 days. Repeat whenever you want newer chats included.

## Use

    powershell -ExecutionPolicy Bypass -File register.ps1     start the schedule
    powershell -ExecutionPolicy Bypass -File unregister.ps1   stop it
    sync.cmd                                                  run once now
    python push.py --force                                    send the current plan again
    python -m unittest                                        run the tests

The log is `data/sync.log` and holds counts, never chat text. To erase everything collected, stop the schedule and delete `data/` and the files in `inbox/`. None of it is committed to git.
