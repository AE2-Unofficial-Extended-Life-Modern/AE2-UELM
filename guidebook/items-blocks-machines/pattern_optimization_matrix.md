---
navigation:
  parent: items-blocks-machines/items-blocks-machines-index.md
  title: Pattern Optimization Matrix
  icon: pattern_optimization_matrix
  position: 210
categories:
- devices
item_ids:
- ae2:pattern_optimization_matrix
---

# The Pattern Optimization Matrix

<BlockImage id="pattern_optimization_matrix" scale="8" />

A crafting job that runs a [processing pattern](patterns.md) thousands of times makes the
[Pattern Provider](pattern_provider.md) push that pattern thousands of times. The Pattern Optimization Matrix lets you
multiply those patterns so the same job needs far fewer pushes.

The matrix has no screen of its own. It only needs to be connected to the network and uses a channel.

## Optimizing Patterns

1. Request a craft as usual. Once the crafting plan is calculated, click the **Optimize Patterns** button on the left
   side of the confirmation screen. The button is only available while an active matrix is on the network.
2. The optimizer lists every processing pattern the plan uses, along with the number of steps (pattern pushes) it needs.
3. Enter the maximum number of steps you want per pattern. Every pattern that needs more steps is multiplied by the
   smallest power of two that brings it down to that number. Each entry shows the multiplier and the new step count.
4. Click an entry to exclude it from optimization. Click it again to include it.
5. Click **Optimize**. All copies of the affected patterns on the network are rewritten with multiplied input and output
   amounts, and the crafting plan is recalculated with them.

Only processing patterns are changed. Crafting, smithing and stonecutting patterns are never touched. A pattern is only
multiplied as far as its amounts allow, so very large amounts limit the multiplier. Every push also needs its power at
once, so one push never takes more than half of the power the network can store.

Make sure the machines your providers push into can accept the larger inputs. A machine that cannot accept all inputs of
a multiplied pattern at once will block that pattern.

Patterns that return one of their inputs, such as a catalyst or a mold, start out excluded: multiplying them also
multiplies how many of that input the job needs at once. Patterns used by crafting jobs that are currently running are
not offered at all, since changing them would leave those jobs without a provider for their pattern.

If the plan can no longer craft the same amount with the multiplied patterns, or you close it before it is calculated,
the optimization is undone automatically. Multiplied patterns that the new plan does not use are restored as well.

## Excluding Pattern Providers

Every [Pattern Provider](pattern_provider.md) has a **Pattern Optimization** toggle on the left side of its screen.
Patterns in providers where this is turned off are never changed. Any pattern that is also stored in such a provider is
left out of the optimizer entirely, so all copies of a pattern always stay identical.

## Recipe

<RecipeFor id="pattern_optimization_matrix" />
