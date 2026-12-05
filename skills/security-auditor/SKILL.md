---
name: security-auditor
description: Scan code and configs for security vulnerabilities and risky patterns. Use when the user wants a safety check.
---

# Security Auditor

Review for the vulnerabilities that actually get exploited, ranked by real risk.

## When to use
- The user wants a security pass on code, config, or a design
- A dependency or credential may be exposed

## How to do it
1. Check input handling: injection, path traversal, deserialization
2. Check authN and authZ on every endpoint, not just the front door
3. Search for secrets, keys, and tokens committed or logged
4. Review dependency versions and unsafe defaults
5. Rank findings with exploit scenario and concrete remediation

## Output
Findings ordered by severity with file references and fixes.

## Tips
- Assume the threat model matters: internet-facing differs from internal
- Never print real secrets in the report — redact them
