# Learning notes

One section per build phase, written for a 2nd-year CS student who knows Java fundamentals.

## Phase 1: Skeleton

**What was built.** A Maven project, an entry point, and a CI workflow that runs `mvn test` on every push.

**Key concepts.**
- *Maven* reads `pom.xml` to find dependencies and run the build in fixed stages (compile, test, package).
- `maven.compiler.release=21` compiles against the Java 21 API, even on a newer JDK. Setting only
  `source`/`target` would let you call a newer method by accident and crash on Java 21.
- *CI* (continuous integration) builds on a clean machine, which catches "works on my laptop" problems.

**Trickiest edge case.** The developer machine may have a newer JDK than the project targets; the
`release` flag plus a Java 21 CI job covers that.

**Interview questions.**
1. *What does `--release` do that `-source`/`-target` do not?* It also restricts the standard library to that version's API.
2. *Why are test dependencies given `test` scope?* So they are not shipped with, or visible to, production code.
3. *What is the benefit of CI on a small solo project?* A reproducible build and a record that each commit passed.
