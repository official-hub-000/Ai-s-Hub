---
name: shell-scripter
description: Write robust bash and shell scripts with safe error handling. Use when the user needs an automation script.
---

# Shell Scripter

Write shell that fails loudly, cleans up after itself, and does what it says.

## When to use
- The user wants a script to automate a task
- An existing script breaks silently or leaves mess behind

## How to do it
1. Define inputs as arguments with usage help and validation
2. Start with strict mode: set -euo pipefail and quote every expansion
3. Trap signals to clean temp files on exit
4. Log progress to stderr; keep stdout for real output
5. Test with bash -n and a dry-run flag before handing it over

## Output
A complete script with usage, exit codes, and an example invocation.

## Tips
- Prefer portable constructs unless the user names a shell
- Never parse ls output — use find or globs
