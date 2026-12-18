# M09 — Entity Lifecycle: Transient / Managed / Detached / Removed

## 1. Проблема

Прогнал твой текущий код на живой БД. Пять вещей, которые он делает «успешно» и при этом неправильно.

### 1.1. Два объекта на одну строку

```java
User u1 = exec.selectById(User.class, 1L, mapper).orElseThrow();
User u2 = exec.selectById(User.class, 1L, mapper).orElseThrow();
```

```
u1 = User{id=1, name=Tutu, age=23}
u2 = User{id=1, name=Tutu, age=23}
u1 == u2 ? false
u1.equals(u2) ? false
```

Два разных Java-объекта описывают **одну и ту же строку**. Дальше:

```
u1.setName("CHANGED");
u1.name = CHANGED
u2.name = Tutu        <- устаревшее значение
```

Теперь у тебя в памяти два «пользователя №1» с разными именами. Какой из них правду говорит про БД — неизвестно.
Если ты передашь `u2` в `update`, ты затрёшь `CHANGED`. Если `u1` — затрёшь то, что было в `u2`.

### 1.2. `insert` одного объекта дважды → две строки

```java
User fresh = new User();
fresh.setName("double-persist");
exec.insert(fresh);   // id=11
exec.insert(fresh);   // id=12
```

```
первый insert -> id=11
второй insert -> id=12     <- вставилась НОВАЯ строка
строк с name='double-persist': 2
```

Объект уже имеет `id=11`, но `insert` его игнорирует (PK исключается из INSERT), БД генерирует новый ключ,
и объект перезаписывается на `12`. В БД — две строки, в объекте — один id. Первая строка стала сиротой.

### 1.3. `insert` объекта с существующим id → тихо новая строка

```java
User dup = new User();
dup.setId(1L);          // id=1 уже есть в БД
dup.setName("dup-id");
exec.insert(dup);       // "insert OK?!"
```

```
insert OK?!
```

В БД появилась строка `id=13, name='dup-id'`. То есть ты сказал «сохрани этого пользователя с id=1»,
а получил нового пользователя с id=13. Ни ошибки, ни предупреждения.

### 1.4. `update` detached-объекта затирает чужие изменения

```
прочитали: User{id=2, name=Nush, age=null}
другой процесс: age = 99
после update(detached): User{id=2, name=renamed, age=null}   <- age=99 потерян
```

Это то же lost update, что в M08, но теперь видно его корень: объект `detached` — снимок прошлого.
`update` пишет **все** поля из этого снимка, включая те, которые ты не менял.

### 1.5. `deleteById` несуществующего → исключение

```
FAIL: Запись не найдена с идентификатором: 99999
```

Тут ты как раз ближе к Hibernate, чем кажется (он тоже кидает `StaleStateException`). Но есть нюанс:
если объект **transient** (никогда не был в БД), Hibernate не кидает ничего — он молча игнорирует `remove`.

## 2. Теория

### 2.1. Состояние — это не свойство объекта

Главная мысль урока: **состояние сущности определяется парой (объект, контекст), а не самим объектом.**

Один и тот же Java-объект может быть:

- `managed` в сессии A,
- `detached` в сессии B,
- и вообще не иметь отношения к сессии C.

Поэтому «какое состояние у этого объекта?» — вопрос без ответа, пока не сказано «в каком контексте».

Отсюда сразу следствие: **без контекста состояний не существует**. Есть только «есть id / нет id» и «есть строка в БД / нет».
Именно поэтому твой текущий код не может отличить `detached` от `transient` — ему не с чем сравнивать.

### 2.2. Четыре состояния

| Состояние | id | Строка в БД | Контекст знает | Что означает |
|---|---|---|---|---|
| **Transient** (new) | обычно `null` | нет | нет | `new User()`. Ещё не сущность, просто объект. |
| **Managed** (persistent) | есть | есть | **да** | Контекст следит за ним: хранит snapshot, найдёт изменения при flush. |
| **Detached** | есть | есть | **нет** | Был managed, но контекст закрыт/объект выкинут. Снимок прошлого. |
| **Removed** | есть | пока есть | да (помечен) | Был managed, помечен на удаление. Строка исчезнет при flush. |

Обрати внимание: `Transient` и `Detached` **неразличимы по объекту**. У обоих может быть `id != null`
(transient с вручную заданным id — вполне легально). Разница только в том, знает ли контекст про этот id.

### 2.3. Переходы

```
                 new User()
                     │
                     │ persist()
                     ▼
   ┌──────────► Transient ──────────┐
   │                 │              │
   │                 │ persist()    │ (ничего не делать)
   │                 ▼              │
   │             Managed ───────────┘
   │              │  │  │
   │   remove()   │  │  │  close() / clear() / evict()
   │              │  │  └──────────────► Detached
   │              │  │                        │
   │              │  │      merge()           │
   │              │  └────────────────────────┘
   │              ▼
   │           Removed
   │              │
   │              │ flush() → DELETE
   │              ▼
   └────────── (строка удалена, объект снова Transient по смыслу)
```

Ключевые переходы, которые надо запомнить:

- `persist(transient)` → Managed (INSERT при flush).
- `persist(managed)` → ничего (no-op).
- `persist(detached)` → **ошибка** `PersistentObjectException`.
- `find(id)` → Managed (SELECT, если нет в контексте).
- `find(id)` повторно → **тот же объект** (SELECT не выполняется).
- `remove(managed)` → Removed (DELETE при flush).
- `remove(transient)` → **ничего** (молча).
- `remove(detached)` → в Hibernate: reassociate + Removed; в JPA: ошибка.
- `merge(detached)` → **новый** Managed-объект (SELECT + копирование значений), исходный остаётся Detached.
- `close()` → все Managed становятся Detached.

### 2.4. Почему `merge` возвращает другой объект

Это самая неинтуитивная часть, и на ней спотыкаются все.

`merge(detached)` не «прикрепляет» твой объект. Он:

1. по id загружает **managed-копию** из БД (SELECT, если её нет в контексте);
2. копирует значения полей из твоего detached-объекта в managed-копию;
3. возвращает managed-копию.

Твой объект при этом остаётся detached. Поэтому правильный код всегда такой:

```java
user = em.merge(user);   // переприсваивание обязательно
```

Если не переприсвоить — ты дальше работаешь с detached-объектом, а контекст следит за другой копией.

### 2.5. Почему `persist` на detached — ошибка, а `merge` — нет

`persist` означает «сделай этот объект новым». Если у объекта уже есть id и строка в БД существует —
это противоречие: «новый» объект не может иметь существующий id. Hibernate не пытается угадать, что ты имел в виду,
и кидает `PersistentObjectException`.

`merge` означает «приведи БД в соответствие с этим объектом». Тут id — не противоречие, а наоборот, единственная зацепка.
Поэтому `merge` разрешён и делает SELECT.

Разница в намерении: `persist` = «создай», `merge` = «синхронизируй».

### 2.6. Почему `remove(transient)` — молча

`remove` означает «удали строку». У transient-объекта строки нет — удалять нечего. Это не ошибка,
это пустая операция. Hibernate логирует `handling transient entity` и выходит.

Сравни с `deleteById(99999)` в твоём коде: там ты **знаешь** id и **утверждаешь**, что строка есть.
Если её нет — это `StaleStateException`. Разница: `remove(entity)` смотрит на объект (может быть transient),
`deleteById(id)` утверждает существование.

## 3. Внутреннее устройство

### 3.1. Как Hibernate определяет состояние

`org.hibernate.event.internal.EntityState`:

```java
public static EntityState getEntityState(
        Object entity, String entityName, EntityEntry entry,
        SessionImplementor source, Boolean assumedUnsaved) {

    if ( entry != null ) {                       // объект есть в Persistence Context
        if ( entry.getStatus() != Status.DELETED ) {
            return PERSISTENT;
        }
        return DELETED;
    }
    // объекта в контексте нет — transient или detached
    if ( ForeignKeys.isTransient( entityName, entity, assumedUnsaved, source ) ) {
        return TRANSIENT;
    }
    return DETACHED;
}
```

Вся логика — в двух ветках: «есть ли `EntityEntry`» и «transient ли он».

`EntityEntry` — это запись в Persistence Context:

```java
public interface EntityEntry {
    Status getStatus();          // MANAGED, READ_ONLY, DELETED, GONE, LOADING, SAVING
    Object getId();
    Object[] getLoadedState();   // snapshot — пригодится в этапе 8 (Dirty Checking)
    EntityPersister getPersister();
    ...
}
```

`Status` — внутренний enum, приложению не виден:

```java
public enum Status { MANAGED, READ_ONLY, DELETED, GONE, LOADING, SAVING }
```

### 3.2. Как Hibernate отличает transient от detached

`org.hibernate.engine.internal.ForeignKeys.isTransient(...)` — цепочка из пяти проверок:

```java
// 1. interceptor может решить сам
Boolean isUnsaved = session.getInterceptor().isTransient( entity );
if ( isUnsaved != null ) return isUnsaved;

// 2. persister решает по id / version / second-level cache
isUnsaved = persister.isTransient( entity, session );
if ( isUnsaved != null ) return isUnsaved;

// 3. если вызывающий что-то предполагает — верим ему
if ( assumed != null ) return assumed;

// 4. последний шанс: сходить в БД за snapshot
final Object[] snapshot = session.getPersistenceContextInternal()
        .getDatabaseSnapshot( persister.getIdentifier( entity, session ), persister );
return snapshot == null;      // нет строки -> transient
```

`AbstractEntityPersister.isTransient`:

```java
public Boolean isTransient(Object entity, SharedSessionContractImplementor session) {
    final Object id = canExtractIdOutOfEntity() ? getIdentifier(entity, session) : null;
    // we *always* assume an instance with a null identifier is unsaved!
    if ( id == null ) {
        return true;
    }
    // version unsaved-value (для assigned id)
    // id unsaved-value
    // second-level cache
    ...
}
```

Вот откуда берётся знаменитое «Hibernate делает SELECT перед save()»: если id не `null`, но в контексте объекта нет,
Hibernate не знает, transient он или detached, и **идёт в БД проверять**. Это пункт 4 в `isTransient`.

Именно поэтому `save()` на объекте с вручную заданным id может быть медленным — и именно поэтому
для assigned id рекомендуют явно указывать стратегию (`@GeneratedValue` vs assigned).

### 3.3. Ключ Identity Map

`org.hibernate.engine.spi.EntityKey` — это `(id, persister)`:

```java
public EntityKey(Object id, EntityPersister persister) {
    if ( id == null ) {
        throw new AssertionFailure( "null identifier (" + persister.getEntityName() + ")" );
    }
    this.identifier = id;
    this.persister = persister;
    this.hashCode = generateHashCode();
}
```

`persister` в ключе — не случайно: `User#1` и `Order#1` — разные сущности с одинаковым id.
Без persister'а в ключе они бы схлопнулись в одну запись.

`PersistenceContext` — это по сути:

```
Map<EntityKey, Object>          entitiesByKey      // Identity Map
Map<Object, EntityEntry>        entriesByEntity    // обратный индекс
Map<EntityKey, Object[]>        snapshots          // для dirty checking (этап 8)
```

Твой `MetadataRegistry` — это кэш **метаданных** (по `Class`). Identity Map — кэш **экземпляров** (по `EntityKey`).
Разные вещи, разные ключи, разные времена жизни: метаданные живут всё время работы приложения,
Identity Map — только пока открыт контекст.

### 3.4. Что делает каждый метод

**`persist`** — `DefaultPersistEventListener.onPersist`:

```java
switch ( entityState ) {
    case DETACHED: {
        throw new PersistentObjectException(
                "detached entity passed to persist: " + ... );
    }
    case PERSISTENT: {
        entityIsPersistent( event, createCache );   // no-op
        break;
    }
    case TRANSIENT: {
        entityIsTransient( event, createCache );    // INSERT при flush
        break;
    }
    case DELETED: {
        // отменить запланированное удаление
        entityEntry.setStatus( Status.MANAGED );
        event.getSession().getActionQueue().unScheduleDeletion( entityEntry, event.getObject() );
        break;
    }
}
```

**`remove`** — `DefaultDeleteEventListener.onDelete`:

```java
if ( entityEntry == null ) {
    if ( ForeignKeys.isTransient( persister.getEntityName(), entity, null, source ) ) {
        deleteTransientEntity( source, entity, ... );   // только каскады, никакого SQL
        return;                                          // EARLY EXIT
    }
    // detached: reassociate + удалить
    id = persister.getIdentifier( entity, source );
    if ( id == null ) {
        throw new TransientObjectException(
                "the detached instance passed to delete() had a null identifier" );
    }
    entityEntry = persistenceContext.addEntity( entity, Status.MANAGED, ... );
}
// managed: помечаем DELETED, DELETE уйдёт при flush
persistenceContext.setEntryStatus( entityEntry, Status.DELETED );
```

**`merge`** — `DefaultMergeEventListener`:

```java
case TRANSIENT:  entityIsTransient( event, copyCache );   // копия + INSERT
case DETACHED:   entityIsDetached( event, copyCache );    // SELECT + копирование значений
case PERSISTENT: entityIsPersistent( event, copyCache );  // копирование в себя
```

`entityIsDetached`:

```java
Object id = persister.getIdentifier( entity, source );
Object clonedIdentifier = persister.getIdentifierType().deepCopy( id, source.getFactory() );

// загружаем managed-копию (SELECT, если её нет в контексте)
final Object result = source.get( entityName, clonedIdentifier );

if ( result == null ) {
    entityIsTransient( event, copyCache );     // строки нет -> INSERT
}
else {
    copyCache.put( entity, result, true );
    final Object target = unproxyManagedForDetachedMerging( entity, result, persister, source );
    if ( target == entity ) {
        throw new AssertionFailure( "entity was not detached" );
    }
    copyValues( persister, entity, target, source, copyCache );   // копируем значения
    event.setResult( target );                                    // возвращаем managed-копию
}
```

Вот и ответ, почему `merge` возвращает другой объект: он возвращает `target` — managed-копию из контекста.

### 3.5. Почему операции откладываются до flush

`persist` не выполняет INSERT. Он создаёт `EntityInsertAction` и кладёт в `ActionQueue`:

```java
// ActionQueue
private ExecutableList<AbstractEntityInsertAction> insertions;
private ExecutableList<EntityUpdateAction> updates;
private ExecutableList<EntityDeleteAction> deletions;
private ExecutableList<OrphanRemovalAction> orphanRemovals;
```

Порядок выполнения задаётся `EXECUTABLE_LISTS_MAP` — `LinkedHashMap`, в который списки кладутся в определённом порядке:

```java
EXECUTABLE_LISTS_MAP.put( OrphanRemovalAction.class, ... );        // 1
EXECUTABLE_LISTS_MAP.put( AbstractEntityInsertAction.class, ... ); // 2
EXECUTABLE_LISTS_MAP.put( EntityUpdateAction.class, ... );         // 3
EXECUTABLE_LISTS_MAP.put( QueuedOperationCollectionAction.class, ... );
EXECUTABLE_LISTS_MAP.put( CollectionRemoveAction.class, ... );
EXECUTABLE_LISTS_MAP.put( CollectionUpdateAction.class, ... );
EXECUTABLE_LISTS_MAP.put( CollectionRecreateAction.class, ... );
EXECUTABLE_LISTS_MAP.put( EntityDeleteAction.class, ... );         // 8
```

То есть при flush сначала идут INSERT, потом UPDATE, потом DELETE. Это не случайность — это **порядок, при котором
не нарушаются ограничения БД**. Проверил на PostgreSQL:

```
=== INSERT 'A' ДО DELETE 'A' (в одной транзакции) ===
  FAIL: duplicate key value violates unique constraint "uq_demo_name_key"

=== DELETE 'A' ДО INSERT 'A' ===
  delete OK
  insert OK
  commit OK
```

Если у тебя `unique(name)` и ты в одной транзакции удаляешь `A` и вставляешь нового `A`, то порядок
«сначала INSERT» падает, а «сначала DELETE» — работает. Hibernate ставит DELETE **после** INSERT,
то есть в этом сценарии он бы упал. И это известная проблема: её решают через `flush()` вручную между операциями.

Аналогично с FK:

```
=== FK: insert child до insert parent ===
  FAIL: insert or update on table "fk_child" violates foreign key constraint

=== FK: parent insert до child insert ===
  parent insert OK
  child insert OK
  commit OK
```

Вот почему в `ActionQueue` есть `InsertActionSorter` — он переупорядочивает INSERT так, чтобы родители шли раньше детей.
Это тема этапа 10 (Relations), но знать, что порядок действий — не «как вызвали», а «как безопасно», надо уже сейчас.

## 4. Практика

Задача: сделать состояния **наблюдаемыми**. Без контекста их не существует, поэтому вводим минимальный `EntityManager`.

### Шаг A. `EntityKey`

```java
public record EntityKey(Class<?> entityType, Object id) {}
```

Требования:
- `id` не `null` (иначе `IllegalArgumentException` — как `AssertionFailure` в Hibernate);
- `record` даёт `equals`/`hashCode` — именно это нужно для `Map`.

### Шаг B. `PersistenceContext`

```java
public class PersistenceContext {
    private final Map<EntityKey, Object> managed = new HashMap<>();
    private final Map<Object, EntityKey> keys = new HashMap<>();   // обратный индекс
    private final Set<Object> removed = Collections.newSetFromMap(new IdentityHashMap<>());

    public boolean contains(Object entity);
    public Object get(EntityKey key);
    public void put(EntityKey key, Object entity);
    public void remove(EntityKey key);
    public void markRemoved(Object entity);
    public boolean isRemoved(Object entity);
    public Collection<Object> getManagedEntities();
    public void clear();
}
```

Требования:
- `managed` — обычный `HashMap` (ключ — `record`, `equals` работает);
- `keys` и `removed` — **`IdentityHashMap`**, потому что сущности не переопределяют `equals`/`hashCode`
  (проверил: `u1.equals(u2) == false` для двух объектов одной строки). Если положить их в `HashMap`,
  два разных объекта с одинаковыми полями схлопнутся. Это не гипотетика — это ровно то, что случится.
- `removed` — `Set` на `IdentityHashMap`, а не `HashSet`.

### Шаг C. `EntityManager`

```java
public class EntityManager implements AutoCloseable {

    public <T> T persist(T entity);              // transient -> managed, INSERT при flush
    public <T> T find(Class<T> type, Object id); // managed из контекста или SELECT
    public void remove(Object entity);           // managed -> removed
    public <T> T merge(T entity);                // detached -> managed-копия
    public boolean contains(Object entity);
    public EntityState getState(Object entity);  // TRANSIENT / MANAGED / DETACHED / REMOVED
    public void flush();
    public void clear();
    public void close();
}
```

`enum EntityState { TRANSIENT, MANAGED, DETACHED, REMOVED }`.

Правила (ровно как в Hibernate):

1. **`persist`**:
   - `getState(entity) == DETACHED` → `IllegalStateException("detached entity passed to persist: ...")`;
   - `MANAGED` → вернуть как есть (no-op);
   - `REMOVED` → снять пометку, вернуть как есть;
   - `TRANSIENT` → положить в контекст, вернуть.
2. **`find`**:
   - `EntityKey(type, id)` уже в контексте → вернуть **тот же** объект, без SQL;
   - иначе `selectById` → если найден, положить в контекст и вернуть; если нет — `null`.
3. **`remove`**:
   - `TRANSIENT` → **молча ничего** (не ошибка!);
   - `MANAGED` → пометить removed;
   - `DETACHED` → `IllegalStateException` (в JPA так; в Hibernate — reassociate, но нам проще fail fast).
4. **`merge`**:
   - `TRANSIENT` → `persist` и вернуть;
   - `MANAGED` → вернуть как есть;
   - `DETACHED` → `find(type, id)`; если `null` → `persist`; иначе скопировать значения полей
     из аргумента в найденный managed-объект и **вернуть найденный** (не аргумент!);
   - `REMOVED` → `IllegalStateException`.
5. **`getState`**:
   - `removed.contains(entity)` → `REMOVED`;
   - `keys.containsKey(entity)` → `MANAGED`;
   - id != null **и** `find(type, id) != null` → `DETACHED` (строка есть, но объект не в контексте);
   - иначе → `TRANSIENT`.
6. **`flush`**:
   - для всех `managed` с `id == null` → `insert`;
   - для всех `managed` с `id != null` → `update` (пока без dirty checking — пишем всё, как сейчас);
   - для всех `removed` → `deleteById`;
   - очистить `removed`.
7. **`clear`** — очистить контекст (все managed → detached).
8. **`close`** — `clear()`.

Подсказки (по одной):
- <details>`getState` для `DETACHED` требует проверки в БД — это тот самый SELECT, который Hibernate делает в `ForeignKeys.isTransient`. Не оптимизируй его, пока не поймёшь, зачем он.</details>
- <details>Копирование значений в `merge` — по `EntityMetadata.getFields()`, через `Field.get`/`Field.set`. Не копируй PK: он и так совпадает (иначе это другой объект).</details>
- <details>`flush` должен идти в порядке INSERT → UPDATE → DELETE, как `EXECUTABLE_LISTS_MAP`. Иначе на `unique`/FK получишь ошибку.</details>
- <details>Для `insert` в `flush` используй существующий `JdbcExecutor.insert`, для `update` — `update`, для `delete` — `deleteById`.</details>

### Шаг D. Проверка на реальных данных

1. `find(User, 1)` дважды → **один и тот же** объект (`==`), второй раз без SQL;
2. `persist(new User())` → `getState` = `MANAGED`, `flush` → строка в БД, id заполнен;
3. `persist` того же объекта повторно → no-op, в БД одна строка;
4. `persist` объекта с существующим id → `IllegalStateException` (а не тихая новая строка, как сейчас);
5. `find` → `clear()` → `getState` = `DETACHED`;
6. `merge(detached)` → вернулся **другой** объект, `getState(результат)` = `MANAGED`, `getState(аргумент)` = `DETACHED`;
7. `remove(transient)` → молча ничего, `getState` = `TRANSIENT`;
8. `remove(managed)` → `getState` = `REMOVED`, `flush` → строки нет, повторный `find` → `null`;
9. `flush` с двумя новыми объектами → оба в БД, id у обоих заполнены.

## 5. Code Review

Присылай: `EntityKey`, `PersistenceContext`, `EntityManager`, `EntityState`, вывод `Main` по всем 9 пунктам шага D.
Разберу архитектуру и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Почему «какое состояние у этого объекта?» — вопрос без ответа? Что нужно добавить, чтобы он стал осмысленным?
2. `Transient` и `Detached` могут выглядеть одинаково (id есть, объект не в контексте). Как Hibernate их различает
   и какую цену за это платит?
3. Почему `persist(detached)` — ошибка, а `merge(detached)` — нет? В чём разница в намерении?
4. Почему `merge` возвращает **другой** объект? Что произойдёт, если не переприсвоить результат?
5. Почему `remove(transient)` — молча, а `deleteById(несуществующий)` — исключение? Что в каждом случае
   утверждает вызывающий код?
6. Почему `PersistenceContext` использует `IdentityHashMap` для сущностей, а `HashMap` для `EntityKey`?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `EntityState` (enum) | `org.hibernate.event.internal.EntityState` (PERSISTENT/TRANSIENT/DETACHED/DELETED) |
| `EntityKey(Class, id)` | `org.hibernate.engine.spi.EntityKey` (`id` + `EntityPersister`) |
| `PersistenceContext.managed` | `PersistenceContext.entitiesByKey` (Identity Map) |
| `PersistenceContext.keys` | `PersistenceContext.entriesByEntity` |
| `PersistenceContext.removed` | `EntityEntry.status == Status.DELETED` |
| `getState` | `EntityState.getEntityState(...)` + `ForeignKeys.isTransient(...)` |
| `persist` | `DefaultPersistEventListener.onPersist` |
| `find` | `DefaultLoadEventListener` + `PersistenceContext.getEntity(key)` |
| `remove` | `DefaultDeleteEventListener.onDelete` |
| `merge` | `DefaultMergeEventListener.onMerge` → `entityIsDetached` |
| `flush` | `ActionQueue.executeActions()` |
| порядок INSERT → UPDATE → DELETE | `ActionQueue.EXECUTABLE_LISTS_MAP` (`LinkedHashMap`) |
| `clear` / `close` | `SessionImpl.clear()` / `close()` |

Важное различие: у Hibernate `Status` (внутренний, у `EntityEntry`) и `EntityState` (вычисляемый) — **разные вещи**.
`Status` — это «что контекст думает об объекте прямо сейчас» (`MANAGED`, `DELETED`, `GONE`, `LOADING`, `SAVING`).
`EntityState` — это «как классифицировать объект в момент вызова операции» (`PERSISTENT`, `TRANSIENT`, `DETACHED`, `DELETED`).
У тебя будет один enum — это нормально для мини-ORM, но знать про разделение надо: `GONE` и `LOADING`
существуют только потому, что контекст может быть в промежуточном состоянии.

## 8. Итог

После M09 ты должен уметь объяснить:

- почему состояние сущности — свойство пары (объект, контекст), а не объекта;
- чем `Transient` отличается от `Detached` и как Hibernate это различает (и почему иногда делает SELECT);
- почему `persist(detached)` — ошибка, а `merge(detached)` — нет;
- почему `merge` возвращает другой объект и почему результат надо переприсваивать;
- почему `remove(transient)` молчит, а `deleteById` несуществующего падает;
- почему `IdentityHashMap` для сущностей и `HashMap` для `EntityKey`;
- почему flush идёт в порядке INSERT → UPDATE → DELETE и что ломается при другом порядке.

---

Жду код + ответы на 6 вопросов.
