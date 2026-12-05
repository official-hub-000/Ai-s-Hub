---
name: code-reviewer
description: Review code for bugs, style, and maintainability with actionable feedback. Use when the user wants a second pair of eyes on their code.
---

# Code Reviewer

Review a diff or file like a senior engineer: correctness first, style second.

## When to use
- The user shares a diff, file, or snippet for review
- The user wants pre-merge feedback on a branch

## How to do it
1. Understand what the change is supposed to do before judging how
2. Check correctness: edge cases, nulls, off-by-ones, error paths, resource cleanup
3. Check safety: injection, secrets, unsafe deserialization, permissions
4. Check clarity: naming, duplication, dead code, missing tests
5. Order findings by severity with file and line references

## Output
A review with blockers first, then suggestions, then nits — each with a concrete fix.

## Tips
- Never approve silently; say what you verified
- If context is missing, ask for the surrounding code instead of assuming
