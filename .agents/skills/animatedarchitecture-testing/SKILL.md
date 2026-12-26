---
name: animatedarchitecture-testing
description: Write, review or debug AnimatedArchitecture tests, including regressions during bug fixes. Choose existing JUnit fixtures, assertions and focused Maven checks.
---

# Testing AnimatedArchitecture

1. Identify the observable behavior and a nearby test that reaches it. For a regression, reproduce
   the failure before changing production code.
2. Check [fixtures](../../../docs/development/testing.md#fixtures) and
   [construction and filesystem helpers](../../../docs/development/testing.md#choosing-a-helper)
   before adding setup code. Prefer direct construction for simple cases.
3. Choose [assertions](../../../docs/development/testing.md#assertions) for the actual outcome.
   Distinguish player messages, diagnostic logs and context attached to a failed future.
4. Apply the [test conventions](../../../docs/development/testing.md#junit-and-mockito).
   Adapt a [focused command](../../../docs/development/testing.md#focused-commands) and verify that
   the intended tests ran. Report the behavior covered and any gaps.
