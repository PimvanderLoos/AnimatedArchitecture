/**
 * Stores structures, owners and player data.
 * <p>
 * {@link nl.pim16aap2.animatedarchitecture.core.managers.DatabaseManager} schedules work asynchronously
 * and delegates database operations to {@link IStorage}.
 * <p>
 * The {@link nl.pim16aap2.animatedarchitecture.core.storage.sqlite.SQLiteJDBCDriverConnection SQLite implementation}
 * runs schema migrations through {@link FlywayManager} when it opens the database.
 */
@NullMarked
package nl.pim16aap2.animatedarchitecture.core.storage;

import org.jspecify.annotations.NullMarked;
