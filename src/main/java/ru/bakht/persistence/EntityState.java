package ru.bakht.persistence;

/**
 * Жизненный цикл сущности относительно PersistenceContext.
 *
 * <pre>
 *   new User()                → TRANSIENT
 *   em.persist(user)          → MANAGED
 *   em.close() / em.clear()   → DETACHED
 *   em.remove(user)           → REMOVED
 * </pre>
 */
public enum EntityState {

    /**
     * Объект существует только в памяти, в БД его ещё нет.
     * Признак: {@code id == null} (для @GeneratedValue) и объект НЕ в контексте.
     * Аналог JPA: transient / new.
     */
    TRANSIENT,

    /**
     * Объект привязан к PersistenceContext. Hibernate отслеживает его изменения
     * (dirty checking) и при flush сделает UPDATE, если состояние изменилось.
     * Признак: объект лежит в контексте (обычно в IdentityMap по ссылке).
     * Аналог JPA: managed / persistent.
     */
    MANAGED,

    /**
     * Объект имеет {@code id} (значит, строка в БД есть или была),
     * но НЕ привязан к текущему контексту. Изменения не отслеживаются.
     * Чтобы сохранить — нужен {@code merge(...)}.
     * Признак: {@code id != null} и объекта НЕТ в контексте.
     * Аналог JPA: detached.
     */
    DETACHED,

    /**
     * Объект помечен на удаление ({@code em.remove(...)}), но DELETE
     * ещё не выполнен (до flush/commit). После commit объект становится
     * TRANSIENT (строки в БД больше нет, id может остаться).
     * Признак: объект в контексте + помечен как removed.
     * Аналог JPA: removed.
     */
    REMOVED
}