# M10 — Persistence Context: Identity Map, EntityKey, ManagedEntity

## 1. Проблема

M09 показал: состояния работают, но контекст собран из пяти параллельных карт, и инварианты размазаны по `EntityManager`.
Проверил на твоём коде — вот что из этого следует.

### 1.1. Пять карт — пять источников правды

```java
private final Map<EntityKey, Object> managed = new HashMap<>();
private final Map<Object, EntityKey> keys = new IdentityHashMap<>();
private final Set<Object> removed = ...;
private final Set<Object> pendingInsert = ...;
private final Map<Object, EntitySnapshot> snapshots = new IdentityHashMap<>();
```

Одна сущность живёт в пяти местах одновременно. Чтобы добавить новую операцию (`evict`, `refresh`, `detach`),
надо помнить про все пять и не забыть ни одну. Забыл `snapshots.remove` — получишь dirty-check по чужому снимку.
Забыл `removed.remove` — сущность навсегда «removed». Это не гипотетика: `contains` уже забыл про `removed`.

### 1.2. `contains(removed)` возвращает `true`

```
твой код:  contains(removed) = true
Hibernate: contains(removed) = false
```

Объект физически лежит в контексте, но контекст им больше не управляет — он помечен на удаление.
`SessionImpl.contains`:

```java
return entry.getStatus() != Status.DELETED && entry.getStatus() != Status.GONE;
```

### 1.3. `find` не видит `persist`

```
твой код:  persist(u id=777) → find(777) = null
Hibernate: Hibernate: insert into users (age, name) values (?, ?)   ← INSERT уже на persist
```

Причина: Identity Map ключуется по `EntityKey(id, persister)`. У identity-сущности id появляется только после INSERT.
Пока id нет — в карту по ключу положить нечего. Твой `pendingInsert` — обход, который `find` не видит.

### 1.4. `getState` делает SELECT на каждый вызов

```
твой код:  getState(entity с id) → executor.existsById(...)   ← SELECT
Hibernate: persist(id=500) → PersistentObjectException, НИ ОДНОГО SELECT
```

Для identity `id != null` и не в контексте — это сразу DETACHED. SELECT в `isTransient` нужен только для assigned id.

### 1.5. `merge` мутирует аргумент

```
твой код:  merge(transient): m==u ? true
           merge(ghost id=999): merged==ghost ? true, id=999 → после flush id=21
Hibernate: merge(transient): m==u ? false  m=HUser{id=23,...} u=HUser{id=null,...}
           merge(ghost id=999): m==ghost ? false  m=HUser{id=25,...} ghost=HUser{id=999,...}
```

`merge` возвращает managed-экземпляр. Для transient/несуществующего id Hibernate создаёт **копию**,
сохраняет её и возвращает её. Аргумент остаётся нетронутым.

### 1.6. `persist(id=500)` тихо вставляет новую строку

```
твой код:  persist(id=500): id after flush=22 rows=1
Hibernate: persist(id=500) threw: PersistentObjectException: detached entity passed to persist
```

Следствие 1.4: `existsById=false` → TRANSIENT → INSERT с новым id. Та же болезнь, что 1.3 из M09.

## 2. Теория

### 2.1. Persistence Context — это реестр, а не кэш

Контекст отвечает на три вопроса:

1. **Кто сейчас managed?** — набор записей.
2. **Какой объект соответствует (тип, id)?** — Identity Map.
3. **Что изменилось с момента загрузки?** — snapshot (M11).

Кэш — это оптимизация (можно выкинуть запись и перечитать). Persistence Context — это **семантика**:
пока контекст открыт, для пары (тип, id) существует ровно один Java-объект. Выкинуть запись нельзя —
это меняет поведение (объект станет detached).

### 2.2. Одна запись на сущность

Вместо пяти карт — одна запись `ManagedEntity`:

```
ManagedEntity
├── entity    : Object          // сам Java-объект
├── key       : EntityKey       // null, пока id не присвоен (identity до INSERT)
├── status    : EntityStatus    // MANAGED / REMOVED / SAVING
└── snapshot  : EntitySnapshot  // снимок для dirty checking (M11)
```

Все инварианты теперь в одном месте: «removed — это status», «pending insert — это key == null + SAVING»,
«snapshot есть у managed». Добавляешь `evict` — просто `context.remove(me)`, и всё исчезает разом.

### 2.3. Два индекса

```
Map<EntityKey, ManagedEntity> byKey     // HashMap: поиск по (тип, id)
Map<Object, ManagedEntity>    byEntity  // IdentityHashMap: поиск по ссылке
```

- `byKey` — для `find(type, id)` и проверки «нет ли уже такого id в контексте».
- `byEntity` — для `getState(entity)`, `contains(entity)`, `remove(entity)`: у нас на руках ссылка, а не id.
  Ключ — сама ссылка, поэтому **IdentityHashMap**: сущности не переопределяют `equals`/`hashCode`.

Обе карты указывают на **одни и те же** `ManagedEntity`. Это не два состояния, а два входа в одно.

### 2.4. `EntityKey`: почему не просто id

`User#1` и `Order#1` — разные сущности с одинаковым id. Ключ — пара `(тип, id)`.
В Hibernate вместо `Class` — `EntityPersister` (он знает и имя сущности, и тип id, и стратегию генерации).
Твой `record EntityKey(Class<?> entityType, Object id)` — корректная мини-версия.

### 2.5. Статус записи ≠ состояние сущности

- `EntityState` (TRANSIENT / MANAGED / DETACHED / REMOVED) — **вычисляется** в момент вызова операции.
  Его нет у объекта, его нет в контексте — это ответ на вопрос «как классифицировать этот объект сейчас».
- `EntityStatus` (MANAGED / REMOVED / SAVING) — **хранится** в записи контекста. Это «что контекст думает
  об объекте прямо сейчас».

`SAVING` — промежуточный статус: запись уже создана (чтобы повторный `persist` не рекурсировал),
но INSERT ещё не выполнен. В Hibernate это `Status.SAVING`.

### 2.6. Early insert: почему identity вставляется сразу

У identity id генерирует БД, и узнать его можно только выполнив INSERT. Пока INSERT не выполнен:
- ключа для Identity Map нет;
- `find` по id ничего не найдёт;
- повторный `persist` того же объекта не отличить от нового.

Поэтому Hibernate для IDENTITY делает **early insert** — INSERT выполняется прямо в `persist`:

```java
// EntityIdentityInsertAction
public boolean isEarlyInsert() {
    return !isDelayed;
}
```

```java
// ActionQueue.addResolvedEntityInsertAction
if ( insert.isEarlyInsert() ) {
    executeInserts();
    execute( insert );          // INSERT здесь, а не на flush
}
...
insert.makeEntityManaged();     // регистрация в контексте с полученным id
```

Для assigned/sequence id ключ известен заранее — там INSERT откладывается до flush.
Нюанс: вне транзакции Hibernate может отложить и identity INSERT
(`shouldDelayIdentityInserts = !inTrx && !requiresImmediateIdAccess`). В нашей модели — всегда early insert.

### 2.7. Гарантия одного экземпляра

```
find(User, 1) → в byKey есть (User,1)? → да → вернуть тот же объект, SQL не выполнять
              → нет → SELECT → создать ManagedEntity → byKey.put + byEntity.put
```

Второй `find` не создаёт второй объект, потому что ключ уже занят. Это и есть Identity Map.
Твой M09 уже это делал — теперь это свойство одной структуры, а не совпадение пяти карт.

## 3. Внутреннее устройство

### 3.1. `StatefulPersistenceContext`

```java
private HashMap<EntityKey, Object> entitiesByKey;          // Identity Map
private EntityEntryContext entityEntryContext;             // entity -> EntityEntry
private HashMap<EntityKey, Object> entitySnapshotsByKey;   // snapshot по ключу
private ConcurrentReferenceHashMap<EntityKey, Object> proxiesByKey;
private HashMap<CollectionKey, PersistentCollection<?>> collectionsByKey;
```

Обрати внимание: `entitiesByKey` — `HashMap<EntityKey, Object>`, а связь «объект → запись» живёт
в `EntityEntryContext` и сделана на `IdentityHashMap`:

```java
// EntityEntryContext
private transient IdentityHashMap<Object, ManagedEntity> nonEnhancedEntityXref;
```

То есть у Hibernate ровно два индекса, как в 2.3: по ключу и по ссылке.

### 3.2. `EntityEntry` — запись контекста

```java
public interface EntityEntry {
    Status getStatus();
    Object getId();
    Object[] getLoadedState();     // snapshot
    Object[] getDeletedState();
    boolean isExistsInDatabase();
    EntityPersister getPersister();
    EntityKey getEntityKey();
    void postInsert(Object[] insertedState);
    void postUpdate(Object entity, Object[] updatedState, Object nextVersion);
    void postDelete();
    ...
}
```

`postInsert` / `postDelete` — хуки, которые action вызывает после SQL:

```java
public void postInsert(Object[] insertedState) {
    setCompressedValue( BooleanState.EXISTS_IN_DATABASE, true );
}

public void postDelete() {
    setCompressedValue( EnumState.PREVIOUS_STATUS, getStatus() );
    setCompressedValue( EnumState.STATUS, Status.GONE );
    setCompressedValue( BooleanState.EXISTS_IN_DATABASE, false );
}
```

`isExistsInDatabase` — отдельный флаг: «строка в БД есть». Он нужен, потому что статус `MANAGED`
бывает и до INSERT (после `persist` с assigned id), и после.

### 3.3. `Status`

```java
public enum Status { MANAGED, READ_ONLY, DELETED, GONE, LOADING, SAVING }
```

- `SAVING` — запись-заглушка на время persist (см. 3.4).
- `DELETED` — помечен на удаление, DELETE ещё не выполнен.
- `GONE` — DELETE выполнен, запись сейчас удаляется из контекста.
- `LOADING` — сущность в процессе загрузки (защита от рекурсии).
- `READ_ONLY` — immutable/read-only сущность.

### 3.4. `persist`: заглушка → INSERT → managed

```java
// AbstractSaveEventListener.performSaveOrReplicate
EntityEntry original = persistenceContext.addEntry(
        entity,
        Status.SAVING,          // заглушка: повторный persist увидит запись и не будет рекурсировать
        null, null, id, null, LockMode.WRITE, useIdentityColumn, persister, false
);
...
final AbstractEntityInsertAction insert = addInsertAction(...);   // identity -> early insert
...
// ActionQueue.addResolvedEntityInsertAction
insert.makeEntityManaged();   // addEntity(instance, Status.MANAGED, state, key, ...)
```

### 3.5. `delete`: DELETED → DELETE → GONE → удаление записи

```java
// DefaultDeleteEventListener.deleteEntity
persistenceContext.setEntryStatus( entityEntry, Status.DELETED );
session.getActionQueue().addAction( new EntityDeleteAction(...) );
```

```java
// EntityDeleteAction.execute
persister.delete( id, version, instance, session );
final EntityEntry entry = persistenceContext.removeEntry( instance );
entry.postDelete();                       // status = GONE, existsInDatabase = false
persistenceContext.removeEntity( entry.getEntityKey() );
```

### 3.6. `load`: сначала Identity Map

```java
// DefaultLoadEventListener
Object existing = persistenceContext.getEntity( keyToLoad );
if ( existing != null ) {
    if ( options.isCheckDeleted() ) {
        Status status = persistenceContext.getEntry( existing ).getStatus();
        if ( status == Status.DELETED || status == Status.GONE ) {
            return null;
        }
    }
    return existing;
}
// иначе — SELECT и addEntity(...)
```

### 3.7. `contains`

```java
// SessionImpl.contains
EntityEntry entry = persistenceContext.getEntry( object );
if ( entry == null ) return false;
return entry.getStatus() != Status.DELETED && entry.getStatus() != Status.GONE;
```

### 3.8. `isTransient`: identity vs assigned

```java
// AbstractEntityPersister.isTransient
final Object id = canExtractIdOutOfEntity() ? getIdentifier(entity, session) : null;
if ( id == null ) return true;                       // null id — всегда transient

// version unsaved-value (если есть @Version)
// id unsaved-value:
Boolean result = identifierMapping.getUnsavedStrategy().isUnsaved( id );
if ( result != null ) return result;                 // identity: NULL -> id != null => false => DETACHED
// second-level cache
return null;                                         // assigned: UNDEFINED -> идём в БД (ForeignKeys)
```

Отсюда наблюдаемое поведение:
- identity + `id != null` → `false` → DETACHED, **без SELECT**;
- assigned + `id != null` → `null` → `ForeignKeys.isTransient` делает `getDatabaseSnapshot` → SELECT.

## 4. Практика

Задача: переписать контекст на одну запись `ManagedEntity` и починить четыре расхождения из раздела 1.

### Шаг A. `EntityStatus` и `ManagedEntity`

```java
public enum EntityStatus { MANAGED, REMOVED, SAVING }
```

```java
public final class ManagedEntity {
    private final Object entity;
    private EntityKey key;            // null, пока id не присвоен
    private EntityStatus status;
    private EntitySnapshot snapshot;  // null до загрузки/вставки

    // конструктор, геттеры, сеттеры (можно package-private)
}
```

Требования:
- `entity` — `final`, запись создаётся один раз на сущность;
- `key` меняется один раз: `null → EntityKey` после INSERT;
- `snapshot` — тот же `EntitySnapshot`, что уже есть (M11 его расширит).

### Шаг B. `PersistenceContext`

```java
public class PersistenceContext {
    private final Map<EntityKey, ManagedEntity> byKey = new HashMap<>();
    private final Map<Object, ManagedEntity> byEntity = new IdentityHashMap<>();

    public ManagedEntity get(EntityKey key);
    public ManagedEntity get(Object entity);
    public void add(ManagedEntity managed);
    public void assignKey(ManagedEntity managed, EntityKey key);
    public void remove(ManagedEntity managed);
    public Collection<ManagedEntity> getManagedEntities();
    public void clear();
}
```

Правила:
- `add`: `byEntity` уже содержит объект → `IllegalStateException`; `key != null` и `byKey` уже содержит ключ → `IllegalStateException`;
  иначе `byEntity.put(entity, managed)` и (если `key != null`) `byKey.put(key, managed)`.
- `assignKey`: `byKey` уже содержит ключ → `IllegalStateException` (дубль identity); иначе `managed.setKey(key)` + `byKey.put`.
- `remove`: убрать из `byKey` (если `key != null`) и из `byEntity`.
- `getManagedEntities` — `byEntity.values()` (или `byKey.values()`; подумай, что вернёт каждое, если есть запись с `key == null`).

### Шаг C. `EntityManager`

```java
public <T> void persist(T entity) throws SQLException;
public <T> T find(Class<T> type, Object id, RowMapper<T> rowMapper) throws SQLException;
public void remove(Object entity) throws SQLException;
public <T> T merge(T entity, RowMapper<T> rowMapper) throws SQLException;
public boolean contains(Object entity);
public EntityState getState(Object entity);
public void flush() throws SQLException;
public void clear();
public void close();
```

Правила (ровно как в Hibernate):

1. **`persist`**:
   - `DETACHED` → `IllegalStateException("detached entity passed to persist: ...")`;
   - `MANAGED` → no-op;
   - `REMOVED` → `status = MANAGED`, вернуть;
   - `TRANSIENT` → создать `ManagedEntity(entity, null, SAVING)`, `context.add(me)`;
     **early insert**: `executor.insert(entity)`; если упало — `context.remove(me)` и пробросить;
     затем `key = new EntityKey(type, id)`, `context.assignKey(me, key)`, `status = MANAGED`,
     `snapshot = new EntitySnapshot(entity, metadata)`.
2. **`find`**:
   - `me = context.get(new EntityKey(type, id))`; если есть: `REMOVED` → `null`, иначе вернуть `me.entity`;
   - иначе `selectById`; пусто → `null`; создать `ManagedEntity(entity, key, MANAGED, snapshot)`, `context.add`, вернуть.
3. **`remove`**:
   - `TRANSIENT` → молча;
   - `MANAGED` → `me.status = REMOVED`;
   - `DETACHED` → `IllegalStateException`;
   - `REMOVED` → молча.
4. **`merge`**:
   - `TRANSIENT` → **копия без PK** → `persist(копия)` → вернуть копию;
   - `MANAGED` → вернуть как есть;
   - `REMOVED` → `IllegalStateException`;
   - `DETACHED` → `managed = find(type, id, mapper)`; если `null` → копия без PK → `persist(копия)` → вернуть копию;
     иначе `copyState(entity, managed)` → вернуть `managed`.
5. **`contains`**: `me = context.get(entity)`; `me != null && me.status != REMOVED`.
6. **`getState`**:
   - `me = context.get(entity)`; есть: `REMOVED` → `REMOVED`, иначе `MANAGED`;
   - `id == null` → `TRANSIENT`;
   - иначе → `DETACHED` (**без SELECT**).
7. **`flush`**:
   - `updated` — managed с `status == MANAGED`, `snapshot != null` и `snapshot.isDirty(...)`;
   - `deleted` — managed с `status == REMOVED`;
   - в одной транзакции: сначала UPDATE, потом DELETE (INSERT-ов больше нет — они в `persist`);
   - после: обновить snapshot у `updated`, `context.remove(me)` у `deleted`.
8. **`clear` / `close`** — `context.clear()`.

Подсказки (по одной):
- <details>Копия без PK: `metadata.getConstructor().newInstance()`, затем скопировать все поля кроме PK через `Field.get`/`Field.set`. Это тот же `copyState`, только в новый объект.</details>
- <details>`getManagedEntities()` лучше делать по `byEntity.values()`: запись с `key == null` (SAVING) тоже должна попадать в обход, иначе её не увидит `flush`/`clear`.</details>
- <details>В `persist` при `REMOVED` не забудь: запись уже в контексте, `add` не нужен — только сменить статус.</details>
- <details>В `flush` `deleted` собирай до выполнения SQL: после `context.remove` коллекция изменится.</details>
- <details>Если `executor.insert` бросил исключение, запись SAVING надо убрать из контекста, иначе объект останется «вечно сохраняющимся».</details>

### Шаг D. Проверка на реальных данных

1. `find(User, 1)` дважды → один и тот же объект (`==`), второй раз без SQL.
2. `persist(new User())` → **id заполнен сразу** (до flush), `getState` = MANAGED, строка в БД уже есть.
3. `persist` того же объекта повторно → no-op, одна строка.
4. `persist` объекта с существующим id=1 → `IllegalStateException`, **без SELECT**.
5. `persist` объекта с несуществующим id=500 → `IllegalStateException`, **без SELECT**, новой строки нет.
6. `find` → `clear()` → `getState` = DETACHED.
7. `merge(detached)` → вернулся **другой** объект, `getState(результат)` = MANAGED, `getState(аргумент)` = DETACHED,
   значения скопированы, `flush` → UPDATE.
8. `merge(transient)` → вернулся **другой** объект, у аргумента `id == null`, у результата `id != null`, `getState(результат)` = MANAGED.
9. `remove(transient)` → молча; `remove(managed)` → `getState` = REMOVED, `contains` = **false**, `flush` → строки нет, `find` → `null`.
10. `persist(new)` + `remove` до flush → в БД INSERT и затем DELETE (строки нет), `contains` = false.

## 5. Code Review

Присылай: `EntityStatus`, `ManagedEntity`, `PersistenceContext`, `EntityManager`, вывод `Main` по всем 10 пунктам шага D.
Разберу архитектуру и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Почему `contains(removed)` должен быть `false`, хотя объект физически лежит в контексте?
2. Зачем в `PersistenceContext` два индекса (`byKey` и `byEntity`), если это одни и те же записи?
3. Почему для identity Hibernate вставляет строку сразу в `persist`, а для assigned id — откладывает до flush?
4. Почему `getState` для identity не делает SELECT, а для assigned id — делает?
5. Почему `merge(transient)` возвращает копию, а не аргумент? Что сломается, если вернуть аргумент?
6. Зачем нужен статус `SAVING`, если INSERT для identity выполняется сразу?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `ManagedEntity` | `EntityEntry` + `ManagedEntity` (`EntityEntryContext.ManagedEntityImpl`) |
| `EntityStatus` | `org.hibernate.engine.spi.Status` |
| `PersistenceContext.byKey` | `StatefulPersistenceContext.entitiesByKey` |
| `PersistenceContext.byEntity` | `EntityEntryContext.nonEnhancedEntityXref` (`IdentityHashMap`) |
| `ManagedEntity.snapshot` | `EntityEntry.getLoadedState()` / `entitySnapshotsByKey` |
| `context.add` / `assignKey` | `PersistenceContext.addEntity` / `addEntry` |
| `context.remove` | `PersistenceContext.removeEntity` + `removeEntry` |
| `persist` (early insert) | `AbstractSaveEventListener.performSaveOrReplicate` → `EntityIdentityInsertAction` |
| `persist` (SAVING) | `addEntry(..., Status.SAVING, ...)` |
| `remove` → REMOVED | `setEntryStatus(entry, Status.DELETED)` |
| `flush` DELETE → remove | `EntityDeleteAction.execute` → `postDelete()` (GONE) + `removeEntity` |
| `find` | `DefaultLoadEventListener` → `persistenceContext.getEntity(key)` |
| `contains` | `SessionImpl.contains` |
| `getState` | `EntityState.getEntityState` + `AbstractEntityPersister.isTransient` |

## 8. Итог

После M10 ты должен уметь объяснить:

- почему Persistence Context — это реестр записей, а не набор кэшей;
- зачем две карты (`byKey` и `byEntity`) и почему вторая — `IdentityHashMap`;
- чем `EntityStatus` (хранится) отличается от `EntityState` (вычисляется);
- почему identity INSERT выполняется в `persist`, а не в `flush`;
- почему `contains(removed)` — `false`;
- почему `getState` для identity не ходит в БД;
- почему `merge` всегда возвращает managed-экземпляр (для transient — копию).

---

Жду код + ответы на 6 вопросов.
