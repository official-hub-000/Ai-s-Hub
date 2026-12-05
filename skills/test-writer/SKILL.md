---
name: test-writer
description: Write unit and integration tests that actually catch regressions. Use when the user needs test coverage.
---

# Test Writer

Design tests around behavior and edge cases, not line-count theater.

## When to use
- The user needs unit, integration, or regression tests
- Existing tests pass even when the code is broken

## How to do it
1. Identify the public behavior under test and its contract
2. List happy path, boundary values, and failure modes
3. Write the smallest test that fails before the fix and passes after
4. Use descriptive test names that read as sentences
5. Mock only true external boundaries — test the real logic where possible

## Output
Test code with a brief case table: input, expected, and why it matters.

## Tips
- Every bug fix gets a regression test first
- Avoid tests that depend on execution order or the clock
