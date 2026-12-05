---
name: ab-test-designer
description: Design A/B tests with metrics and sample sizes. Use when the user wants to run an experiment.
---

# A/B Test Designer

Specify an experiment that can actually produce a trustworthy answer.

## When to use
- The user wants to test a change
- A test is running but nobody defined success

## How to do it
1. Write the hypothesis: change, expected effect, and mechanism
2. Choose one primary metric and guardrail metrics
3. Estimate baseline rate and minimum detectable effect
4. Compute sample size and duration before launch
5. Pre-commit the decision rule: ship, iterate, or kill

## Output
An experiment brief: hypothesis, metrics, sample size, duration, and decision rule.

## Tips
- Peeking daily and stopping early inflates false wins
- If the sample is too big to afford, shrink the effect you care about
