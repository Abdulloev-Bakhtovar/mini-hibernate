# M07 — Code Review (прогон на БД + PG-драйвер + Hibernate 6.1.6)

## Что сделано правильно

1. **Метаданные**: фильтр `static`/`transient`/`synthetic` переехал в `EntityMetadata` (в маппере его больше нет);
   иерархия собирается от родителя к наследнику (`hierarchy.reversed()`); `getTableName()` есть; `getPrimaryKey()` есть;
   `MetadataRegistry` — `ConcurrentHashMap` + `computeIfAbsent`.
2. **`BooleanTypeDescriptor.wrap(null)` → `null`** — тихая порча закрыта.
3. **JDBC ушёл из маппера**: `MetadataRowMapper` вызывает `basicType.extract(rs, column)`, а не `rs.getObject`.
   Слой типов стал настоящим: `TypeDescriptor` (Java) + `JdbcType` (JDBC) + `BasicType` (пара) + `Converter`.
   Это архитектурно лучше, чем задание (там `read`/`bind` предлагались в одном интерфейсе).
4. **`SqlGenerator`**: явный список колонок (никогда `*`), PK в `where`, SQL кэшируется.
5. **`JdbcExecutor.insert`**: `RETURN_GENERATED_KEYS`, bind всех полей кроме PK, запись ключа в поле, проверка `affectedRows == 1`.

## Что сломано (по приоритету)

### 1. `boolean.class` не найден в реестре типов → сущность `Event` мертва (блокер)

```
=== Event: selectAll ===
  FAIL: IllegalArgumentException: BasicType for class boolean not found

=== Event: insert ===
  FAIL: IllegalArgumentException: BasicType for class boolean not found
```

Причина: `EntityMetadata` хранит `field.getType()`, а для примитива это `boolean.class`. `BasicTypeRegistry` знает только
`Boolean.class`. Primitive→wrapper был в старом `TypeRegistry` — но он теперь мёртвый код, а в `BasicTypeRegistry` этого нет.

Проверил, что `Field.set` тут не виноват — unboxing работает:

```
bt for boolean: class java.lang.Boolean
extract(active) = false
set OK -> false
```

Hibernate: тип свойства — всегда wrapper (`IntegerJavaType`), а примитив живёт отдельно — `PrimitiveJavaType.getPrimitiveClass()`
(`IntegerJavaType.getPrimitiveClass() → int.class`). Unboxing делает JVM при `Field.set`.

**Фикс — одно место:** в `BasicTypeRegistry.get` примитив → wrapper (как в старом `TypeRegistry`).
Заодно зарегистрируй `LocalDateTime` в фабрике — дескриптор и `JdbcType` есть, а в реестре его нет.

### 2. `@Id` не используется вообще — PK ищется по имени `"id"`

`jakarta.persistence` в `pom.xml` есть, но в коде ни одного импорта. Проверил четыре случая:

| Сущность | Ожидание | Факт |
|---|---|---|
| `@Id Long ticketId` | PK = `ticket_id` | `IllegalStateException: Primary key field 'id' not found` |
| `@Id static Long staticId` + поле `id` | ошибка (аннотация на отфильтрованном поле) | **тихо** взял `id`, аннотация проигнорирована |
| два `@Id` | ошибка | **тихо** взял первый |
| `@Id transient Long id` | ошибка «@Id на отфильтрованном поле» | `Primary key field 'id' not found` (сообщение врёт) |

То есть аннотация не влияет ни на что, а правило «поле называется id» — это соглашение, а не контракт.
Hibernate: `PersistentClass.getIdentifier()`, `@Id` обязателен, ровно один, и он не может быть на `static`/`transient`.

### 3. `getGeneratedKeys` читается как `getObject(1)` — два бага в одной строке

PG-драйвер при `RETURN_GENERATED_KEYS` **не** делает `RETURNING id`. Он делает `RETURNING *` — проверил метаданные:

```
users:    cols=3   col1=id/bigserial  col2=name/varchar  col3=age/int4
pkseconds: cols=2  col1=name/varchar col2=id/bigserial
```

Отсюда два падения:

**(а) PK не первая колонка** — `getObject(1)` возвращает чужую колонку:

```
таблица pkseconds(name varchar, id bigint identity)
  getObject(1) = by-name          ← это name, String
  FAIL: Can not set java.lang.Long field ... to java.lang.String
```

**(б) тип ключа не совпадает с типом поля** — `serial` (int4) отдаёт `Integer`, а поле `Long`:

```
таблица longoverserials(id serial, name varchar), поле Long id
  getObject(1) = 1 (Integer)
  FAIL: Can not set java.lang.Long field ... to java.lang.Integer
```

Hibernate решает оба в `IdentifierGeneratorHelper.get(rs, identifier, type, dialect)`:

```java
int columnCount = rs.getMetaData().getColumnCount();
if (columnCount == 1) {                 // драйвер вернул ровно ключ
    if (clazz == Long.class) return rs.getLong(1);
    ...
} else {                                // вернул всю строку — читаем ПО ИМЕНИ
    return extractIdentifier(rs, identifier, type, clazz);   // rs.getLong("id")
}
```

Проверил, что чтение по имени работает и даёт правильный тип:

```
getObject(1)        = by-name-2
LongJdbcType("id")  = 4          ← Long, правильная колонка
```

**Фикс:** читать ключ через `BasicType` PK-поля по имени колонки, а не `getObject(1)`.

### 4. `insert` всегда исключает PK → вставка с assigned id не работает

`generateInsert` выкидывает PK безусловно. Значит `insert` умеет **только** identity-колонки. Проверил на твоей же таблице:

```
events(id bigint not null primary key, ...)   ← без default
  insert(Event с id=900) → PSQLException: null value in column "id" ... violates not-null constraint
  insert(Event с id=null) → то же

notes(id bigint not null primary key, ...)
  insert(Note с id=42) → null value in column "id" ... violates not-null constraint
```

То есть шаг D из задания («insert нового `Event` → вернулся объект с id») на текущей схеме **невыполним**.
И это не мелочь: у Hibernate два разных механизма генерации id, и он их различает:

```java
// AbstractEntityPersister.doLateInit()
if ( isIdentifierAssignedByInsert() ) {          // identity / sequence
    identityDelegate = ...getInsertGeneratedIdentifierDelegate(...);
    sqlIdentityInsertString = generateIdentityInsertString(...);   // PK НЕ в INSERT
} else {
    sqlIdentityInsertString = null;              // PK в INSERT, ключи не запрашиваем
}
```

```java
// org.hibernate.id.Assigned
if ( id == null ) {
    throw new IdentifierGenerationException(
        "ids for this class must be manually assigned before calling save(): " + entityName);
}
```

**Фикс:** если значение PK не `null` — включать PK в INSERT и **не** просить generated keys; если `null` — исключать и просить.
(Или, как альтернатива для тестов: `alter table events alter column id add generated by default as identity` — проверил, работает.
Но код всё равно должен различать два случая.)

### 5. Кэш SQL по `Class` — та же ошибка, что кэш метаданных по `Class` в M05

Проверил: два реестра с разными `NamingStrategy`, один `SqlGenerator`:

```
ns1: select id,user_id,total from orders where id = ?
ns2: select id,user_id,total from orders where id = ?     ← ожидалось ID,USERID,TOTAL
```

Второй SQL не сгенерировался — вернулся первый по `Class`. Ключ должен быть `EntityMetadata<?>`: метаданные уже уникальны
для пары (класс, стратегия), и это ровно та подсказка, что была в задании.

### 6. `JdbcExecutor` снова умеет маппить — дублирование `MetadataRowMapper`

`JdbcExecutor.mapRow` — построчная копия `MetadataRowMapper.mapRow`. Плюс `selectById`/`selectAll` дублируют
`querySingle`/`query` (свой цикл `while (rs.next())`, свой `resultSet.next()` для проверки уникальности).
Исполнитель, который умеет и SQL, и маппинг, и метаданные, — это тот же SRP-разрыв, что мы разбирали в M02.

**Фикс:** `selectById` генерирует SQL и делегирует в `querySingle(sql, rowMapper, id)`; `selectAll` — в `query`.
`mapRow` из исполнителя удалить.

### 7. Мелочи (фиксирую, не блокеры)

- `getFields()` делает `List.copyOf` на каждый вызов (проверил: `same instance: false`). В маппере это × поле × строка.
  Замерено ранее ~10% на 200k строк. Кэшируй неизменяемый список в конструкторе.
- `NamingStrategy.toColumnName` не исправлен с M05: `userID → user_i_d`, `URL → _u_r_l` (Hibernate: `userid`, `url`).
- `TypeRegistry` (в `mapping.type.java`) — мёртвый дубль `BasicTypeRegistry`. Удалить.
- `EventJdbcDao`: `select *` и дублирующий импорт `Event` — на месте.
- `Main`: `deleteById(User.class, 50L)` падает (нет записи), закомментированные блоки.
- `insert` возвращает `void`, а задание просило `<T> T insert(...)`.
- `BasicType.getJavaType()` возвращает `TypeDescriptor`, а не `Class` — путаница имён (в Hibernate `BasicType.getJavaType()` → `JavaType`).
- `selectById(User.class, 2)` (int вместо Long) → `IllegalArgumentException: Expected java.lang.Long, but got java.lang.Integer`.
  Fail-fast — правильно, но `id` приходит как `Object`; Hibernate конвертирует его через `JavaType`, а не требует точного класса.

## Задание на фикс (M07-fix)

Порядок важен — каждый пункт проверяй запуском.

**A. Блокеры**
1. `BasicTypeRegistry.get`: примитив → wrapper (`int.class → Integer.class`, `boolean.class → Boolean.class`, …).
   Зарегистрировать `LocalDateTime` в `BasicTypeRegistryFactory`.
2. `EntityMetadata`: PK — по `@Id`, а не по имени. Правила: 0 → `IllegalStateException("Нет @Id у ...")`;
   2 → `IllegalStateException`; `@Id` на отфильтрованном (`static`/`transient`/`synthetic`) → отдельное сообщение.
   `System.out.println` из конструктора убрать.
3. `SqlGenerator`: ключ кэша — `EntityMetadata<?>`.
4. `JdbcExecutor.insert`: ключ читать через `BasicType` PK по **имени колонки** (`md.getPrimaryKey().getColumnName()`).
5. `insert`: PK `!= null` → включать PK в INSERT, ключи не запрашивать; PK `== null` → как сейчас.
   Для этого `SqlGenerator` должен уметь два варианта INSERT (с PK и без) — реши сам, как: два метода или параметр.

**B. Архитектура**
6. `JdbcExecutor`: удалить `mapRow`, `selectById`/`selectAll` переписать через `querySingle`/`query` + `RowMapper`.

**C. Хвосты**
7. `NamingStrategy.toColumnName` — алгоритм Hibernate (подчёркивание только при `lower → UPPER → lower`).
8. `Event`/`Base`: `@Id` на `Base.id` (проверит иерархию и `@Id` одновременно).
9. Удалить `TypeRegistry`, почистить `EventJdbcDao` и `Main`.

## Вопросы (ответь до перехода к части 2)

1. Почему `getObject(1)` для generated keys — ошибка, а `getObject("id")` — нет? Что именно делает PG-драйвер
   при `RETURN_GENERATED_KEYS` и почему это зависит от схемы таблицы?
2. `Long` PK над колонкой `serial`: почему `Field.set` падает, и кто по контракту должен конвертировать `Integer → Long`?
   Как это делает `IdentifierGeneratorHelper`?
3. Почему кэш SQL по `Class` — ровно та же ошибка, что кэш метаданных по `Class` в M05? Почему `EntityMetadata` как ключ её решает?
4. Какие два способа генерации id существуют и как Hibernate их различает? Что произойдёт с таблицей `events`
   (id без default), если оставить текущий `insert`?
5. `boolean.class` не нашёлся в реестре, хотя `Boolean.class` есть. Где должно жить primitive→wrapper —
   в реестре, в метаданных или в `Field.set`? Почему именно там?

## Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `BasicTypeRegistry.get(primitive)` | `JavaTypeRegistry` + `PrimitiveJavaType.getPrimitiveClass()` |
| `EntityMetadata` + `@Id` | `PersistentClass.getIdentifier()` / `Property.isIdentifier()` |
| `getObject(1)` для ключа | `IdentifierGeneratorHelper.get(rs, identifier, type, dialect)` |
| `insert` без PK | `AbstractEntityPersister.isIdentifierAssignedByInsert()` + `GetGeneratedKeysDelegate` |
| `insert` с PK | `org.hibernate.id.Assigned` (`IdentifierGenerationException`) |
| кэш SQL по `EntityMetadata` | `AbstractEntityPersister.sqlInsertStrings` (один экземпляр на персистер) |
| `JdbcExecutor.mapRow` | такого нет: чтение — `EntityLoader` + `EntityPersister.hydrate` |

## Итог

После M07-fix ты должен уметь объяснить:

- почему generated keys нельзя читать по индексу и как читает Hibernate;
- почему тип ключа конвертируется, а не кастуется;
- чем identity-генерация отличается от assigned и как это меняет SQL;
- почему ключ кэша SQL — метаданные, а не класс;
- где живёт primitive→wrapper и почему не в `Field.set`.
