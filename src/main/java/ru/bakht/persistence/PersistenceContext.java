package ru.bakht.persistence;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Реестр managed-сущностей (аналог StatefulPersistenceContext).
 * Два индекса указывают на одни и те же записи ManagedEntity:
 *   byKey    — поиск по (тип, id), HashMap;
 *   byEntity — поиск по ссылке, IdentityHashMap (сущности не переопределяют equals/hashCode).
 */
public class PersistenceContext {

    private final Map<EntityKey, ManagedEntity> byKey = new HashMap<>();
    private final Map<Object, ManagedEntity> byEntity = new IdentityHashMap<>();

    public ManagedEntity get(EntityKey key) {
        return byKey.get(key);
    }

    public ManagedEntity get(Object entity) {
        return byEntity.get(entity);
    }

    public void add(ManagedEntity managed) {
        Object entity = managed.getEntity();
        if (byEntity.containsKey(entity)) {
            throw new IllegalStateException("Entity is already managed: " + entity.getClass().getName());
        }
        if (managed.getKey() != null && byKey.containsKey(managed.getKey())) {
            throw new IllegalStateException("Entity with key " + managed.getKey() + " is already managed");
        }
        byEntity.put(entity, managed);
        if (managed.getKey() != null) {
            byKey.put(managed.getKey(), managed);
        }
    }

    public void assignKey(ManagedEntity managed, EntityKey key) {
        if (byKey.containsKey(key)) {
            throw new IllegalStateException("Entity with key " + key + " is already managed");
        }
        managed.setKey(key);
        byKey.put(key, managed);
    }

    public void remove(ManagedEntity managed) {
        if (managed.getKey() != null) {
            byKey.remove(managed.getKey());
        }
        byEntity.remove(managed.getEntity());
    }

    public Collection<ManagedEntity> getManagedEntities() {
        return Collections.unmodifiableCollection(byEntity.values());
    }

    public void clear() {
        byKey.clear();
        byEntity.clear();
    }
}
