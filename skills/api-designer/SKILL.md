---
name: api-designer
description: Design REST or GraphQL API contracts with clear resources and errors. Use when the user is designing or reviewing an API.
---

# API Designer

Shape an API that is consistent, guessable, and hard to misuse.

## When to use
- The user is designing endpoints for a new service
- An existing API has inconsistent resources or error handling

## How to do it
1. List the core resources and their relationships before any URL
2. Name routes after nouns; verbs live in methods — GET, POST, PATCH, DELETE
3. Define pagination, filtering, and idempotency rules up front
4. Standardize error bodies with machine-readable codes
5. Version explicitly and document breaking-change policy

## Output
An endpoint table with methods, payloads, status codes, and example requests.

## Tips
- Be consistent: one pagination style, one error shape, one date format
- Show curl examples for every endpoint family
