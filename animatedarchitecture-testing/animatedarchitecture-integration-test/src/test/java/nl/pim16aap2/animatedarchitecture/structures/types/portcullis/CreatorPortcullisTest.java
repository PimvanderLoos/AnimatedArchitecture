package nl.pim16aap2.animatedarchitecture.structures.types.portcullis;

import nl.pim16aap2.animatedarchitecture.core.UnitTestUtil;
import nl.pim16aap2.animatedarchitecture.core.exceptions.ToolInventoryFullException;
import nl.pim16aap2.animatedarchitecture.core.structures.Structure;
import nl.pim16aap2.animatedarchitecture.core.structures.StructureType;
import nl.pim16aap2.animatedarchitecture.core.structures.properties.Property;
import nl.pim16aap2.animatedarchitecture.core.structures.types.portcullis.CreatorPortcullis;
import nl.pim16aap2.animatedarchitecture.core.structures.types.portcullis.StructureTypePortcullis;
import nl.pim16aap2.animatedarchitecture.core.text.ITextComponentFactory;
import nl.pim16aap2.animatedarchitecture.core.text.Text;
import nl.pim16aap2.animatedarchitecture.core.util.MovementDirection;
import nl.pim16aap2.animatedarchitecture.creator.CreatorTestsUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

import java.util.Locale;
import java.util.OptionalInt;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

import static nl.pim16aap2.animatedarchitecture.core.UnitTestUtil.assertThatMessageable;

@Timeout(1)
class CreatorPortcullisTest extends CreatorTestsUtil
{
    private static final int blocksToMove = 11;

    private final StructureType type = StructureTypePortcullis.get();

    @BeforeEach
    public void setup()
    {
        super.beforeEach();
    }

    @Test
    void createPortcullis()
    {
        final boolean isOpen = false;
        openDirection = MovementDirection.UP;

        setEconomyEnabled(true);
        setEconomyPrice(12.34);
        setBuyStructure(true);

        final CreatorPortcullis creator = new CreatorPortcullis(context, player, null);
        final Structure actualStructure = constructStructure(
            type,
            creator.getUnregisteredUID(),
            Property.OPEN_STATUS, isOpen, true,
            Property.BLOCKS_TO_MOVE, blocksToMove, true
        );

        testCreation(creator, actualStructure,
            structureName,
            min.toLocation(locationFactory, world),
            max.toLocation(locationFactory, world),
            powerblock.toLocation(locationFactory, world),
            isOpen,
            openDirection,
            blocksToMove,
            true,
            true
        );
    }

    @Test
    void getInitialization_shouldWaitForToolBeforeAdvancingPastName()
        throws Exception
    {
        // setup
        final var delivery = delayToolDelivery();

        // execute
        final var creator = new CreatorPortcullis(context, player, structureName);
        final var ready = creator.getInitialization().toCompletableFuture();

        // verify
        Assertions.assertFalse(ready.isDone());
        Assertions.assertFalse(creator.playerHasTool());
        Assertions.assertEquals("SET_NAME", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertFalse(creator.tryHandleInput("another").toCompletableFuture().join());
        delivery.complete(null);
        ready.get(1, TimeUnit.SECONDS);
        Assertions.assertTrue(creator.playerHasTool());
        Assertions.assertEquals("SET_FIRST_POS", creator.getCurrentStep().orElseThrow().getName());
        Mockito.verify(animatedArchitectureToolUtil).giveToPlayer(
            creator, "tool_user.base.stick_name", "creator.portcullis.stick_lore");
    }

    @Test
    void abort_shouldIgnoreLateDeliveryAndRemoveOnlyOnce()
    {
        // setup
        final var delivery = delayToolDelivery();
        final var creator = new CreatorPortcullis(context, player, null);
        final var naming = creator.tryHandleInput(structureName);

        // execute
        creator.abort();
        delivery.complete(null);
        creator.abort();

        // verify
        Assertions.assertFalse(naming.toCompletableFuture().join());
        Assertions.assertFalse(creator.playerHasTool());
        Assertions.assertFalse(creator.isActive());
        Mockito.verify(animatedArchitectureToolUtil).removeTool(creator);
    }

    @Test
    void getInitialization_shouldAbortWhenDeliveryFails()
    {
        // setup
        final var delivery = delayToolDelivery();
        final var creator = new CreatorPortcullis(context, player, structureName);

        // execute
        delivery.completeExceptionally(new IllegalStateException("Scheduler unavailable"));

        // verify
        Assertions.assertThrows(CompletionException.class,
            () -> creator.getInitialization().toCompletableFuture().join());
        Assertions.assertFalse(creator.playerHasTool());
        Assertions.assertFalse(creator.isActive());
        Mockito.verify(toolUserManager).abortToolUser(creator);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void completeNamingStep_shouldRetryWhenInventoryIsFull(boolean namedAtStart)
    {
        // setup
        Mockito.when(config.primaryCommandName()).thenReturn("doors");
        final var delivery = delayToolDelivery();
        final var creator = new CreatorPortcullis(context, player, namedAtStart ? structureName : null);
        final var pending = namedAtStart ? creator.getInitialization() : creator.tryHandleInput(structureName);

        // execute
        delivery.completeExceptionally(new ToolInventoryFullException());
        pending.toCompletableFuture().join();

        // verify
        Assertions.assertTrue(creator.isActive());
        Assertions.assertFalse(creator.playerHasTool());
        Assertions.assertEquals("SET_NAME", creator.getCurrentStep().orElseThrow().getName());
        assertThatMessageable(player).sentErrorMessage("creator.base.error.inventory_full")
            .withArgs("/doors SetName " + structureName);
        Mockito.verify(toolUserManager, Mockito.never()).abortToolUser(creator);

        final var retryDelivery = delayToolDelivery();
        final var retry = creator.tryHandleInput(structureName).toCompletableFuture();
        Assertions.assertFalse(retry.isDone());
        retryDelivery.complete(null);
        Assertions.assertTrue(retry.join());
        Assertions.assertTrue(creator.playerHasTool());
        Assertions.assertEquals("SET_FIRST_POS", creator.getCurrentStep().orElseThrow().getName());
    }

    private CompletableFuture<Void> delayToolDelivery()
    {
        final var delivery = new CompletableFuture<Void>();
        Mockito.when(animatedArchitectureToolUtil.giveToPlayer(Mockito.any(), Mockito.anyString(), Mockito.anyString()))
            .thenReturn(delivery.minimalCompletionStage());
        return delivery;
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "es-ES", "sv-SE", "ta-IN"})
    void getCurrentStepMessage_shouldUseConfiguredCommandForNaming(String languageTag)
    {
        // setup
        Mockito.when(config.primaryCommandName()).thenReturn("doors");
        final var messages = ResourceBundle.getBundle("Core", Locale.forLanguageTag(languageTag));
        final var localizer = Mockito.spy(UnitTestUtil.initPersonalizedLocalizer());
        Mockito.doReturn(messages.getString("creator.base.give_name")).when(localizer)
            .getMessage("creator.base.give_name");
        Mockito.doReturn(localizer).when(player).getPersonalizedLocalizer();
        Mockito.doAnswer(ignored -> new Text(ITextComponentFactory.SimpleTextComponentFactory.INSTANCE, localizer))
            .when(player).newText();

        // execute
        final var creator = new CreatorPortcullis(context, player, null);

        // verify
        final var prompt = creator.getCurrentStepMessage().toString();
        Assertions.assertTrue(prompt.contains("/doors SetName <"), prompt);
    }

    @Test
    void getCurrentStepMessage_shouldUseConfiguredCommandForReviewEdits()
    {
        // setup
        Mockito.when(config.primaryCommandName()).thenReturn("doors");
        final var creator = startCreation();
        Assertions.assertEquals(true, provideInput(false));
        Assertions.assertEquals(true, provideInput(MovementDirection.UP));
        Assertions.assertEquals(true, provideInput(5));
        final ITextComponentFactory components = Mockito.mock();
        Mockito.doAnswer(ignored -> new Text(components, UnitTestUtil.initPersonalizedLocalizer()))
            .when(player).newText();

        // execute
        creator.getCurrentStepMessage();

        // verify
        Mockito.verify(components).newClickableTextComponent(
            Mockito.any(), Mockito.eq("/doors UpdateCreator SET_BLOCKS_TO_MOVE"), Mockito.any());
    }

    @Test
    void confirm_shouldSucceedOnceWhenRemovalFailsAfterCreation()
    {
        // setup
        final var creator = startCreation();
        setEconomyEnabled(false);
        Assertions.assertEquals(true, provideInput(false));
        Assertions.assertEquals(true, provideInput(MovementDirection.UP));
        Assertions.assertEquals(true, provideInput(5));
        final var removal = new CompletableFuture<Void>();
        Mockito.when(animatedArchitectureToolUtil.removeTool(creator)).thenReturn(removal);

        // execute
        final var confirmation = creator.confirm("REVIEW_RESULT").toCompletableFuture();
        Assertions.assertFalse(confirmation.isDone());
        removal.completeExceptionally(new IllegalStateException("Inventory unavailable"));

        // verify
        Assertions.assertTrue(confirmation.join());
        Assertions.assertFalse(creator.isActive());
        Mockito.verify(databaseManager).addStructure(Mockito.any(), Mockito.eq(player));
        Mockito.verify(animatedArchitectureToolUtil).removeTool(creator);
    }

    @Test
    void provideInput_shouldAllowRetryAndReviewBeforePayment()
    {
        // setup
        final var creator = startCreation();
        setEconomyEnabled(true);
        setEconomyPrice(12.34);
        setBuyStructure(true);
        Mockito.when(config.maxBlocksToMove()).thenReturn(OptionalInt.of(10));

        // execute
        Assertions.assertEquals("SET_OPEN_STATUS", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertFalse(creator.confirm(null).toCompletableFuture().join());
        setOpenDirectionDelayed.provideDelayedInput(player, MovementDirection.UP).toCompletableFuture().join();
        assertThatMessageable(player).sentErrorMessage("commands.base.error.not_waiting");
        Assertions.assertEquals(true, provideInput(false));
        Assertions.assertEquals("SET_OPEN_DIRECTION", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertEquals(false, provideInput(MovementDirection.EAST));
        Assertions.assertEquals(true, provideInput(MovementDirection.UP));
        Assertions.assertEquals("SET_BLOCKS_TO_MOVE", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertEquals(false, provideInput(11));
        Assertions.assertEquals(false, provideInput(0));
        Assertions.assertEquals(true, provideInput(5));

        // verify
        Assertions.assertEquals("REVIEW_RESULT", creator.getCurrentStep().orElseThrow().getName());
        Mockito.doAnswer(ignored -> new Text(
            ITextComponentFactory.SimpleTextComponentFactory.INSTANCE, UnitTestUtil.initPersonalizedLocalizer()))
            .when(player).newText();
        Assertions.assertTrue(creator.getCurrentStepMessage().toString().contains("creator.base.property.open_status"));
        Assertions.assertFalse(creator.update("COMPLETE_CREATION_PROCESS", null).toCompletableFuture().join());
        Assertions.assertTrue(creator.update("SET_BLOCKS_TO_MOVE", null).toCompletableFuture().join());
        Assertions.assertEquals("SET_BLOCKS_TO_MOVE", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertEquals(true, provideInput(7));
        Assertions.assertEquals("REVIEW_RESULT", creator.getCurrentStep().orElseThrow().getName());
        Assertions.assertTrue(creator.confirm("REVIEW_RESULT").toCompletableFuture().join());
        Assertions.assertFalse(creator.confirm("REVIEW_RESULT").toCompletableFuture().join());
        Assertions.assertFalse(creator.update("SET_NAME", null).toCompletableFuture().join());
        Assertions.assertEquals("CONFIRM_STRUCTURE_PRICE", creator.getCurrentStep().orElseThrow().getName());
        Mockito.verify(economyManager, Mockito.never())
            .buyStructure(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt());
        Mockito.verifyNoInteractions(databaseManager);

        Assertions.assertTrue(creator.confirm("CONFIRM_STRUCTURE_PRICE").toCompletableFuture().join());
        Assertions.assertFalse(creator.isActive());
        Mockito.verify(economyManager).buyStructure(Mockito.any(), Mockito.any(), Mockito.any(), Mockito.anyInt());
        final var inserted = ArgumentCaptor.forClass(Structure.class);
        Mockito.verify(databaseManager).addStructure(inserted.capture(), Mockito.eq(player));
        Assertions.assertEquals(7, inserted.getValue().getRequiredPropertyValue(Property.BLOCKS_TO_MOVE));
    }

    private CreatorPortcullis startCreation()
    {
        final var creator = new CreatorPortcullis(context, player, null);
        applySteps(creator, structureName, min.toLocation(locationFactory, world),
            max.toLocation(locationFactory, world), powerblock.toLocation(locationFactory, world));
        return creator;
    }

    @Test
    void testBlocksToMove()
    {
        final CreatorPortcullis creator = new CreatorPortcullis(context, player, null);
        final int blocksToMoveLimit = blocksToMove - 1;
        Mockito.when(config.maxBlocksToMove()).thenReturn(OptionalInt.of(blocksToMoveLimit));

        Assertions.assertFalse(creator.provideBlocksToMove(blocksToMove));
        assertThatMessageable(player)
            .sentErrorMessage("creator.base.error.blocks_to_move_too_far")
            .withArgs(type.getLocalizationKey(), blocksToMove, blocksToMoveLimit);

        Mockito.when(config.maxBlocksToMove()).thenReturn(OptionalInt.of(blocksToMove));
        Assertions.assertTrue(creator.provideBlocksToMove(blocksToMove));
    }
}
