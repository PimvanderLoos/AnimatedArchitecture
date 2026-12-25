# Finding the right implementation

Start with the behavior you want to change. Follow one caller into the owning module and read the
package summary there. The [parent POM](../../pom.xml) lists the modules and shared dependencies.

## Commands and player input

[CommandManager][] registers Bukkit commands in Spigot's `comands` package. Follow [CommandExecutor][]
into [CommandFactory][]. Lombok's `@Delegate` exposes the individual factories on that class.
[BaseCommand][] runs the command. Keep parsing and Bukkit conversion in Spigot and permission checks,
validation and localized failures in core. For missing translations, start with [LocalizationManager][]
and [LocalizationManagerIntegrationTest][].

For missing input, follow the [delayed command example](../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/commands/package-info.java).
For a multi-step creation flow, start at [CreatorBigDoor][] and follow [ToolUserManager][].

Tool sessions register before `prepareSession()` runs. Commands wait for `getInitialization()`
to finish the first prompt or tool delivery. Custom creators supply `getToolLoreKey()` and let the
shared naming step deliver the tool. When migrating a tool utility, pass the owning `ToolUser` to
`giveToPlayer` and `removeTool` and return a `CompletionStage<Void>` for the inventory change.
Spigot runs both operations on the main thread. If the inventory is full, signal
`ToolInventoryFullException`. A creator keeps the validated name, offers a clickable `SetName`
retry and stays on the naming step. Power block tools end their session and ask the player to retry.

Aborting deactivates the session immediately and schedules removal by session ID so a replacement
keeps its tool. The last step waits up to 10 seconds for removal. A cleanup failure is logged once
and preserves the step result. The default `Confirm` timeout reserves 10 extra seconds for this
cleanup. Explicit command timeouts still apply to the entire operation.

Return or compose the `CompletionStage` from a command. `run()` handles failures for the sender.
Use `runWithRawResult()` when the caller handles failures. On these stages, cancelling or timing out
the result of `toCompletableFuture()` only affects the caller's copy. Plugins compiled against the
previous `CompletableFuture` signatures need to be recompiled.

Delayed command prompts allow 60 seconds per answer. The 10-second processing timeout starts once
the player answers. Commands that may need a structure choice reserve the configured selection time
(20 seconds by default). A creator has 15 minutes overall. When a step rejects an answer, it prepares
the same prompt again. Review and purchase buttons identify the step they confirm.

## Structures and animation

| Task | Start here |
| --- | --- |
| Retrieve or edit a structure | Read [structure identity, locks and saving][structures]. Use [StructureRetrieverFactory][] and check where the caller persists the change. |
| Add a type | Compare [StructureTypeBigDoor][] with [BigDoor][] and check registration in [StructureTypeManager][]. |
| Change a property | Follow [property defaults and snapshots][properties] into [PropertyContainerSerializer][]. |
| Debug a toggle | Trace [StructureAnimationRequestBuilder][] through [StructureAnimationRequest][] to [StructureToggleHelper][]. |
| Investigate a stop or unload | Read the [animation lifecycle][animation]. See [AnimatorTest][] for block cleanup and [StructureActivityManagerTest][] for reservation cleanup. |

## Storage

[DatabaseManager][] schedules work through [IStorage][]. For SQLite, follow [SQLiteJDBCDriverConnection][]
and [FlywayManager][]. For a schema change, add the next versioned [SQL migration](../../animatedarchitecture-core/src/main/resources/db/migration/sqlite)
and exercise it with [SQLiteJDBCDriverConnectionTest][].

## Spigot

- Follow [AnimatedArchitecturePlugin][] for startup and [ConfigSpigot][] for configuration.
  [SpigotAdapter][] handles shared conversions. Keep Bukkit types out of core.
- Follow [SpigotSubPlatformModule][] to the version-specific implementations. Check sibling versions
  when changing [ISpigotSubPlatform][].
- For protection checks start at [ProtectionHookManagerSpigot][] and follow [IProtectionHookSpigot][]
  into the relevant [hook module](../../animatedarchitecture-spigot/protection-hooks).
  A single allow result does not override another hook's denial.

## Shared helpers

Check [core utilities](../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/util) for domain operations and
[general Java utilities](../../utilities/util/src/main/java/nl/pim16aap2/util) for reusable code.
For example, [FutureUtil][] collects results, while [CompletableFutureExtensions][] adds exception
context through Lombok's `@ExtensionMethod`. For test helpers, see [testing](testing.md).

[structures]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/package-info.java
[properties]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/properties/package-info.java
[animation]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/animation/package-info.java
[LocalizationManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/localization/LocalizationManager.java
[LocalizationManagerIntegrationTest]: ../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/core/localization/LocalizationManagerIntegrationTest.java
[CommandManager]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/comands/CommandManager.java
[CommandExecutor]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/comands/CommandExecutor.java
[CommandFactory]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/commands/CommandFactory.java
[BaseCommand]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/commands/BaseCommand.java
[CreatorBigDoor]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/types/bigdoor/CreatorBigDoor.java
[ToolUserManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/managers/ToolUserManager.java
[StructureRetrieverFactory]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/retriever/StructureRetrieverFactory.java
[StructureTypeBigDoor]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/types/bigdoor/StructureTypeBigDoor.java
[BigDoor]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/types/bigdoor/BigDoor.java
[StructureTypeManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/managers/StructureTypeManager.java
[PropertyContainerSerializer]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/properties/PropertyContainerSerializer.java
[StructureAnimationRequestBuilder]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/StructureAnimationRequestBuilder.java
[StructureAnimationRequest]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/StructureAnimationRequest.java
[StructureToggleHelper]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/structures/StructureToggleHelper.java
[AnimatorTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/animation/AnimatorTest.java
[StructureActivityManagerTest]: ../../animatedarchitecture-core/src/test/java/nl/pim16aap2/animatedarchitecture/core/animation/StructureActivityManagerTest.java
[DatabaseManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/managers/DatabaseManager.java
[IStorage]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/storage/IStorage.java
[SQLiteJDBCDriverConnection]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/storage/sqlite/SQLiteJDBCDriverConnection.java
[FlywayManager]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/storage/FlywayManager.java
[SQLiteJDBCDriverConnectionTest]: ../../animatedarchitecture-testing/animatedarchitecture-integration-test/src/test/java/nl/pim16aap2/animatedarchitecture/core/storage/SQLiteJDBCDriverConnectionTest.java
[AnimatedArchitecturePlugin]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/AnimatedArchitecturePlugin.java
[ConfigSpigot]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/config/ConfigSpigot.java
[SpigotAdapter]: ../../animatedarchitecture-spigot/spigot-util/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/util/SpigotAdapter.java
[SpigotSubPlatformModule]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/SpigotSubPlatformModule.java
[ISpigotSubPlatform]: ../../animatedarchitecture-spigot/spigot-util/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/util/api/ISpigotSubPlatform.java
[ProtectionHookManagerSpigot]: ../../animatedarchitecture-spigot/spigot-core/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/core/hooks/ProtectionHookManagerSpigot.java
[IProtectionHookSpigot]: ../../animatedarchitecture-spigot/spigot-util/src/main/java/nl/pim16aap2/animatedarchitecture/spigot/util/hooks/IProtectionHookSpigot.java
[FutureUtil]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/util/FutureUtil.java
[CompletableFutureExtensions]: ../../animatedarchitecture-core/src/main/java/nl/pim16aap2/animatedarchitecture/core/util/CompletableFutureExtensions.java
