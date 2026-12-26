# Testing AnimatedArchitecture

Pick the smallest test that observes the behavior. For a regression, reproduce the failure there first.
Use ordinary construction and AssertJ when they express the test clearly.

## Fixtures

- **Core** — [UnitTestUtil][] builds structures, players and locations. For command permissions see
  [CommandTestingUtil][] and [CancelTest][]. For structure properties check [PropertyTestUtil][].
- **Integration** — For a real database, start with [SQLiteJDBCDriverConnectionTest][]. For creator flows,
  see [CreatorFullTest][], [CreatorTestsUtil][] and the [world and location fixtures](../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/testimplementations).
- **Shared** — Look in [test-util](../../utilities/test-util/src/main/java/nl/pim16aap2/testing) before writing
  a generic helper. Keep domain fixtures such as [GarageDoorTestUtil][] in the owning module's test tree.

## Choosing a helper

| When you need to… | Use | Example |
| --- | --- | --- |
| Construct a real `@AssistedInject` object | [AssistedFactoryMocker][]. Use `injectMocksFromTestClass` for matching `@Mock` fields or `injectParameter` for a specific dependency. Supply assisted arguments through `getFactory()`. | [SetNameTest][] |
| Supply mocks to an `@Inject` constructor | [MockInjector][] when direct construction becomes cumbersome. | [ConfigSpigotTest][] |
| Exercise Unix, Windows and macOS path semantics | [FileSystemTest][] supplies a temporary root `Path` or `FileSystem`. | [AudioConfigIOTest][] |
| Inspect otherwise inaccessible state | Use [ReflectionUtil][] only if observable behavior and existing fixtures cannot answer the question. | [CreatorTest][] |

## Assertions

- **Player feedback** — Check the localization key and arguments with `UnitTestUtil.assertThatMessageable`.
  See [SetPropertyTest][].
- **Logs** — When logging itself matters, use [WithLogCapture][] and a `LogCaptor` parameter.
  Select the level with `LogCaptorAssert.assertThatLogCaptor(captor).atError()` as in [BaseCommandTest][].
  See [LogCaptorAssert][] for other levels.
- **Failed futures** — To check context added by `withExceptionContext`, use
  `AssertionBuilder.assertHasExceptionContext(future).withMessage(...).thenAssert()`.
  Compare [AssertionBuilder][] with `performAction_shouldAppendExceptionContext` in [SetPropertyTest][].
  If only the cause matters, assert it directly.

## JUnit and Mockito

Use JUnit 6 and name methods `methodToTest_whatWeTest`. Mark the `// setup`, `// execute` and
`// verify` sections. Use strict Mockito stubs and stub only calls the test exercises.
If one argument uses a matcher, use matchers for the whole call. For a sealed interface, use a permitted subtype.

## Focused commands

Run from the repository root. These examples target core, Spigot configuration and SQLite respectively.
All three use Surefire, including the integration module.

```sh
mvn -pl animatedarchitecture-core -am -Dtest=SetNameTest,SetPropertyTest,BaseCommandTest,CreatorTest -Dsurefire.failIfNoSpecifiedTests=false test

mvn -pl animatedarchitecture-spigot/spigot-core -am -Dtest=ConfigSpigotTest -Dsurefire.failIfNoSpecifiedTests=false test

mvn -pl animatedarchitecture-testing/animatedarchitecture-integration-test -am -Dtest=SQLiteJDBCDriverConnectionTest -Dsurefire.failIfNoSpecifiedTests=false test
```

With `-am`, the Surefire flag lets upstream modules run without matching tests. Check that the **target**
module ran every requested class. A misspelled selector can still give you a successful build.
Broaden to `mvn test` for changes that span modules. See [CI](../../.github/workflows/build.yml) for static analysis.

[GarageDoorTestUtil]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/structures/types/garagedoor/GarageDoorTestUtil.java
[UnitTestUtil]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/UnitTestUtil.java
[CommandTestingUtil]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/commands/CommandTestingUtil.java
[CancelTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/commands/CancelTest.java
[PropertyTestUtil]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/structures/properties/PropertyTestUtil.java
[SQLiteJDBCDriverConnectionTest]: ../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/core/storage/SQLiteJDBCDriverConnectionTest.java
[CreatorFullTest]: ../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/creator/CreatorFullTest.java
[CreatorTestsUtil]: ../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/creator/CreatorTestsUtil.java
[AssistedFactoryMocker]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/AssistedFactoryMocker.java
[SetNameTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/commands/SetNameTest.java
[MockInjector]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/MockInjector.java
[ConfigSpigotTest]: ../../animatedarchitecture-spigot/spigot-core/src/test/java/nl/pim16aap2/animatedarchitecture/spigot/core/config/ConfigSpigotTest.java
[FileSystemTest]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/annotations/FileSystemTest.java
[AudioConfigIOTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/audio/AudioConfigIOTest.java
[ReflectionUtil]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/reflection/ReflectionUtil.java
[CreatorTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/tooluser/creator/CreatorTest.java
[SetPropertyTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/commands/SetPropertyTest.java
[WithLogCapture]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/annotations/WithLogCapture.java
[BaseCommandTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/commands/BaseCommandTest.java
[LogCaptorAssert]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/assertions/LogCaptorAssert.java
[AssertionBuilder]: ../../utilities/test-util/src/main/java/nl/pim16aap2/testing/assertions/AssertionBuilder.java
