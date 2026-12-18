package ru.bakht.persistence;

import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.FieldMetadata;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.MetadataRegistry;
import ru.bakht.mapping.RowMapper;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class EntityManager implements AutoCloseable {

    private final PersistenceContext context;
    private final JdbcExecutor executor;
    private final MetadataRegistry metadataRegistry;

    public EntityManager(PersistenceContext context, JdbcExecutor executor, MetadataRegistry metadataRegistry) {
        this.context = context;
        this.executor = executor;
        this.metadataRegistry = metadataRegistry;
    }

    public boolean contains(Object entity) {
        return context.contains(entity);
    }

    public <T> void persist(T entity) throws SQLException {
        EntityState state = getState(entity);
        switch (state) {
            case TRANSIENT -> context.addNew(entity);
            case DETACHED ->
                    throw new IllegalStateException("Entity " + entity.getClass().getName() + " is already marked as detached");
            case REMOVED -> context.unmarkRemoved(entity);
            case MANAGED -> { /*Ничего не делаем*/ }
        }
    }

    public <T> T find(Class<T> type, Object id, RowMapper<T> rowMapper) throws SQLException {
        EntityKey key = new EntityKey(type, id);
        Optional<T> object;

        Object managedEntity = context.get(key);
        if (managedEntity != null) {
            if (context.isRemoved(managedEntity)) {
                return null;
            }
            return type.cast(managedEntity);
        } else {
            object = executor.selectById(type, id, rowMapper);
        }

        if (object.isEmpty()) {
            return null;
        }
        T entity = object.get();
        context.register(key, entity);

        EntitySnapshot snapshot = new EntitySnapshot(entity, metadataRegistry.get(type));
        context.putSnapshot(entity, snapshot);

        return entity;
    }

    public <T> T merge(T entity, RowMapper<T> rowMapper) throws SQLException {
        EntityState state = getState(entity);
        EntityMetadata<?> metadata = metadataRegistry.get(entity.getClass());
        switch (state) {
            case DETACHED -> {
                Object identifier;
                try {
                    identifier = metadata.getPrimaryKey().getField().get(entity);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
                @SuppressWarnings("unchecked")
                Class<T> type = (Class<T>) metadata.getType();

                T managed = find(type, identifier, rowMapper);
                if (managed == null) {
                    persist(entity);
                    return entity;
                }
                copyState(entity, managed, metadata);
                return managed;
            }
            case TRANSIENT -> {
                this.persist(entity);
                return entity;
            }
            case MANAGED -> {
                return entity;
            }
            case REMOVED ->
                    throw new IllegalStateException("Entity " + entity.getClass().getName() + " already marked as removed");
        }
        throw new UnsupportedOperationException("merge for state " + state + " not implemented");
    }

    public void flush() throws SQLException {
        List<Object> newEntities = new ArrayList<>(context.getPendingInserts());
        List<Object> deleted = new ArrayList<>(context.getRemovedEntities());

        List<Object> updated = new ArrayList<>();
        for (Object entity : context.getManagedEntities()) {
            if (!context.isRemoved(entity)
                    && context.isDirty(entity, metadataRegistry.get(entity.getClass()))) {
                updated.add(entity);
            }
        }

        executor.inTransaction(connection -> {
            for (Object entity : newEntities) {
                executor.insert(connection, entity);
            }

            for (Object entity : updated) {
                executor.update(connection, entity);
            }

            for (Object entity : deleted) {
                executor.deleteById(connection, entity.getClass(), getIdentifier(entity));
            }
            return null;
        });
        for (Object entity : newEntities) {
            EntityKey key = new EntityKey(entity.getClass(), getIdentifier(entity));
            context.register(key, entity);
            context.putSnapshot(
                    entity,
                    new EntitySnapshot(entity, metadataRegistry.get(entity.getClass()))
            );
        }
        for (Object entity : updated) {
            context.putSnapshot(
                    entity,
                    new EntitySnapshot(entity, metadataRegistry.get(entity.getClass()))
            );
        }
        for (Object entity : deleted) {
            EntityKey key = new EntityKey(entity.getClass(), getIdentifier(entity));
            context.remove(key);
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

    public EntityState getState(Object entity) throws SQLException {
        if (context.isRemoved(entity)) {
            return EntityState.REMOVED;
        }

        if (context.contains(entity)) {
            return EntityState.MANAGED;
        }

        Object identifier = getIdentifier(entity);
        if (identifier == null) {
            return EntityState.TRANSIENT;
        }

        boolean existedById = executor.existsById(entity.getClass(), identifier);
        if (existedById) {
            return EntityState.DETACHED;
        }

        return EntityState.TRANSIENT;
    }

    public void remove(Object entity) throws SQLException {
        EntityState state = getState(entity);
        switch (state) {
            case MANAGED -> {
                if (context.isPendingInsert(entity)) {
                    context.removeNew(entity);
                } else {
                    context.markRemoved(entity);
                }
            }
            case DETACHED ->
                    throw new IllegalStateException("Cannot remove detached entity: " + entity.getClass().getName());
            case TRANSIENT, REMOVED -> { /*Ничего не делаем*/ }
        }
    }

    @Override
    public void close() {
        context.clear();
    }

    public void clear() {
        context.clear();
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
