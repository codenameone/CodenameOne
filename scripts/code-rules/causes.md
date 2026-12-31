# Root causes of the review findings

Every Java, C, C++ and Objective-C finding of CodeRabbit from December 18 to 31, 2026, by what was behind it.
A cause needs a gate that is fast and deterministic. "Planned" and "open" have none yet.
When you fix a finding, add it to `causes.tsv` under its cause, and add or widen the gate.

658 findings. `causes.tsv` has the pull request, comment and file of each.

## contract-copies (61)

Two implementations of one contract differ: a preview and its export, a simulator and a builder, a check and the code it predicts.

Gate: planned: duplicate check and cn1-sync pairs

## late-result (57)

A reply, timeout or queued callback acts after the state it belongs to was replaced.

Gate: planned: async path analyzer

## script-semantics (54)

The script engine differs from JavaScript or Python.

Gate: open: a table of expressions with the answers of the real engines

## unbounded-work (39)

Input decides how deep, how long or how large, and nothing limits it.

Gate: StringGrowthInLoop; planned: Error Prone UnboundedRecursion

## text-scan (37)

Source text is searched by hand, and a match in a string or comment counts.

Gate: open

## missed-invalidation (33)

A cached or derived value stays when something it was made from changes.

Gate: open

## arithmetic-range (31)

A sum, product or cast leaves its type and the wrong value passes a check.

Gate: RangeCheckOverflow; open: products, casts from double, C allocation sizes

## cleanup-on-failure (31)

A throw or early return skips restoring state, releasing or closing.

Gate: planned: Error Prone RestoreOutsideFinally

## weak-test (28)

A test passes without the behaviour it names, or depends on timing or the machine.

Gate: planned: Error Prone IgnoredOutcome; open: the rest

## reentrant-callback (21)

A listener called in the middle of an operation changes what the rest of it relies on.

Gate: planned: Error Prone StaleAfterCallback

## file-system (19)

Links, partial writes and paths behave otherwise than the code assumes.

Gate: open

## identity-collision (17)

A key, name or hash made from several values is the same for different ones.

Gate: open

## native-parking (17)

A native waits without parking its thread, parks twice, or touches Java while parked.

Gate: scripts/check-native-blocking-calls.py, scripts/check-ios-native-blocking-ir.py

## end-of-input (16)

A parser reads at the end of its input, or accepts what its grammar does not.

Gate: open

## secret-exposure (10)

A token or personal value reaches a place that should not see it.

Gate: planned: Error Prone SecretFollowsRedirect

## oracle-null-rules (9)

Oracle stores an empty text as NULL, and a comparison forgets it.

Gate: open: a table of comparisons run on Oracle and on another database

## native-memory-order (8)

Two threads share a field without the ordering that publishing it needs.

Gate: open

## device-class-library (6)

Compiles against the JDK, and not against vm/JavaAPI or CLDC11.

Gate: GenericWeakReference

## unsorted (164)

Not sorted yet.

Gate: open
