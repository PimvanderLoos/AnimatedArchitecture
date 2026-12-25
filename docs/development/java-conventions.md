# Java conventions

## Contracts

- Document classes, fields and public methods. Explain the contract and any side effects.
  Write short `package-info.java` summaries for plugin developers and maintainers. Link public extension
  points and examples. Separate topics with `<p>` so they render as distinct paragraphs in Javadoc.
- Preserve JSpecify `@NullMarked` defaults. Use `@Nullable` where the contract permits absence.
  Check the existing domain exceptions before introducing a new failure type.
- Check Lombok annotations and generated APIs before adding accessors or factory methods.
  For example, [CommandFactory][] delegates to Dagger assisted factories.
- Use `@CustomLog` for the [configured Flogger facade](../../lombok.config). Include the operation and
  relevant identifiers in failure messages. Keep player-facing errors localizable.
- Match surrounding code and the [Checkstyle rules](../../coderules/checkstyle.xml).
  Keep each class focused. See [testing](testing.md) for JUnit and Mockito conventions.

## Shared state and asynchronous work

In [Structure][], avoid requesting write access while holding a read lock. Use [StructureSnapshot][]
when another thread needs a stable view.

Check [IExecutor][] for the thread on which work must run. Follow the returned future to see when
the caller can observe completion, and retain the returned [IScheduledTask][] handle when delayed or
repeating work must be cancelled on stop or cleanup. Plugins compiled against the previous
`IExecutor` scheduling return types or removed `TimerTask` overloads need to be recompiled. For
example, [Animator][] finishes block changes on the main thread, while persistence continues
asynchronously.

Prefer [CompletableFutureExtensions][] for asynchronous failure handling. Annotate the containing
class with Lombok's `@ExtensionMethod(CompletableFutureExtensions.class)` to call these methods
on a `CompletableFuture`.

- Use `withExceptionContext(...)` to tell the caller which operation failed, as in [DatabaseManager][].
  The supplier runs only on failure, so capture diagnostic values before they change.
- Use `handleExceptional(...)` at the end of a chain for custom failure handling, as in [Animator][].
- Use `logExceptions()` when the default warning log is sufficient.

Return or compose the resulting future when the caller needs to observe completion.
`handleExceptional` and `logExceptions` both return `void`. Avoid logging the same failure at multiple levels.

[CommandFactory]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/commands/CommandFactory.java
[Structure]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/Structure.java
[StructureSnapshot]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/StructureSnapshot.java
[IExecutor]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/api/IExecutor.java
[IScheduledTask]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/api/IScheduledTask.java
[Animator]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/animation/Animator.java
[DatabaseManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/managers/DatabaseManager.java
[CompletableFutureExtensions]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/util/CompletableFutureExtensions.java
