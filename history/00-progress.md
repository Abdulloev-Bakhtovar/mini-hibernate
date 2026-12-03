# Прогресс курса (краткая сводка для агента)

Обновлено: 2026-12-02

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
БД: PostgreSQL `jdbc:postgresql://localhost:5433/hiber` (hiber/hiber), таблица `users(id, name, age)`.
Maven в PATH отсутствует, PostgreSQL на 5433 при проверке был недоступен → запуск/проверка кода через IDE ученика,
Code Review делаем статически.

## Пройдено
- M01 — Ручной маппинг ResultSet → Java Object (`UserJdbcDao.selectAll` / `selectById`, приватный `mapRow`). Закоммичено.
- M02 — RowMapper<T>: выдан урок (проблема, теория, задание). Ожидается код ученика.

## Не пройдено
- Этапы 2–15 курса (Reflection/Metadata, свой ORM, SQL Generator, EntityManager, Lifecycle, Persistence Context,
  Dirty Checking, Transactions/Flush, Relations, Lazy/Proxy, Caching, Hibernate Architecture, JPA, Spring Data JPA).

## Файлы истории
- `history/00-progress.md` — эта сводка.
- `history/01-general.md` — полный лог сообщений преподавателя.
