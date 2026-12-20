# Прогресс курса (краткая сводка для агента)

Обновлено: 2026-12-18

## Кто ученик
Java Developer с коммерческим опытом. Знает: Java Core, Generics, JDBC (Connection/Statement/PreparedStatement/ResultSet,
Extended Query Protocol, server-side prepared statements, batch, CallableStatement, metadata, SQLException/SQLState),
PostgreSQL (транзакции, уровни изоляции, MVCC, xmin/xmax, VACUUM), HikariCP, Connection Pool.
Работал с JDBC DAO и ручным маппингом ResultSet → объект.

## Формат работы
- Язык: русский.
- Правила: без Spring; без Hibernate до собственной реализации ORM; не давать готовый код сразу (сначала задача + подсказка,
  ученик пишет сам); объяснять причины архитектурных решений; не идти дальше без понимания.
- Каждый урок: Проблема → Теория → Внутреннее устройство → Практика → Code Review → Вопросы → Связь с Hibernate → Итог.
- Уроки выдаются по одному, ждём код/ответы ученика.
- Не придираться к мелочам (null-обработка и т.п.), фокус на механизмах ORM.

## Проект
`mini-hibernate`, Maven, Java 21, пакет `ru.bakht`.
Зависимости: postgresql 42.7.13, HikariCP 7.1.0, spring-data-jdbc 4.1.0 (пока не используется), jakarta.persistence-api 4.0.0-M6, slf4j.
БД: PostgreSQL `jdbc:postgresql://localhost:5433/hiber` (hiber/hiber), таблицы `users(id, name, age)`, `orders(id, user_id, total)`,
`events(id, name, event_date, status, amount, active)`.
ВАЖНО: `events.id` — `bigint not null` **без default** (assigned id), `users.id`/`orders.id` — identity.

## Как проверять код (важно)
- Maven в PATH нет, но `javac`/`java` (JDK 21) есть. Компиляция:
  `javac -encoding UTF-8 -d <out> -cp "<m2>/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar;<m2>/org/postgresql/postgresql/42.7.13/postgresql-42.7.13.jar;<m2>/org/slf4j/slf4j-api/2.0.18/slf4j-api-2.0.18.jar;<m2>/jakarta/persistence/jakarta.persistence-api/4.0.0-M6/jakarta.persistence-api-4.0.0-M6.jar" $(find src/main/java -name "*.java")`
  где `<m2>` = `C:/Users/abdulloev.bh/.m2/repository`. Запуск: `java -cp "<out>;<те же jar>" ru.bakht.Main`.
  ВАЖНО: `-d`/`-cp` должны быть Windows-путями (`C:/...`), иначе классы не находятся. `-Dfile.encoding=UTF-8` для читаемого вывода.
- PostgreSQL поднят в Docker: контейнер `hiber-postgres`, порт 5433. `docker exec hiber-postgres psql -U hiber -d hiber -c "..."`.
- Исходники Hibernate 6.1.6 распакованы в `/tmp/hbsrc` (из `hibernate-core-6.1.6.Final-sources.jar`),
  commons-annotations 6.0.2 — в `/tmp/hbca`. Использовать для сверки реальных классов.
- Прогон на реальных данных обязателен: ученик часто ошибается в том, что «должно работать».
- Временные проверочные классы кладём в `target/m07check/` (target/ в .gitignore), после проверки таблицы чистим.

## Пройдено
- M01 — Ручной маппинг ResultSet → Java Object (`UserJdbcDao.selectAll` / `selectById`, приватный `mapRow`). Закоммичено.
- M02 — RowMapper<T> + разделение DAO/Mapping. Принято (после фикса raw type).
- M03 — Универсальный `JdbcExecutor` (query / querySingle / update), второй entity `Order`. Принято.
- M04 — Reflection: `NamingStrategy`, `ReflectiveRowMapper<T>`. Принято (с замечаниями).
- M05 — `FieldMetadata` / `EntityMetadata` / `MetadataRegistry` / `MetadataRowMapper`. Code Review сделан, выдан M06.
- M06 — Metadata v2 + слой типов. Code Review сделан (2026-12-07), выдан M07.
- M07 — SQL Generator ч.1 (INSERT + SELECT BY ID + Generated Keys). Код прислан, Code Review сделан (2026-12-11),
  выдан M07-fix. Полный текст ревью: `history/02-m07-review.md`.
- M08 — SQL Generator ч.2 (UPDATE/DELETE/динамические условия). Отложен учеником, идём дальше по этапам.
- M09 — Entity Lifecycle (Transient/Managed/Detached/Removed). Код прислан, Code Review сделан (2026-12-18),
  выдан M10. Полный текст ревью: `history/05-m09-review.md`.
- M10 — Persistence Context (Identity Map, EntityKey, ManagedEntity). Ошибки 1–6 исправлены (2026-12-18),
  все 10 проверок шага D прошли, выдан M11. Полный текст: `history/06-m10-persistence-context.md`.
- M11 — Dirty Checking (Snapshot, сравнение, динамический UPDATE). Код прислан (2026-12-19), прогон на БД — все 10 пунктов
  шага E прошли (lost update не теряет age, UPDATE только изменённых колонок, чистый flush — 0 UPDATE). Принято.
  Полный текст: `history/07-m11-dirty-checking.md`.
- M12 — Transactions и Flush. Код прислан (2026-12-19), исправлен (Transaction в persistence, связь с EntityManager,
  flush без commit, FlushMode, rollback → clear, соединения закрываются). Все 10 проверок шага D прошли.
  Полный текст ревью: `history/09-m12-review.md`.

## Текущее состояние кода (не закоммичено)
Пакеты: `jdbc` (DataSourceProvider, JdbcExecutor, DAO, EntityMetadata, FieldMetadata, MetadataRegistry, SqlGenerator),
`mapping` (RowMapper, NamingStrategy, MetadataRowMapper, ReflectiveRowMapper, User/OrderRowMapper @Deprecated),
`mapping.type` (BasicType, BasicTypeRegistry, BasicTypeRegistryFactory, BasicValueConverter, DescriptorBasedConverter),
`mapping.type.java` (TypeDescriptor<T,J>, 8 дескрипторов, мёртвый TypeRegistry), `mapping.type.jdbc` (JdbcType + 8 реализаций),
`model` (User, Order, Event, StatusType, Base), `persistence` (EntityKey, PersistenceContext, EntityManager, EntityState, EntitySnapshot,
EntityStatus, ManagedEntity, FlushMode, Transaction).
`JdbcExecutor` получил `existsById`, `inTransaction(SqlWork<T>)`; `SqlWork` — функциональный интерфейс.

Что работает: `User`/`Order` читаются и вставляются (identity PK), SQL генерируется из метаданных и кэшируется,
generated keys пишутся в объект, фильтр static/transient/synthetic в метаданных, иерархия собирается.

## Известные дефекты (осознанно оставлены)
Ученик решил не тащить аннотации и «идеальный» код: цель — понять механизм, а не повторить Hibernate.
Оставлено как есть по его решению:
- PK ищется по имени `"id"`, `@Id` не используется (аннотации не трогаем до этапа 13).
- `getGeneratedKeys` читается как `getObject(1)` (PK не первая колонка / serial→Integer — не поддерживаем).
- `insert` всегда исключает PK → работает только identity (assigned id не поддерживаем).
- `NamingStrategy.toColumnName` (`userID→user_i_d`), мёртвый `TypeRegistry`, `select *` в `EventJdbcDao`,
  `getFields()` копирует список, `insert` возвращает void, println в `EntityMetadata`.

## Исправлено в M07-fix (2026-12-11)
- п.1 `boolean.class` → wrapper: сделан учеником (`TypeWrapper` + `BasicTypeRegistry.get`).
- п.5 кэш SQL: ключ `Map<EntityMetadata<?>, String>` вместо `Class` (проверено на двух NamingStrategy).
- п.6 `JdbcExecutor`: `mapRow` удалён, `selectById`/`selectAll` принимают `RowMapper<T>` и делегируют в `querySingle`/`query`.

## Не пройдено
- M13 — Relations (ManyToOne/OneToMany, owning/inverse, cascade, orphanRemoval). ВЫДАН 2026-12-19,
  ожидается код + ответы на 6 вопросов. Полный текст: `history/10-m13-relations.md`.
- Далее: Lazy/Proxy (11), Caching (12), Hibernate Architecture (13), JPA (14), Spring Data JPA (15).
- M08 (SqlStatement/Condition) — отложен, вернуться при необходимости.

## Файлы истории
- `history/00-progress.md` — эта сводка.
- `history/01-general.md` — полный лог сообщений преподавателя.
- `history/02-m07-review.md` — полный текст Code Review M07 + задание M07-fix.
- `history/03-m08-sql-generator-2.md` — урок M08 (UPDATE/DELETE/динамические условия), отложен.
- `history/04-m09-entity-lifecycle.md` — урок M09 (Entity Lifecycle).
- `history/05-m09-review.md` — Code Review M09 (прогон на БД + Hibernate 6.1.6).
- `history/06-m10-persistence-context.md` — урок M10 (Persistence Context).
- `history/07-m11-dirty-checking.md` — урок M11 (Dirty Checking).
- `history/08-m12-transactions-flush.md` — урок M12 (Transactions и Flush).
- `history/09-m12-review.md` — Code Review M12 (исправления + прогон на БД).
- `history/10-m13-relations.md` — урок M13 (Relations).
- `history/08-m12-transactions-flush.md` — урок M12 (Transactions и Flush).
