package ru.bakht.persistence;

import ru.bakht.jdbc.DataSourceProvider;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * Граница транзакции (аналог org.hibernate.Transaction).
 * begin()  -> connection.setAutoCommit(false)
 * commit() -> flush (если FlushMode != MANUAL) -> connection.commit()
 * rollback() -> connection.rollback() -> очистка PersistenceContext
 */
public class Transaction {

    private final EntityManager entityManager;
    private Connection connection;
    private boolean active;

    Transaction(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void begin() throws SQLException {
        if (active) {
            throw new IllegalStateException("Transaction already active");
        }
        Connection c = DataSourceProvider.getDataSource().getConnection();
        c.setAutoCommit(false);
        this.connection = c;
        this.active = true;
    }

    public void commit() throws SQLException {
        if (!active) {
            throw new IllegalStateException("Transaction not successfully started");
        }
        try {
            if (entityManager.getFlushMode() != FlushMode.MANUAL) {
                entityManager.flush();
            }
            connection.commit();
        } catch (SQLException | RuntimeException e) {
            try {
                connection.rollback();
            } catch (SQLException rollbackException) {
                e.addSuppressed(rollbackException);
            }
            entityManager.clear();
            throw e;
        } finally {
            finish();
        }
    }

    public void rollback() throws SQLException {
        if (!active) {
            throw new IllegalStateException("Transaction not successfully started");
        }
        try {
            connection.rollback();
        } finally {
            finish();
            entityManager.clear();
        }
    }

    public boolean isActive() {
        return active;
    }

    Connection getConnection() {
        return connection;
    }

    private void finish() {
        active = false;
        try {
            connection.setAutoCommit(true);
        } catch (SQLException ignored) {
            // соединение всё равно закрывается
        }
        try {
            connection.close();
        } catch (SQLException ignored) {
            // соединение всё равно возвращается в пул
        }
        connection = null;
    }
}
