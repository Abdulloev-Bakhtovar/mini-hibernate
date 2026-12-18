package ru.bakht.persistence;

import ru.bakht.jdbc.EntityMetadata;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

public class PersistenceContext {

    private final Map<EntityKey, Object> managed = new HashMap<>();
    private final Map<Object, EntityKey> keys = new IdentityHashMap<>();
    private final Set<Object> removed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Object> pendingInsert = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Object, EntitySnapshot> snapshots = new IdentityHashMap<>();

    public boolean contains(Object entity) {
        return keys.containsKey(entity) || pendingInsert.contains(entity);
    }

    public Object get(EntityKey key) {
        return managed.get(key);
    }

    public void put(EntityKey key, Object entity) {
        if (managed.containsKey(key) || keys.containsKey(entity)) {
            throw new IllegalStateException();
        }
        managed.put(key, entity);
        keys.put(entity, key);
    }

    public void markRemoved(Object entity) {
        removed.add(entity);
    }

    public void unmarkRemoved(Object entity) {
        removed.remove(entity);
    }

    public boolean isRemoved(Object entity) {
        return removed.contains(entity);
    }

    public void remove(EntityKey key) {
        Object entity = managed.remove(key);
        if (entity != null) {
            keys.remove(entity);
            removed.remove(entity);
            snapshots.remove(entity);
        }
    }

    public Collection<Object> getManagedEntities() {
        return Collections.unmodifiableCollection(managed.values());
    }

    public void clear() {
        managed.clear();
        keys.clear();
        removed.clear();
        pendingInsert.clear();
        snapshots.clear();
    }

    public void addNew(Object entity) {
        if (contains(entity)) {
            throw new IllegalStateException("Entity is already managed");
        }
        pendingInsert.add(entity);
    }

    public boolean isPendingInsert(Object entity) {
        return pendingInsert.contains(entity);
    }

    public void removeNew(Object entity) {
        pendingInsert.remove(entity);
    }

    public void register(EntityKey key, Object entity) {
        put(key, entity);
        pendingInsert.remove(entity);
    }

    public Collection<Object> getPendingInserts() {
        return Collections.unmodifiableCollection(pendingInsert);
    }

    public Collection<Object> getRemovedEntities() {
        return Collections.unmodifiableCollection(removed);
    }

    public void putSnapshot(Object entity, EntitySnapshot snapshot) {
        snapshots.put(entity, snapshot);
    }

    public EntitySnapshot getSnapshot(Object entity) {
        return snapshots.get(entity);
    }

    public boolean isDirty(Object entity, EntityMetadata<?> metadata) {
        EntitySnapshot  snapshot = snapshots.get(entity);
        if (snapshot == null) {
            return false;
        }
        return snapshot.isDirty(entity, metadata);
    }
}
