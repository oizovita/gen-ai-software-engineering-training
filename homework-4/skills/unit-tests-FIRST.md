---
name: unit-tests-FIRST
description: Guides unit test generation so every test is Fast, Independent, Repeatable, Self-validating and Timely, and covers only changed or new code
---

# FIRST Unit Testing Skill

Use this skill when generating or reviewing unit tests. The Unit Test Generator agent loads it to decide what to test and how.

## Principles

- **Fast**: a unit test runs in milliseconds. No real network, disk, clock or database.
- **Independent**: each test sets up its own state and does not depend on another test's order or side effects.
- **Repeatable**: the same result on every machine and every run. Inject time, randomness and environment.
- **Self-validating**: each test ends in a clear pass or fail with one behaviour asserted and a descriptive name.
- **Timely**: tests are written with or before the code they cover.

## Scope

- Generate tests only for changed or new code. Read the diff first and list the functions or branches it touches.
- Do not add tests for untouched code, even when it is nearby or untested.

## Structure and naming

- Arrange, act, assert, in that order, with one behaviour per test.
- Name tests after the behaviour: `test_<unit>_<condition>_<expected result>`.
- Assert on outputs and observable effects, not on private internals.

## Validation before a test is accepted

Check each generated test against the five principles. Reject or rewrite a test that:

- touches the network, the file system outside a temp dir, the real clock or a real database;
- relies on another test running first or on shared mutable module state;
- depends on ordering, locale, timezone or random values;
- has no assertion, or asserts several unrelated things;
- is written for code that did not change.

Run the tests and record the results in the test report.

## Examples

Good and bad patterns with code are in [unit-tests-FIRST-examples.md](unit-tests-FIRST-examples.md). Load it only when you need a concrete example.
