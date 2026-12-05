---
name: chart-picker
description: Recommend the right chart type for a given dataset and question. Use when the user is unsure how to visualize.
---

# Chart Picker

Match the data shape and the audience's question to a chart that cannot mislead.

## When to use
- The user has data and wants to know what chart to use
- A chart choice needs justification

## How to do it
1. Classify the task: compare, trend, distribution, correlation, composition
2. Check data shape: categories, time points, and count of series
3. Rule out chart types that would distort or clutter
4. Pick the simplest form that answers the question
5. Note the one encoding to get right: zero baseline, color, or order

## Output
A recommended chart with runner-up options and why they were ranked.

## Tips
- Pie charts only for a few parts summing to a whole
- Correlation plots need a note that causation is not implied
