# Прогресс курса (краткая сводка для агента)

Обновлено: 2026-12-07

## Кто ученик
Java Developer с коммерческим опытом. Знает: Java Core, Generics, JDBC (Connection/Statement/PreparedStatement/ResultSet,
Extended Query Protocol, server-side prepared statements, batch, CallableStatement, metadata, SQLException/SQLState),
PostgreSQL (транзакции, уровни изоляции, MVCC, xmin/xmax, VACUUM), HikariCP, Connection Pool.
Работал с JDBC DAO и ручным маппингом ResultSet → объект.

## Формат работы
- Язык: русский.
- Правила: без Spring; без Hibernate до собственной реализации ORM; не давать готовый код сразу (сначала задача + подсказка,
  ученик пишет сам); объяснять причины архитектурных решений; не идти дальше без понимания.
- Каждый урок: Проблема → Теория → Внутреннее устройство → Практика → Code Review → Вопросы → Связь с Hibernate → Итог.
- Уроки выдаются по одному, ждём код/ответы ученика.
- Не придираться к мелочам (null-обработка и т.п.), фокус на механизмах ORM.

## Проект
`mini-hibernate`, Maven, Java 21, пакет `ru.bakht`.
Зависимости: postgresql 42.7.13, HikariCP 7.1.0, spring-data-jdbc 4.1.0 (пока не используется), jakarta.persistence-api 4.0.0-M6, slf4j.
БД: PostgreSQL `jdbc:postgresql://localhost:5433/hiber` (hiber/hiber), таблицы `users(id, name, age)`, `orders(id, user_id, total)`.

## Как проверять код (важно)
- Maven в PATH нет, но `javac`/`java` (JDK 21) есть. Компиляция:
  `javac -encoding UTF-8 -d <out> -cp "<m2>/com/zaxxer/HikariCP/7.1.0/HikariCP-7.1.0.jar;<m2>/org/postgresql/postgresql/42.7.13/postgresql-42.7.13.jar;<m2>/org/slf4j/slf4j-api/2.0.18/slf4j-api-2.0.18.jar" $(find src/main/java -name "*.java")`
  где `<m2>` = `C:/Users/abdulloev.bh/.m2/repository`. Запуск: `java -cp "<out>;<те же jar>" ru.bakht.Main`.
  ВАЖНО: `-d`/`-cp` должны быть Windows-путями (`C:/...`), иначе классы не находятся.
- PostgreSQL поднят в Docker: контейнер `hiber-postgres`, порт 5433. `docker exec hiber-postgres psql -U hiber -d hiber -c "..."`.
- Исходники Hibernate 6.1.6 распакованы в `/tmp/hbsrc` (из `hibernate-core-6.1.6.Final-sources.jar`),
  commons-annotations 6.0.2 — в `/tmp/hbca`. Использовать для сверки реальных классов.
- Прогон на реальных данных обязателен: ученик часто ошибается в том, что «должно работать».

## Пройдено
- M01 — Ручной маппинг ResultSet → Java Object (`UserJdbcDao.selectAll` / `selectById`, приватный `mapRow`). Закоммичено.
- M02 — RowMapper<T> + разделение DAO/Mapping. Принято (после фикса raw type).
- M03 — Универсальный `JdbcExecutor` (query / querySingle / update), второй entity `Order`. Принято.
- M04 — Reflection: `NamingStrategy`, `ReflectiveRowMapper<T>`. Принято (с замечаниями).
- M05 — `FieldMetadata` / `EntityMetadata` / `MetadataRegistry` / `MetadataRowMapper`. Code Review сделан (2026-12-07),
  выдан M06. Код ученика ещё НЕ исправлен.

## Текущее состояние кода (не закоммичено)
Новые файлы: `jdbc/EntityMetadata`, `jdbc/FieldMetadata`, `jdbc/MetadataRegistry`, `mapping/MetadataRowMapper`.
Изменены: `Main`, `UserJdbcDao`, `mapping/NamingStrategy` (+`toTableName`).
Известные дефекты (см. M06): raw `EntityMetadata` + `(T)` каст; кэш игнорирует NamingStrategy; `getDeclaredFields()`
без фильтра static/synthetic и без иерархии; нет слоя типов (LocalDate/enum/BigDecimal/примитив падают).

## Не пройдено
- M06 — Metadata v2 + слой типов (`TypeDescriptor<T>`, `TypeRegistry`). ВЫДАН, ожидается код + ответы на 5 вопросов.
- Далее: SQL Generator (этап 4), EntityManager (5), Lifecycle (6), Persistence Context (7), Dirty Checking (8),
  Transactions/Flush (9), Relations (10), Lazy/Proxy (11), Caching (12), Hibernate Architecture (13), JPA (14), Spring Data JPA (15).

## Файлы истории
- `history/00-progress.md` — эта сводка.
- `history/01-general.md` — полный лог сообщений преподавателя (дубликаты вычищены 2026-12-07).
