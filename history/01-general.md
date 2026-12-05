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
