# M11 — Dirty Checking: Snapshot, сравнение, динамический UPDATE

## 1. Проблема

В M10 ты уже сделал `EntitySnapshot` и `getIfIsDirty` — flush не делает UPDATE для чистых сущностей.
Проверил на твоём коде: это работает. Но осталось три вещи, которые ломаются на реальных данных.

### 1.1. UPDATE пишет ВСЕ поля, даже если изменилось одно

```
прочитали: User{id=2, name=Nush, age=null}
u.setName("m10-renamed")
другой процесс: update users set age = 99 where id = 2
flush()
итог: name=m10-renamed age=0   <- age=99 потерян
```

`getIfIsDirty` отвечает только «да/нет». `flush` вызывает `executor.update(connection, entity)`, а тот
генерирует `update users set name=?, age=? where id=?` — все колонки. То есть lost update из M08
никуда не делся: он просто не срабатывает, пока ты ничего не меняешь.

### 1.2. Нет списка изменённых полей

`getIfIsDirty` возвращает `boolean`. Чтобы сделать динамический UPDATE, нужен **список** изменённых полей:
`[name]`, а не `true`. Из булева ответа его не восстановить — придётся сравнивать ещё раз.

### 1.3. Snapshot — поверхностная копия

```java
values.put(field.getFieldName(), value);   // ссылка на тот же объект
```

Для `String`, `Integer`, `Long`, `LocalDate`, `BigDecimal` (immutable) это нормально.
Но для `Date`, массивов, коллекций, изменяемых value-объектов — нет: если кто-то сделает
`user.getTags().add("x")` или `date.setTime(...)`, изменится и snapshot, и dirty check скажет «чисто».
Hibernate для этого делает `TypeHelper.deepCopy` при создании snapshot.

### 1.4. Snapshot обновляется не всегда

В M10 `flush` обновляет snapshot только у `updated`. Если сущность изменилась, но `flush` не вызван,
snapshot остаётся старым — это правильно. Но если `flush` упал на середине (например, на DELETE),
snapshot у уже обновлённых сущностей будет новым, а в БД — откат. Это тема M12 (Transactions/Flush),
но помнить надо уже сейчас: **snapshot должен обновляться только после успешного commit/выполнения SQL**.

## 2. Теория

### 2.1. Почему Hibernate не делает UPDATE сразу после setter

Setter — обычный метод Java-класса. Hibernate не перехватывает его (без bytecode enhancement).
Он не знает, что ты вызвал `setName`. Единственный момент, когда он может узнать — когда сам
прочитает поля через reflection. Это и есть **dirty checking**: сравнение текущих значений с snapshot.

Почему не сразу:
- **батчинг**: 100 изменений → один flush → 100 UPDATE в одном batch, а не 100 round-trip;
- **порядок**: UPDATE должен идти после INSERT родителей и до DELETE (M09, `ActionQueue`);
- **откат**: если транзакция откатилась, UPDATE не должен был уйти в БД;
- **лишние UPDATE**: `setName("A"); setName("B");` — промежуточное значение не нужно писать в БД;
- **транзакционность**: flush привязан к границе транзакции, а не к каждому setter.

### 2.2. Snapshot

Snapshot — это копия **загруженного из БД** состояния сущности. Не «состояние на момент последнего flush»,
а «состояние, которое соответствует строке в БД». Хранится в `EntityEntry.getLoadedState()` (у тебя — в `ManagedEntity.snapshot`).

```
SELECT → hydrate → entity + snapshot (одни и те же значения)
setter → entity изменился, snapshot — нет
flush  → сравнить entity с snapshot → список изменённых полей → UPDATE только их
       → после успешного UPDATE: snapshot = текущее состояние entity
```

### 2.3. Сравнение: `equals` или `compareTo`?

Не всё сравнивается через `Objects.equals`:

| Тип | Как сравнивает Hibernate | Почему |
|---|---|---|
| `String`, `Integer`, `Long`, `LocalDate` | `equals` | immutable, `equals` корректен |
| `BigDecimal` | `compareTo == 0` | `new BigDecimal("1.0").equals(new BigDecimal("1.00")) == false`, а в БД это одно число |
| `byte[]` | `Arrays.equals` | `equals` у массива — сравнение ссылок |
| `Date` / `Timestamp` | `equals` (но snapshot — deep copy) | mutable |
| коллекции | отдельный механизм (`CollectionEntry`) | не входят в snapshot сущности |

Проверил на Hibernate 6.1.6:

```java
// BigDecimalJavaType
public boolean areEqual(BigDecimal one, BigDecimal another) {
    return one == another || ( one != null && another != null && one.compareTo( another ) == 0 );
}
```

Твой `EntitySnapshot` использует `Objects.equals` — для `BigDecimal` это даст ложный dirty
(`1.0` vs `1.00`), а для `byte[]` — ложный dirty всегда (разные ссылки). Это не блокер сейчас,
но в задании надо будет сделать сравнение через `BasicType`/`TypeDescriptor`, а не `Objects.equals`.

### 2.4. Динамический UPDATE

Два режима:

- **static update** (по умолчанию): один SQL на сущность, все updatable-колонки.
  `update users set name=?, age=? where id=?`. Кэшируется один раз, prepared statement переиспользуется.
- **dynamic update** (`@DynamicUpdate`): SQL собирается из **изменённых** колонок.
  `update users set name=? where id=?`. SQL зависит от набора изменённых полей → кэш по набору.

Почему dynamic update не дефолт:
- число вариантов SQL = 2^n (n — число updatable-полей); кэш prepared statements раздувается;
- PostgreSQL не сможет переиспользовать server-side prepared statement для разных наборов колонок;
- static UPDATE с теми же значениями всё равно создаёт новую версию строки (M08: `xmin` меняется),
  но это дешевле, чем взрыв кэша SQL.

Компромисс: static UPDATE, но **только если dirty check нашёл изменения** (это уже сделано в M10).
Dynamic update — когда важна минимизация трафика/конфликтов (широкие таблицы, много колонок).

### 2.5. Что считается изменением

- Поле изменилось → dirty.
- Поле не изменилось → не dirty.
- Поле `null → null` → не dirty.
- Поле `null → ""` → dirty.
- PK не участвует в dirty check (его менять нельзя; Hibernate бросает `IdentifierGenerationException`/`HibernateException` при попытке).
- Поля, помеченные `@Column(updatable = false)` / `insertable = false`, не участвуют в UPDATE.
- `@Version` — отдельная история (оптимистичная блокировка, M12+).

### 2.6. Snapshot после flush

После успешного UPDATE snapshot **заменяется** текущим состоянием. Иначе следующий flush снова
увидит те же изменения и сделает UPDATE повторно.

```
flush #1: name A→B, snapshot=A → UPDATE, snapshot=B
flush #2: name=B, snapshot=B → не dirty → нет UPDATE
```

## 3. Внутреннее устройство

### 3.1. Где живёт snapshot

```java
// EntityEntry
Object[] getLoadedState();     // массив значений свойств в порядке persister'а
void postUpdate(Object entity, Object[] updatedState, Object nextVersion);
```

```java
// AbstractEntityEntry
public void postUpdate(Object entity, Object[] updatedState, Object nextVersion) {
    this.loadedState = updatedState;
    ...
}
```

В `StatefulPersistenceContext` есть ещё `entitySnapshotsByKey` — это **database snapshot** для
`select-before-update` и для сущностей без загруженного состояния (например, после `update()` detached-объекта).
Обычный dirty check использует `entry.getLoadedState()`.

### 3.2. `DefaultFlushEntityEventListener.onFlushEntity`

```java
public void onFlushEntity(FlushEntityEvent event) {
    final EntityEntry entry = event.getEntityEntry();
    final boolean mightBeDirty = entry.requiresDirtyCheck( entity );
    final Object[] values = getValues( entity, entry, mightBeDirty, session );

    if ( isUpdateNecessary( event, mightBeDirty ) ) {
        substitute = scheduleUpdate( event ) || substitute;
    }
    ...
}
```

`isUpdateNecessary` → `dirtyCheck(event)`:

```java
protected void dirtyCheck(final FlushEntityEvent event) {
    final Object[] values = event.getPropertyValues();
    final Object[] loadedState = entry.getLoadedState();

    int[] dirtyProperties = session.getInterceptor().findDirty(...);
    if ( dirtyProperties == null ) {
        // bytecode enhancement / custom strategy
        ...
    }
    if ( dirtyProperties == null ) {
        dirtyCheckPossible = loadedState != null;
        if ( dirtyCheckPossible ) {
            dirtyProperties = persister.findDirty( values, loadedState, entity, session );
        }
        ...
    }
    event.setDirtyProperties( dirtyProperties );
}
```

`persister.findDirty` → `DirtyHelper.findDirty`:

```java
public static int[] findDirty(NonIdentifierAttribute[] properties,
        Object[] currentState, Object[] previousState,
        boolean[][] includeColumns, SharedSessionContractImplementor session) {
    int[] results = null;
    int count = 0;
    for ( int i = 0; i < properties.length; i++ ) {
        if ( isDirty( properties, currentState, previousState, includeColumns, session, i ) ) {
            if ( results == null ) results = new int[properties.length];
            results[count++] = i;
        }
    }
    return count == 0 ? null : ArrayHelper.trim( results, count );
}
```

`getIfIsDirty` для свойства:

```java
return properties[i].isDirtyCheckable()
    && properties[i].getType().isDirty( previousState[i], currentState[i], includeColumns[i], session );
```

`Type.isDirty` → `AbstractStandardBasicType.isDirty` → `!isSame(old, current)` → `!isEqual(old, current)`
→ `javaType.areEqual(...)` (для `BigDecimal` — `compareTo`).

### 3.3. `scheduleUpdate` → `EntityUpdateAction`

```java
// DefaultFlushEntityEventListener.scheduleUpdate
session.getActionQueue().addAction(
    new EntityUpdateAction(
        entry.getId(),
        values,
        dirtyProperties,          // int[] индексов изменённых свойств
        event.hasDirtyCollection(),
        entry.getLoadedState(),   // previousState
        entry.getVersion(),
        nextVersion,
        entity,
        entry.getRowId(),
        persister,
        session
    )
);
```

`EntityUpdateAction.execute`:

```java
persister.update( id, state, dirtyFields, hasDirtyCollection,
        previousState, previousVersion, instance, rowId, session );

final EntityEntry entry = persistenceContext.getEntry( instance );
if ( entry.getStatus() == Status.MANAGED || persister.isVersionPropertyGenerated() ) {
    TypeHelper.deepCopy( state, persister.getPropertyTypes(),
            persister.getPropertyCheckability(), state, session );
    entry.postUpdate( instance, state, nextVersion );   // snapshot = state
}
```

### 3.4. `AbstractEntityPersister.update`: static vs dynamic

```java
if ( dirtyFields != null && entityMetamodel.isDynamicUpdate() ) {
    propsToUpdate = getPropertiesToUpdate( dirtyFields, hasDirtyCollection );
    updateStrings = new String[span];
    for ( int j = 0; j < span; j++ ) {
        updateStrings[j] = tableUpdateNeeded[j] ?
                generateUpdateString( propsToUpdate, j, oldFields, ... ) : null;
    }
}
else {
    // dynamic-update="false" или нет snapshot — статический SQL
    updateStrings = getUpdateStrings( rowId != null, hasUninitializedLazyProperties( object ) );
    propsToUpdate = getPropertyUpdateability( object );
}
```

`getPropertiesToUpdate`:

```java
public final boolean[] getPropertiesToUpdate(final int[] dirtyProperties, final boolean hasDirtyCollection) {
    final boolean[] propsToUpdate = new boolean[entityMetamodel.getPropertySpan()];
    final boolean[] updateability = getPropertyUpdateability();
    for ( int property : dirtyProperties ) {
        if ( updateability[property] ) {
            propsToUpdate[property] = true;
        }
    }
    ...
    return propsToUpdate;
}
```

`generateUpdateString(propsToUpdate, ...)` → `new Update(dialect)` → `update.addColumns(...)` только для
`includeProperty[index] == true` → `toStatementString()`.

### 3.5. Кэш SQL

- static: `sqlUpdateStrings` — один массив строк на persister, строится в `doLateInit()`.
- dynamic: SQL строится на каждый UPDATE (или кэшируется по набору колонок — в Hibernate 6
  `generateUpdateString` вызывается в `update()`, без отдельного кэша; кэш prepared statements делает JDBC-драйвер).

## 4. Практика

Задача: сделать dirty checking **по полям** и динамический UPDATE.

### Шаг A. `EntitySnapshot` → список изменённых полей

```java
public class EntitySnapshot {
    private final Map<String, Object> values = new HashMap<>();

    public EntitySnapshot(Object entity, EntityMetadata<?> metadata);

    public List<FieldMetadata> getDirtyFields(Object entity, EntityMetadata<?> metadata);
    public boolean isDirty(Object entity, EntityMetadata<?> metadata);   // можно оставить как !getDirtyFields().isEmpty()
}
```

Требования:
- `getDirtyFields` возвращает поля **в порядке `metadata.getFields()`** (порядок колонок в SQL должен быть детерминирован);
- PK пропускается;
- сравнение — через `BasicType`/`TypeDescriptor` (см. подсказку), а не `Objects.equals`;
- `getIfIsDirty` — `!getDirtyFields(...).isEmpty()`.

Подсказка:
- <details>В `BasicType` уже есть `getJavaType()` → `TypeDescriptor`. Добавь в `TypeDescriptor` метод `boolean areEqual(T a, T b)` (по умолчанию `Objects.equals`), переопредели в `BigDecimalTypeDescriptor` (`compareTo == 0`) и в дескрипторах массивов, если они есть. `EntitySnapshot` получает `BasicTypeRegistry` и сравнивает через `basicType.getJavaType().areEqual(old, current)`.</details>
- <details>Если не хочешь трогать `TypeDescriptor` — сделай `Map<Class<?>, BiPredicate<Object,Object>>` в `EntitySnapshot` с `BigDecimal` → `compareTo == 0`. Но через `TypeDescriptor` правильнее: сравнение — часть типа.</details>

### Шаг B. Динамический UPDATE в `SqlGenerator`

```java
public <T> String generateUpdate(EntityMetadata<T> metadata, List<FieldMetadata> fields);
```

Требования:
- SQL содержит только переданные поля: `update users set name = ? where id = ?`;
- порядок колонок — порядок `fields`;
- кэш: `Map<EntityMetadata<?>, Map<List<String>, String>>` (ключ — список имён колонок) или
  `Map<EntityMetadata<?>, Map<Set<String>, String>>`; пустой список → `IllegalStateException`;
- старый `generateUpdate(metadata)` можно оставить (static update) или удалить — реши сам.

### Шаг C. `JdbcExecutor.update` с полями

```java
public <T> void update(Connection connection, T entity, List<FieldMetadata> fields) throws SQLException;
```

Требования:
- биндит только `fields` (в их порядке), затем PK;
- `affectedRows != 1` → `SQLException` (как сейчас);
- старый `update(connection, entity)` можно оставить как `update(connection, entity, metadata.getFields() без PK)`.

### Шаг D. `EntityManager.flush`

```java
for (ManagedEntity managed : context.getManagedEntities()) {
    if (managed.getStatus() == EntityStatus.REMOVED) {
        deleted.add(managed);
    } else if (managed.getStatus() == EntityStatus.MANAGED && managed.getSnapshot() != null) {
        List<FieldMetadata> dirty = managed.getSnapshot()
                .getDirtyFields(managed.getEntity(), metadataRegistry.get(managed.getEntity().getClass()));
        if (!dirty.isEmpty()) {
            updated.add(new UpdateEntry(managed, dirty));
        }
    }
}
```

Требования:
- в транзакции: для каждого `UpdateEntry` → `executor.update(connection, entity, dirtyFields)`;
- после успешного выполнения: `managed.setSnapshot(new EntitySnapshot(entity, metadata))`;
- `deleted` — как в M10.

### Шаг E. Проверка на реальных данных

1. `find(User, 2)` → `u.setName("m11-renamed")` → другой процесс `update users set age = 99 where id = 2` → `flush()` →
   в БД `name=m11-renamed, age=99` (age НЕ потерян).
2. `find(User, 2)` → `u.setName("m11-x")` → `flush()` → в БД `name=m11-x`, `age` не изменился (проверь по логу SQL: только `name`).
3. `find(User, 2)` → ничего не менять → `flush()` → ни одного UPDATE.
4. `find(User, 2)` → `u.setName(u.getName())` → `flush()` → ни одного UPDATE.
5. `find(User, 2)` → `u.setAge(null)` → `flush()` → UPDATE только `age`.
6. Два поля: `u.setName("m11-both"); u.setAge(55);` → `flush()` → UPDATE `name, age` (в порядке метаданных).
7. `flush()` дважды подряд без изменений → второй flush не делает UPDATE.
8. `flush()` после изменения → snapshot обновлён: повторный `flush()` без изменений → нет UPDATE.
9. `BigDecimal` (если есть сущность с `BigDecimal` — `Event.amount`): `amount = new BigDecimal("10.0")` при snapshot `10.00` → не dirty.
10. `persist(new)` → `flush()` → INSERT, snapshot создан; изменить поле → `flush()` → UPDATE только этого поля.

## 5. Code Review

Присылай: `EntitySnapshot`, `SqlGenerator.generateUpdate(metadata, fields)`, `JdbcExecutor.update(connection, entity, fields)`,
`EntityManager.flush`, вывод `Main` по всем 10 пунктам шага E. Разберу и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Почему Hibernate не делает UPDATE сразу после setter? Назови минимум три причины.
2. Чем snapshot отличается от текущего состояния сущности и когда он обновляется?
3. Почему `BigDecimal` сравнивается через `compareTo`, а не `equals`? Что будет, если использовать `equals`?
4. Почему dynamic update не является режимом по умолчанию? Что теряется?
5. Почему snapshot должен быть deep copy для `Date`/массивов/коллекций?
6. Что произойдёт, если после `flush()` не обновить snapshot?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `EntitySnapshot` | `EntityEntry.getLoadedState()` (`Object[]`) |
| `getDirtyFields` | `DefaultFlushEntityEventListener.dirtyCheck` → `persister.findDirty` → `DirtyHelper.findDirty` |
| `TypeDescriptor.areEqual` | `JavaType.areEqual` (`BigDecimalJavaType.areEqual` → `compareTo`) |
| `generateUpdate(metadata, fields)` | `AbstractEntityPersister.generateUpdateString(propsToUpdate, ...)` + `Update` |
| static update | `getUpdateStrings(...)` / `sqlUpdateStrings` |
| dynamic update | `entityMetamodel.isDynamicUpdate()` → `getPropertiesToUpdate(dirtyFields, ...)` |
| `flush` UPDATE | `EntityUpdateAction.execute` → `persister.update(...)` |
| обновление snapshot после flush | `EntityUpdateAction.execute` → `entry.postUpdate(instance, state, nextVersion)` |
| `getIfIsDirty` | `EntityEntry.requiresDirtyCheck` + `DirtyHelper.findDirty` |

## 8. Итог

После M11 ты должен уметь объяснить:

- почему Hibernate не делает UPDATE сразу после setter (батчинг, порядок, откат, лишние UPDATE);
- что такое snapshot, где он живёт и когда обновляется;
- почему сравнение — часть типа (`BigDecimal.compareTo`, массивы), а не `Objects.equals`;
- чем static update отличается от dynamic update и почему dynamic не дефолт;
- почему snapshot должен быть deep copy для изменяемых типов;
- что произойдёт, если не обновить snapshot после flush.

---

Жду код + ответы на 6 вопросов.
