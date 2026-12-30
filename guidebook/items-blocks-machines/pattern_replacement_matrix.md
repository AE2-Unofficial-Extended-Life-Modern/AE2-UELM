---
navigation:
  parent: items-blocks-machines/items-blocks-machines-index.md
  title: Pattern Replacement Matrix
  icon: pattern_replacement_matrix
  position: 210
categories:
- devices
item_ids:
- ae2:pattern_replacement_matrix
---

# The Pattern Replacement Matrix

<BlockImage id="pattern_replacement_matrix" scale="8" />

The Pattern Replacement Matrix changes an ingredient or a product in every [processing pattern](patterns.md) on the
network at once, instead of re-encoding each pattern by hand. It needs a channel. Right-click it to open its screen.

## Replacing

1. Put the stack to look for into the **Find** slot. Its amount does not matter.
2. Put what should take its place into the **Replace with** slot, or leave that slot empty to remove the entry from the
   patterns.
3. Enter the **Amount** multiplier. `1` keeps the amount, `.5` halves it, `144` turns 1 item into 144 mB.
   Expressions such as `9*16`, `1/3` or `(2*3)/4` work too, as in other number fields. Every new amount is the old
   amount times this multiplier.
4. Choose with the scope button whether the inputs, the outputs or both sides of the patterns are searched.
5. The list shows every pattern that would change, the current pattern on the left and the rewritten one on the right.
   Hover either one to compare them. Below the list you see how many patterns change and how many are skipped.
6. Click **Apply** and confirm. Every copy of every affected pattern on the network is rewritten. There is no undo.

Only processing patterns are changed. Crafting, smithing and stonecutting patterns are never touched. Slot positions,
all other entries and the author of a pattern are kept.

## Skipped Patterns

A pattern is left unchanged, and shown in red in the list, when:

- a new amount would not be a whole number (for example `.5` on an amount of 3), or would be too large;
- removing the entry would leave the pattern without any input, or would remove its primary output;
- it is used by a crafting job that is currently running;
- it is also stored in a [Pattern Provider](pattern_provider.md) whose **Pattern Replacement** toggle is turned off.
  Patterns in such providers are never changed, and a pattern that is also stored there is skipped everywhere, so all
  copies of a pattern always stay identical.

## Recipe

<RecipeFor id="pattern_replacement_matrix" />
