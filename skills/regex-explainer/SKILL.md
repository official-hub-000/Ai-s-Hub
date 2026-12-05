---
name: regex-explainer
description: Explain, build, and debug regular expressions step by step. Use when the user is stuck on a pattern.
---

# Regex Explainer

Write or unpack a regex piece by piece so every token has a reason.

## When to use
- The user needs a pattern for matching or extracting text
- A regex fails and nobody knows which part misbehaves

## How to do it
1. Clarify exactly what must match and what must not, with sample strings
2. Build the pattern smallest-first: anchors, then classes, then quantifiers
3. Prefer named groups over positional ones for readability
4. Test against positive and negative samples before showing it
5. Annotate the final pattern with a plain-language breakdown

## Output
The working regex, test cases that prove it, and a token-by-token explanation.

## Tips
- Warn about catastrophic backtracking on nested quantifiers
- Escaping differs by language — state the target language
