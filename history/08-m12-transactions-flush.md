# M12 — Transactions и Flush

## 1. Проблема

M11 закрыт: dirty checking по полям и динамический UPDATE работают (проверил на БД — все 10 пунктов шага E прошли).
Но `flush()` до сих пор делает **коммит**:

```java
executor.inTransaction(connection -> {
    for (...) executor.update(connection, ...);
    for (...) executor.deleteById(connection, ...);
    return null;
});
```

`inTransaction` = `setAutoCommit(false)` → работа → `commit()` → `setAutoCommit(true)`.
То есть у тебя нет транзакции как объекта: нет `begin()`, нет `rollback()`, нет границы, внутри которой
можно сделать несколько `flush()` и откатить всё целиком.

### 1.1. Flush ≠ commit

```
flush()  — синхронизировать Persistence Context с БД (выполнить накопленные INSERT/UPDATE/DELETE)
commit() — зафиксировать транзакцию в БД
```

Сейчас они слиты в один метод. Из-за этого:
- нельзя сделать `flush()` и продолжить работу в той же транзакции (например, чтобы увидеть свои изменения в SELECT);
- нельзя откатить изменения после `flush()` — коммит уже прошёл;
- `rollback()` невозможен в принципе.

### 1.2. Нет транзакции — нет границы

```
em.persist(u1);
em.persist(u2);
// упало на u2 → u1 уже в БД, потому что persist делает early insert с коммитом
```

Early insert для identity — это INSERT в `persist`. Если он идёт в autocommit-соединении, то каждая
вставка фиксируется сразу. Транзакция должна охватывать всю работу, а не один SQL.

### 1.3. Snapshot обновляется до commit

В M11 `flush()` обновляет snapshot сразу после `inTransaction`. Если бы транзакция откатилась,
snapshot говорил бы «в БД новое состояние», а в БД — старое. После rollback контекст должен быть
очищен (или snapshot возвращён) — иначе следующий flush не увидит изменений.

### 1.4. Нет auto-flush перед запросами

```
em.persist(u);          // INSERT (identity, early)
u.setName("new");
em.find(User.class, u.getId(), mapper);   // вернёт объект из контекста — ок
// но SELECT-запрос (selectAll / условие) увидит в БД старое имя, если flush не был
```

Hibernate перед выполнением запроса делает auto-flush (FlushMode.AUTO), чтобы запрос не вернул
устаревшее состояние. У тебя flush только ручной.

## 2. Теория

### 2.1. Три уровня

```
EntityManager (Session)  — единица работы: контекст + очередь действий
Transaction              — граница атомарности: begin / commit / rollback
Connection               — физический ресурс: autoCommit=false, commit/rollback
```

`EntityManager` и `Transaction` — разные объекты. `em.getTransaction().begin()` / `.commit()` / `.rollback()`.
В Hibernate: `Session.beginTransaction()` → `Transaction`; `TransactionImpl.commit()` → драйвер → `connection.commit()`.

### 2.2. Жизненный цикл транзакции

```
begin()   → connection.setAutoCommit(false), status = ACTIVE
commit()  → flush() (если FlushMode != MANUAL) → connection.commit() → status = COMMITTED
rollback()→ connection.rollback() → status = ROLLED_BACK → контекст очищается
```

Ключевое: **commit сначала делает flush, потом commit**. Если flush упал — commit не выполняется,
транзакция откатывается.

### 2.3. FlushMode

`org.hibernate.FlushMode`:

| Режим | Когда flush |
|---|---|
| `MANUAL` | только явный `flush()` |
| `COMMIT` | при `commit()` |
| `AUTO` (по умолчанию) | при `commit()` + перед запросом, если запрос затрагивает изменённые таблицы |
| `ALWAYS` | перед каждым запросом |

`AUTO` — компромисс: запрос не должен видеть устаревшие данные, но flush не делается на каждый чих.
`ALWAYS` — почти всегда лишний flush.

### 2.4. Auto-flush перед запросом

```java
// SessionImpl.autoFlushIfRequired
if ( !isTransactionInProgress() ) return false;   // вне транзакции не флашим
AutoFlushEvent event = new AutoFlushEvent( querySpaces, this );
...
// DefaultAutoFlushEventListener
if ( flushMightBeNeeded( source ) ) {             // FlushMode >= AUTO и есть managed
    flushEverythingToExecutions( event );
    if ( flushIsReallyNeeded( event, source ) ) { // ALWAYS или таблицы запроса пересекаются с изменёнными
        performExecutions( source );
    }
}
```

`querySpaces` — таблицы, которые читает запрос. Если изменённые сущности их не затрагивают — flush не нужен.

### 2.5. Rollback и контекст

```java
// SessionImpl.afterTransactionCompletion
if ( autoClear || !successful ) {
    internalClear();     // persistenceContext.clear() + actionQueue.clear()
}
```

После **неуспешного** завершения (rollback) Hibernate очищает контекст: все managed становятся detached.
Это логично: состояние в памяти больше не соответствует БД. После успешного commit контекст остаётся
(если не включён autoClear).

### 2.6. Flush вне транзакции

```java
// AbstractSharedSessionContract.checkTransactionNeededForUpdateOperation
if ( disallowOutOfTransactionUpdateOperations && !isTransactionInProgress() ) {
    throw new TransactionRequiredException( "no transaction is in progress" );
}
```

В JPA-режиме `flush()`/изменяющие операции вне транзакции → `TransactionRequiredException`.
В Hibernate без JPA — можно (autocommit), но это не то, что нужно в приложении.

### 2.7. Порядок действий при commit

```
commit()
  └─ beforeCompletionCallback()
       └─ SessionImpl.beforeTransactionCompletion()
            └─ flushBeforeTransactionCompletion()
                 └─ managedFlush() → doFlush() → FlushEvent → flushEverythingToExecutions + performExecutions
  └─ connection.commit()
  └─ afterCompletionCallback(true)
       └─ SessionImpl.afterTransactionCompletion(true, false)
```

`flushBeforeTransactionCompletion`:

```java
final boolean doFlush = isTransactionFlushable()
        && getHibernateFlushMode() != FlushMode.MANUAL;
if ( doFlush ) managedFlush();
```

## 3. Внутреннее устройство

### 3.1. `TransactionImpl`

```java
public void commit() {
    if ( !isActive( true ) ) throw new IllegalStateException( "Transaction not successfully started" );
    internalGetTransactionDriverControl().commit();
}

public void rollback() {
    ...
    internalGetTransactionDriverControl().rollback();
}
```

### 3.2. `JdbcResourceLocalTransactionCoordinatorImpl.TransactionDriverControlImpl`

```java
public void commit() {
    if ( rollbackOnly ) { rollback(); return; }
    beforeCompletionCallback();          // → SessionImpl.beforeTransactionCompletion → flush
    jdbcResourceTransaction.commit();    // → connection.commit()
    afterCompletionCallback( true );     // → SessionImpl.afterTransactionCompletion(true)
}

public void rollback() {
    jdbcResourceTransaction.rollback();  // → connection.rollback()
    afterCompletionCallback( false );    // → SessionImpl.afterTransactionCompletion(false) → clear
}
```

### 3.3. `SessionImpl`

```java
public void flush() {
    checkOpen();
    doFlush();
}

private void doFlush() {
    pulseTransactionCoordinator();
    checkTransactionNeededForUpdateOperation();
    FlushEvent event = new FlushEvent( this );
    fastSessionServices.eventListenerGroup_FLUSH.fireEventOnEachListener( event, FlushEventListener::onFlush );
}
```

### 3.4. `DefaultFlushEventListener.onFlush`

```java
if ( persistenceContext.getNumberOfManagedEntities() > 0 || ... ) {
    flushEverythingToExecutions( event );   // dirty check → ActionQueue
    performExecutions( source );            // ActionQueue.executeActions() → SQL
    postFlush( source );
}
```

### 3.5. `ActionQueue.executeActions`

```java
// EXECUTABLE_LISTS_MAP (LinkedHashMap): OrphanRemoval → Insert → Update → ... → Delete
// executeActions() проходит по спискам в этом порядке
```

### 3.6. `SessionImpl.afterTransactionCompletion`

```java
if ( !isClosed() || waitingForAutoClose ) {
    if ( autoClear || !successful ) {
        internalClear();
    }
}
persistenceContext.afterTransactionCompletion();
actionQueue.afterTransactionCompletion( successful );
```

## 4. Практика

Задача: ввести транзакцию как объект и развести flush и commit.

### Шаг A. `Transaction`

```java
public class Transaction {
    public void begin() throws SQLException;
    public void commit() throws SQLException;
    public void rollback() throws SQLException;
    public boolean isActive();
}
```

Требования:
- `begin()`: взять `Connection` из `DataSource`, `setAutoCommit(false)`, запомнить; `isActive = true`;
- `commit()`: `flush()` (если FlushMode != MANUAL), затем `connection.commit()`, `setAutoCommit(true)`, закрыть соединение, `isActive = false`;
- `rollback()`: `connection.rollback()`, `setAutoCommit(true)`, закрыть соединение, `isActive = false`, **очистить контекст** (`em.clear()`);
- `commit()`/`rollback()` при неактивной транзакции → `IllegalStateException`;
- если `flush()` бросил исключение — `rollback()` и пробросить.

### Шаг B. `EntityManager` + транзакция

```java
public Transaction getTransaction();     // одна транзакция на EntityManager
public void flush() throws SQLException; // БЕЗ commit
```

Требования:
- `flush()` выполняет SQL на соединении транзакции (если активна), иначе — на своём соединении (autocommit);
- `flush()` **не** делает commit;
- `persist` (early insert) и `flush` используют соединение активной транзакции, если она есть;
- `close()` при активной транзакции → `IllegalStateException` (или rollback — реши сам, но зафиксируй правило).

### Шаг C. FlushMode

```java
public enum FlushMode { MANUAL, COMMIT, AUTO, ALWAYS }
```

```java
public void setFlushMode(FlushMode mode);
public FlushMode getFlushMode();
```

Требования:
- `commit()`: flush, если режим != MANUAL;
- `find`/`selectAll` (запросы): перед выполнением — auto-flush, если режим AUTO или ALWAYS
  (для простоты: AUTO = flush перед любым запросом, ALWAYS = то же; MANUAL/COMMIT — не flush);
- по умолчанию — `AUTO`.

### Шаг D. Проверка на реальных данных

1. `begin()` → `persist(u)` → `rollback()` → строки в БД нет, `getState(u)` = DETACHED (контекст очищен).
2. `begin()` → `persist(u)` → `commit()` → строка есть, `getState(u)` = MANAGED.
3. `begin()` → `find(1)` → `setName("x")` → `flush()` → в БД уже `x` (в другом соединении видно), но `rollback()` → в БД снова старое имя.
4. `begin()` → `find(1)` → `setName("x")` → `commit()` → в БД `x` (flush внутри commit).
5. `FlushMode.MANUAL`: `begin()` → `find(1)` → `setName("x")` → `commit()` → в БД **старое** имя (flush не было).
6. `FlushMode.AUTO`: `begin()` → `find(1)` → `setName("x")` → `selectAll` → в результате `x` (auto-flush перед запросом).
7. `commit()` без `begin()` → `IllegalStateException`.
8. `rollback()` без `begin()` → `IllegalStateException`.
9. Два `persist` в одной транзакции, второй падает (например, дубликат) → `rollback()` → первого тоже нет.
10. `flush()` дважды в одной транзакции → второй не делает SQL (snapshot обновлён).

## 5. Code Review

Присылай: `Transaction`, `FlushMode`, изменения в `EntityManager` (`getTransaction`, `flush`, `persist`, `find`),
вывод `Main` по всем 10 пунктам шага D. Разберу и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Чем `flush()` отличается от `commit()`? Почему их нельзя сливать в один метод?
2. Почему `commit()` сначала делает flush, а потом commit? Что будет, если flush упадёт?
3. Зачем нужен `FlushMode.AUTO` и почему не `ALWAYS`?
4. Почему после `rollback()` Hibernate очищает Persistence Context?
5. Почему `persist` (early insert) должен идти в соединении активной транзакции, а не в своём?
6. Что произойдёт, если `flush()` вызвать вне транзакции в JPA-режиме?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `Transaction.begin/commit/rollback` | `TransactionImpl` → `JdbcResourceLocalTransactionCoordinatorImpl.TransactionDriverControlImpl` |
| `commit()` → flush → commit | `beforeCompletionCallback()` → `SessionImpl.beforeTransactionCompletion()` → `flushBeforeTransactionCompletion()` |
| `rollback()` → clear | `SessionImpl.afterTransactionCompletion(false)` → `internalClear()` |
| `FlushMode` | `org.hibernate.FlushMode` (MANUAL/COMMIT/AUTO/ALWAYS) |
| auto-flush перед запросом | `SessionImpl.autoFlushIfRequired` → `DefaultAutoFlushEventListener` |
| `flush()` без commit | `SessionImpl.flush()` → `doFlush()` → `FlushEvent` → `DefaultFlushEventListener` |
| flush вне транзакции → ошибка | `checkTransactionNeededForUpdateOperation` → `TransactionRequiredException` |
| `flush` → SQL | `AbstractFlushingEventListener.performExecutions` → `ActionQueue.executeActions()` |

## 8. Итог

После M12 ты должен уметь объяснить:

- чем flush отличается от commit и почему это разные операции;
- почему commit сначала делает flush, а потом commit;
- зачем нужны FlushMode и почему AUTO — дефолт;
- почему после rollback контекст очищается;
- почему early insert и flush должны работать в соединении активной транзакции;
- что происходит при flush вне транзакции в JPA-режиме.

---

Жду код + ответы на 6 вопросов.
