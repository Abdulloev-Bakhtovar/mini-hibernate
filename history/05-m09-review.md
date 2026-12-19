# M09 — Code Review (прогон на БД + Hibernate 6.1.6)

## Что сделано правильно

1. `EntityKey` — record с проверкой null (как `AssertionFailure` в Hibernate).
2. `PersistenceContext`: `managed` — `HashMap` по `EntityKey`, `keys`/`removed`/`pendingInsert` — `IdentityHashMap`.
   Проверил: два объекта одной строки не схлопываются.
3. Все 9 пунктов шага D прошли:

```
1. find twice: a==b ? true
2. after persist state=MANAGED id=null
2. after flush id=16 state=MANAGED rows=1
3. persist twice: id=17 rows=1
4. OK: Entity ru.bakht.model.User is already marked as detached
5. before clear state=MANAGED / after clear state=DETACHED
6. merged==detached ? false state(merged)=MANAGED state(detached)=DETACHED
7. remove(transient) state=TRANSIENT
8. after remove state=REMOVED / after flush find=null rows=0
9. ids=19,20 rows=2
```

4. `merge(detached)` возвращает managed-копию, аргумент остаётся detached; `copyState` не копирует PK.
5. `remove(transient)` молчит, `remove(managed)` → REMOVED, `persist(removed)` снимает пометку, `find(removed)` → null.
6. `flush`: INSERT → UPDATE → DELETE.
7. Ты ушёл вперёд: `EntitySnapshot` + `getIfIsDirty` — flush не делает UPDATE для чистых сущностей
   (проверил: flush без изменений — ни одного UPDATE). Это материал M11, но сделано правильно.

## Что сломано (по приоритету)

### 1. `contains(removed)` возвращает true

```
твой код:  contains(removed) = true
Hibernate: contains(removed) = false
```

`SessionImpl.contains`:

```java
return entry.getStatus() != Status.DELETED && entry.getStatus() != Status.GONE;
```

Твой `contains` смотрит только на наличие в `keys`/`pendingInsert` и не смотрит на `removed`.
После `remove(u)` объект всё ещё в контексте, но `contains` обязан говорить false —
«контекст больше не управляет этим объектом».

### 2. `persist` объекта с несуществующим id тихо вставляет новую строку

```
твой код:  persist(id=500): id after flush=22 rows=1
Hibernate: persist(id=500) threw: PersistentObjectException: detached entity passed to persist
```

Причём Hibernate **не сделал ни одного SELECT** перед исключением. Причина: для identity-генератора
`AbstractEntityPersister.isTransient` возвращает `true` только при `id == null`; `id != null` → сразу DETACHED.
SELECT в `ForeignKeys.isTransient` (шаг 4) нужен только для assigned id, где unsaved-value = UNDEFINED.

Твой `getState` делает `existsById` для любого объекта с id. Отсюда два следствия:

- `persist(id=500)` → `existsById=false` → TRANSIENT → INSERT с новым id 22
  (та же болезнь, что 1.3 из урока, только для несуществующего id);
- каждый `getState`/`persist`/`remove`/`merge` для объекта с id — лишний SELECT.

Правило для нашей identity-only модели: `id != null` и не в контексте → DETACHED, без БД.
SELECT — задача `merge`, а не `getState`.

### 3. `merge` возвращает тот же объект и мутирует его id

```
твой код:  merge(transient): m==u ? true
           merge(ghost id=999): merged==ghost ? true, id=999 → после flush id=21
Hibernate: merge(transient): m==u ? false  m=HUser{id=23,...} u=HUser{id=null,...}
           merge(ghost id=999): m==ghost ? false  m=HUser{id=25,...} ghost=HUser{id=999,...}
```

`merge` по контракту возвращает **managed-экземпляр**, а не «прикрепляет» аргумент.
Для transient Hibernate создаёт копию (`session.instantiate`), копирует значения, сохраняет копию и возвращает её.
Аргумент остаётся нетронутым — его могут держать другие объекты, его id не должен меняться.

В уроке я написал «TRANSIENT → persist и вернуть» — это была упрощёнка, Hibernate так не делает.
Правильно: TRANSIENT → копия (без PK) → persist(копия) → вернуть копию.
DETACHED, строка не найдена → то же самое: копия без PK → insert → вернуть копию.

### 4. `find` не видит pending insert

```
твой код:  persist(u id=777) → find(777) = null
Hibernate: Hibernate: insert into users (age, name) values (?, ?)   ← INSERT на persist, до flush/commit
```

Причина: Identity Map ключуется по `EntityKey(id, persister)`. У identity-сущности id появляется только
после INSERT. Пока id нет — положить в карту нечего, `find` по id ничего не найдёт, и повторный `persist`
того же объекта не отличить от нового.

Hibernate решает это **early insert**: для IDENTITY `EntityIdentityInsertAction.isEarlyInsert() == true`
(внутри транзакции `isDelayed=false`), и `ActionQueue.addResolvedEntityInsertAction` выполняет INSERT
сразу в `persist`, получает id, регистрирует сущность в контексте по ключу.
Для assigned/sequence id ключ известен заранее — там INSERT откладывается до flush.

Твой `pendingInsert` — обход этой проблемы. Он работает, но платит: `find` его не видит,
`contains` для него отдельная ветка, `flush` отдельный цикл.

### 5. `persist` + `remove` до flush: ты отменяешь insert, Hibernate делает INSERT + DELETE

```
твой код:  state=TRANSIENT, rows=0
Hibernate: insert into users ...; delete from users where id=?; commit
```

Hibernate: `persist` уже положил `EntityInsertAction` в очередь и создал `EntityEntry` (Status.SAVING).
`remove` видит entry → ставит DELETED и добавляет `EntityDeleteAction`. На flush выполняются оба.
Твоя отмена — оптимизация (не делает лишний SQL), но поведение другое.
С early insert разница исчезает: INSERT уже выполнен на persist, remove помечает REMOVED, flush делает DELETE — как Hibernate.

### 6. `PersistenceContext` — пять параллельных структур без единого источника правды

`managed`, `keys`, `removed`, `pendingInsert`, `snapshots` — инварианты («removed лежит и в managed»,
«pendingInsert не имеет ключа», «snapshot по объекту») размазаны по методам `EntityManager`.
Любая новая операция (`evict`, `refresh`, `detach`) должна помнить про все пять.
В Hibernate это одна запись — `EntityEntry` (у тебя будет `ManagedEntity`): entity + key + status + snapshot.
Это тема M10.

### 7. Мелочи

- `persist(detached)`: сообщение «is already marked as detached» врёт — объект не помечен, он классифицирован.
  Hibernate: `detached entity passed to persist: ...`.
- `PersistenceContext.put`: `throw new IllegalStateException()` без сообщения.
- `find(Class, id, RowMapper)` — RowMapper протёк в API EntityManager. В Hibernate `EntityManager.find(Class, id)`
  маппер не принимает: гидратацией владеет `EntityPersister`, созданный один раз на SessionFactory.
  Пока можно оставить, но запомни: это место для рефакторинга.
- `flush` вызывает `inTransaction`, то есть **коммитит**. Flush — это синхронизация контекста с БД,
  а не коммит транзакции. В Hibernate `flush()` не коммитит; `commit()` делает flush и потом commit.
  Вернёмся к этому в M12 (Transactions/Flush).
- `IdentityMapExamp` лежит в `src/main`, `Main` полностью закомментирован.
- `EntitySnapshot` — M11; сейчас он булев (`getIfIsDirty`), в M11 понадобится список изменённых полей.

## Вопросы (коротко, перед M10)

1. Почему `contains(removed)` должен быть false, хотя объект физически лежит в контексте?
2. Почему для identity Hibernate не делает SELECT в `isTransient`, а для assigned id — делает?
3. Почему `merge(transient)` возвращает копию, а не аргумент? Что сломается, если вернуть аргумент?

## Итог

Механика жизненного цикла освоена: все 9 проверок прошли, `merge`/`remove`/`persist` ведут себя как в Hibernate
в основных сценариях. Три архитектурных расхождения (contains, getState через SELECT, merge-копия)
и один структурный (пять карт вместо записей) — это ровно то, что закрывает M10.
