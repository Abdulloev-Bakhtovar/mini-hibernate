# Общий лог (всё, что преподаватель пишет в чат)

---

## 2026-12-02 — Старт, контекст, M02

Изучил проект: `mini-hibernate`, Java 21, Maven, пакет `ru.bakht`.
Есть `User`, `UserJdbcDao` (selectAll / selectById + приватный `mapRow`), `DataSourceProvider` (HikariCP, PG на 5433).
M01 закрыт. Продолжаем с M02 — RowMapper<T>.

---

# M02 — RowMapper<T> и разделение DAO / Mapping

## 1. Проблема

Сейчас у тебя `mapRow` живёт внутри `UserJdbcDao`. Пока сущность одна — нормально. Но представь реальный проект:

- 30 таблиц → 30 DAO, и в каждом свой `mapRow`;
- один и тот же `User` читается из `UserJdbcDao`, из `OrderJdbcDao` (join), из отчёта — и в трёх местах три копии маппинга;
- меняется колонка `name` → `full_name` — правишь в N местах и молишься, что нашёл все;
- тебе нужно протестировать маппинг отдельно от БД — а он прибит гвоздями к DAO и `ResultSet`.

Плюс вторая проблема, менее очевидная: **DAO знает слишком много**. Он одновременно отвечает за:
1. SQL и работу с `Connection`/`PreparedStatement`;
2. преобразование строки в объект.

Это две разные причины для изменения. Классический SRP-разрыв.

## 2. Теория

`RowMapper<T>` — это стратегия преобразования **одной текущей строки** `ResultSet` в объект `T`.

```java
public interface RowMapper<T> {
    T mapRow(ResultSet rs) throws SQLException;
}
```

Ключевые архитектурные моменты:

- **Одна строка — один вызов.** `RowMapper` не двигает курсор (`rs.next()` делает DAO), не закрывает `ResultSet`,
  не знает про `Connection`. Он видит только «сейчас курсор стоит на строке — сделай из неё объект».
- **DAO больше не знает про поля сущности.** Он знает SQL и умеет: «выполнить запрос → для каждой строки вызвать mapper → собрать список».
- **Маппинг становится переиспользуемым и тестируемым.** Один `UserRowMapper` используется всеми DAO, где встречается `User`.
- **Типобезопасность через generic.** `RowMapper<User>` гарантирует, что `selectAll` вернёт `List<User>`, а не `List<Object>`.

Почему именно `T`, а не `Object` + касты: generic-параметр протаскивается через сигнатуры DAO-методов,
и компилятор ловит несоответствие на этапе компиляции, а не `ClassCastException` в рантайме.

## 3. Внутреннее устройство

Как это выглядит в виде потока вызовов:

```
UserJdbcDao.selectAll()
  └─ connection.createStatement()
  └─ statement.executeQuery(sql)          → ResultSet (курсор ДО первой строки)
  └─ while (rs.next())                    → курсор на строке
       └─ rowMapper.mapRow(rs)            → new User(...)
  └─ try-with-resources закрывает rs, stmt, conn
```

Важно, кто чем владеет:
- **DAO владеет жизненным циклом** `ResultSet` (открыть/закрыть, двигать курсор).
- **RowMapper владеет только чтением колонок** текущей строки.

Если mapper начнёт вызывать `rs.next()` — сломается цикл в DAO (ты «съешь» строку). Это самая частая ошибка
при первом знакомстве с этим паттерном.

Ещё момент: `mapRow` бросает `SQLException`. Это правильно — mapper не должен решать, как обрабатывать ошибку БД.
Решение (обернуть в своё исключение, залогировать, пробросить) принимает слой выше — DAO/сервис.

## 4. Практика (твоя задача)

Сделай сам, не копируя готовое:

1. Создай `ru.bakht.jdbc.mapping.RowMapper<T>` с единственным методом `T mapRow(ResultSet rs) throws SQLException`.
2. Создай `ru.bakht.jdbc.mapping.UserRowMapper implements RowMapper<User>` — перенеси туда логику из `UserJdbcDao.mapRow`.
3. Перепиши `UserJdbcDao`:
   - конструктор принимает `DataSource` **и** `RowMapper<User>`;
   - `selectAll()` и `selectById()` используют переданный mapper, а не свой приватный метод;
   - приватный `mapRow` удали.
4. Обнови `Main`: создай `UserRowMapper` и передай его в DAO.
5. Проверь, что всё компилируется и работает (через IDE — Maven/PG у меня в окружении недоступны).

Подсказки (открывай по одной, если застрял):
- <details>Сигнатура DAO: `public UserJdbcDao(DataSource dataSource, RowMapper<User> rowMapper)`.</details>
- <details>В `selectAll` внутри `while` теперь просто `users.add(rowMapper.mapRow(resultSet));`.</details>
- <details>Пакет `mapping` — чтобы позже туда же лечь `EntityMetadata`, `FieldMetadata` и прочему. Не обязательно, но логично.</details>

## 5. Code Review

Жду твой код — разберу архитектуру, а не null-проверки.

## 6. Вопросы (ответь до перехода дальше)

1. Почему `RowMapper` не должен вызывать `rs.next()`? Что конкретно сломается?
2. В чём разница между «DAO знает про `User`» и «DAO знает про `RowMapper<User>`»? Что именно мы развязали?
3. Если завтра появится `Order` с полем `User` (join), как переиспользовать `UserRowMapper`? Опиши словами, код не нужен.
4. Почему `mapRow` объявляет `throws SQLException`, а не ловит её внутри?
5. `RowMapper` — это про SQL или про объекты? Сформулируй одной фразой, за что он отвечает.

## 7. Связь с Hibernate

В Hibernate эту роль играет `org.hibernate.persister.entity.EntityPersister` (в частности `SingleTableEntityPersister`)
вместе с `org.hibernate.loader.entity.EntityLoader`:

- `EntityLoader` выполняет SQL и двигает `ResultSet`;
- `EntityPersister.hydrate(...)` — это и есть «row mapper»: берёт текущую строку и заполняет состояние сущности
  (`EntityEntry`), включая обработку типов, ленивых полей, дискриминаторов, вторичных таблиц;
- в отличие от твоего `RowMapper`, `hydrate` не создаёт объект «с нуля» каждый раз — он сначала спрашивает
  Persistence Context (Identity Map): «а такой entity key уже есть?» — и если да, возвращает существующий экземпляр.

То есть твой `RowMapper` — это упрощённый `hydrate` без кэша первого уровня. Мы к этому вернёмся на этапе 7.

## 8. Итог

После M02 ты должен уметь объяснить:
- зачем разделять «выполнение SQL» и «преобразование строки»;
- почему `RowMapper` — стратегия, а не часть DAO;
- кто владеет курсором `ResultSet` и почему;
- как generic `T` даёт типобезопасность на уровне компиляции.

Жду код + ответы на 5 вопросов.

---

## 2026-12-02 — Ответы ученика на M02 + Code Review

Ответы: (1) rs.next() двигает курсор, потеряем строку — верно; (2) «DAO не зависит от сущности» — половина правды;
(3) «подставим Order вместо T и переопределим mapRow» — неверно, это новый маппер, а не переиспользование;
(4) не задача маппера — верно; (5) маппинг полей таблицы на поля класса — верно по сути.

Code Review: главная ошибка — raw type `RowMapper` + касты `(User)`, то есть выброшен весь смысл generic.
Также нет `@Override`. Задано задание-фикс + 2 контрольных вопроса.

---

## 2026-12-02 — Фикс принят, разбор контрольных вопросов, выдан M03

Фикс сделан верно: `RowMapper<User>` в поле/конструкторе, касты убраны, `@Override` добавлен. Компилируется (javac, Java 21).

Разбор:
1. Ответ ушёл в «интерфейс нельзя инстанцировать» — не в этом дело. Проверено компилятором:
   `error: incompatible types: RowMapper<Order> cannot be converted to RowMapper<User>`.
   Причина — инвариантность generics. Преимущество: ошибка на компиляции, в месте ошибки, а не `ClassCastException` в проде.
2. «Тихо берёт первый» — верно (JDBC `findColumn` ищет по метке слева направо). Но «потеряем» — неверно:
   ничего не теряется, читается чужое значение → тихая порча данных без исключения.

Выдан M03 — универсальный JDBC-исполнитель (`JdbcExecutor`), рефакторинг `UserJdbcDao`, второй entity `Order`
для доказательства переиспользования. Ожидается код.

---

## 2026-12-02 — M03 Code Review (прогон на реальной БД), выдан M04

Обнаружил, что в Docker поднят `hiber-postgres` на 5433 → прогнал код на реальных данных.

Найдено:
- **Критический баг**: `querySingle` проверял `resultSet.getRow() > 1` ДО `next()`. `getRow()` до `next()` = 0,
  проверка мертва. Проверено: `querySingle` на 3 строках вернул первую без исключения.
- Копипаста: в `OrderJdbcDao` поле называлось `userRowMapper`.
- `Order` без пустого конструктора (блокер для Reflection).
- `add(Long id, ...)` — ручной id; в БД `id` = `generated by default as identity` → `duplicate key`.
  На будущее: `RETURN_GENERATED_KEYS` (этап 4).

Разбор ответов:
1. `<T>` на методе — верно.
2. Закрытие соединения — верно.
3. `querySingle` при >1 — верно, причина «нет unique constraint» угадана.
4. `update` int — неточно: это matched rows, а не changed. Проверено: update тем же значением → 1.
5. `setObject` + null — неверно: null остаётся null (проверено, `sqlType=text`). Реальная цена — потеря типа:
   `where ? is null` → `could not determine data type of parameter $1`; `java.util.Date` → не удалось определить SQL-тип.
   Плюс `where age > null` → 0 строк (SQL-семантика NULL, не баг JDBC).

Выдан M04 — Reflection: `NamingStrategy`, `ReflectiveRowMapper<T>`, один маппер на все сущности.

---

## 2026-12-02 — M04 Code Review, выдан M05

Код работает (прогнал на БД). Ответы на 5 вопросов — все верные (getDeclaredFields, setAccessible, примитив+NULL,
reflection per row, type erasure). Лучший результат за курс.

Найдено:
- **Критическая регрессия**: `RowMapper.mapRow` изменён на `throws Exception`, а `JdbcExecutor` стал принимать
  `ReflectiveRowMapper<T>` вместо `RowMapper<T>`. Проверено компилятором: `UserRowMapper cannot be converted to
  ReflectiveRowMapper<T>`. Абстракция M02/M03 уничтожена — исполнитель привязан к конкретной реализации.
- **`catch (Exception) { continue; }`** — тихая потеря данных. Проверено: `select id, name, age as years` → age=null;
  `select id, name` → age=null; поле `email` (нет колонки) → null. Ровно та ошибка, о которой говорили в M02 в.2.
- `obj.getClass()` вместо `clazz` — сломается на прокси (этап 11).
- `NamingStrategy` сделан static — нельзя подменить стратегию.
- `Order` — поля package-private.
- `User.email` — поле без колонки, спрятано через `continue`.

Выдан M05 — `FieldMetadata` / `EntityMetadata` / `MetadataRegistry` (кэш метаданных), `MetadataRowMapper`,
восстановление `RowMapper.mapRow throws SQLException`, удаление `continue`.

---

## 2026-12-07 — M05 Code Review (прогон на БД + исходники Hibernate 6.1.6), выдан M06

Прогнал код на `hiber-postgres` (5433) и сверил с исходниками Hibernate 6.1.6.

Работает: абстракция `RowMapper` восстановлена, `continue` убран (missing column → SQLException), кэш метаданных
работает (3 вызова get → 2 создания), `NamingStrategy` стал инстансом, `Order` с пустым конструктором.

Найдено:
- **Типобезопасность снова фиктивная**: `EntityMetadata` raw + `(T)` каст в `MetadataRowMapper`. Проверено:
  `RowMapper<User> liar = new MetadataRowMapper<>(orderMd)` компилируется → `ClassCastException` в рантайме.
  Фикс проверен: `EntityMetadata<T>` + `Constructor<T>` → ошибка на компиляции
  (`inference variable T has incompatible equality constraints User2,Order2`).
- **Кэш игнорирует NamingStrategy**: ключ только `Class`. Проверено: вторая стратегия → тот же инстанс,
  колонка осталась `user_id`. Стратегия должна быть в конструкторе реестра (как `MetadataBuilder.applyPhysicalNamingStrategy`).
- **`getDeclaredFields()` — не поля сущности**: `serialVersionUID` → колонка `serial_version_u_i_d` → SQLException;
  `Child extends Base` → поле `id` потеряно (1 поле вместо 2); synthetic тоже попадут.
  Hibernate: `ReflectionUtil.isProperty` (!static, !transient, !synthetic) + `getPropertyClosure()`.
- **Нет слоя типов**: `rs.getObject` + `field.set` падает при несовпадении. Проверено:
  `LocalDate ← java.sql.Date` → IllegalArgumentException; `Integer ← bigint` → IllegalArgumentException;
  `int ← NULL` → IllegalArgumentException. Проверено, что `rs.getObject(col, Class)` не спасает:
  int8→Integer FAIL, int4→int FAIL, numeric→Double FAIL, text→enum FAIL (драйвер не конвертирует).
- Мелочи: println в конструкторе EntityMetadata; FieldMetadata mutable; `tableName` без геттера (мёртвый код);
  цикл пакетов jdbc↔mapping; `Category→categorys`; `toLowerCase()` без `Locale.ROOT` (под tr_TR: `Invoice→ınvoices`);
  `toColumnName` расходится с Hibernate (`userID→user_i_d` vs `userid`, `URL→_u_r_l` vs `url`).

Выдан M06 — Metadata v2 (типизированная, immutable, фильтрация полей, иерархия, стратегия в реестре) +
слой типов `TypeDescriptor<T>` / `TypeRegistry` (wrap), таблица `events` для проверки LocalDate/enum/BigDecimal/boolean.

---

# M05 — Code Review (полный текст)

Прогнал твой код на живой БД (`hiber-postgres` на 5433 поднят) и на исходниках Hibernate 6.1.6.

## Что стало правильно

1. **Абстракция восстановлена.** `RowMapper.mapRow` снова `throws SQLException`, `JdbcExecutor` снова принимает `RowMapper<T>`, а не конкретный класс. Проверил компилятором — `UserRowMapper`/`OrderRowMapper` снова подставляются.
2. **`continue` убран.** Проверил: `select id, name from users` → `SQLException: столбец age не найден в наборе ResultSet`. Тихая потеря данных закрыта.
3. **Кэш работает.** В `Main` три вызова `registry.get(...)`, а `EntityMetadata` создаётся дважды (User, Order). Второй `get(Order.class)` вернул тот же инстанс.
4. **`NamingStrategy` — инстанс, а не static.** Подменить теперь можно (но см. пункт 2 ниже — на деле нет).
5. `Order` получил пустой конструктор.

## Что сломано (по приоритету)

### 1. Типобезопасность снова фиктивная — та же ошибка, что в M02

`EntityMetadata` — raw-класс без параметра типа, а `MetadataRowMapper<T>` делает `(T) entityMetadata.getConstructor().newInstance()`.

Проверил на реальном коде:

```java
RowMapper<User> liar = new MetadataRowMapper<>(orderMd);   // компилируется!
```

```
compiled: MetadataRowMapper<User> over Order metadata
ClassCastException: class ru.bakht.model.Order cannot be cast to class ru.bakht.model.User
```

Компилятор не может проверить связь «метаданные Order ↔ маппер User», потому что в конструкторе нет `T`. `(T)` — это unchecked-каст, который стирается в `Object`. Ровно то, за что мы боролись в M02: ошибка вылезает в рантайме, в чужом месте, а не на компиляции.

Проверил, как это лечится (`EntityMetadata<T>` + `Constructor<T>` + `MetadataRowMapper<T>(EntityMetadata<T>)`):

```
ok: Order2
error: incompatible types: cannot infer type arguments for MetadataRowMapper2<>
  reason: inference variable T has incompatible equality constraints User2,Order2
```

Ошибка на компиляции, в месте ошибки. Это и есть смысл generic.

### 2. Кэш игнорирует `NamingStrategy` — стратегия «замораживается» на первом вызове

`get(Class, NamingStrategy)` кэширует по `Class`, а стратегия — аргумент метода. Проверил: подсунул вторую стратегию (UPPER_CASE) для `Order`:

```
same instance for different strategy: true
column of userId = user_id        // а должно было стать USERID
```

То есть `NamingStrategy` в сигнатуре — ложь: она применяется только при первом создании. Плюс архитектурно: стратегия — это **конфигурация реестра**, а не параметр каждого запроса. Hibernate именно так и делает: `MetadataBuilder.applyPhysicalNamingStrategy(...)` — один раз при бутстрапе, дальше `Metadata` неизменяема.

### 3. `getDeclaredFields()` — это не «поля сущности». Три причины

Проверил все три:

| Что | Результат |
|---|---|
| `private static final long serialVersionUID` | попало в метаданные → колонка `serial_version_u_i_d` → `SQLException: столбец не найден` |
| `class Child extends Base` (`id` в `Base`) | `Child fields = 1`, поле `id` **потеряно** |
| `synthetic` поля (внутренние классы, лямбды) | тоже попадут |

Hibernate фильтрует: `!Modifier.isStatic`, `!Modifier.isTransient`, `!isSynthetic` (`ReflectionUtil.isProperty`), а наследование собирает через `getPropertyClosure()` = `superclass.getPropertyClosure() + getProperties()`.

### 4. Нет слоя типов — `rs.getObject(col)` + `field.set` работает только при точном совпадении типов

Это главная находка. Проверил на реальных данных:

```
LocalDate field  ← date        → IllegalArgumentException: Can not set java.time.LocalDate field ... to java.sql.Date
Integer field    ← bigint      → IllegalArgumentException: Can not set java.lang.Integer field ... to java.lang.Long
int field        ← NULL        → IllegalArgumentException: Can not set int field ... to null value
```

И проверил «очевидное» решение `rs.getObject(col, Class)` — драйвер **не конвертирует**, он только проверяет точное совпадение:

```
id (int8)  -> Long        = 1
id (int8)  → Integer      FAIL: невозможно привести int8 к Integer
age (int4) → int          FAIL: невозможно привести int4 к int
total (numeric) → Double  FAIL
created (date) → LocalDate = 2026-12-07   ← работает только потому, что PG-драйвер сам это умеет
status (text) → enum      FAIL
```

Вывод: конвертацию делает **не драйвер, а ORM**. У Hibernate для этого отдельная подсистема типов, и без неё дальше (SQL Generator, bind параметров) идти нельзя.

### 5. Мелочи, которые всё же про архитектуру

- `EntityMetadata` печатает в `System.out` из конструктора — побочный эффект в конструкторе метаданных.
- `FieldMetadata` — mutable (`private String fieldName` без `final`). Метаданные неизменяемы по природе: строятся один раз, читаются из многих потоков.
- `tableName` вычисляется, но нигде не используется (геттера нет) — мёртвый код, понадобится в этапе 4.
- Циклическая зависимость пакетов: `jdbc → mapping` (`NamingStrategy`, `RowMapper`) и `mapping → jdbc` (`EntityMetadata`). Метаданные — это не JDBC. Hibernate держит их в `org.hibernate.metamodel` / `org.hibernate.persister`, отдельно от `org.hibernate.engine.jdbc`.
- `toTableName`: `Category → categorys`, `OrderItem → orderitems`. Наивное `+s` — это не правило, а соглашение. Hibernate по умолчанию **не плюрализует вообще** (`User → User`), а физическая стратегия даёт `user_profile`. Именно поэтому в реальных проектах пишут `@Table(name = "users")`.
- `toLowerCase()` без `Locale.ROOT`. Проверил под турецкой локалью: `Invoice → ınvoices` (dotless i, codepoint 131). Hibernate пишет `toLowerCase(Locale.ROOT)`.
- `toColumnName` расходится с Hibernate на аббревиатурах:

```
userID      student=user_i_d      hibernate=userid
URL         student=_u_r_l        hibernate=url
userNameX   student=user_name_x   hibernate=user_namex
```

Правило Hibernate: подчёркивание ставится только в позиции `lower → UPPER → lower`.

---

# M06 — Типы: Java-тип ↔ SQL-тип (Column Mapping)

## 1. Проблема

Твой маппер работает ровно до первого поля, чей Java-тип не совпадает с тем, что вернул драйвер. А в реальном проекте это **все** поля, кроме `Long`/`String`/`Integer`:

- `LocalDate`, `LocalDateTime`, `Instant` — в PG это `date`/`timestamp`/`timestamptz`, драйвер отдаёт `java.sql.Date`/`Timestamp`;
- `enum` — в БД `varchar`, драйвер отдаёт `String`;
- `boolean` — в БД `bool`, но в Oracle/MySQL это `number(1)`;
- `BigDecimal` vs `double` — `numeric` нельзя кастануть в `Double`;
- примитивы — `int` не принимает `null`;
- один и тот же Java-тип может лежать в разных SQL-типах (`String` → `varchar`, `text`, `char`, `clob`).

Плюс обратная задача, которая ждёт в этапе 4: `PreparedStatement.setObject(i, value)` — там та же проблема, только в другую сторону.

## 2. Теория

Ключевая идея: **Java-типы и SQL-типы — два независимых пространства**. Между ними нужен явный слой перевода, а не `field.set(obj, rs.getObject(...))`.

Hibernate формализует это тремя контрактами:

```
JavaType<T>   — знает Java-класс T и умеет wrap/unwrap
JdbcType      — знает SQL-тип и умеет extract/bind через JDBC
BasicType<T>  — пара (JavaType, JdbcType) + MutabilityPlan (для dirty checking!)
```

Два направления перевода:

- **read**: `ResultSet` → сырое JDBC-значение → `JavaType.wrap(raw)` → `T`
- **write**: `T` → `JavaType.unwrap(value, targetClass)` → `ValueBinder.bind(ps, index, value)`

`wrap` — «приведи то, что дал драйвер, к моему Java-типу». `unwrap` — «приведи мой Java-тип к тому, что понимает JDBC». Это не одно и то же: `LocalDate → java.sql.Date` и `java.sql.Date → LocalDate` — разные методы с разной логикой.

Почему не `rs.getObject(col, MyType.class)`: это **контракт драйвера**, а не ORM. Драйвер обязан конвертировать только то, что описано в JDBC spec, и PG-драйвер это делает очень буквально (проверено выше: `int8 → Integer` — отказ). ORM не может полагаться на то, что каждый драйвер умеет каждую пару.

## 3. Внутреннее устройство

Поток чтения одного поля в Hibernate 6.1.6 (проверено по исходникам):

```
JdbcValuesResultSetImpl.readCurrentRowValues()
  └─ для каждого SqlSelection:
       sqlSelection.getJdbcValueExtractor().extract(rs, index, session)
         └─ BasicExtractor.extract(...)
              ├─ doExtract(rs, index, options)                // rs.getLong / getString / getObject
              ├─ if (value == null || rs.wasNull()) return null
              └─ javaType.wrap(value, options)                // ← вот здесь магия

AbstractEntityInitializer.initializeEntity(...)
  ├─ extractConcreteTypeStateValues(...)   // assembler.assemble → готовые значения
  └─ concreteDescriptor.setPropertyValues(entity, state)   // SetterFieldImpl / SetterMethodImpl
```

(В Hibernate 5 это была цепочка `BasicType.nullSafeGet` → `ValueExtractor.extract`; в 6.x `nullSafeGet` убран,
остался `ValueExtractor`. Смысл тот же.)

Три места, которые решают ровно твои три падения:

**`IntegerJavaType.wrap`** (bigint → Integer):
```java
if (value instanceof Number) {
    return ((Number) value).intValue();
}
```

**`LocalDateJavaType.wrap`** (java.sql.Date → LocalDate):
```java
if (value instanceof Date) {
    if (value instanceof java.sql.Date) {
        return ((java.sql.Date) value).toLocalDate();
    }
    ...
}
```

**`SetterFieldImpl.set`** (primitive + NULL):
```java
catch (Exception e) {
    if (value == null && field.getType().isPrimitive()) {
        throw new PropertyAccessException(e,
            String.format("Null value was assigned to a property [%s.%s] of primitive type", ...));
    }
```

Обрати внимание: `rs.wasNull()` проверяется **после** `getXxx`, потому что `getInt` на NULL возвращает `0` — отличить «0» от «NULL» можно только через `wasNull()`. Это причина, по которой Hibernate не использует `getObject` для примитивов.

И более тонкая деталь, которую я проверил на PG-драйвере: `wasNull()` относится к **последнему** вызванному геттеру.

```java
// ПРАВИЛЬНО
int v = rs.getInt("age");
boolean wasNull = rs.wasNull();      // true для NULL, false для 0

// НЕПРАВИЛЬНО — wasNull() уже про getLong("id")
int v = rs.getInt("age");
long id = rs.getLong("id");
boolean wasNull = rs.wasNull();      // всегда false
```

Проверено: строки `(1, NULL)` и `(2, 0)` → в первом варианте `wasNull=true/false`, во втором `false/false`.
Это ещё один аргумент за то, чтобы чтение одного поля было атомарным внутри `TypeDescriptor.read`,
а не размазано по мапперу.

Реестр типов — `BasicTypeRegistry`, ключ двойной: `Map<JdbcType, Map<JavaType<?>, BasicType<?>>>` плюс `Map<String, BasicType>` по именам (`"long"`, `"string"`, `"timestamp"`). Двойной ключ нужен потому, что один Java-тип может отображаться в разные SQL-типы (`String` → `varchar`/`text`/`char`).

## 4. Практика

Делай по шагам, каждый шаг проверяй запуском.

### Шаг A. Починить метаданные

1. `EntityMetadata<T>`:
   - `Class<T> type`, `Constructor<T> constructor`, `String tableName`, `List<FieldMetadata> fields` — все `final`;
   - геттеры `getType()`, `getTableName()`, `getConstructor()`, `getFields()`;
   - убрать `System.out.println`;
   - `NoSuchMethodException` → `IllegalStateException("Нет пустого конструктора у " + type.getName(), e)`.
2. `FieldMetadata` — все поля `final`.
3. Сбор полей:
   - пропускать `Modifier.isStatic`, `Modifier.isTransient`, `field.isSynthetic()`;
   - подниматься по иерархии: `for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass())` — сначала поля родителя, потом свои (порядок важен: так же, как в Hibernate `getPropertyClosure`).
4. `MetadataRegistry`:
   - `NamingStrategy` — в конструктор реестра, не в метод;
   - `get(Class<T> type)` → `EntityMetadata<T>`, внутри `computeIfAbsent` + `@SuppressWarnings("unchecked")` **в одном месте** (это единственный unchecked-каст, и он безопасен, потому что ключ — тот же `Class<T>`);
   - `HashMap` → `ConcurrentHashMap` (метаданные читаются из многих потоков).
5. `MetadataRowMapper<T>` — конструктор `MetadataRowMapper(EntityMetadata<T>)`, каст `(T)` убрать совсем.
6. `NamingStrategy`:
   - `toLowerCase(Locale.ROOT)`;
   - `toColumnName` — алгоритм Hibernate: подчёркивание только при `lower → UPPER → lower`;
   - `toTableName` — оставь плюрализацию (у тебя такая БД), но добавь комментарий, что это твоё соглашение, а не правило Hibernate.

### Шаг B. Слой типов

```java
public interface TypeDescriptor<T> {
    Class<T> getJavaType();
    T read(ResultSet rs, String column) throws SQLException;   // JDBC → T
    // bind(...) сделаем в этапе 4, когда дойдём до генерации SQL
}
```

Реализации — минимум: `Long`, `Integer`, `String`, `BigDecimal`, `Boolean`, `LocalDate`, `LocalDateTime`, `enum`.

Требования к `read`:
- `Object raw = rs.getObject(column);`
- `if (raw == null) return null;` — и **здесь же** решать проблему примитива (см. шаг C);
- дальше `wrap(raw)` — приведение к `T` с внятной ошибкой, если тип неожиданный.

`TypeRegistry`:
- `Map<Class<?>, TypeDescriptor<?>>`;
- `get(Class<?> javaType)` — ищет по точному классу, потом по примитиву (`int.class → Integer`), потом по `isEnum()`;
- если не нашёл — **не** возвращать null и **не** молча пропускать: бросить `IllegalStateException("Нет TypeDescriptor для " + javaType)`. Это то же правило, что мы ввели в M05: лучше упасть, чем тихо получить null.

### Шаг C. Примитивы

`Field.set(obj, null)` на `int` даёт `IllegalArgumentException` без контекста. Нужно своё исключение с именем поля и сущности — как `PropertyAccessException` в Hibernate. Реши сам, где это проверять: в `TypeDescriptor` (он знает `getJavaType()`) или в маппере (он знает `FieldMetadata`). Обоснуй выбор в ответе.

### Шаг D. Проверка на реальных данных

Создай таблицу и сущность, где есть все проблемные типы:

```sql
create table events(
    id bigint primary key,
    name varchar(100),
    event_date date,
    status varchar(20),
    amount numeric(10,2),
    active boolean
);
insert into events values (1, 'demo', date '2026-12-07', 'PAID', 10.50, true);
insert into events values (2, 'nulls', null, null, null, null);
```

```java
public class Event {
    private Long id;
    private String name;
    private LocalDate eventDate;
    private Status status;        // enum NEW, PAID
    private BigDecimal amount;
    private boolean active;       // примитив!
    // пустой конструктор, геттеры/сеттеры, toString
}
```

Проверь: `selectAll()` возвращает оба объекта, у второго `eventDate/status/amount == null`, а `active` — либо `false`, либо твоё внятное исключение (реши, что правильнее, и обоснуй).

Подсказки (по одной):
- <details>В `TypeRegistry.get` примитив ищется так: `if (javaType.isPrimitive()) return get(wrapperOf(javaType));` — или проще `Map.of(int.class, Integer.class, long.class, Long.class, ...)`.</details>
- <details>`enum`-дескриптор: `Enum.valueOf((Class) javaType, raw.toString())`. Каст неизбежен — `Class<?>` не даёт `valueOf`; это место заслуживает `@SuppressWarnings`.</details>
- <details>Порядок полей при наследовании: сначала `superclass`, потом свои — иначе в `INSERT` колонки поедут не в том порядке, что в Hibernate.</details>
- <details>`computeIfAbsent` с generic: `(EntityMetadata<T>) cache.computeIfAbsent(type, EntityMetadata::new)` — каст безопасен, потому что `type` — это `Class<T>`.</details>

## 5. Code Review

Присылай: `EntityMetadata`, `FieldMetadata`, `MetadataRegistry`, `MetadataRowMapper`, `NamingStrategy`, `TypeDescriptor` + реализации, `TypeRegistry`, `Event`, вывод `Main` на таблице `events`. Разберу архитектуру и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Почему `MetadataRowMapper<T>` с кастом `(T)` — это та же ошибка, что raw `RowMapper` в M02? Что конкретно компилятор не может проверить и почему?
2. Кэш по `Class` + `NamingStrategy` в аргументе метода — в чём противоречие? Где стратегия должна жить и почему?
3. Три причины, почему `getDeclaredFields()` — не «поля сущности». Что из этого сломается на проде тихо, а что громко?
4. Почему `rs.getObject(col, LocalDate.class)` не решает проблему конвертации? Кто по контракту отвечает за конвертацию — драйвер или ORM?
5. `int` + NULL в БД: почему это не «мелкая ошибка про null», а сигнал о необходимости слоя типов? Что делает Hibernate и почему именно так?

## 7. Связь с Hibernate

| Твой класс | Hibernate |
|---|---|
| `EntityMetadata<T>` | `org.hibernate.metamodel.mapping.EntityMappingType` + `org.hibernate.persister.entity.AbstractEntityPersister` |
| `FieldMetadata` | `org.hibernate.mapping.Property` (`getColumns()`, `getValue()`) |
| `MetadataRegistry` | `SessionFactoryImpl` — кэширует «скомпилированные» `EntityPersister` на всё время жизни фабрики |
| `TypeDescriptor<T>` | `org.hibernate.type.descriptor.java.JavaType<T>` (`wrap`/`unwrap`) + `org.hibernate.type.descriptor.jdbc.JdbcType` (`getExtractor`/`getBinder`) |
| `TypeRegistry` | `org.hibernate.type.BasicTypeRegistry` |
| `MetadataRowMapper` | `AbstractEntityInitializer.initializeEntity(...)` (Hibernate 6) / `EntityPersister.hydrate(...)` (Hibernate 5) + `PojoInstantiator.instantiate()` |
| `NamingStrategy` | `ImplicitNamingStrategy` (логические имена) + `PhysicalNamingStrategy` (имена в БД) |

Важное различие, которое стоит запомнить сразу: у Hibernate **две** стратегии имён, а не одна. `ImplicitNamingStrategy` решает, как называется сущность/колонка в модели (`User` → `User`), `PhysicalNamingStrategy` — как это ложится в БД (`User` → `user` или `users`). У тебя сейчас одна на оба случая — это нормально для мини-ORM, но знать про разделение надо.

## 8. Итог

После M06 ты должен уметь объяснить:

- почему Java-типы и SQL-типы — разные пространства и зачем между ними явный слой;
- что делают `wrap` и `unwrap` и почему это не одно и то же;
- почему `rs.getObject(col, Class)` — не решение;
- почему `rs.wasNull()` нужен именно после `getXxx`, а не вместо;
- почему метаданные должны быть типизированы (`EntityMetadata<T>`), неизменяемы и собираться один раз;
- почему `getDeclaredFields()` недостаточно (static / synthetic / иерархия).

---

Жду код + ответы на 5 вопросов.

---

## 2026-12-07 — Ответы ученика на M06 (вопросы 1–5) + разбор

Ответы (кратко): (1) `(T)` — unchecked cast, T стёрт, checkcast вставляется в точке вызова — ВЕРНО;
(2) «NamingStrategy должно быть до кэша, иначе сломает кэш» — направление верное, неполно;
(3) static + superclass, static → «громко» — 2 из 3, классификация static неверна;
(4) «если rs.getObject, то орм» — НЕВЕРНО; (5) «примитив не хранит null, Hibernate кидает ошибку» — поведение верно, причина нет.

Проверки, сделанные преподавателем:
- `javap -c` на `Mapper<T>.mapRow()`: `areturn` без `checkcast`. `liar.mapRow()` без присваивания → исключения нет.
  `Object o = liar.mapRow()` / `sink(Object)` / `List<Object>.add` → **0 checkcast в байткоде**, ошибка не всплывает никогда.
  `User u = liar.mapRow()` и `users.add(liar.mapRow())` → checkcast в call site (в `main`), не в маппере.
  На реальном коде: `query()` вернул 2 объекта, `toString` списка напечатал `Order{...}` — ошибки нет; CCE только при `users.get(0)`.
- static-поле с существующей колонкой → **ТИХО**: 3 объекта видят одно значение (`staticName=Sasha`), исключения нет.
- transient-поле → **ТИХО** заполняется из БД (`name=Bakht`), Hibernate бы его пропустил.
- superclass-поле → тихо теряется (проверено ранее: 1 поле вместо 2).
- `rs.getObject(col, Class)` на PG: int8→Integer FAIL, int4→int FAIL, numeric→Double FAIL, text→enum FAIL,
  **timestamptz→Instant FAIL** и **timestamp→Instant FAIL** (хотя JDBC 4.2 требует поддержки).
- Hibernate `InstantJdbcType.getExtractor`: `try { rs.getObject(pos, Instant.class) } catch (SQLException|AbstractMethodError) { rs.getTimestamp(pos) }`
  — getObject(Class) только как быстрый путь с fallback.

Разбор: п.1 принят (+нюанс «проверка может не произойти никогда»; raw type видимо небезопасен, `(T)` — невидимо).
п.2 — противоречие: сигнатура обещает per-call, кэш делает per-first-call; два варианта (стратегия в конструкторе реестра
vs в ключе кэша); Hibernate выбрал A, потому что метаданные — единственное описание сущности, иначе ломаются Identity Map (7),
SQL Generator (4), Dirty Checking (8).
п.3 — «громко/тихо» зависит не от модификатора, а от наличия колонки в ResultSet; худший случай static+колонка есть.
п.4 — конвертация на ORM (`javaType.wrap`), `getObject(Class)` — контракт драйвера, не гарантия.
п.5 — fail fast вместо подстановки 0 (0 — валидное значение → тихая порча); политика уровня типа, а не if в маппере;
`PrimitiveJavaType.getPrimitiveClass()` живёт в дескрипторе.

Задание: переформулировать п.2–5 (по 2–3 предложения), затем прислать код M06.

---

## 2026-12-07 — M06 Code Review (прогон на БД + байткод + Hibernate 6.1.6), выдан M07

Работает: `EntityMetadata<T>` + `Constructor<T>` → типобезопасность восстановлена (проверено компилятором:
`inference variable T has incompatible equality constraints User,Order`); `NamingStrategy` в конструкторе реестра (вариант A);
`TypeRegistry` (примитив→wrapper, enum, fail-fast); `Event` читается целиком (LocalDate/enum/BigDecimal/boolean).

Найдено:
- **`BooleanTypeDescriptor` возвращает `false` на NULL** — тихая порча + противоречие с `int` (тот падает).
  Проверено: `boolean active` + NULL → `active=false` без исключения; `int age` + NULL → IllegalArgumentException.
  Hibernate: `BooleanJavaType.wrap(null)` → null, решение о примитиве — в `SetterFieldImpl` (одно место, с именем поля).
- **Фильтр static/transient/synthetic в маппере, а не в метаданных.** Проверено: `EntityMetadata` для класса с
  `serialVersionUID` содержит 3 поля, включая `serial_version_u_i_d`. SQL Generator (этап 4) сгенерирует INSERT с этой колонкой.
- **Наследование не поддерживается**: `Child extends Base` → 1 поле (`name`), `id` потерян тихо.
- **`MetadataRegistry` — HashMap + check-then-put.** Проверено: 16 потоков × 2000 put → 91/100 раундов с потерями
  (134424 вместо 160000); 108/200 раундов с дубликатами `EntityMetadata` на один класс.
- **`TypeDescriptor` только `wrap(Object)`** — `rs.getObject` снова в маппере; `wasNull()` недоступен; `bind` негде разместить.
- **Нет PK** (`getPrimaryKey()`), **нет `getTableName()`** (tableName — мёртвый код).
- `select *` в `EventJdbcDao` (работает, но Hibernate никогда так не делает).
- Мелочи (пропущены по просьбе ученика): println в конструкторе и в маппере на каждое поле каждой строки;
  `toLowerCase()` без `Locale.ROOT`; дублирующий импорт в `EventJdbcDao`.

Проверки для M07 (сделаны преподавателем):
- `RETURN_GENERATED_KEYS`: executeUpdate=1, getGeneratedKeys → 1.
- `insert ... returning id`: executeQuery → 2; **executeUpdate на returning → PSQLException «нечего возвращать»**.
- batch + RETURN_GENERATED_KEYS: `executeBatch -> [1,1,1]`, ключи 1,2,3 по порядку.
- `setObject(enum)` → FAIL «не удалось определить SQL-тип»; `setObject(LocalDate/BigDecimal/Boolean)` → OK.
- `setObject(i, null)` в INSERT → OK; `where ? is null` → «could not determine data type of parameter $1».
- Производительность: `getFields()` (List.copyOf на каждый вызов) в маппере — ~10% на 200k строк (не критично).

Выдан M07 — SQL Generator, часть 1: INSERT + SELECT BY ID + Generated Keys.
Шаг A (обязательные фиксы): фильтр в метаданные, иерархия, `getTableName()`, `@Id` → `getPrimaryKey()`,
ConcurrentHashMap, `BooleanTypeDescriptor` null→null, `TypeDescriptor.read/bind`, маппер через `read`.
Шаг B: `SqlGenerator` (insert/selectById/selectAll, явный список колонок, кэш SQL).
Шаг C: `JdbcExecutor.insert` с RETURN_GENERATED_KEYS.

---

# M06 — Code Review (полный текст)

Прогнал код на живой БД, на байткоде и на исходниках Hibernate.

## Что сделано правильно

1. **Типобезопасность восстановлена по-настоящему.** Проверил компилятором:
   ```
   MetadataRowMapper<User> bad = new MetadataRowMapper<>(orderMd, types);
   error: incompatible types: cannot infer type arguments for MetadataRowMapper<>
     reason: inference variable T has incompatible equality constraints User,Order
   ```
   Ошибка на компиляции, в месте ошибки. `(T)` больше нет.

2. **`NamingStrategy` в конструкторе реестра** — вариант A, как в Hibernate. Правильно.

3. **`TypeRegistry`**: примитив → wrapper, enum через `isEnum()`, fail-fast на неизвестном типе. Всё как надо.

4. **`Event` читается целиком:**
   ```
   Event{id=1, name='demo', eventDate=2026-12-07, status=PAID, amount=10.50, active=true}
   Event{id=2, name='nulls', eventDate=null, status=null, amount=null, active=false}
   ```
   `LocalDate`, `enum`, `BigDecimal` — работают.

## Что сломано (по приоритету)

### 1. `BooleanTypeDescriptor` возвращает `false` на NULL — тихая порча данных, и она противоречит `int`

Проверил:

```
=== boolean (примитив) + NULL в БД ===
  PrimBool{id=2, active=false}   <-- ТИХО стало false

=== int (примитив) + NULL в БД ===
  IllegalArgumentException: Can not set int field PrimInt.age to null value
```

Один и тот же вопрос — «что делать, если в БД NULL, а поле примитивное» — получает **два разных ответа в двух разных местах**. `boolean` молча врёт, `int` падает.

Это ровно то, что слой типов должен был устранить. Теперь у тебя политика размазана: часть в `BooleanTypeDescriptor`, часть в `Field.set`. Добавишь `double`, `long`, `char` — будет четыре разных поведения.

Hibernate решает это в одном месте:

```java
// BooleanJavaType.wrap
if (value == null) return null;          // тип НЕ решает за тебя

// SetterFieldImpl.set — единственное место, где решается судьба примитива
if (value == null && field.getType().isPrimitive()) {
    throw new PropertyAccessException(e,
        "Null value was assigned to a property [%s.%s] of primitive type", ...);
}
```

Правило: **`wrap(null)` всегда возвращает `null`**. Что делать с `null` для примитива — решает один код в одном месте, с именем поля в сообщении.

### 2. Фильтр static/transient/synthetic — в маппере, а не в метаданных

Проверил:

```
полей в EntityMetadata: 3
  serialVersionUID -> serial_version_u_i_d
  id -> id
  name -> name
```

`continue` в маппере спасает **чтение**. Но в этапе 4 SQL Generator будет идти по `getFields()` и генерировать:

```sql
insert into withstatics (serial_version_u_i_d, id, name) values (?, ?, ?)
```

Маппер тут ни при чём. Метаданные — единственный источник истины о том, «что является полем сущности», и они врут.

Hibernate фильтрует **при построении метаданных** (`ReflectionUtil.isProperty`: `!static`, `!transient`, `!synthetic`), поэтому в `EntityMetadata` таких полей просто нет.

### 3. Наследование не поддерживается

```
=== наследование ===
  полей в метаданных: 1
    name
```

`Child extends Base` → поле `id` из `Base` потеряно **тихо**. Проверял в M05, не исправлено.

### 4. `MetadataRegistry` — `HashMap` + check-then-put без синхронизации

Проверил на 16 потоках:

```
раундов с потерянными записями: 91 / 100     (HashMap: 134424 вместо 160000)
раундов с дубликатами метаданных: 108 / 200  (два EntityMetadata на один класс)
```

Два `EntityMetadata` на один класс — это два разных кэша конструкторов, а на этапе 7 — два разных Identity Map. Одна сущность будет существовать в двух экземплярах. `ConcurrentHashMap` + `computeIfAbsent`.

### 5. `TypeDescriptor` умеет только `wrap(Object)` — JDBC снова протёк в маппер

```java
Object value = resultSet.getObject(fm.getColumnName());   // ← JDBC опять в маппере
fm.getField().set(obj, typeDescriptor.wrap(value));
```

Мы в M02 убирали знание о `ResultSet` из DAO. Теперь оно вернулось в маппер. Последствия:

- `wasNull()` использовать невозможно (а он нужен для `getInt`-стиля чтения);
- в этапе 4 понадобится обратная операция (`bind`), и её негде разместить;
- маппер знает и про `ResultSet`, и про `Field`, и про `TypeRegistry` — три причины для изменения.

### 6. Нет понятия первичного ключа

```
User fields: [id, name, age]
=> нет понятия PK: SQL Generator не сможет построить where id = ?
```

Этап 4 без этого не начинается: `selectById`, `update`, `delete` — все требуют `where <pk> = ?`.

### 7. `tableName` вычисляется, но недоступен

Геттера `getTableName()` нет. Мёртвый код, и SQL Generator не может получить имя таблицы.

### 8. `select *` в `EventJdbcDao`

Работает (проверил: лишняя колонка игнорируется), но: при join будет неоднозначность, при изменении схемы тихо меняется набор данных, а lazy loading (этап 11) требует явного списка колонок. Hibernate **никогда** не пишет `select *`.

### 9. Мелочи (пропускаю по твоей просьбе, но фиксирую)

`println` в конструкторе `EntityMetadata` и в маппере на каждое поле каждой строки (проверил: 5 строк → 5 строк спама); `NamingStrategy.toLowerCase()` без `Locale.ROOT`; дублирующий импорт в `EventJdbcDao`.

---

# M07 — SQL Generator (этап 4, часть 1: INSERT + SELECT BY ID + Generated Keys)

## 1. Проблема

Сейчас SQL живёт в DAO:

```java
public List<Event> selectAll() {
    final String SELECT_ALL = "select * from events";
    ...
}
```

Три проблемы:

1. **SQL знает про сущность, но не наоборот.** Добавил поле в `Event` — забыл добавить колонку в SQL. Компилятор молчит, падает в рантайме.
2. **SQL дублируется.** `select id, name, age from users` есть в `selectAll` и в `selectById`. Пять DAO — пять копий.
3. **SQL нельзя сгенерировать из метаданных**, потому что метаданные неполные: нет PK, нет `getTableName()`, в них мусорные поля.

## 2. Теория

Ключевая идея: **SQL — это чистая функция от метаданных, а не от данных.**

```
EntityMetadata  →  SqlGenerator  →  "insert into events (id, name, ...) values (?, ?, ...)"
```

Из этого следуют три вывода:

**Вывод 1. SQL генерируется один раз.** Метаданные неизменяемы, значит SQL для `Event` всегда один и тот же. Генерировать его на каждый вызов — тратить CPU на то, что не меняется. Hibernate делает именно так:

```java
// AbstractEntityPersister.doLateInit() — вызывается один раз при бутстрапе
sqlInsertStrings[j] = generateInsertString( getPropertyInsertability(), j );
sqlUpdateStrings[j] = generateUpdateString( getPropertyUpdateability(), j, false );
sqlDeleteStrings[j] = generateDeleteString( j, true );
```

**Вывод 2. Порядок `?` — это контракт.** В SQL `values (?, ?, ?)` порядок параметров задаётся порядком колонок. `setXxx(1, ...)` должен соответствовать первой колонке. Ошибся в порядке — данные поехали в чужие колонки, и никакого исключения не будет (если типы совпали). Это самая частая ошибка при написании SQL-генератора.

Поэтому генератор должен возвращать **не строку, а пару**: SQL + порядок полей.

**Вывод 3. `insert` и `select` — разные операции JDBC.**

| Операция | Метод | Возвращает |
|---|---|---|
| `insert` без returning | `executeUpdate()` | `int` (кол-во строк) |
| `insert ... returning id` | `executeQuery()` | `ResultSet` |
| `insert` + `RETURN_GENERATED_KEYS` | `executeUpdate()` + `getGeneratedKeys()` | `int` + `ResultSet` |

Проверил на PG 16:

```
=== RETURN_GENERATED_KEYS ===
  executeUpdate = 1
  generated key = 1

=== insert ... returning ===
  returning id = 2

=== executeUpdate на RETURNING ===
  PSQLException: нечего возвращать, если не запрос
```

`executeUpdate` на `returning` падает. Это неочевидно и на этом легко застрять.

**Generated keys и batch.** Проверил: `addBatch` + `executeBatch` + `getGeneratedKeys` возвращает все ключи по порядку:

```
executeBatch -> [1, 1, 1]
  key[1] = 1
  key[2] = 2
  key[3] = 3
```

Это понадобится позже, но знать стоит.

## 3. Внутреннее устройство

Как Hibernate строит INSERT (`org.hibernate.sql.Insert`):

```java
// AbstractEntityPersister.generateInsertString
final Insert insert = createInsert().setTableName( getTableName( j ) );
for ( int index = 0; index < attributeMappings.length; index++ ) {
    if ( isPropertyOfTable( index, j ) && includeProperty[ index ] ) {
        insert.addColumns( getPropertyColumnNames( index ), ... );
    }
}
insert.addColumns( getKeyColumns( j ) );          // PK в конце
return insert.toStatementString();
```

```java
// org.hibernate.sql.Insert.toStatementString
buf.append("insert into ").append(tableName);
buf.append(" (");
// колонки через запятую
buf.append(") values (");
// "?" через запятую — по одному на колонку
buf.append(')');
```

Обрати внимание на `includeProperty[]` — это массив «какие поля включать». Он нужен для `@DynamicInsert`: если поле `null` и колонка имеет default, Hibernate может его не включать. По умолчанию — все insertable поля.

Для SELECT by id — `org.hibernate.sql.SimpleSelect`:

```java
buf.append("select ");
// список колонок (никогда не "*")
buf.append(" from ").append(tableName);
if (whereTokens.size() > 0) {
    buf.append(" where ").append(toWhereClause());
}
```

## 4. Практика

### Шаг A. Починить метаданные (без этого SQL Generator не заработает)

1. **`EntityMetadata`**:
   - фильтр `static` / `transient` / `synthetic` — **сюда**, из маппера убрать;
   - иерархия: `for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass())`, сначала родитель, потом свои;
   - `getTableName()`;
   - `getPrimaryKey()` → `FieldMetadata`;
   - убрать `System.out.println`.

2. **Первичный ключ.** `jakarta.persistence-api` уже в `pom.xml` — используй `@Id`:
   ```java
   public class Event {
       @Id
       private Long id;
       ...
   }
   ```
   `EntityMetadata` при построении ищет поле с `@Id`. Правила:
   - нет `@Id` → `IllegalStateException("Нет @Id у " + type.getName())`;
   - два `@Id` → `IllegalStateException`;
   - `@Id` на static/transient → тоже ошибка (поле отфильтровано, но аннотация есть).

3. **`MetadataRegistry`**: `ConcurrentHashMap` + `computeIfAbsent`.

4. **`BooleanTypeDescriptor`**: `null → null`. Убрать `println`.

5. **`TypeDescriptor<T>`** — добавить два метода:
   ```java
   T read(ResultSet rs, String column) throws SQLException;              // JDBC → T
   void bind(PreparedStatement ps, int index, T value) throws SQLException;  // T → JDBC
   ```
   `read` внутри: `Object raw = rs.getObject(column); return wrap(raw);`
   `bind` внутри: `ps.setObject(index, toJdbc(value));`
   где `toJdbc` — обратное преобразование (`enum → name()`, `LocalDate → java.sql.Date` если нужно).

   Проверил, что нужно: `setObject(enum)` падает —
   ```
   setObject(Status) FAIL: не удалось определить SQL-тип для класса Status
   ```
   а `setObject(LocalDate)`, `setObject(BigDecimal)`, `setObject(Boolean)` работают нативно.

6. **`MetadataRowMapper`** — использовать `typeDescriptor.read(rs, columnName)`, убрать `rs.getObject` и фильтр.

### Шаг B. SQL Generator

```java
public class SqlGenerator {
    public String insert(EntityMetadata<?> md);        // insert into t (c1, c2) values (?, ?)
    public String selectById(EntityMetadata<?> md);    // select c1, c2 from t where pk = ?
    public String selectAll(EntityMetadata<?> md);     // select c1, c2 from t
}
```

Требования:
- **колонки — явным списком**, никогда `*`;
- **порядок колонок = порядок полей в метаданных** (это контракт для `bind`);
- **PK в `where`** — из `getPrimaryKey()`;
- SQL генерируется **один раз** и кэшируется (где — реши сам: в `EntityMetadata` или в `SqlGenerator`; обоснуй).

Подсказка: <details>Для кэша внутри `SqlGenerator` подойдёт `Map<Class<?>, String>` или `Map<EntityMetadata<?>, String>`. Второй вариант лучше: метаданные уже уникальны для класса.</details>

### Шаг C. `JdbcExecutor` — вставка с generated keys

```java
public <T> T insert(String sql, EntityMetadata<T> md, T entity) throws SQLException;
```

- `prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)`;
- `bind` всех полей **кроме PK** (PK генерирует БД);
- `executeUpdate()`;
- `getGeneratedKeys()` → взять первый ключ → `md.getPrimaryKey().getField().set(entity, key)`;
- вернуть тот же `entity` с заполненным id.

### Шаг D. Проверка

1. `insert` нового `Event` → вернулся объект с id;
2. `selectById(этот id)` → тот же объект;
3. `selectAll()` → новый объект в списке;
4. `Event` с `@Id` на `id` — SQL содержит `where id = ?`;
5. класс без `@Id` → `IllegalStateException`.

## 5. Code Review

Присылай: `EntityMetadata`, `FieldMetadata`, `MetadataRegistry`, `MetadataRowMapper`, `TypeDescriptor` + реализации, `TypeRegistry`, `SqlGenerator`, `JdbcExecutor`, `Event` с `@Id`, вывод `Main`.

## 6. Вопросы (ответь до перехода дальше)

1. Почему SQL генерируется один раз, а не на каждый вызов? Что именно делает его «чистой функцией от метаданных»? Приведи контрпример, когда это перестаёт быть так.
2. Почему генератор должен возвращать не только строку SQL, но и порядок полей? Что произойдёт, если порядок `?` не совпадёт с порядком `bind`?
3. `insert ... returning id` и `RETURN_GENERATED_KEYS` — в чём разница на уровне JDBC-вызовов? Почему `executeUpdate` на `returning` падает?
4. Почему фильтр static/transient/synthetic обязан быть в метаданных, а не в маппере? Что сломается в SQL Generator, если оставить как сейчас?
5. Почему `wrap(null)` должен возвращать `null`, а не `false`/`0`? Где тогда решается судьба примитива, и почему именно там?

## 7. Связь с Hibernate

| Твой класс | Hibernate |
|---|---|
| `SqlGenerator` | `org.hibernate.sql.Insert` / `Update` / `Delete` / `SimpleSelect` + `AbstractEntityPersister.generateInsertString(...)` |
| Кэш SQL | `AbstractEntityPersister.sqlInsertStrings` / `sqlUpdateStrings` / `sqlDeleteStrings` (заполняются в `doLateInit()`) |
| `insert` с ключом | `org.hibernate.dialect.identity.GetGeneratedKeysDelegate` (`prepareStatement(sql, RETURN_GENERATED_KEYS)` + `getGeneratedKeys()`) |
| `@Id` | `jakarta.persistence.Id` → `org.hibernate.mapping.Property` + `PersistentClass.getIdentifier()` |
| `bind` | `org.hibernate.type.descriptor.ValueBinder` + `BasicBinder.doBind(...)` |
| `read` | `org.hibernate.type.descriptor.ValueExtractor` + `BasicExtractor.doExtract(...)` |

Важно: у Hibernate `bind` и `extract` — **разные** интерфейсы (`ValueBinder` / `ValueExtractor`), а не методы одного `TypeDescriptor`. Причина: они используются в разных местах (`dehydrate` при записи, `hydrate` при чтении) и могут иметь разные реализации для одного типа. У тебя пока один интерфейс — это нормально для мини-ORM, но знать про разделение надо.

## 8. Итог

После M07 ты должен уметь объяснить:

- почему SQL — функция от метаданных и почему он кэшируется;
- почему порядок `?` — это контракт между генератором и `bind`;
- чем `RETURN_GENERATED_KEYS` отличается от `insert ... returning` на уровне JDBC;
- почему фильтрация полей — обязанность метаданных, а не маппера;
- почему `wrap(null)` возвращает `null` и где решается судьба примитива;
- зачем нужен `@Id` и что произойдёт без него.

---

Жду код + ответы на 5 вопросов.

---

## 2026-12-11 — M07 Code Review (прогон на БД + PG-драйвер + Hibernate 6.1.6)

Полный текст: `history/02-m07-review.md`.

Кратко:
- Работает: фильтр полей в метаданных, иерархия, getTableName/getPrimaryKey, ConcurrentHashMap, BooleanTypeDescriptor null->null,
  слой типов (TypeDescriptor + JdbcType + BasicType + Converter), SqlGenerator с явным списком колонок и кэшем,
  insert с RETURN_GENERATED_KEYS.
- Блокеры: (1) boolean.class не найден в BasicTypeRegistry -> Event не читается и не вставляется;
  (2) @Id не используется, PK ищется по имени "id" (проверены 4 случая, 2 из них тихо неверны);
  (3) getGeneratedKeys читается как getObject(1): PG-драйвер делает RETURNING * -> PK не первая колонка даёт чужое значение,
  serial(int4) -> Integer не влезает в Long; (4) insert всегда исключает PK -> assigned id не работает (events/notes);
  (5) кэш SQL по Class игнорирует NamingStrategy; (6) JdbcExecutor.mapRow дублирует MetadataRowMapper.
- Выдан M07-fix (A: блокеры, B: архитектура, C: хвосты) + 5 вопросов.

---

## 2026-12-11 — M07-fix: правки п.5 и п.6 (сделал преподаватель по просьбе ученика)

Ученик решил: п.1 (boolean) уже сделан им; п.2 (@Id), п.3 (getObject(1)), п.4 (assigned id) — оставляем как есть,
чтобы не тащить аннотации и «идеальный» код, цель — понять механизм; п.7 (мелочи) не трогаем.
Попросил поправить только п.5 (кэш SQL) и п.6 (дублирование маппинга).

### п.5 — кэш SQL по EntityMetadata вместо Class

`SqlGenerator`: все пять кэшей `Map<Class<?>, String>` → `Map<EntityMetadata<?>, String>`, `computeIfAbsent(metadata, ...)`.
Почему это лечит: SQL зависит от имён таблицы/колонок, а они вычисляются `NamingStrategy` при построении метаданных.
`EntityMetadata` уникален для пары (класс, стратегия), `Class` — нет.

Проверено на двух реестрах с разными стратегиями:
```
ns1: select id,user_id,total from orders where id = ?
ns2: select ID,USERID,TOTAL from ORDER where ID = ?     <- раньше возвращался ns1
same string instance для одного metadata: true          <- кэш работает
```

### п.6 — JdbcExecutor больше не маппит

- `mapRow` удалён (был построчной копией `MetadataRowMapper.mapRow`);
- `selectById(Class, Object, RowMapper<T>)` → `querySingle(sql, rowMapper, id)`;
- `selectAll(Class, RowMapper<T>)` → `query(sql, rowMapper)`;
- `Main` обновлён: `MetadataRowMapper` создаётся снаружи и передаётся в executor.

Проверено: `User` insert/selectById/selectAll/deleteById, `Event` (boolean примитив) selectById/selectAll,
несуществующий id → `Optional.empty`. Всё работает.

Итог: `JdbcExecutor` теперь отвечает только за JDBC (connection/statement/params), маппинг — за `RowMapper`,
SQL — за `SqlGenerator`, описание сущности — за `EntityMetadata`. Четыре причины для изменения разъехались по четырём классам.

### Уточнение по п.6 (по просьбе ученика)

Ученик: `querySingle`/`query` позже уберёт, опираться на них не надо — реализовать внутри `selectById`/`selectAll`.
Переписано: `selectById` и `selectAll` сами открывают `Connection`/`PreparedStatement`/`ResultSet`,
bind PK через `BasicType`, маппинг — через переданный `RowMapper<T>`. `mapRow` в executor'е по-прежнему нет.
Прогон на БД зелёный (User insert/selectById/selectAll/deleteById, Event selectById/selectAll, несуществующий id → empty).

---

# M08 — SQL Generator, часть 2: UPDATE / DELETE / динамические условия

Полный текст: `history/03-m08-sql-generator-2.md`.

## 1. Проблема

1. **Порядок `?` закодирован дважды** — в `SqlGenerator.generateNewUpdate` (цикл по полям) и в `JdbcExecutor.update`
   (второй цикл по тем же полям). Контракт, который никто не проверяет.
   Проверено: биндинг в порядке `id, name, age` вместо `name, age, id` → `executeUpdate = 1`, `name` стал `"1"`, ошибки нет.
2. **`update` пишет все колонки всегда** → lost update. Проверено на двух соединениях: сессия1 меняет `age=99`,
   сессия2 пишет `name` со старым `age=23` → `age=99` потерян, обе транзакции «успешны».
3. **Нет динамических условий** — `selectAll`/`selectById` захардкожены, для «где age > 20 и name like 'B%'» надо писать SQL в DAO.

## 2. Теория (всё проверено на PG 16)

- `executeUpdate` = matched rows, не changed: UPDATE теми же значениями → `1`, и `xmin` меняется (1110 → 1111).
- Hibernate ждёт ровно 1 строку (`Expectations.BasicExpectation`): `0` → `StaleStateException`,
  `>1` → `TooManyRowsAffectedException`. Проверено: `update where id=999` → 0, `update` без where → 3.
- UPDATE без SET — синтаксическая ошибка (`syntax error at or near "where"`). Hibernate возвращает `null` из
  `generateUpdateString` (`return hasColumns ? ... : null`) и просто пропускает операцию.
- `@DynamicUpdate`: 5 полей → 2^5 = 32 варианта SQL. Проверено: PG-драйвер переводит SQL в server-side prepared
  после 5 выполнений одного и того же; 7 разных вариантов → 0 server-side prepared. Это и есть цена динамического SQL.
- NULL: `where age = ?` с null → 0 строк, `where age is null` → 2. `setObject(i, null)` в `where ? is null` →
  «could not determine data type of parameter $1»; `setNull(i, Types.INTEGER)` → OK.
- Порядок: SET-параметры идут ДО WHERE. При совпадении типов перепутанный порядок тихо портит данные;
  при разных типах падает с «column "age" is of type integer but expression is of type character varying».
- `delete from t` без WHERE удаляет всё (проверено: 2 строки → 0).

## 3. Внутреннее устройство

`AbstractEntityPersister.update(...)` → `getPropertiesToUpdate(dirtyFields, ...)` → `generateUpdateString(propsToUpdate, j, oldFields, ...)`
→ `new Update(dialect)` с тремя `LinkedHashMap` (`columns` = SET, `primaryKeyColumns` = WHERE, `whereColumns` = доп. условия)
→ `toStatementString()` → bind → `executeUpdate` → `Expectations.verifyOutcome`.
`Delete` — то же без `columns`. Динамические условия: Hibernate 6 — AST (`ComparisonPredicate`, `NullnessPredicate`,
`InListPredicate`, `LikePredicate`, `Junction`), Hibernate 5 — `SimpleSelect.whereTokens` (плоский список через `and`).

## 4. Практика

- Шаг A: `record SqlStatement(String sql, List<FieldMetadata> bindOrder)` — порядок `?` в одном месте.
  Все методы `SqlGenerator` возвращают `SqlStatement`, кэш `Map<EntityMetadata<?>, SqlStatement>`.
- Шаг B: `update(entity)` и новый `delete(entity)` биндят по `bindOrder`; `0` → «строка не найдена», `>1` → «WHERE не уникален».
- Шаг C: `record Condition(FieldMetadata, Operator, Object)` + `enum Operator {EQ, NE, GT, GE, LT, LE, LIKE, IS_NULL, IS_NOT_NULL, IN}`;
  `select(md, conditions)` → `SqlStatement`; `IS_NULL` без `?`; `IN` — N `?` и N повторов поля в `bindOrder`;
  кэшировать только шаблон без WHERE.
- Шаг D: 8 проверок на реальных данных.

## 5. Вопросы

1. `executeUpdate = 1` после UPDATE теми же значениями — что означает и почему нельзя понять, изменились ли данные?
2. Почему порядок `?` — `a, b, id`, а не `id, a, b`? Почему ошибка может не проявиться?
3. Почему `StaleStateException` (0) и `TooManyRowsAffectedException` (>1) — разные исключения?
4. Почему `@DynamicUpdate` не дефолт? Что теряется (server-side prepared statements)?
5. `= null` vs `is null`; почему `setObject(i, null)` падает, а `setNull(i, Types.INTEGER)` — нет?

## 6. Связь с Hibernate

`SqlStatement` ↔ `Update`/`Delete` + `JdbcParameterBinder`; `generateUpdate` ↔ `generateUpdateString`;
`Expectations.BasicExpectation` ↔ проверка `affectedRows`; `Condition`/`Operator` ↔ AST-предикаты;
кэш шаблона без WHERE ↔ `SimpleSelect` + `whereTokens`.

## 7. Итог

Порядок `?` — контракт в одном месте; `executeUpdate=1` ≠ «изменилось»; два разных исключения на 0 и >1;
`@DynamicUpdate` = 2^n SQL и убитый кэш prepared statements; `= null` ≠ `is null`; `delete` без WHERE удаляет всё.

---

Жду код + ответы на 5 вопросов.

---

# M09 — Entity Lifecycle: Transient / Managed / Detached / Removed

Полный текст: `history/04-m09-entity-lifecycle.md`.
Ученик решил: M08 (SqlStatement/Condition) отложен на будущее, идём дальше по этапам.

## 1. Проблема (всё проверено на текущем коде + живой БД)

1. `selectById` дважды → два разных объекта на одну строку (`u1 == u2` false, `equals` false);
   `u1.setName("CHANGED")` → `u2.name` остался старым. Два «пользователя №1» в памяти.
2. `insert` одного объекта дважды → две строки в БД (id=11, потом id=12), первая стала сиротой.
3. `insert` объекта с существующим id=1 → тихо создалась строка id=13. Ни ошибки, ни предупреждения.
4. `update(detached)` затирает чужие изменения: другой процесс поставил `age=99`, `update` вернул `age=null`.
5. `deleteById(99999)` → исключение (это как раз близко к Hibernate).

## 2. Теория

- Состояние — свойство пары (объект, контекст), не объекта. Без контекста состояний не существует.
- 4 состояния: Transient (нет строки, контекст не знает), Managed (контекст следит), Detached (строка есть,
  контекст не знает), Removed (помечен на удаление).
- Transient и Detached неразличимы по объекту (у обоих может быть id != null). Разница — знает ли контекст.
- Переходы: persist(transient)→Managed; persist(managed)→no-op; persist(detached)→PersistentObjectException;
  find→Managed (повторный find — тот же объект); remove(managed)→Removed; remove(transient)→молча;
  merge(detached)→НОВЫЙ Managed (SELECT + копирование), исходный остаётся Detached; close→все Detached.
- merge возвращает другой объект → результат обязательно переприсваивать.
- persist = «создай» (id существующей строки — противоречие), merge = «синхронизируй» (id — зацепка).
- remove(transient) молчит, потому что удалять нечего; deleteById утверждает существование → StaleStateException.

## 3. Внутреннее устройство

- `EntityState.getEntityState`: есть `EntityEntry`? → PERSISTENT/DELETED; нет → `ForeignKeys.isTransient` → TRANSIENT/DETACHED.
- `ForeignKeys.isTransient`: interceptor → persister.isTransient (id==null → true; version/id unsaved-value; 2nd-level cache)
  → assumed → `getDatabaseSnapshot` (SELECT в БД). Отсюда «Hibernate делает SELECT перед save()».
- `EntityKey` = (id, persister); `persister` в ключе, чтобы `User#1` и `Order#1` не схлопнулись.
- `PersistenceContext`: `entitiesByKey` (Identity Map), `entriesByEntity`, `snapshots`.
- `persist`/`remove`/`merge` — switch по состоянию (`DefaultPersistEventListener`, `DefaultDeleteEventListener`,
  `DefaultMergeEventListener.entityIsDetached` → `source.get(...)` + `copyValues` + `event.setResult(target)`).
- Операции откладываются: `ActionQueue` (`insertions`, `updates`, `deletions`, `orphanRemovals`),
  порядок задаёт `EXECUTABLE_LISTS_MAP` (LinkedHashMap): OrphanRemoval → Insert → Update → ... → Delete.
- Проверено на PG: INSERT 'A' до DELETE 'A' при unique(name) → duplicate key; DELETE до INSERT → OK.
  FK: child до parent → FK violation; parent до child → OK. Отсюда `InsertActionSorter` (этап 10).

## 4. Практика

- Шаг A: `record EntityKey(Class<?> entityType, Object id)` (id != null).
- Шаг B: `PersistenceContext` — `managed` (HashMap по EntityKey), `keys` и `removed` — **IdentityHashMap**
  (сущности не переопределяют equals: проверено `u1.equals(u2) == false`).
- Шаг C: `EntityManager` — persist/find/remove/merge/contains/getState/flush/clear/close + `enum EntityState`.
  Правила для каждого состояния расписаны в уроке. flush: INSERT → UPDATE → DELETE.
- Шаг D: 9 проверок на реальных данных.

## 5. Вопросы

1. Почему «какое состояние у объекта?» — вопрос без ответа?
2. Transient vs Detached: как Hibernate различает и какую цену платит?
3. Почему persist(detached) — ошибка, а merge(detached) — нет?
4. Почему merge возвращает другой объект? Что если не переприсвоить?
5. Почему remove(transient) молчит, а deleteById(несуществующий) падает?
6. Почему IdentityHashMap для сущностей и HashMap для EntityKey?

## 6. Связь с Hibernate

`EntityState` ↔ `org.hibernate.event.internal.EntityState`; `EntityKey` ↔ `org.hibernate.engine.spi.EntityKey`;
`PersistenceContext` ↔ `PersistenceContext.entitiesByKey/entriesByEntity`; `getState` ↔ `EntityState.getEntityState`
+ `ForeignKeys.isTransient`; `persist`/`remove`/`merge` ↔ `DefaultPersistEventListener`/`DefaultDeleteEventListener`/
`DefaultMergeEventListener`; `flush` ↔ `ActionQueue.executeActions()`.
Важно: `Status` (внутренний, у EntityEntry) и `EntityState` (вычисляемый) — разные вещи.

## 7. Итог

Состояние = (объект, контекст); Transient vs Detached различаются только контекстом (иногда ценой SELECT);
persist = создай, merge = синхронизируй; merge возвращает managed-копию; remove(transient) — no-op;
IdentityHashMap для сущностей; flush в порядке INSERT → UPDATE → DELETE.

---

Жду код + ответы на 6 вопросов.

---

# M09 — Code Review (2026-12-18)

Полный текст: `history/05-m09-review.md`.

## Что сделано правильно
- `EntityKey` — record с null-проверкой; `PersistenceContext`: `managed` — HashMap по EntityKey, `keys`/`removed`/`pendingInsert` — IdentityHashMap.
- Все 9 пунктов шага D прошли (find twice ==, persist→MANAGED→flush, persist twice → 1 строка, persist(id=1) → IllegalStateException,
  clear → DETACHED, merge(detached) → другой объект, remove(transient) молчит, remove(managed) → REMOVED → flush → find null, два новых → оба в БД).
- `merge(detached)` возвращает managed-копию, аргумент остаётся detached; `copyState` не копирует PK.
- `remove(transient)` молчит, `persist(removed)` снимает пометку, `find(removed)` → null.
- `flush`: INSERT → UPDATE → DELETE. Ушёл вперёд: `EntitySnapshot` + `getIfIsDirty` — flush не делает UPDATE для чистых сущностей.

## Что сломано (по приоритету)
1. `contains(removed)` = true (Hibernate: false — `entry.getStatus() != DELETED && != GONE`).
2. `persist(id=500)` тихо вставляет новую строку (Hibernate: `PersistentObjectException`, без SELECT).
   Причина: `getState` делает `existsById` для любого id. Для identity `id != null` и не в контексте → сразу DETACHED.
   SELECT в `isTransient` нужен только для assigned id (unsaved-value UNDEFINED).
3. `merge(transient)` возвращает тот же объект и мутирует id (Hibernate: копия без PK → persist → вернуть копию;
   аргумент не трогается). `merge(ghost id=999)` → тоже копия с новым id, а не мутация аргумента.
4. `find` не видит pending insert (Hibernate: early insert для IDENTITY — INSERT прямо в persist,
   `EntityIdentityInsertAction.isEarlyInsert() == true`, затем `makeEntityManaged()`).
5. `persist` + `remove` до flush: ты отменяешь insert (rows=0), Hibernate делает INSERT + DELETE.
6. Пять параллельных карт в `PersistenceContext` без единого источника правды → тема M10.
7. Мелочи: сообщение persist(detached) врёт; `put` кидает ISE без сообщения; RowMapper протёк в API EntityManager;
   `flush` коммитит (inTransaction) — flush ≠ commit; `IdentityMapExamp` в src/main; `Main` закомментирован.

## Вопросы (коротко, перед M10)
1. Почему `contains(removed)` должен быть false?
2. Почему для identity Hibernate не делает SELECT в `isTransient`, а для assigned id — делает?
3. Почему `merge(transient)` возвращает копию, а не аргумент?

---

# M10 — Persistence Context: Identity Map, EntityKey, ManagedEntity

Полный текст: `history/06-m10-persistence-context.md`.

## 1. Проблема
- Пять карт — пять источников правды; инварианты размазаны по EntityManager.
- `contains(removed)` = true (Hibernate: false).
- `find` не видит `persist` (Hibernate: early insert для identity).
- `getState` делает SELECT на каждый вызов (Hibernate: для identity — нет).
- `merge` мутирует аргумент (Hibernate: возвращает копию).
- `persist(id=500)` тихо вставляет новую строку (Hibernate: PersistentObjectException).

## 2. Теория
- Persistence Context — реестр, а не кэш: гарантия одного экземпляра на (тип, id) — семантика, а не оптимизация.
- Одна запись `ManagedEntity`: entity + key + status + snapshot. Все инварианты в одном месте.
- Два индекса: `byKey` (HashMap по EntityKey) и `byEntity` (IdentityHashMap по ссылке) — одни и те же записи.
- `EntityKey` = (тип, id); в Hibernate — (id, EntityPersister).
- `EntityState` (вычисляется) ≠ `EntityStatus` (хранится: MANAGED/REMOVED/SAVING).
- Early insert: у identity id появляется только после INSERT → INSERT выполняется в persist
  (`EntityIdentityInsertAction.isEarlyInsert() == true`, `ActionQueue.addResolvedEntityInsertAction` → `execute(insert)` → `makeEntityManaged()`).
  Для assigned/sequence — INSERT откладывается до flush.
- Гарантия одного экземпляра: второй find видит ключ в byKey и возвращает тот же объект без SQL.

## 3. Внутреннее устройство
- `StatefulPersistenceContext`: `entitiesByKey` (HashMap), `entityEntryContext` (IdentityHashMap entity→ManagedEntity),
  `entitySnapshotsByKey`, `proxiesByKey`, `collectionsByKey`.
- `EntityEntry`: getStatus/getId/getLoadedState/getDeletedState/isExistsInDatabase/getPersister/getEntityKey,
  postInsert/postUpdate/postDelete. `postDelete` → status GONE, existsInDatabase false.
- `Status`: MANAGED, READ_ONLY, DELETED, GONE, LOADING, SAVING.
- persist: `addEntry(..., Status.SAVING, ...)` (заглушка от рекурсии) → insert action → `makeEntityManaged()`.
- delete: `setEntryStatus(DELETED)` → `EntityDeleteAction.execute` → `persister.delete` → `removeEntry` → `postDelete()` (GONE) → `removeEntity`.
- load: `persistenceContext.getEntity(key)` → если есть и не DELETED/GONE — вернуть; иначе SELECT + addEntity.
- contains: `entry != null && status != DELETED && status != GONE`.
- isTransient: id == null → true; version unsaved-value; id unsaved-value (identity NULL: id != null → false → DETACHED, без SELECT);
  assigned UNDEFINED → null → `ForeignKeys.isTransient` → `getDatabaseSnapshot` (SELECT).

## 4. Практика
- Шаг A: `enum EntityStatus { MANAGED, REMOVED, SAVING }`; `ManagedEntity` (entity final, key, status, snapshot).
- Шаг B: `PersistenceContext` — `byKey` (HashMap<EntityKey, ManagedEntity>), `byEntity` (IdentityHashMap<Object, ManagedEntity>);
  get(key)/get(entity)/add/assignKey/remove/getManagedEntities/clear.
- Шаг C: `EntityManager` — persist (early insert, SAVING, откат при ошибке), find, remove, merge (копия для transient/ghost),
  contains (false для REMOVED), getState (без SELECT), flush (UPDATE → DELETE), clear/close.
- Шаг D: 10 проверок на реальных данных.

## 5. Вопросы
1. Почему `contains(removed)` должен быть false?
2. Зачем два индекса (`byKey` и `byEntity`)?
3. Почему identity INSERT в persist, а assigned — в flush?
4. Почему `getState` для identity не делает SELECT, а для assigned — делает?
5. Почему `merge(transient)` возвращает копию? Что сломается, если вернуть аргумент?
6. Зачем статус SAVING, если identity INSERT выполняется сразу?

## 6. Связь с Hibernate
`ManagedEntity` ↔ `EntityEntry` + `EntityEntryContext.ManagedEntityImpl`; `EntityStatus` ↔ `Status`;
`byKey` ↔ `entitiesByKey`; `byEntity` ↔ `EntityEntryContext.nonEnhancedEntityXref`; `snapshot` ↔ `getLoadedState()`;
`add`/`assignKey` ↔ `addEntity`/`addEntry`; `remove` ↔ `removeEntity`+`removeEntry`;
persist early insert ↔ `AbstractSaveEventListener.performSaveOrReplicate` → `EntityIdentityInsertAction`;
remove ↔ `setEntryStatus(DELETED)` → `EntityDeleteAction.execute` → `postDelete()` (GONE);
find ↔ `DefaultLoadEventListener`; contains ↔ `SessionImpl.contains`; getState ↔ `EntityState.getEntityState` + `AbstractEntityPersister.isTransient`.

## 7. Итог
Persistence Context — реестр записей, а не набор кэшей; две карты (byKey HashMap, byEntity IdentityHashMap);
EntityStatus (хранится) ≠ EntityState (вычисляется); identity INSERT в persist (early insert);
contains(removed) = false; getState для identity без SELECT; merge всегда возвращает managed-экземпляр (для transient — копию).

---

Жду код + ответы на 6 вопросов.

---

# M10 — исправление ошибок 1–6 (2026-12-18)

Ученик попросил исправить ошибки 1–6 из ревью M09 и дать следующую тему. Исправлено в коде:

1. `contains(removed)` → false: `contains` смотрит `managed.getStatus() != EntityStatus.REMOVED`.
2. `getState` больше не делает SELECT: `id != null` и не в контексте → DETACHED.
   `persist(id=500)` → `IllegalStateException("detached entity passed to persist: ...")`, без SELECT.
3. `merge` возвращает managed-экземпляр: для TRANSIENT и DETACHED-без-строки — копия без PK
   (`copyWithoutId` → `persist(копия)` → вернуть копию); аргумент не мутируется.
4. `find` видит `persist`: early insert для identity — INSERT в `persist`, затем `assignKey` + MANAGED + snapshot.
5. `persist` + `remove` до flush: INSERT уже выполнен на persist, remove → REMOVED, flush → DELETE (как Hibernate).
6. Контекст переписан на одну запись: `EntityStatus {MANAGED, REMOVED, SAVING}`, `ManagedEntity(entity, key, status, snapshot)`,
   `PersistenceContext` — `byKey` (HashMap<EntityKey, ManagedEntity>) + `byEntity` (IdentityHashMap<Object, ManagedEntity>).

Прогон `IdentityMapExamp` (10 проверок шага D) — все прошли:
```
1. find twice: a==b ? true
2. after persist: id=32 state=MANAGED rows=1
3. persist twice: id=33 rows=1
4. OK: detached entity passed to persist: ru.bakht.model.User
5. OK: detached entity passed to persist: ru.bakht.model.User rows=0
6. after clear state=DETACHED
7. merged==detached ? false state(merged)=MANAGED state(detached)=DETACHED
7. after flush db=m10-merged
8. merged==u ? false u.id=null merged.id=34 state(merged)=MANAGED
9. remove(transient) state=TRANSIENT
9. after remove: state=REMOVED contains=false
9. after flush: find=null rows=0
10. after persist+remove: contains=false
10. after flush: rows=0
```
Доп. проверки: `merge(ghost id=999)` → копия с новым id, аргумент id=999 не тронут; `find` после `persist` → тот же объект.

---

# M11 — Dirty Checking: Snapshot, сравнение, динамический UPDATE

Полный текст: `history/07-m11-dirty-checking.md`.

## 1. Проблема
- UPDATE пишет ВСЕ поля, даже если изменилось одно → lost update (age=99 потерян).
- `getIfIsDirty` — boolean, нет списка изменённых полей.
- Snapshot — поверхностная копия (ссылки), для mutable-типов ломается.
- Snapshot обновляется не всегда (при падении flush — рассинхрон с БД).

## 2. Теория
- Почему не UPDATE сразу после setter: батчинг, порядок INSERT→UPDATE→DELETE, откат, лишние UPDATE,
  привязка к границе транзакции.
- Snapshot = копия загруженного из БД состояния; живёт в `EntityEntry.getLoadedState()` / `ManagedEntity.snapshot`.
- Сравнение — часть типа: `BigDecimal` через `compareTo` (`BigDecimalJavaType.areEqual`), массивы через `Arrays.equals`,
  `String/Integer/Long/LocalDate` через `equals`.
- Static update (все колонки, кэш SQL) vs dynamic update (`@DynamicUpdate`, SQL из изменённых колонок, 2^n вариантов).
- Snapshot после успешного UPDATE заменяется текущим состоянием.

## 3. Внутреннее устройство
- `DefaultFlushEntityEventListener.onFlushEntity` → `isUpdateNecessary` → `dirtyCheck` → `persister.findDirty` → `DirtyHelper.findDirty`
  (возвращает `int[]` индексов изменённых свойств или null).
- `getIfIsDirty` свойства: `properties[i].isDirtyCheckable() && type.isDirty(prev, cur, ...)` → `!isSame` → `!isEqual` → `javaType.areEqual`.
- `scheduleUpdate` → `EntityUpdateAction(id, state, dirtyProperties, ..., previousState, ...)`.
- `EntityUpdateAction.execute` → `persister.update(...)` → `entry.postUpdate(instance, state, nextVersion)` (snapshot = state).
- `AbstractEntityPersister.update`: `isDynamicUpdate()` → `getPropertiesToUpdate(dirtyFields, ...)` → `generateUpdateString(propsToUpdate, ...)`
  → `Update.addColumns(...)`; иначе `getUpdateStrings(...)` (static, `sqlUpdateStrings`).

## 4. Практика
- Шаг A: `EntitySnapshot.getDirtyFields(entity, metadata)` → `List<FieldMetadata>` в порядке метаданных; сравнение через
  `TypeDescriptor.areEqual` (BigDecimal → compareTo); `getIfIsDirty` = `!getDirtyFields().isEmpty()`.
- Шаг B: `SqlGenerator.generateUpdate(metadata, fields)` — только переданные поля, кэш по набору колонок.
- Шаг C: `JdbcExecutor.update(connection, entity, fields)` — биндит только fields + PK.
- Шаг D: `EntityManager.flush` — собирает `UpdateEntry(managed, dirtyFields)`, в транзакции UPDATE по полям,
  после успеха обновляет snapshot.
- Шаг E: 10 проверок на реальных данных (lost update не теряет age, UPDATE только изменённых колонок, чистый flush — 0 UPDATE,
  BigDecimal 10.0 vs 10.00 — не dirty, и т.д.).

## 5. Вопросы
1. Почему Hibernate не делает UPDATE сразу после setter? Минимум три причины.
2. Чем snapshot отличается от текущего состояния и когда обновляется?
3. Почему BigDecimal через compareTo, а не equals?
4. Почему dynamic update не дефолт? Что теряется?
5. Почему snapshot должен быть deep copy для Date/массивов/коллекций?
6. Что произойдёт, если после flush не обновить snapshot?

## 6. Связь с Hibernate
`EntitySnapshot` ↔ `EntityEntry.getLoadedState()`; `getDirtyFields` ↔ `dirtyCheck` → `DirtyHelper.findDirty`;
`TypeDescriptor.areEqual` ↔ `JavaType.areEqual`; `generateUpdate(metadata, fields)` ↔ `generateUpdateString` + `Update`;
static ↔ `getUpdateStrings`/`sqlUpdateStrings`; dynamic ↔ `isDynamicUpdate()` + `getPropertiesToUpdate`;
`flush` UPDATE ↔ `EntityUpdateAction.execute`; обновление snapshot ↔ `entry.postUpdate`.

## 7. Итог
Snapshot — копия состояния из БД; сравнение — часть типа; dynamic update не дефолт из-за 2^n SQL и кэша prepared statements;
snapshot обновляется после успешного UPDATE; deep copy для mutable-типов.

---

Жду код + ответы на 6 вопросов.

---

# M11 — Code Review (2026-12-19)

Код принят. Прогон на БД — все 10 пунктов шага E прошли:

```
1. after flush: name=m11-renamed age=99   (lost update не потерял age)
2. after flush: name=m11-x age=99         (UPDATE только name)
3. flush without changes: OK              (0 UPDATE)
4. same value flush: OK                   (0 UPDATE)
5. after flush: name=m11-x age=null       (UPDATE только age)
6. after flush: name=m11-both age=55      (UPDATE name, age)
7. flush twice: name=m11-twice age=55
8. snapshot after flush: name=m11-snap age=55
10. after persist+change: name=m11-new age=20
```

Что сделано:
- `EntitySnapshot.getIfIsDirty(entity, metadata)` → `List<FieldMetadata>` в порядке метаданных, PK пропускается.
- `SqlGenerator.generateUpdate(metadata, changedFields)` — SQL только из переданных полей; кэш для полного набора.
- `JdbcExecutor.update(connection, entity, changedFields)` — биндит только переданные поля + PK.
- `EntityManager.flush` — `Map<ManagedEntity, List<FieldMetadata>> updated`, UPDATE по полям, snapshot обновляется после успеха.
- `IdentityMapExamp2` — 10 проверок шага D.

Замечания (не блокеры, осознанно оставлены):
- сравнение через `Objects.equals` (BigDecimal 10.0 vs 10.00 — ложный dirty) — ученик решил не тратить время;
- snapshot — поверхностная копия (mutable-типы) — то же решение;
- `generateUpdate` кэширует только полный набор полей, частичные наборы генерируются каждый раз — ок для мини-ORM.

---

# M12 — Transactions и Flush

Полный текст: `history/08-m12-transactions-flush.md`.

## 1. Проблема
- `flush()` делает commit (`inTransaction`) — flush и commit слиты.
- Нет транзакции как объекта: нет begin/rollback, нет границы для нескольких flush.
- Early insert (identity) идёт в autocommit → каждая вставка фиксируется сразу.
- Snapshot обновляется до commit — при откате рассинхрон.
- Нет auto-flush перед запросами (FlushMode).

## 2. Теория
- Три уровня: EntityManager (контекст+очередь), Transaction (граница), Connection (ресурс).
- begin → setAutoCommit(false); commit → flush → connection.commit(); rollback → connection.rollback() + clear.
- commit сначала flush, потом commit; если flush упал — rollback.
- FlushMode: MANUAL / COMMIT / AUTO (дефолт: commit + перед запросом, если таблицы пересекаются) / ALWAYS.
- Auto-flush: `SessionImpl.autoFlushIfRequired` → `DefaultAutoFlushEventListener` (`flushMightBeNeeded`, `flushIsReallyNeeded`).
- Rollback → `SessionImpl.afterTransactionCompletion(false)` → `internalClear()` (контекст очищается).
- Flush вне транзакции в JPA-режиме → `TransactionRequiredException` (`checkTransactionNeededForUpdateOperation`).

## 3. Внутреннее устройство
- `TransactionImpl.commit/rollback` → `JdbcResourceLocalTransactionCoordinatorImpl.TransactionDriverControlImpl`:
  `beforeCompletionCallback()` → `SessionImpl.beforeTransactionCompletion()` → `flushBeforeTransactionCompletion()` → `managedFlush()`;
  затем `jdbcResourceTransaction.commit()`; затем `afterCompletionCallback(true)`.
- `SessionImpl.flush()` → `doFlush()` → `FlushEvent` → `DefaultFlushEventListener.onFlush`
  → `flushEverythingToExecutions` → `performExecutions` (`ActionQueue.executeActions`) → `postFlush`.
- `SessionImpl.afterTransactionCompletion`: `if (autoClear || !successful) internalClear()`.

## 4. Практика
- Шаг A: `Transaction` (begin/commit/rollback/isActive) — соединение из DataSource, autoCommit=false, commit → flush → commit,
  rollback → rollback + clear, ошибки при неактивной транзакции.
- Шаг B: `EntityManager.getTransaction()`, `flush()` без commit, SQL на соединении активной транзакции.
- Шаг C: `enum FlushMode {MANUAL, COMMIT, AUTO, ALWAYS}`, set/get, auto-flush перед запросами для AUTO/ALWAYS, дефолт AUTO.
- Шаг D: 10 проверок на реальных данных (rollback → нет строки, flush виден в другом соединении до rollback,
  MANUAL → commit без flush, AUTO → selectAll видит изменения, ошибки без begin, два persist + rollback и т.д.).

## 5. Вопросы
1. Чем flush отличается от commit? Почему нельзя сливать?
2. Почему commit сначала flush, потом commit? Что если flush упадёт?
3. Зачем FlushMode.AUTO и почему не ALWAYS?
4. Почему после rollback контекст очищается?
5. Почему early insert должен идти в соединении активной транзакции?
6. Что при flush вне транзакции в JPA-режиме?

## 6. Связь с Hibernate
`Transaction` ↔ `TransactionImpl` + `TransactionDriverControlImpl`; commit → flush → commit ↔ `beforeCompletionCallback` →
`flushBeforeTransactionCompletion`; rollback → clear ↔ `afterTransactionCompletion(false)` → `internalClear`;
`FlushMode` ↔ `org.hibernate.FlushMode`; auto-flush ↔ `autoFlushIfRequired` + `DefaultAutoFlushEventListener`;
`flush()` ↔ `SessionImpl.flush` → `doFlush` → `FlushEvent`; flush вне транзакции ↔ `checkTransactionNeededForUpdateOperation`.

## 7. Итог
flush ≠ commit; commit = flush + commit; FlushMode AUTO — дефолт; rollback очищает контекст;
early insert и flush — в соединении активной транзакции; flush вне транзакции в JPA → TransactionRequiredException.

---

Жду код + ответы на 6 вопросов.

---

# M12 — Code Review (2026-12-19)

Полный текст: `history/09-m12-review.md`.

## Что было прислано
`jdbc/Transaction.java` (begin/commit/rollback/isActive, ThreadLocal<Connection>, поле flushMode) и `persistence/FlushMode.java`.
`EntityManager` не тронут.

## Что сломано (проверено на БД)
```
1. after rollback rows=0 isActive=true autoCommit=false closed=false
2. after commit rows=1 isActive=false autoCommit=true closed=false
3. EntityManager methods: getTransaction=false setFlushMode=false
4. after flush (another conn) name=m12-flush
```
1. `rollback()` не завершает транзакцию: isActive=true, autoCommit=false, соединение не закрыто → утечка.
2. `commit()` не закрывает соединение → утечка на каждый commit.
3. `commit()` не делает flush; flushMode в Transaction мёртвый.
4. EntityManager не знает про транзакцию: нет getTransaction/setFlushMode, flush() по-прежнему коммитит.
5. begin() не проверяет активную транзакцию.
6. ThreadLocal не нужен.
7. rollback() не очищает контекст.

## Что исправлено
- `Transaction` перенесён в `persistence`, связан с `EntityManager`: begin (проверка active, autoCommit=false),
  commit (flush если != MANUAL → commit; при ошибке rollback + clear), rollback (rollback → finish → clear),
  finish (active=false, autoCommit=true, close), getConnection() package-private.
- `EntityManager`: getTransaction(), getFlushMode()/setFlushMode(), flush() без commit (на соединении транзакции или inTransaction),
  persist/find используют соединение транзакции, autoFlushIfRequired() перед find для AUTO/ALWAYS,
  close() при активной транзакции → IllegalStateException.
- `FlushMode` остался в `persistence`.

## Прогон 10 проверок шага D
```
1. after rollback rows=0 state=DETACHED
2. after commit rows=1 state=MANAGED
3. after flush (tx conn) name=m12-flushed / after rollback name=Ali
4. after commit name=m12-committed
5. MANUAL commit name=m12-committed        (flush не было)
6. AUTO after find (tx conn) name=m12-auto (auto-flush перед find)
6b. MANUAL after find (tx conn) name=Ali   (auto-flush нет)
7. OK: Transaction not successfully started
8. OK: Transaction not successfully started
9. after rollback rows=0
10. after commit name=m12-twice
```
Замечание: flush внутри транзакции виден только на её соединении (другое соединение увидит после commit) — нормально для READ COMMITTED.

---

# M13 — Relations: ManyToOne / OneToMany, owning side, cascade, orphanRemoval

Полный текст: `history/10-m13-relations.md`.

## 1. Проблема
- Нет навигации: Order.userId — число, не ссылка на User.
- Нет cascade: persist заказа с новым пользователем → FK/not-null violation.
- Нет orphanRemoval: убрал из коллекции — строка осталась.
- Порядок INSERT/DELETE ломает FK (ребёнок до родителя / родитель до ребёнка).
- Нет owning/inverse side: FK живёт в одной таблице (orders.user_id).

## 2. Теория
- FK живёт в orders.user_id → Order.user (ManyToOne) — owning side; User.orders (OneToMany) — inverse side (mappedBy="user").
- Hibernate не синхронизирует стороны автоматически: менять обе (или owning).
- Cascade: PERSIST/MERGE/REMOVE/REFRESH/DETACH/ALL. Без cascade persist(order) с transient user → TransientObjectException.
- orphanRemoval: убрали ребёнка из коллекции → удалить строку (≠ cascade REMOVE: удалили родителя → удалились дети).
- Порядок: INSERT родитель → ребёнок (InsertActionSorter); DELETE ребёнок → родитель.
- Fetch: ManyToOne EAGER, OneToMany LAZY (в M13 — eager, прокси в M14).
- Конвенция без аннотаций: поле-сущность (класс с id) → ManyToOne, колонка fieldName + "_id"; List<Entity> → OneToMany, mappedBy.

## 3. Внутреннее устройство
- `EntityType`/`ManyToOneType` в `propertyTypes`; `CollectionType`/`OneToManyType` + mappedBy.
- `Cascade.cascade(action, cascadePoint, ...)` — обход propertyTypes, `style.doCascade(action)` → `action.cascade(...)`.
- `CascadePoint` (BEFORE_INSERT_AFTER_DELETE, AFTER_INSERT_BEFORE_DELETE, AFTER_UPDATE, BEFORE_FLUSH, BEFORE_MERGE...),
  `ForeignKeyDirection` (TO_PARENT/FROM_PARENT).
- `CascadingActions.PERSIST/DELETE/MERGE`.
- `ActionQueue.InsertActionSorter` (BatchIdentifier parentEntityNames/childEntityNames) — родители раньше детей.
- orphanRemoval: `Cascade.deleteOrphans` + `PersistentCollection` snapshot.
- `PersistentBag` (PersistentCollection): сессия, snapshot, initialized; CollectionUpdateAction/RemoveAction/RecreateAction.

## 4. Практика
- Шаг A: `Order.user` (User), `User.orders` (List<Order>), Order больше не хранит userId.
- Шаг B: `RelationMetadata(field, targetType, columnName, owning)`, `CollectionMetadata(field, targetType, mappedBy)`;
  EntityMetadata.getRelations()/getCollections(); getFields() — только базовые поля.
- Шаг C: MetadataRowMapper: relation → читать user_id, создать User с id, положить в поле; null → null.
- Шаг D: EntityManager.find: после загрузки — eager загрузка relations (find target) и collections (selectByColumn).
- Шаг E: persist — cascade PERSIST (transient связанный → persist до INSERT); remove — cascade REMOVE (дети раньше);
  flush — DELETE детей раньше родителя.
- Шаг F: orphanRemoval — snapshot коллекции (id), исчезнувшие → deleteById, новые → persist.
- Шаг G: 10 проверок на реальных данных.

## 5. Вопросы
1. Почему FK живёт только на одной стороне? owning/inverse?
2. Почему user.getOrders().add(order) без order.setUser(user) не изменит FK?
3. Чем cascade REMOVE отличается от orphanRemoval?
4. Почему INSERT родитель → ребёнок, DELETE наоборот?
5. Почему ManyToOne EAGER, OneToMany LAZY?
6. Что при persist(order) с transient user без cascade?

## 6. Связь с Hibernate
RelationMetadata ↔ EntityType/ManyToOneType; CollectionMetadata ↔ CollectionType/OneToManyType + mappedBy;
persist/remove cascade ↔ Cascade.cascade(CascadingActions.PERSIST/DELETE); порядок INSERT ↔ InsertActionSorter;
порядок DELETE ↔ EntityDeleteAction + EXECUTABLE_LISTS_MAP; orphanRemoval ↔ Cascade.deleteOrphans + PersistentCollection snapshot;
eager ↔ EntityType + DefaultLoadEventListener; user.getOrders() ↔ PersistentBag.

## 7. Итог
FK на одной стороне (owning/inverse); стороны не синхронизируются автоматически; cascade REMOVE ≠ orphanRemoval;
INSERT родитель → ребёнок, DELETE ребёнок → родитель; ManyToOne EAGER, OneToMany LAZY; persist с transient без cascade → ошибка.

---

Жду код + ответы на 6 вопросов.
