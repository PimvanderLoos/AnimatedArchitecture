/**
 * Shared geometry and asynchronous operations for the core.
 * <p>
 * Use {@link Cuboid} for block regions and {@link LocationUtil} for chunk coordinates and IDs.
 * <p>
 * {@link FutureUtil} collects results from multiple futures. {@link CompletableFutureExtensions} adds
 * context to failures so callers can tell which operation failed.
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.util;

import org.jspecify.annotations.NullMarked;
