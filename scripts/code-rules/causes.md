# Root causes of the review findings

Every Java, C, C++ and Objective-C finding of CodeRabbit from December 18 to 31, 2026, by what was behind it.
A cause needs a gate that is fast and deterministic. "Open" has none yet.
When you fix a finding, add it to `causes.tsv` under its cause, and add or widen the gate.

658 findings. `causes.tsv` has the pull request, comment and file of each.

## sibling-case (77)

A fix or a rule covers one case, and the case beside it (another platform, type, overload or branch) is left out.

Gate: open

## late-result (64)

A reply, timeout or queued callback acts after the state it belongs to was replaced.

Gate: LateCallback, scripts/check-native-code-rules.py: NativeLateBlock; open: paths across classes, delegate methods, database transactions, account erasure

## contract-copies (60)

Two implementations of one contract differ: a preview and its export, a simulator and a builder, a check and the code it predicts.

Gate: scripts/check-duplicates.py: cn1-sync pairs; open: copies nobody marked

## script-semantics (54)

The script engine differs from JavaScript or Python.

Gate: open: a table of expressions with the answers of the real engines

## unbounded-work (39)

Input decides how deep, how long or how large, and nothing limits it.

Gate: StringGrowthInLoop, UnboundedRecursion, InputSizedArray; open: budgets of the script engine. Tried and dropped: a method that walks shared interfaces without remembering them (2 findings, 20 false hits)

## text-scan (37)

Source text is searched by hand, and a match in a string or comment counts.

Gate: open

## cleanup-on-failure (36)

A throw or early return skips restoring state, releasing or closing.

Gate: RestoreOutsideFinally, CloseSkipped; open: undoing half an operation

## generated-output (36)

A generator, template or build step writes something wrong or stale.

Gate: open: compile and run what it writes

## missed-invalidation (34)

A cached or derived value stays when something it was made from changes.

Gate: open

## arithmetic-range (31)

A sum, product or cast leaves its type and the wrong value passes a check.

Gate: RangeCheckOverflow, scripts/check-native-code-rules.py: NativeRangeOverflow, NativeAllocProduct, Error Prone: NarrowCalculation, IntLongMath; open: casts from double

## weak-test (28)

A test passes without the behaviour it names, or depends on timing or the machine.

Gate: IgnoredOutcome; open: the rest

## unknown-as-pass (22)

What could not be read, run or found is reported as fine.

Gate: IgnoredOutcome; open: the rest

## reentrant-callback (21)

A listener called in the middle of an operation changes what the rest of it relies on.

Gate: StaleAfterCallback

## file-system (19)

Links, partial writes and paths behave otherwise than the code assumes.

Gate: open

## environment (17)

Depends on a machine, a version or a setting that is not everywhere.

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

Gate: SecretFollowsRedirect; open: the rest

## oracle-null-rules (9)

Oracle stores an empty text as NULL, and a comparison forgets it.

Gate: open: a table of comparisons run on Oracle and on another database

## native-memory-order (8)

Two threads share a field without the ordering that publishing it needs.

Gate: open. Tried: a field read by an atomic call in one place and plainly in another. About 45 fields, nearly all a thread reading what only it writes

## device-class-library (6)

Compiles against the JDK, and not against vm/JavaAPI or CLDC11.

Gate: GenericWeakReference
