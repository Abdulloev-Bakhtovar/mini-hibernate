# M13 — Relations: ManyToOne / OneToMany, owning side, cascade, orphanRemoval

## 1. Проблема

В БД связь уже есть: `orders.user_id → users.id` (FK). В коде её нет:

```java
public class Order extends Base {
    private Long userId;      // просто число, не ссылка на User
    private BigDecimal total;
}
```

Проверил на текущем коде — что из этого следует.

### 1.1. Нет навигации

```java
Order o = em.find(Order.class, 1L, orderMapper);
o.getUser()   // метода нет — только userId=1
```

Чтобы получить имя пользователя заказа, надо вручную сделать второй `find(User.class, o.getUserId())`.
ORM для этого и нужен: связь должна быть ссылкой на объект, а не числом.

### 1.2. Нет cascade: persist заказа с новым пользователем падает

```java
User u = new User(); u.setName("new");
Order o = new Order(); o.setUser(u); o.setTotal(10);
em.persist(o);   // INSERT orders (user_id = null) → FK/not-null violation
```

Пользователь ещё transient, id у него нет. Вставить заказ с `user_id = null` нельзя.
Hibernate с `cascade = PERSIST` сначала вставит пользователя, потом заказ.

### 1.3. Нет orphanRemoval: удалил из коллекции — строка осталась

```java
user.getOrders().remove(order);
em.flush();
// строка в orders осталась, user_id по-прежнему указывает на user
```

Без `orphanRemoval` Hibernate не знает, что «убрали из коллекции» = «удалить строку».
Он может только обнулить FK (если разрешено) или ничего не делать.

### 1.4. Порядок INSERT/DELETE ломает FK

```
INSERT order (user_id=5) до INSERT user (id=5) → FK violation
DELETE user (id=1) до DELETE order (user_id=1) → FK violation
```

В M09 мы видели: `ActionQueue` сортирует INSERT (родитель раньше ребёнка) и ставит DELETE после INSERT.
Для связей это критично: без сортировки любой persist графа падает.

### 1.5. Нет owning/inverse side

В БД FK живёт в одной таблице — `orders.user_id`. Значит, только одна сторона связи может писать этот FK.
Если обе стороны будут писать — конфликт; если ни одна — FK не заполнится.
Hibernate решает это понятием owning side (владелец колонки) и inverse side (`mappedBy`).

## 2. Теория

### 2.1. Где живёт связь

Связь «один пользователь — много заказов» в реляционной БД — это **одна колонка** `orders.user_id`.
Не две таблицы, не отдельная сущность. Поэтому:

- `Order.user` (ManyToOne) — **owning side**: эта сторона владеет колонкой `user_id`, она пишет FK.
- `User.orders` (OneToMany) — **inverse side**: колонки в `users` нет, эта сторона только читает
  (`mappedBy = "user"` — «FK лежит в поле `user` у Order»).

```
users                orders
┌────┬──────┐        ┌────┬─────────┬───────┐
│ id │ name │        │ id │ user_id │ total │
└────┴──────┘        └────┴─────────┴───────┘
       ▲                  │
       └──────────────────┘  FK: orders.user_id → users.id
```

### 2.2. Bidirectional: две ссылки на одну связь

```java
order.setUser(user);          // owning side — пишет FK
user.getOrders().add(order);  // inverse side — для навигации в памяти
```

Hibernate **не синхронизирует** стороны автоматически. Если поменять только inverse side
(`user.getOrders().add(order)`), FK не изменится — потому что owning side не тронут.
Поэтому в коде принято правило: менять обе стороны (или хотя бы owning).

### 2.3. Cascade

`cascade` — какие операции с родителем применять к детям:

| Тип | Что делает |
|---|---|
| `PERSIST` | `persist(parent)` → `persist(child)` |
| `MERGE` | `merge(parent)` → `merge(child)` |
| `REMOVE` | `remove(parent)` → `remove(child)` |
| `REFRESH` | `refresh(parent)` → `refresh(child)` |
| `DETACH` | `detach(parent)` → `detach(child)` |
| `ALL` | все вышеперечисленные |

Без cascade `persist(order)` с transient `user` → `TransientObjectException` / `TransientPropertyValueException`
(«object references an unsaved transient instance»).

### 2.4. orphanRemoval

`orphanRemoval = true` на `OneToMany`: если ребёнок убран из коллекции родителя — он **удаляется** из БД.
Это не то же самое, что `cascade = REMOVE`:
- `cascade = REMOVE`: удалили родителя → удалились дети.
- `orphanRemoval`: убрали ребёнка из коллекции → ребёнок удалён, родитель остался.

### 2.5. Порядок действий

**INSERT** (persist графа):
```
1. INSERT users   (родитель)  → получаем id
2. INSERT orders  (ребёнок)   → user_id = id родителя
```
Hibernate: `ActionQueue.InsertActionSorter` сортирует INSERT так, чтобы родители шли раньше детей.

**DELETE** (remove графа):
```
1. DELETE orders  (ребёнок)
2. DELETE users   (родитель)
```
Иначе FK violation. Hibernate: `EntityDeleteAction` для детей добавляется раньше (каскад),
`EXECUTABLE_LISTS_MAP` ставит DELETE после INSERT/UPDATE.

### 2.6. Fetch: EAGER vs LAZY

- `@ManyToOne` по умолчанию **EAGER**: при загрузке Order Hibernate сразу загружает User.
- `@OneToMany` по умолчанию **LAZY**: коллекция загружается при первом обращении (через прокси).

В нашей мини-ORM прокси ещё нет (это M14), поэтому в M13:
- `Order.user` — загружаем сразу (eager): после SELECT order → `find(User, user_id)`.
- `User.orders` — загружаем сразу (eager): после SELECT user → `select * from orders where user_id = ?`.

Это даёт N+1 (каждый заказ тянет пользователя), но это тема M14. Сейчас важно, чтобы связь работала.

### 2.7. Как мини-ORM узнаёт о связи без аннотаций

Аннотации не трогаем до этапа 13. Конвенция:

- поле примитивного/базового типа → колонка (как сейчас);
- поле типа сущности (класс, у которого есть поле `id`) → **ManyToOne**, owning side,
  колонка = `toColumnName(fieldName) + "_id"` (например `user` → `user_id`);
- поле `List<Entity>` / `Collection<Entity>` → **OneToMany**, inverse side, колонки нет,
  `mappedBy` = имя поля в целевом классе, тип которого совпадает с текущим классом
  (у `Order` поле `user` типа `User` → `mappedBy = "user"`).

## 3. Внутреннее устройство

### 3.1. `EntityType` / `ManyToOneType`

В Hibernate связь — это `Type` (как и базовый тип), но `EntityType`:

```java
// org.hibernate.type.EntityType
public boolean isAssociationType() { return true; }
public boolean isEntityType() { return true; }
public String getAssociatedEntityName() { ... }
```

`AbstractEntityPersister` для каждого свойства хранит `Type[] propertyTypes` — среди них `EntityType`
для связей и `CollectionType` для коллекций. `getPropertyValues(entity)` читает значение поля
(для ManyToOne — объект User), а `getPropertyValuesToInsert` / `getPropertyValues` для FK
извлекает идентификатор связанной сущности.

### 3.2. `Cascade`

```java
// org.hibernate.engine.internal.Cascade.cascade
public static <T> void cascade(CascadingAction<T> action, CascadePoint cascadePoint,
        EventSource eventSource, EntityPersister persister, Object parent, T anything) {
    if ( persister.hasCascades() || action.requiresNoCascadeChecking() ) {
        Type[] types = persister.getPropertyTypes();
        CascadeStyle[] cascadeStyles = persister.getPropertyCascadeStyles();
        for ( int i = 0; i < types.length; i++ ) {
            CascadeStyle style = cascadeStyles[i];
            if ( style.doCascade( action ) ) {
                Object child = ...;
                action.cascade( eventSource, child, entityName, anything, isCascadeDeleteEnabled );
            }
        }
    }
}
```

`CascadePoint` — момент каскада: `BEFORE_INSERT_AFTER_DELETE`, `AFTER_INSERT_BEFORE_DELETE`,
`AFTER_UPDATE`, `BEFORE_FLUSH`, `BEFORE_MERGE` и т.д. `ForeignKeyDirection` решает,
каскадить ли сейчас (TO_PARENT / FROM_PARENT).

### 3.3. `CascadingActions`

```java
public static final CascadingAction<PersistContext> PERSIST = ...;   // session.persist(child)
public static final CascadingAction<DeleteContext> DELETE = ...;     // session.delete(child)
public static final CascadingAction<MergeContext> MERGE = ...;
```

### 3.4. `InsertActionSorter`

```java
// ActionQueue.InsertActionSorter
private static class BatchIdentifier {
    private final String entityName;
    private final Set<String> parentEntityNames = new HashSet<>();
    private final Set<String> childEntityNames = new HashSet<>();
    ...
}
```

Сортирует `insertions` так, чтобы родители (те, на кого ссылаются FK) шли раньше детей.
Включается опцией `hibernate.order_inserts=true`.

### 3.5. `orphanRemoval`

```java
// Cascade.java
if ( style.hasOrphanDelete() && action.deleteOrphans() ) {
    ...
    deleteOrphans( eventSource, entityName, (PersistentCollection<?>) child );
}
```

`deleteOrphans` сравнивает snapshot коллекции с текущим содержимым: элементы, которые были
в snapshot и исчезли, удаляются (`session.delete`).

### 3.6. `CollectionType` / `PersistentCollection`

`User.orders` в Hibernate — не `ArrayList`, а `PersistentBag` (обёртка). Она хранит:
- ссылку на сессию,
- snapshot элементов (для dirty checking коллекции),
- флаг initialized.

При flush `CollectionUpdateAction` / `CollectionRemoveAction` / `CollectionRecreateAction`
сравнивают snapshot с текущим содержимым и генерируют INSERT/DELETE в таблицу связи
(для OneToMany — UPDATE `orders.user_id` или DELETE).

## 4. Практика

Задача: добавить связь ManyToOne/OneToMany в мини-ORM.

### Шаг A. Модель

```java
public class Order extends Base {
    private User user;          // owning side: колонка user_id
    private BigDecimal total;
    // getters/setters
}

public class User extends Base {
    private String name;
    private Integer age;
    private List<Order> orders = new ArrayList<>();   // inverse side: колонки нет
    // getters/setters
}
```

Требования:
- `Order.user` — тип `User` (сущность), `Order` больше не хранит `userId`;
- `User.orders` — `List<Order>`, инициализируется пустым списком;
- в БД ничего не меняем: `orders.user_id` уже есть.

### Шаг B. Метаданные связей

```java
public class RelationMetadata {
    private final FieldMetadata field;      // поле в сущности (user)
    private final Class<?> targetType;      // User.class
    private final String columnName;        // user_id (owning)
    private final boolean owning;           // true для ManyToOne
}

public class CollectionMetadata {
    private final Field field;              // User.orders
    private final Class<?> targetType;      // Order.class
    private final String mappedBy;          // "user"
}
```

В `EntityMetadata`:
- `List<RelationMetadata> getRelations()`;
- `List<CollectionMetadata> getCollections()`;
- `getFields()` — только базовые поля (колонки), без связей и коллекций;
- определение: тип поля — класс с полем `id` (в иерархии) → relation; `List`/`Collection` → collection.

Требования:
- `getPrimaryKey()` по-прежнему ищет поле `id`;
- `getFields()` не включает `user` и `orders`;
- `RelationMetadata.columnName` = `namingStrategy.toColumnName(fieldName) + "_id"`.

### Шаг C. RowMapper

`MetadataRowMapper` для `Order`:
- базовые поля — как сейчас;
- для relation `user`: прочитать колонку `user_id` (через `BasicType` PK-типа `User`, т.е. `Long`),
  создать `User` через `metadataRegistry.get(User.class).getConstructor().newInstance()`,
  поставить `id`, положить в поле `order.user`.

Требования:
- если `user_id` = `null` → `order.user = null`;
- `MetadataRowMapper` получает `MetadataRegistry` (или `EntityMetadata` уже знает target metadata);
- для `User` коллекция `orders` не маппится (inverse side, колонки нет) — остаётся пустой.

### Шаг D. `EntityManager`: загрузка связей

```java
public <T> T find(Class<T> type, Object id, RowMapper<T> rowMapper) throws SQLException;
```

Требования:
- после загрузки сущности:
  - для каждой `RelationMetadata` (owning): если поле != null → `find(targetType, targetId, targetMapper)`
    и подставить managed-объект в поле (identity map даст тот же экземпляр);
  - для каждой `CollectionMetadata` (inverse): `select * from <targetTable> where <mappedByColumn> = ?`
    → список → положить в поле.
- `selectByColumn` в `SqlGenerator` + `JdbcExecutor` (простой `where column = ?`).

### Шаг E. Cascade и порядок

```java
public <T> void persist(T entity) throws SQLException;
public void remove(Object entity) throws SQLException;
```

Требования:
- `persist(entity)`:
  - для каждой `RelationMetadata`: если связанный объект `TRANSIENT` → `persist(связанный)` (cascade PERSIST);
  - затем INSERT самой сущности (FK уже заполнен id родителя);
  - для `CollectionMetadata`: для каждого элемента коллекции — `persist(элемент)` (cascade PERSIST).
- `remove(entity)`:
  - для каждой `CollectionMetadata`: `remove` каждого элемента (cascade REMOVE);
  - для `RelationMetadata`: если связанный объект managed — не трогаем (родитель остаётся);
  - затем пометить REMOVED.
- `flush`: INSERT-ов больше нет (early insert), но DELETE должен идти **после** удаления детей:
  - при `remove(user)` дети помечены REMOVED раньше — `flush` удалит их в том же порядке, что и собраны;
  - проверь на БД: `remove(user)` с заказами → сначала DELETE orders, потом DELETE users.

### Шаг F. orphanRemoval

Требования:
- `User.orders` — коллекция; при `flush` сравнивать текущее содержимое с snapshot коллекции
  (список id, загруженных при `find`);
- элементы, которые были в snapshot и исчезли из коллекции → `deleteById` (orphan removal);
- новые элементы в коллекции → `persist` (или ошибка, если transient без cascade — реши сам).

### Шаг G. Проверка на реальных данных

1. `find(Order, 1)` → `order.getUser()` != null, `order.getUser().getName()` = имя пользователя 1.
2. `find(Order, 1)` и `find(User, 1)` в одном контексте → `order.getUser() == user` (identity map).
3. `find(User, 1)` → `user.getOrders()` содержит заказы пользователя 1 (id 1).
4. `persist(new Order с новым User)` → INSERT users, затем INSERT orders; `order.getUser().getId() != null`,
   `order.getId() != null`, в БД обе строки.
5. `persist(new Order с существующим managed User)` → только INSERT orders, `user_id` = id пользователя.
6. `remove(user с заказами)` → DELETE orders, затем DELETE users; в БД нет ни пользователя, ни его заказов.
7. `user.getOrders().remove(order)` + `flush()` → строка order удалена (orphanRemoval), user остался.
8. `user.getOrders().add(newOrder)` + `flush()` → новый order в БД с `user_id = user.id`.
9. `find(Order, 1)` → `order.getUser()` — managed (в контексте), `getState(order.getUser())` = MANAGED.
10. `persist(order)` с `user = null` → INSERT orders с `user_id = null` (колонка nullable) — ок.

## 5. Code Review

Присылай: `RelationMetadata`, `CollectionMetadata`, изменения в `EntityMetadata`, `MetadataRowMapper`,
`SqlGenerator`/`JdbcExecutor` (`selectByColumn`), `EntityManager` (`find`, `persist`, `remove`, `flush`),
вывод `Main` по всем 10 пунктам шага G. Разберу и прогоню на БД.

## 6. Вопросы (ответь до перехода дальше)

1. Почему FK живёт только на одной стороне связи? Что такое owning side и inverse side?
2. Почему `user.getOrders().add(order)` без `order.setUser(user)` не изменит FK в БД?
3. Чем `cascade = REMOVE` отличается от `orphanRemoval = true`?
4. Почему INSERT родителя должен идти раньше INSERT ребёнка, а DELETE — наоборот?
5. Почему `@ManyToOne` по умолчанию EAGER, а `@OneToMany` — LAZY?
6. Что произойдёт при `persist(order)` с transient `user` без cascade?

## 7. Связь с Hibernate

| Твой код | Hibernate |
|---|---|
| `RelationMetadata` (owning) | `EntityType` / `ManyToOneType` в `propertyTypes` |
| `CollectionMetadata` (inverse) | `CollectionType` / `OneToManyType` + `mappedBy` |
| `EntityMetadata.getRelations()` | `EntityPersister.getPropertyTypes()` (часть — association) |
| `persist` → persist связанного | `Cascade.cascade(CascadingActions.PERSIST, ...)` |
| `remove` → remove детей | `Cascade.cascade(CascadingActions.DELETE, ...)` |
| порядок INSERT | `ActionQueue.InsertActionSorter` (`hibernate.order_inserts`) |
| порядок DELETE | `EntityDeleteAction` + `EXECUTABLE_LISTS_MAP` |
| orphanRemoval | `Cascade.deleteOrphans` + `PersistentCollection` snapshot |
| eager загрузка связи | `EntityType` + `DefaultLoadEventListener` (fetch join / secondary select) |
| `user.getOrders()` | `PersistentBag` (`PersistentCollection`) |

## 8. Итог

После M13 ты должен уметь объяснить:

- почему FK живёт на одной стороне и что такое owning/inverse side;
- почему Hibernate не синхронизирует стороны связи автоматически;
- чем cascade REMOVE отличается от orphanRemoval;
- почему INSERT идёт родитель → ребёнок, а DELETE — ребёнок → родитель;
- почему ManyToOne EAGER, а OneToMany LAZY;
- что происходит при persist с transient-связью без cascade.

---

Жду код + ответы на 6 вопросов.
