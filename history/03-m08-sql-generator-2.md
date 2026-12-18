# M08 — SQL Generator, часть 2: UPDATE / DELETE / динамические условия

## 1. Проблема

Сейчас у тебя в `SqlGenerator` есть `generateUpdate` и `generateDelete`, а в `JdbcExecutor` — `update(entity)` и `deleteById(...)`.
Вроде всё работает. Но есть три вещи, которые сломаются на первом же реальном изменении.

### Проблема 1. Порядок `?` закодирован ДВАЖДЫ

Генератор знает порядок колонок:

```java
// SqlGenerator.generateNewUpdate
for (FieldMetadata field : metadata.getFields()) {
    if (field != metadata.getPrimaryKey()) columnNames.add(field.getColumnName());
}
sql.append("where ").append(pk.getColumnName()).append(" = ?");
```

Исполнитель знает тот же порядок **ещё раз**, отдельным циклом:

```java
// JdbcExecutor.update
for (FieldMetadata field : metadata.getFields()) {
    if (primaryKey == field) continue;
    basicType.bindValue(statement, index++, value);   // SET-параметры
}
basicType.bindValue(statement, index, pkValue);       // WHERE-параметр
```

Два независимых прохода по одному и тому же списку. Пока оба написаны одинаково — работает. Но это **контракт, который никто не проверяет**.
Добавишь в генератор сортировку колонок, или `@DynamicUpdate`, или «PK в начало» — и данные поедут в чужие колонки.

Проверил, что происходит при рассинхроне. Таблица `w_demo(id, name, age)`, строка `(1, 'Bakht', 23)`, SQL `update w_demo set name = ?, age = ? where id = ?`,
но биндим в порядке `id, name, age`:

```
executeUpdate = 1
итог: id=1 name=1 age=23        <- name стал "1", никакой ошибки
```

Типы совпали (`String` в `name`, `int` в `age`), поэтому PostgreSQL принял всё молча. `executeUpdate = 1` — «успех».
Это ровно та ошибка, о которой был вывод 2 в M07: **порядок `?` — контракт, и он должен быть в одном месте**.

### Проблема 2. `update` пишет ВСЕ колонки всегда

`generateUpdate` включает все поля, кроме PK. Значит:

- если ты поменял одно поле — в БД всё равно уйдёт `update ... set name=?, age=? ...`;
- PostgreSQL на любой UPDATE делает новую версию строки (`xmin` меняется), даже если значения те же;
- и главное — **ты затираешь чужие изменения**.

Проверил lost update на двух соединениях:

```
сессия1 прочитала: name=Bakht age=23
сессия2 прочитала: name=Bakht age=23

сессия1: update set name='Bakht', age=99 where id=1     -- поменяла age
сессия2: update set name='Nush',  age=23 where id=1     -- поменяла name, но записала СТАРЫЙ age

итог: name=Nush age=23     <- age=99 потерян
```

Сессия2 не знала, что `age` уже другой, и перезаписала его своим устаревшим значением. Это классический lost update,
и он не имеет отношения к уровням изоляции — обе транзакции шли в READ COMMITTED и обе «успешно» завершились.

### Проблема 3. Нет динамических условий

`selectAll` и `selectById` — это два захардкоженных запроса. А нужно: «найди всех, у кого `age > 20` и `name like 'B%'`»,
«удали все заказы пользователя 5». Сейчас для этого придётся писать SQL руками в DAO — то есть вернуться в M01.

## 2. Теория

### 2.1. `executeUpdate` возвращает matched rows, а не changed rows

Проверил на `upd_demo(id, name, age)`, строка `(1, 'Bakht', 23)`:

```
до:                          xmin=1110 name=Bakht age=23
update set name=?, age=?     (те же значения)  -> executeUpdate = 1
после:                       xmin=1111 name=Bakht age=23
```

`executeUpdate = 1`, хотя ни одно значение не изменилось. И `xmin` изменился — PostgreSQL физически создал новую версию строки.
То есть «1» означает «строку нашли и обработали», а не «значение изменилось».

Отсюда два следствия:

1. **Нельзя отличить «ничего не поменялось» от «поменялось»** по коду возврата. Для этого нужен snapshot (этап 8, Dirty Checking).
2. **UPDATE — это всегда запись в БД**, даже если ты ничего не менял. Поэтому Hibernate не делает UPDATE, если dirty checking не нашёл изменений.

### 2.2. Hibernate ждёт РОВНО одну строку

`update` и `delete` по PK обязаны затронуть ровно одну строку. Проверил, что отдаёт JDBC:

```
update ... where id = 999   -> executeUpdate = 0
delete ... where id = 999   -> executeUpdate = 0
update без where            -> executeUpdate = 3
```

Hibernate превращает это в исключения (`org.hibernate.jdbc.Expectations`):

```java
private void checkNonBatched(int rowCount, String statementSQL) {
    if ( expectedRowCount > rowCount ) {
        throw new StaleStateException(
            "Unexpected row count: " + rowCount + "; expected: " + expectedRowCount
            + "; statement executed: " + statementSQL
        );
    }
    if ( expectedRowCount < rowCount ) {
        throw new TooManyRowsAffectedException(...);
    }
}
```

`expectedRowCount` по умолчанию 1. То есть:

- `0` строк → `StaleStateException` («строка, которую ты считаешь существующей, уже удалена/изменена кем-то»);
- `> 1` строк → `TooManyRowsAffectedException` («твой WHERE не уникален, PK в метаданных не тот»).

Твой `update` сейчас кидает `SQLException` при `!= 1` — по смыслу то же, но без разделения «0» и «>1».
А `deleteById` кидает при `< 1` и при `> 1` — там уже правильно.

### 2.3. UPDATE без SET — это синтаксическая ошибка, а не «ничего не делать»

Если все поля, кроме PK, оказались необновляемыми (например, сущность из одного PK), генератор выдаст `update t set  where id = ?`.
Проверил:

```
PSQLException: ERROR: syntax error at or near "where"
```

Hibernate решает это **до** отправки в БД — `generateUpdateString` возвращает `null`:

```java
// AbstractEntityPersister.generateUpdateString(...)
boolean hasColumns = false;
for ( int index = 0; index < attributeMappings.length; index++ ) {
    if ( includeProperty[ index ] ) {
        update.addColumns( ... );
        hasColumns = true;
    }
}
...
return hasColumns ? update.toStatementString() : null;
```

`null` означает «обновлять нечего, SQL не нужен». Вызывающий код это проверяет и просто пропускает операцию.
Твой `generateNewUpdate` кидает `IllegalStateException` — тоже приемлемо (fail fast), но семантика другая:
Hibernate в этом случае **не падает**, а молча ничего не делает, потому что «нет обновляемых полей» — это нормальная ситуация, а не ошибка.

### 2.4. Статический UPDATE vs динамический (`@DynamicUpdate`)

Есть два подхода, и Hibernate умеет оба.

**Статический (по умолчанию).** SQL генерируется один раз при бутстрапе, включает все updatable-колонки:

```java
// AbstractEntityPersister.doLateInit()
sqlUpdateStrings[j] = customSQLUpdate[j] == null
        ? generateUpdateString( getPropertyUpdateability(), j, false )
        : substituteBrackets( customSQLUpdate[j] );
```

`getPropertyUpdateability()` — массив «какие поля вообще можно обновлять». Один SQL на таблицу, кэшируется навсегда.

**Динамический (`@DynamicUpdate`).** SQL генерируется в рантайме под конкретный набор изменённых полей:

```java
// AbstractEntityPersister.update(...)
if ( dirtyFields != null && entityMetamodel.isDynamicUpdate() ) {
    propsToUpdate = getPropertiesToUpdate( dirtyFields, hasDirtyCollection );
    updateStrings[j] = tableUpdateNeeded[j]
            ? generateUpdateString( propsToUpdate, j, oldFields, ... )
            : null;
}
```

`dirtyFields` — индексы полей, которые реально изменились (это этап 8). `propsToUpdate` — булев массив «что включать».

Цена динамического подхода — количество вариантов SQL. Для 5 полей это `2^5 = 32` разных строки:

```
2^5 = 32 (каждое подмножество полей)
выполнено вариантов: 31
```

И каждый вариант — отдельный SQL, который драйвер должен распарсить. Проверил, как это влияет на server-side prepared statements
(PG-драйвер после 5 выполнений одного и того же SQL переводит его в серверный prepared statement):

```
выполнение #1 -> server-side prepared: 0
выполнение #2 -> server-side prepared: 0
выполнение #3 -> server-side prepared: 0
выполнение #4 -> server-side prepared: 0
выполнение #5 -> server-side prepared: 1     <- порог 5
выполнение #6 -> server-side prepared: 1
```

А теперь 7 разных вариантов динамического UPDATE (по одному разу каждый):

```
server-side prepared после 7 разных SQL: 0
```

Ни один не перешёл порог. То есть **динамический SQL убивает кэш серверных prepared statements** — каждый вариант
парсится и планируется заново. Это и есть та «cost associated with generating the SQL at runtime», о которой пишет javadoc `@DynamicUpdate`:

> This might result in improved performance if it is common to change only some of the attributes of the entity.
> However, there is a cost associated with generating the SQL at runtime.

Вот почему `@DynamicUpdate` — не дефолт, а осознанный выбор.

### 2.5. Динамические условия: три ловушки

**(а) NULL не равен NULL.** Проверил на `w_demo(id, name, age)` с двумя строками, где `age is null`:

```
where age = ?   (биндим null)  -> строк: 0
where age is null              -> строк: 2
```

`age = NULL` в SQL — это `UNKNOWN`, а не `true`. Поэтому для NULL нужен отдельный оператор `is null`, а не `= ?` с null.
Это не баг JDBC и не баг драйвера — это семантика SQL. Любой генератор условий обязан различать «равно значению» и «равно NULL».

**(б) `setObject(null)` без типа ломает парсинг.** Проверил:

```
where ? is null  + setObject(1, null)          -> ERROR: could not determine data type of parameter $1
where ? is null  + setNull(1, Types.INTEGER)   -> OK, строк: 3
```

PostgreSQL в Extended Query Protocol на этапе Parse должен знать тип параметра. `setObject(i, null)` типа не даёт —
драйвер отправляет «unknown», и PG не может вывести тип из контекста `? is null`. `setNull(i, Types.INTEGER)` даёт тип явно.

У тебя это уже решено в `JdbcType.bind` — каждый `JdbcType` знает свой `Types.*` и вызывает `setNull(index, Types.X)`.
Это ещё один аргумент за слой типов: без него пришлось бы руками передавать SQL-тип в каждый вызов.

**(в) Порядок параметров: SET идёт ДО WHERE.** Это неочевидно, потому что в тексте SQL `where` стоит после `set`,
но параметры нумеруются слева направо по всему запросу:

```
update w_demo set name = ?, age = ? where id = ?
                  ^1        ^2         ^3
```

Проверил, что при совпадении типов перепутанный порядок не падает, а тихо портит данные (см. проблему 1 выше).
А если типы не совпадают — падает, но с сообщением про колонку, а не про порядок:

```
ERROR: column "age" is of type integer but expression is of type character varying
```

То есть **порядок проверяется только типами**, и только если типы разные. Это худший вид ошибки: иногда падает, иногда нет.

### 2.6. DELETE

`delete` проще `update`: нет SET, только WHERE. Но правила те же:

- WHERE по PK, ровно одна строка;
- `0` строк → `StaleStateException` (Hibernate) — «удалять нечего»;
- `> 1` строк → `TooManyRowsAffectedException` — «WHERE не уникален».

Проверил, что `delete from t` без WHERE спокойно удаляет всё:

```
delete from dyn_demo -> 2 строк
осталось строк: 0
```

Поэтому генератор **обязан** всегда добавлять WHERE по PK. «Забыл WHERE» — это не «ничего не удалилось», это «удалилось всё».

## 3. Внутреннее устройство

### 3.1. Как Hibernate строит UPDATE

```
AbstractEntityPersister.update(id, fields, dirtyFields, hasDirtyCollection, oldFields, ...)
  ├─ propsToUpdate = getPropertiesToUpdate(dirtyFields, hasDirtyCollection)   // что включать
  ├─ updateStrings[j] = generateUpdateString(propsToUpdate, j, oldFields, ...)
  │     ├─ new Update(dialect).setTableName(getTableName(j))
  │     ├─ для каждого includeProperty[i]: update.addColumns(getPropertyColumnNames(i), ...)
  │     ├─ update.addPrimaryKeyColumns(getKeyColumns(j))        // PK в WHERE
  │     └─ return hasColumns ? update.toStatementString() : null
  └─ update(id, fields, oldFields, rowId, includeProperty, j, oldVersion, object, sql, session)
        ├─ ps = prepareStatement(sql)
        ├─ bind SET-параметры (по порядку колонок)
        ├─ bind WHERE-параметры (PK, версия)
        ├─ rowCount = ps.executeUpdate()
        └─ Expectations.BasicExpectation.verifyOutcome(rowCount, ps, -1, sql)
              ├─ rowCount < 1  -> StaleStateException
              └─ rowCount > 1  -> TooManyRowsAffectedException
```

`org.hibernate.sql.Update` хранит три `LinkedHashMap`:

```java
protected Map<String,String> primaryKeyColumns = new LinkedHashMap<>();  // WHERE
protected Map<String,String> columns = new LinkedHashMap<>();            // SET
protected Map<String,String> whereColumns = new LinkedHashMap<>();       // доп. условия (оптимистичная блокировка)
```

`LinkedHashMap` — не случайно: порядок вставки сохраняется, а значит порядок `?` детерминирован.
`toStatementString()` собирает `update <table> set <col>=?, ... where <pk>=?` в том же порядке, в котором колонки добавляли.

### 3.2. Как Hibernate строит DELETE

`org.hibernate.sql.Delete` — то же самое, но без `columns`:

```java
buf.append("delete from ").append(tableName);
if (where != null || !primaryKeyColumns.isEmpty() || versionColumnName != null) {
    buf.append(" where ");
}
// primaryKeyColumns -> "id=?"
// versionColumnName -> "version=?"
```

Обрати внимание на проверку `!primaryKeyColumns.isEmpty()`: если WHERE пустой — Hibernate **не** добавит `where`,
и получится `delete from t`. Это возможно только если у сущности нет PK, чего Hibernate не допускает.
У тебя PK обязателен (по имени `id`), так что этой ветки не будет — но знать, откуда она берётся, полезно.

### 3.3. Как Hibernate строит динамические условия

В Hibernate 6 условия — это AST (`org.hibernate.sql.ast.tree.predicate`):

```
ComparisonPredicate   — col = ?, col > ?, col <> ?
NullnessPredicate     — col is null / col is not null
InListPredicate       — col in (?, ?, ?)
LikePredicate         — col like ?
BetweenPredicate      — col between ? and ?
Junction              — and / or (дерево)
NegatedPredicate      — not (...)
```

Каждый узел умеет отрендериться в SQL-фрагмент и знает, сколько `?` он добавляет. Дерево обходится в порядке,
который задаёт порядок параметров. То есть **порядок `?` — это порядок обхода дерева**, а не порядок полей в классе.

В Hibernate 5 это было проще — `SimpleSelect` с плоским списком токенов:

```java
protected List<String> whereTokens = new ArrayList<>();

public SimpleSelect addWhereToken(String token) {
    if (whereTokens.size() > 0) whereTokens.add("and");
    whereTokens.add(token);
    return this;
}

public String toWhereClause() {
    // склеивает токены через "and"
}
```

Твой мини-ORM ближе к Hibernate 5: плоский список условий, склеенный через `and`. Этого достаточно, чтобы понять механизм.

## 4. Практика

Делай по шагам, каждый шаг проверяй запуском на БД.

### Шаг A. Контракт «SQL + порядок параметров» — в одном месте

Сейчас порядок `?` знают и генератор, и исполнитель. Сведи его в одну структуру:

```java
public record SqlStatement(String sql, List<FieldMetadata> bindOrder) {}
```

`bindOrder` — список полей **в том порядке, в котором их надо биндить**. Тогда исполнитель не думает вообще:

```java
int index = 1;
for (FieldMetadata field : statement.bindOrder()) {
    basicTypeRegistry.get(field.getType())
            .bindValue(ps, index++, field.getField().get(entity));
}
```

Требования:

1. `insert` → `bindOrder` = все поля, кроме PK;
2. `update` → `bindOrder` = все поля, кроме PK, **затем PK** (порядок SET → WHERE);
3. `delete` → `bindOrder` = `[PK]`;
4. `selectById` → `bindOrder` = `[PK]`;
5. `selectAll` → `bindOrder` = пустой список.

Все методы `SqlGenerator` меняют возвращаемый тип `String` → `SqlStatement`. Кэш остаётся `Map<EntityMetadata<?>, SqlStatement>`.

Подсказка: <details>`record` даёт `equals`/`hashCode` по компонентам — но кэшировать надо по `EntityMetadata`, а не по `SqlStatement`.</details>

### Шаг B. `update` и `delete` в исполнителе — через `bindOrder`

1. `update(entity)`:
   - `SqlStatement st = sqlGenerator.generateUpdate(metadata)`;
   - биндить по `st.bindOrder()`, беря значения из `entity`;
   - `affectedRows == 0` → `SQLException("Строка не найдена: id=...")` (аналог `StaleStateException`);
   - `affectedRows > 1` → `SQLException("WHERE не уникален: затронуто N строк")` (аналог `TooManyRowsAffectedException`).
2. `delete(entity)` — новый метод, удаление по PK **из объекта**, а не по `id` снаружи:
   - `SqlStatement st = sqlGenerator.generateDelete(metadata)`;
   - биндить PK из `entity`;
   - те же проверки на 0 и > 1.

Зачем `delete(entity)`, если есть `deleteById(Class, Object)`: `deleteById` требует, чтобы ты помнил тип PK и его значение.
`delete(entity)` берёт всё из метаданных и объекта — это то, что делает `EntityManager.remove(entity)` (этап 5).

### Шаг C. Динамические условия

Минимальный набор — ровно то, что нужно для 90% запросов:

```java
public record Condition(FieldMetadata field, Operator operator, Object value) {}

public enum Operator {
    EQ, NE, GT, GE, LT, LE, LIKE, IS_NULL, IS_NOT_NULL, IN
}
```

`SqlGenerator.select(EntityMetadata<?> md, List<Condition> conditions)` → `SqlStatement`:

- `sql` = `select <колонки> from <таблица>` + `where` + условия через `and`;
- `bindOrder` = поля условий **в том же порядке**, в котором они попали в SQL;
- `IS_NULL` / `IS_NOT_NULL` → `col is null` / `col is not null`, **без** `?` и **без** поля в `bindOrder`;
- `IN` → `col in (?, ?, ...)` — по одному `?` на элемент, поле повторяется в `bindOrder` столько же раз;
- пустой список условий → SQL без `where` (это `selectAll`).

Требования:

1. **NULL-семантика**: `EQ` с `value == null` — это ошибка, а не `= null`. Реши сам: кидать `IllegalArgumentException`
   или автоматически превращать в `IS_NULL`. Обоснуй выбор в ответе.
2. **Порядок**: условия идут в том порядке, в котором ты их передал. Не сортируй — иначе `bindOrder` разойдётся с SQL.
3. **Кэш**: `select(md, conditions)` кэшировать **нельзя** — набор условий разный. Кэшируй только «шаблон» без WHERE
   (список колонок + таблица), а WHERE приклеивай каждый раз. Это ровно то, что делает Hibernate: `SimpleSelect`
   кэширует `select <cols> from <table>`, а `whereTokens` добавляет при каждом вызове.

Подсказки (по одной):
- <details>Для `IN` удобно сделать `Condition` с `List<?> values` вместо `Object value` — но тогда `EQ` будет хранить список из одного. Проще: `Object value`, а в `IN` класть `List`.</details>
- <details>`bindOrder` для `IN` — добавь одно и то же `FieldMetadata` N раз. Исполнитель просто пройдёт по списку.</details>
- <details>Шаблон `select <cols> from <table>` — это ровно `generateSelectAll(md).sql()`. Переиспользуй его.</details>

### Шаг D. Проверка на реальных данных

1. `update` существующей строки → 1, значения изменились;
2. `update` несуществующего id → исключение «строка не найдена»;
3. `delete(entity)` → строка исчезла; повторный `delete(entity)` → исключение;
4. `select(Event.class, [status = PAID, amount > 5])` → только подходящие строки;
5. `select(Event.class, [eventDate IS_NULL])` → строки с NULL, и в `bindOrder` **нет** поля `eventDate`;
6. `select(Event.class, [id IN (1, 2)])` → 2 строки, `bindOrder` = `[id, id]`;
7. `select(Event.class, [])` → все строки, SQL без `where`;
8. `update` сущности, у которой все поля — PK → внятное исключение (или `null`-SQL, если выберешь семантику Hibernate).

## 5. Code Review

Присылай: `SqlStatement`, `Condition`, `Operator`, `SqlGenerator` (целиком), `JdbcExecutor` (update/delete/select),
вывод `Main` на реальных данных. Разберу архитектуру и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. `executeUpdate` вернул `1` после `update` теми же значениями. Что означает это «1» и почему по нему нельзя понять,
   изменились ли данные? Что для этого нужно (и на каком этапе курса появится)?
2. Почему порядок `?` в `update ... set a=?, b=? where id=?` — это `a, b, id`, а не `id, a, b`? Что произойдёт,
   если перепутать, и почему ошибка может не проявиться?
3. Hibernate при `0` затронутых строк кидает `StaleStateException`, а при `> 1` — `TooManyRowsAffectedException`.
   Почему это два разных исключения, а не одно? Что каждое из них говорит о состоянии БД?
4. `@DynamicUpdate` генерирует SQL под конкретный набор изменённых полей. Почему это не дефолт? Что конкретно теряется
   (проверено: server-side prepared statements не появляются)?
5. `where age = ?` с `null` вернул 0 строк, а `where age is null` — 2. Почему? И почему `setObject(i, null)` в
   `where ? is null` падает с «could not determine data type», а `setNull(i, Types.INTEGER)` — нет?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `SqlStatement(sql, bindOrder)` | `org.hibernate.sql.Update` / `Delete` (`LinkedHashMap` колонок) + `JdbcParameterBinder` |
| `generateUpdate` | `AbstractEntityPersister.generateUpdateString(includeProperty, j, oldFields, useRowId)` |
| `generateDelete` | `AbstractEntityPersister.generateDeleteString(j, versionCheck)` |
| `null`/исключение при пустом SET | `return hasColumns ? update.toStatementString() : null` |
| проверка `affectedRows == 1` | `org.hibernate.jdbc.Expectations.BasicExpectation.verifyOutcome(...)` |
| `StaleStateException` (0 строк) | `org.hibernate.StaleStateException` |
| `TooManyRowsAffectedException` (>1) | `org.hibernate.jdbc.TooManyRowsAffectedException` |
| `Condition` + `Operator` | `ComparisonPredicate` / `NullnessPredicate` / `InListPredicate` / `LikePredicate` / `Junction` |
| `select(md, conditions)` | `SimpleSelect.addWhereToken(...)` + `toWhereClause()` (Hibernate 5) / AST (Hibernate 6) |
| кэш шаблона без WHERE | `SimpleSelect` кэшируется, `whereTokens` добавляются при каждом вызове |
| `@DynamicUpdate` (не реализуем) | `EntityMetamodel.isDynamicUpdate()` + `getPropertiesToUpdate(dirtyFields, ...)` |

Важное различие, которое стоит запомнить: у Hibernate **два** уровня кэширования SQL.

- `sqlUpdateStrings[]` — статический SQL, один на таблицу, генерируется в `doLateInit()` при бутстрапе;
- `Update`/`SimpleSelect` объекты — «строители», из которых `toStatementString()` даёт строку; для динамических
  случаев строитель пересобирается каждый раз.

Твой `SqlGenerator` сейчас — это первый уровень. Второй появится, когда дойдём до `@DynamicUpdate` и Dirty Checking.

## 8. Итог

После M08 ты должен уметь объяснить:

- почему порядок `?` — это контракт, и почему он должен жить в одном месте (`SqlStatement.bindOrder`);
- почему `executeUpdate = 1` не значит «данные изменились»;
- почему Hibernate различает `StaleStateException` и `TooManyRowsAffectedException`;
- почему `@DynamicUpdate` — не дефолт (2^n вариантов SQL, кэш серверных prepared statements не работает);
- почему `= null` и `is null` — разные вещи, и почему `setNull` требует SQL-тип;
- почему `delete` без WHERE — это «удалить всё», а не «ничего не удалить».

---

Жду код + ответы на 5 вопросов.
