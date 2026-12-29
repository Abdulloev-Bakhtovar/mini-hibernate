Проект сделан исключительно с целью понять, как Hibernate работает под капотом и как он связан с JDBC (Connection, PreparedStatement, ResultSet, транзакции, generated keys), поэтому на качество кода внимание не обращалось — это учебный полигон, а не production-библиотека.

# mini-hibernate

Собственная минимальная реализация ORM на Java 21, которая шаг за шагом повторяет внутренние механизмы Hibernate:
метаданные сущностей, генерация SQL, маппинг ResultSet → объект, жизненный цикл сущности, Persistence Context
(Identity Map), dirty checking, транзакции и flush, связи между сущностями.

Цель — не заменить Hibernate, а **понять, что он делает внутри**, чтобы осознанно пользоваться им в реальных проектах
и читать чужой код.

## Как это соотносится с Hibernate

| В этом проекте | В Hibernate |
|---|---|
| `EntityMetadata` / `FieldMetadata` | `EntityPersister` / `EntityMetamodel` |
| `MetadataRegistry` | `SessionFactory` + метамодель |
| `BasicType` / `TypeDescriptor` / `JdbcType` | `BasicType` / `JavaType` / `JdbcType` / `SqlType` |
| `SqlGenerator` | `SqlStatement` + диалект (`Dialect`) |
| `MetadataRowMapper` | `EntityInstantiator` + `Hydrator` |
| `PersistenceContext` (два индекса) | `StatefulPersistenceContext` (Identity Map) |
| `ManagedEntity` + `EntitySnapshot` | `EntityEntry` + `EntityPersister` snapshot |
| `EntityManager` | `Session` |
| `Transaction` | `org.hibernate.Transaction` |
| `FlushMode` | `FlushMode` |
| `RelationMetadata` / `CollectionMetadata` | `EntityType` / `CollectionType` (`mappedBy`) |
| `EntityState` | `Status` / `EntityEntry` state |

## Что уже сделано

- **M01 — Ручной маппинг**: `ResultSet` → Java-объект вручную (`UserJdbcDao`).
- **M02 — `RowMapper<T>`**: разделение DAO и маппинга.
- **M03 — Универсальный `JdbcExecutor`**: `query` / `querySingle` / `update`, вторая сущность `Order`.
- **M04 — Reflection**: `NamingStrategy`, `ReflectiveRowMapper<T>` — один маппер на все сущности.
- **M05 — Метаданные**: `FieldMetadata`, `EntityMetadata`, `MetadataRegistry`, `MetadataRowMapper`.
- **M06 — Слой типов**: `BasicType`, `BasicTypeRegistry`, `TypeDescriptor` (Java-тип), `JdbcType` (SQL-тип),
  `BasicValueConverter`, `TypeWrapper` (примитивы → обёртки), поддержка enum.
- **M07 — SQL Generator**: INSERT (identity + generated keys), SELECT BY ID, SELECT ALL, EXISTS, DELETE,
  кэш сгенерированного SQL по `EntityMetadata`.
- **M09 — Entity Lifecycle**: `TRANSIENT` / `MANAGED` / `DETACHED` / `REMOVED`, `persist`, `find`, `remove`, `merge`.
- **M10 — Persistence Context**: Identity Map (`byKey` + `byEntity`), `EntityKey`, `ManagedEntity`,
  один и тот же объект на один id в рамках контекста.
- **M11 — Dirty Checking**: `EntitySnapshot`, сравнение полей, динамический UPDATE только изменённых колонок.
- **M12 — Транзакции и Flush**: `Transaction` (begin/commit/rollback), `FlushMode` (MANUAL/COMMIT/AUTO/ALWAYS),
  flush без commit, rollback → очистка контекста, соединение возвращается в пул.
- **M13 — Связи (частично)**: `RelationMetadata` (owning, ManyToOne), `CollectionMetadata` (inverse, OneToMany),
  загрузка связей и коллекций в `find`, `selectByColumn`, запись FK в INSERT/SELECT.

## Что осталось

- **M13 — Связи (доделать)**: cascade (`PERSIST` / `REMOVE`), `orphanRemoval`, порядок INSERT/DELETE
  (родитель → ребёнок и наоборот), синхронизация owning/inverse сторон.
- **M08 — SQL Generator ч.2** (отложен): `SqlStatement` / `Condition`, динамические WHERE, UPDATE/DELETE по условиям.
- **Этап 11 — Lazy loading / Proxy**: `PersistentCollection`, прокси-объекты, `fetch` стратегии (EAGER/LAZY).
- **Этап 12 — Кэширование**: first-level cache (уже есть как Persistence Context), second-level cache, query cache.
- **Этап 13 — Архитектура Hibernate**: `SessionFactory`, `Session`, `EntityPersister`, `ActionQueue`, `FlushEntityAction`.
- **Этап 14 — JPA**: аннотации (`@Entity`, `@Id`, `@Column`, `@ManyToOne`, `@OneToMany`), `EntityManager` API.
- **Этап 15 — Spring Data JPA**: репозитории, `@Transactional`, как Spring оборачивает JPA.

## Известные упрощения (осознанно)

- PK ищется по имени поля `id`, аннотации не используются (до этапа JPA).
- `insert` всегда исключает PK → работает только identity (assigned id не поддерживается).
- `getGeneratedKeys` читается как `getObject(1)`.
- `NamingStrategy` простая (`User` → `users`, `userId` → `user_id`).
- Нет обработки null-полей «по-взрослому», нет логирования, нет тестов — фокус на механизмах.

## Структура

```
src/main/java/ru/bakht/
├── jdbc/         DataSourceProvider, JdbcExecutor, SqlGenerator, MetadataRegistry, DAO
├── mapping/      RowMapper, NamingStrategy, MetadataRowMapper, ReflectiveRowMapper
│   └── type/     BasicType, BasicTypeRegistry, BasicValueConverter
│       ├── java/ TypeDescriptor + реализации (Java-тип)
│       └── jdbc/ JdbcType + реализации (SQL-тип)
├── metadata/     EntityMetadata, FieldMetadata, RelationMetadata, CollectionMetadata
├── model/        User, Order, Event, StatusType, Base
└── persistence/  EntityManager, PersistenceContext, ManagedEntity, EntityKey,
                  EntitySnapshot, EntityState, EntityStatus, FlushMode, Transaction
```

## Запуск

Требования: JDK 21, PostgreSQL (Docker-контейнер `hiber-postgres`, порт 5433, БД `hiber`, пользователь `hiber`).

```bash
# сборка (Maven)
mvn -q compile

# или вручную (Maven может отсутствовать в PATH)
javac -encoding UTF-8 -d target/classes -cp "<classpath>" $(find src/main/java -name "*.java")
java -cp "target/classes;<classpath>" ru.bakht.IdentityMapExamp2
```

Схема БД:

```sql
create table users  (id bigint generated by default as identity primary key, name varchar(100) not null, age integer);
create table orders (id bigint generated by default as identity primary key, user_id bigint references users(id), total numeric);
create table events (id bigint not null primary key, name varchar(100), event_date date,
                     status varchar(20), amount numeric(10,2), active boolean);
```

## История обучения

Подробный лог уроков, code review и прогресс — в папке [`history/`](history/):
- `00-progress.md` — краткая сводка: что пройдено, что осталось, известные дефекты;
- `01-general.md` — полный лог сообщений;
- `02`…`10` — отдельные уроки и ревью по этапам.
