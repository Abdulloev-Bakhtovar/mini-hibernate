# M12 — Code Review (прогон на БД)

## Что было прислано

`jdbc/Transaction.java` (begin/commit/rollback/isActive, ThreadLocal<Connection>, поле flushMode)
и `persistence/FlushMode.java` (enum). `EntityManager` не тронут.

## Что сломано (проверено на БД)

```
1. after rollback rows=0 isActive=true autoCommit=false closed=false
2. after commit rows=1 isActive=false autoCommit=true closed=false
3. EntityManager methods: getTransaction=false setFlushMode=false
4. after flush (another conn) name=m12-flush
```

1. **`rollback()` не завершает транзакцию**: `isActive` остаётся `true`, `autoCommit` остаётся `false`,
   соединение не закрыто → утечка соединения из пула. Повторный `begin()`/`commit()` после rollback ведёт себя странно.
2. **`commit()` не закрывает соединение** (`closed=false`) → утечка соединения из пула на каждый commit.
3. **`commit()` не делает flush** — транзакция не связана с `EntityManager`, `flushMode` в `Transaction` мёртвый.
4. **`EntityManager` не знает про транзакцию**: нет `getTransaction()`, нет `setFlushMode()`, `flush()` по-прежнему
   вызывает `executor.inTransaction(...)` и **коммитит**.
5. `begin()` не проверяет, что транзакция уже активна.
6. `ThreadLocal<Connection>` не нужен: `EntityManager`/`Transaction` живут в одном потоке; достаточно поля.
7. `rollback()` не очищает контекст (после отката managed-объекты должны стать detached).

## Что исправлено (в коде)

- `Transaction` перенесён в `persistence`, связан с `EntityManager`:
  - `begin()`: проверка `active`, `setAutoCommit(false)`;
  - `commit()`: `flush()` (если `FlushMode != MANUAL`) → `connection.commit()`; при ошибке flush — `rollback()` + `clear()`;
  - `rollback()`: `connection.rollback()` → `finish()` → `entityManager.clear()`;
  - `finish()`: `active=false`, `setAutoCommit(true)`, `close()`;
  - `getConnection()` (package-private) — соединение активной транзакции для `persist`/`flush`/`find`.
- `EntityManager`: `getTransaction()`, `getFlushMode()/setFlushMode()`, `flush()` без commit (на соединении транзакции,
  если активна; иначе `inTransaction`), `persist`/`find` используют соединение транзакции, `autoFlushIfRequired()` перед `find`
  для `AUTO`/`ALWAYS`, `close()` при активной транзакции → `IllegalStateException`.
- `FlushMode` остался в `persistence`.

## Прогон 10 проверок шага D

```
1. after rollback rows=0 state=DETACHED
2. after commit rows=1 state=MANAGED
3. after flush (tx conn) name=m12-flushed
3. after rollback name=Ali
4. after commit name=m12-committed
5. MANUAL commit name=m12-committed        (flush не было)
6. AUTO after find (tx conn) name=m12-auto (auto-flush перед find)
6b. MANUAL after find (tx conn) name=Ali   (auto-flush нет)
7. OK: Transaction not successfully started
8. OK: Transaction not successfully started
9. after rollback rows=0
10. after commit name=m12-twice
```

Замечание: `flush()` внутри транзакции виден только на её соединении (другое соединение увидит после commit) —
это нормальное поведение READ COMMITTED, не баг.

## Итог

M12 закрыт. Транзакция — объект с begin/commit/rollback, flush отделён от commit, FlushMode работает,
rollback очищает контекст, соединения возвращаются в пул.
