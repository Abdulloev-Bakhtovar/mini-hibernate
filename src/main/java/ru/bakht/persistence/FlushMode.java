package ru.bakht.persistence;

public enum FlushMode {
    /** только явный flush() */
    MANUAL,

    /** при commit() */
    COMMIT,

    /** (по умолчанию) │ при commit() + перед запросом, если запрос затрагивает изменённые таблицы */
    AUTO,

    /** перед каждым запросом */
    ALWAYS
}
