package nl.pim16aap2.animatedarchitecture.spigot.core.animation;

import dagger.Binds;
import dagger.Module;
import jakarta.inject.Singleton;
import nl.pim16aap2.animatedarchitecture.core.api.IDrawbridgeChainRenderer;

/**
 * Dagger module binding the Spigot drawbridge chain renderer implementation.
 */
@Module
public interface DrawbridgeChainModule
{
    @Binds
    @Singleton
    IDrawbridgeChainRenderer getDrawbridgeChainRenderer(DrawbridgeChainManager manager);
}
