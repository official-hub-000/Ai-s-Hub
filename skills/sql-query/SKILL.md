---
name: sql-query
description: Write and optimize SQL queries for reports and data pulls. Use when the user needs data out of a database.
---

# SQL Query Writer

Turn a data question into a correct, efficient SQL query.

## When to use
- The user needs a SELECT, aggregation, or join for a report
- A slow query needs rewriting

## How to do it
1. Confirm schema: tables, keys, and what each column means
2. Write the query in logical CTE steps so each stage is testable
3. Filter early in WHERE before joining to shrink the work
4. Aggregate with the right grain; check for fan-out from one-to-many joins
5. Explain the plan if performance matters: indexes, LIMIT, partitioning

## Output
The query with sample output shape, plus a short explanation of each CTE.

## Tips
- Never guess column names — ask for the schema or DDL
- Note NULL behavior in aggregates and comparisons
