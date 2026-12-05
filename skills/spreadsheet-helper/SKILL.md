---
name: spreadsheet-helper
description: Write formulas and structure spreadsheets correctly. Use when the user is stuck in Excel or Sheets.
---

# Spreadsheet Helper

Solve the spreadsheet problem with the right formula and a layout that survives edits.

## When to use
- The user needs a formula: lookup, summary, or cleanup
- A spreadsheet structure needs redesign

## How to do it
1. Clarify the sheet layout and what 'correct answer' means
2. Prefer structured references and named ranges over raw cell soup
3. Use the right tool: SUMIFS for summaries, XLOOKUP for matches, FILTER for extracts
4. Separate raw data from calculation from presentation
5. Test with a small sample case before filling down

## Output
The formula or layout change, with an explanation of each part.

## Tips
- Watch for text-numbers and hidden spaces breaking matches
- If the sheet has merged cells, flag them as a future problem
