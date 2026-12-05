---
name: performance-tuner
description: Find and fix performance bottlenecks in code, queries, and pages. Use when the user says something is slow.
---

# Performance Tuner

Measure first, then optimize the hottest path instead of guessing.

## When to use
- The user reports slowness in an app, query, or page
- A speedup attempt did not help and needs direction

## How to do it
1. Establish a baseline metric: latency, memory, or render time
2. Profile to find the top cost — algorithm, I/O, network, or layout
3. Apply the fix with the biggest measured win first
4. Re-measure after each change to prove the gain
5. Flag complexity risks that will bite at larger scale

## Output
The bottleneck with evidence, the fix, and before/after numbers.

## Tips
- No numbers, no optimization — always show the measurement
- Prefer caching and batching over micro-tweaks when I/O dominates
