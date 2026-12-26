# AnimatedArchitecture

AnimatedArchitecture animates block structures on Minecraft servers. Core owns the behavior.
Spigot connects it to Bukkit. Keep server dependencies out of core.

## Before changing code

Read the relevant production `package-info.java`, the closest implementation and a real caller or test.
Use the links below to find the section for your task. Check existing helpers before introducing another one.

| Task | Start here |
| --- | --- |
| Change a command or creator | [Commands and player input](docs/development/architecture.md#commands-and-player-input) |
| Work on a type, property, toggle or unload | [Structures and animation](docs/development/architecture.md#structures-and-animation) |
| Change persistence or the schema | [Storage](docs/development/architecture.md#storage) |
| Change Bukkit behavior, versions or hooks | [Spigot](docs/development/architecture.md#spigot) |
| Find reusable code | [Shared helpers](docs/development/architecture.md#shared-helpers) |
| Write or review Java | [Java conventions](docs/development/java-conventions.md) |
| Write, review or debug tests | Follow the [testing skill](.agents/skills/animatedarchitecture-testing/SKILL.md) and [testing guide](docs/development/testing.md), including for regression tests. |

## Correctness

- Use the structure registry and retrievers to preserve one instance per UID. Never cast
  `IStructureConst` to `Structure`. Check where the command or manager saves changes.
- Annotate lock-protected mutable state with `@GuardedBy` naming the lock. Hold it for every read and write.
- Follow the [threading guidance](docs/development/java-conventions.md#shared-state-and-asynchronous-work)
  before changing when an operation completes or which thread runs it.

## Verification

Run the checks that exercise the change from the repository root before committing or opening a PR.
For code, start with [focused tests](docs/development/testing.md#focused-commands) and broaden for
cross-module changes or unresolved failures. See [CI](.github/workflows/build.yml) for the build JDK
and quality checks, and the [parent POM](pom.xml) for the Java release target.

For guidance-only changes, run the documentation checks below. For Javadoc changes also verify
the [generated documentation](.github/scripts/README.md#local-verification). Update affected references when moving
helpers, changing contracts or replacing examples.

```sh
python3 -m unittest discover -s .github/scripts -p 'test_development_docs.py' -v
```
