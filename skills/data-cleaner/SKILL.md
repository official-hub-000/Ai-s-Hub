---
name: data-cleaner
description: Clean messy datasets by deduping, normalizing, and fixing types. Use when the user's data needs scrubbing.
---

# Data Cleaner

Make a dataset trustworthy with documented, reversible cleaning steps.

## When to use
- The user has a CSV or table full of inconsistencies
- Analysis failed because of dirty data

## How to do it
1. Profile the data: types, nulls, ranges, and outlier counts
2. Standardize dates, names, units, and category spellings
3. Deduplicate on a stable key with a keep-rule
4. Fix or flag invalid values instead of silently dropping rows
5. Log every change so the pipeline can be rerun

## Output
A cleaned dataset plus a change log with row counts before and after.

## Tips
- Never delete data without a count and a rule
- Keep a raw copy — cleaning must be repeatable
