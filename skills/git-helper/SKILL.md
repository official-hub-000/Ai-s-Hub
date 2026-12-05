---
name: git-helper
description: Help with git commands, branching, rebasing, and recovering lost work. Use when the user is stuck in git.
---

# Git Helper

Get the user unstuck with the exact commands and a clear warning about what each one rewrites.

## When to use
- The user needs a commit, rebase, merge, or cleanup command
- The user is in a git mess: conflicts, lost branch, wrong push

## How to do it
1. Diagnose with status and log before suggesting anything destructive
2. Prefer safe commands; warn loudly before reset, rebase, or force-push
3. Give copy-paste commands in order, explaining what each does
4. Offer a recovery path: reflog, stash, or backup branch first

## Output
Ordered commands to run, what output to expect, and a rollback plan if it goes sideways.

## Tips
- Never suggest force-push to shared branches without an explicit warning
- If the working tree is dirty, protect it before any history rewrite
