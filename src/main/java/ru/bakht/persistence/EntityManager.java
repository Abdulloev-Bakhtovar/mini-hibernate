package ru.bakht.persistence;

import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.FieldMetadata;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.MetadataRegistry;
import ru.bakht.mapping.RowMapper;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Мини-EntityManager: операции жизненного цикла поверх PersistenceContext.
 * Контекст хранит по одной записи ManagedEntity на сущность (entity + key + status + snapshot).
 */
public class EntityManager implements AutoCloseable {

    private final PersistenceContext context;
    private final JdbcExecutor executor;
    private final MetadataRegistry metadataRegistry;
    private final Transaction transaction;
    private FlushMode flushMode = FlushMode.AUTO;

    public EntityManager(PersistenceContext context, JdbcExecutor executor, MetadataRegistry metadataRegistry) {
        this.context = context;
        this.executor = executor;
        this.metadataRegistry = metadataRegistry;
        this.transaction = new Transaction(this);
    }

    public Transaction getTransaction() {
        return transaction;
    }

    public FlushMode getFlushMode() {
        return flushMode;
    }

    public void setFlushMode(FlushMode flushMode) {
        this.flushMode = flushMode;
    }

    public boolean contains(Object entity) {
        ManagedEntity managed = context.get(entity);
        return managed != null && managed.getStatus() != EntityStatus.REMOVED;
    }

    /**
     * TRANSIENT -> MANAGED. Для identity-сущности INSERT выполняется сразу (early insert),
     * чтобы получить id и зарегистрировать сущность в Identity Map.
     */
    public <T> void persist(T entity) throws SQLException {
        EntityState state = getState(entity);
        switch (state) {
            case DETACHED ->
                    throw new IllegalStateException("detached entity passed to persist: " + entity.getClass().getName());
            case MANAGED -> {
                // no-op
            }
            case REMOVED -> {
                ManagedEntity managed = context.get(entity);
                managed.setStatus(EntityStatus.MANAGED);
            }
            case TRANSIENT -> {
                EntityMetadata<?> metadata = metadataRegistry.get(entity.getClass());
                ManagedEntity managed = new ManagedEntity(entity, null, EntityStatus.SAVING, null);
                context.add(managed);
                try {
                    Connection connection = transaction.getConnection();
                    if (connection != null) {
                        executor.insert(connection, entity);
                    } else {
                        executor.insert(entity);
                    }
                } catch (SQLException | RuntimeException e) {
                    context.remove(managed);
                    throw e;
                }
                Object id = getIdentifier(entity);
                EntityKey key = new EntityKey(entity.getClass(), id);
                context.assignKey(managed, key);
                managed.setStatus(EntityStatus.MANAGED);
                managed.setSnapshot(new EntitySnapshot(entity, metadata));
            }
        }
    }

    public <T> T find(Class<T> type, Object id, RowMapper<T> rowMapper) throws SQLException {
        autoFlushIfRequired();

        EntityKey key = new EntityKey(type, id);
        ManagedEntity managed = context.get(key);
        if (managed != null) {
            if (managed.getStatus() == EntityStatus.REMOVED) {
                return null;
            }
            return type.cast(managed.getEntity());
        }

        Connection connection = transaction.getConnection();
        Optional<T> loaded = connection != null
                ? executor.selectById(connection, type, id, rowMapper)
                : executor.selectById(type, id, rowMapper);
        if (loaded.isEmpty()) {
            return null;
        }
        T entity = loaded.get();
        EntityMetadata<T> metadata = metadataRegistry.get(type);
        context.add(new ManagedEntity(entity, key, EntityStatus.MANAGED, new EntitySnapshot(entity, metadata)));
        return entity;
    }

    public void remove(Object entity) {
        EntityState state = getState(entity);
        switch (state) {
            case MANAGED -> context.get(entity).setStatus(EntityStatus.REMOVED);
            case DETACHED ->
                    throw new IllegalStateException("Cannot remove detached entity: " + entity.getClass().getName());
            case TRANSIENT, REMOVED -> {
                // no-op
            }
        }
    }

    public <T> T merge(T entity, RowMapper<T> rowMapper) throws SQLException {
        EntityState state = getState(entity);
        switch (state) {
            case MANAGED -> {
                return entity;
            }
            case REMOVED ->
                    throw new IllegalStateException("Entity " + entity.getClass().getName() + " is marked as removed");
            case TRANSIENT -> {
                T copy = copyWithoutId(entity);
                persist(copy);
                return copy;
            }
            case DETACHED -> {
                EntityMetadata<?> metadata = metadataRegistry.get(entity.getClass());
                Object id = getIdentifier(entity);
                @SuppressWarnings("unchecked")
                Class<T> type = (Class<T>) metadata.getType();

                T managed = find(type, id, rowMapper);
                if (managed == null) {
                    T copy = copyWithoutId(entity);
                    persist(copy);
                    return copy;
                }
                copyState(entity, managed, metadata);
                return managed;
            }
        }
        throw new UnsupportedOperationException("merge for state " + state + " not implemented");
    }

    /**
     * Синхронизирует контекст с БД. НЕ коммитит транзакцию.
     */
    public void flush() throws SQLException {
        Map<ManagedEntity, List<FieldMetadata>> updated = new HashMap<>();
        List<ManagedEntity> deleted = new ArrayList<>();

        for (ManagedEntity managed : context.getManagedEntities()) {
            if (managed.getStatus() == EntityStatus.REMOVED) {
                deleted.add(managed);
                continue;
            }
            if (managed.getStatus() == EntityStatus.MANAGED && managed.getSnapshot() != null) {
                List<FieldMetadata> changedFields = managed.getSnapshot()
                        .getIfIsDirty(managed.getEntity(), metadataRegistry.get(managed.getEntity().getClass()));
                if (!changedFields.isEmpty()) {
                    updated.put(managed, changedFields);
                }
            }
        }

        if (updated.isEmpty() && deleted.isEmpty()) {
            return;
        }

        Connection txConnection = transaction.getConnection();
        if (txConnection != null) {
            executeFlush(txConnection, updated, deleted);
        } else {
            executor.inTransaction(connection -> {
                executeFlush(connection, updated, deleted);
                return null;
            });
        }

        for (ManagedEntity managed : updated.keySet()) {
            managed.setSnapshot(new EntitySnapshot(managed.getEntity(),
                    metadataRegistry.get(managed.getEntity().getClass())));
        }
        for (ManagedEntity managed : deleted) {
            context.remove(managed);
        }
    }

    private void executeFlush(Connection connection,
                              Map<ManagedEntity, List<FieldMetadata>> updated,
                              List<ManagedEntity> deleted) throws SQLException {
        for (Map.Entry<ManagedEntity, List<FieldMetadata>> entry : updated.entrySet()) {
            executor.update(connection, entry.getKey().getEntity(), entry.getValue());
        }
        for (ManagedEntity managed : deleted) {
            executor.deleteById(connection, managed.getEntity().getClass(), managed.getKey().id());
        }
    }

    private void autoFlushIfRequired() throws SQLException {
        if (flushMode == FlushMode.AUTO || flushMode == FlushMode.ALWAYS) {
            flush();
        }
    }

    public EntityState getState(Object entity) {
        ManagedEntity managed = context.get(entity);
        if (managed != null) {
            return managed.getStatus() == EntityStatus.REMOVED ? EntityState.REMOVED : EntityState.MANAGED;
        }
        Object identifier = getIdentifier(entity);
        if (identifier == null) {
            return EntityState.TRANSIENT;
        }
        return EntityState.DETACHED;
    }

    @Override
    public void close() {
        if (transaction.isActive()) {
            throw new IllegalStateException("Cannot close EntityManager with active transaction");
        }
        context.clear();
    }

    public void clear() {
        context.clear();
    }

    private <T> T copyWithoutId(T entity) {
        EntityMetadata<?> metadata = metadataRegistry.get(entity.getClass());
        try {
            @SuppressWarnings("unchecked")
            T copy = (T) metadata.getConstructor().newInstance();
            copyState(entity, copy, metadata);
            return copy;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create copy of " + entity.getClass().getName(), e);
        }
    }

    private void copyState(Object source, Object target, EntityMetadata<?> metadata) {
        for (FieldMetadata field : metadata.getFields()) {
            if (field == metadata.getPrimaryKey()) {
                continue;
            }
            try {
                Object value = field.getField().get(source);
                field.getField().set(target, value);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }
    }

    private Object getIdentifier(Object entity) {
        EntityMetadata<?> entityMetadata = metadataRegistry.get(entity.getClass());
        FieldMetadata primaryKey = entityMetadata.getPrimaryKey();
        try {
            return primaryKey.getField().get(entity);
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Не удалось получить значение поля " + primaryKey.getFieldName(), e);
        }
    }
}
