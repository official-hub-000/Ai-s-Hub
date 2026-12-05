---
name: refactor-planner
description: Plan safe refactors that improve structure without changing behavior. Use when code is messy but works.
---

# Refactor Planner

Sequence a refactor into small, verifiable steps that keep the build green.

## When to use
- The user wants to clean up code without breaking it
- A module is tangled and nobody knows where to start

## How to do it
1. Lock in behavior first: tests or a characterization script
2. Name the code smells precisely: duplication, god class, shotgun surgery
3. Order steps by dependency: extract, then move, then rename
4. Make each step small enough to review in one sitting
5. Define the verification for every step before starting

## Output
A numbered refactor plan with risk level and test coverage per step.

## Tips
- One behavior change per PR is a separate effort — do not mix it in
- Prefer mechanical moves first; they are easiest to verify
