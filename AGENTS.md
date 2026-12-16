# Agent Instructions

## LinkedIn Page coordination

All Codename One Page publication, including ad hoc promotions, goes through the
existing social publishing chat and its private Page calendar. Do not publish
directly from another task or the legacy browser syndicator. Submit exact-copy
candidates for approval; a repository queue entry is not a calendar reservation
or a new approval. Read `scripts/website/SOCIAL_OPERATIONS.md` before proposing or
executing Page writes. Keep drafts, approvals and calendar data outside this repo.

## Finding existing functionality

Before writing a new class, helper, component or tool, or reporting that Codename
One lacks something, grep
`scripts/initializr/common/src/main/resources/skill/references/capabilities/`
(`grep -ri`; the files are small but numerous, never read them all) for the word
you would use and its synonyms from other stacks. It is generated
from the sources (`scripts/gen-capability-index.py`) and lists every public core
type, notable methods, every `cn1:` goal, skill tool and MCP server (BuildCloud is
`codenameone-cloud`), with Android / iOS / web /
Flutter / Swing names. When a search there misses something that exists, add the
words you tried to `scripts/capability-index/aliases.txt` and regenerate; the
`source-gates.yml` step fails if the committed index is stale.

## Scope
These instructions apply to the entire repository. They are aimed at helping Codex agents build and run the core unit tests that live under `maven/core-unittests`.

## Java runtime
- Use Java 8 when running the Maven build. This matches the CI configuration in `.github/workflows/pr.yml` and avoids JaCoCo instrumentation errors with newer JDKs.
- Set `JAVA_HOME` and update `PATH` before invoking Maven:
  ```bash
  export JAVA_HOME=/usr/lib/jvm/java-8-openjdk-amd64
  export PATH="$JAVA_HOME/bin:$PATH"
  ```

## Building and testing `maven/core-unittests`
- From the repository root, run the same Maven goal the PR CI uses for the core unit tests:
  ```bash
  cd maven
  mvn clean verify -DunitTests=true -pl core-unittests -am -Dmaven.javadoc.skip=true -Plocal-dev-javase
  ```
- This command will compile the dependencies, run the `core-unittests` test suite, and generate quality reports (SpotBugs/PMD/Checkstyle/JaCoCo) in `maven/core-unittests/target`.
- For a quicker edit/build cycle while iterating on tests, you can skip the clean step and run just the module’s tests:
  ```bash
  cd maven
  mvn -pl core-unittests -am -DunitTests=true -Dmaven.javadoc.skip=true -Plocal-dev-javase test
  ```
- For the fastest smoke check Codex can run while editing tests, use the helper script to execute a single lightweight test with the CI flags:
  ```bash
  ./scripts/fast-core-unit-smoke.sh
  ```
  This keeps the Java 8 toolchain, skips the top-level clean, and targets `ButtonGroupTest` for a sub-minute feedback loop.

## Artifacts to check
- Test reports: `maven/core-unittests/target/surefire-reports/`
- Coverage: `maven/core-unittests/target/site/jacoco/`
- Static analysis: `maven/core-unittests/target/spotbugs*.xml`, `maven/core-unittests/target/pmd.xml`, `maven/core-unittests/target/checkstyle-result.xml`
