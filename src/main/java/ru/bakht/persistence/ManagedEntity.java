package ru.bakht.persistence;

/**
 * Одна запись PersistenceContext на сущность (аналог EntityEntry + ManagedEntity в Hibernate).
 * Все инварианты контекста живут здесь: entity, key, status, snapshot.
 */
public final class ManagedEntity {

    private final Object entity;
    private EntityKey key;
    private EntityStatus status;
    private EntitySnapshot snapshot;

    public ManagedEntity(Object entity, EntityKey key, EntityStatus status, EntitySnapshot snapshot) {
        this.entity = entity;
        this.key = key;
        this.status = status;
        this.snapshot = snapshot;
    }

    public Object getEntity() {
        return entity;
    }

    public EntityKey getKey() {
        return key;
    }

    public void setKey(EntityKey key) {
        this.key = key;
    }

    public EntityStatus getStatus() {
        return status;
    }

    public void setStatus(EntityStatus status) {
        this.status = status;
    }

    public EntitySnapshot getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(EntitySnapshot snapshot) {
        this.snapshot = snapshot;
    }
}
