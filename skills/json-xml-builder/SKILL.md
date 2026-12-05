---
name: json-xml-builder
description: Construct valid JSON and XML payloads from requirements. Use when the user needs structured data shaped correctly.
---

# JSON and XML Builder

Produce exact, valid structured payloads with the right nesting and types.

## When to use
- The user needs a JSON or XML body for an API or config
- A payload fails validation and needs rebuilding

## How to do it
1. Clarify the schema, required fields, and target API if known
2. Build the structure from the outside in with correct types
3. Validate against the schema or a sample response
4. Show pretty-printed and minified versions when useful

## Output
A valid payload plus a field-by-field note on anything non-obvious.

## Tips
- Match existing examples exactly — field names and casing matter
- Dates, numbers, and booleans get real types, not strings
