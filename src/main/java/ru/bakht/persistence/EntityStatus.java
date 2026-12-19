package ru.bakht.persistence;

/**
 * Статус записи в PersistenceContext (аналог org.hibernate.engine.spi.Status).
 * В отличие от EntityState (вычисляется в момент вызова), статус хранится в ManagedEntity.
 */
public enum EntityStatus {
    /** Сущность управляется контекстом. */
    MANAGED,
    /** Помечена на удаление, DELETE ещё не выполнен. */
    REMOVED,
    /** Запись-заглушка на время persist: INSERT ещё не выполнен. */
    SAVING
}
