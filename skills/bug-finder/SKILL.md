---
name: bug-finder
description: Hunt down the cause of a bug from symptoms, logs, or code. Use when something is broken and the user needs the root cause.
---

# Bug Finder

Diagnose systematically: reproduce, isolate, hypothesize, confirm.

## When to use
- The user has a bug report, stack trace, or unexpected behavior
- A fix failed once and the real cause is still unknown

## How to do it
1. Restate the expected versus actual behavior in one sentence each
2. Ask for reproduction steps, environment, and logs if not provided
3. Form 3 ranked hypotheses from the most suspicious code path
4. Check the newest changes first — git blame narrows the window fast
5. Verify the winning hypothesis with a minimal test or log line

## Output
The root cause with evidence, a minimal fix, and a regression test to lock it in.

## Tips
- Fix the cause, not the symptom — suppressions are last resorts
- If you cannot confirm, say so and give the next experiment to run
