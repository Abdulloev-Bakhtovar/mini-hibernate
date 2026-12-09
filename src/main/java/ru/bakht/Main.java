package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.EventJdbcDao;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.MetadataRegistry;
import ru.bakht.jdbc.OrderJdbcDao;
import ru.bakht.jdbc.UserJdbcDao;
import ru.bakht.mapping.MetadataRowMapper;
import ru.bakht.mapping.NamingStrategy;
import ru.bakht.mapping.RowMapper;
import ru.bakht.mapping.type.java.TypeRegistry;
import ru.bakht.model.Event;
import ru.bakht.model.Order;
import ru.bakht.model.User;

import java.sql.SQLException;
import java.util.List;

public class Main {

    public static void main(String[] args) throws SQLException {
        NamingStrategy namingStrategy = new NamingStrategy();
        MetadataRegistry metadataRegistry = new MetadataRegistry(namingStrategy);
        JdbcExecutor jdbcExecutor = new JdbcExecutor(DataSourceProvider.getDataSource());
        TypeRegistry typeRegistry = new TypeRegistry();

        EntityMetadata<User> userEntityMetadata = metadataRegistry.get(User.class);
        RowMapper<User> userRowMapper = new MetadataRowMapper<>(userEntityMetadata, typeRegistry);
        UserJdbcDao userJdbcDao = new UserJdbcDao(jdbcExecutor, userRowMapper);

        EntityMetadata<Order> orderEntityMetadata = metadataRegistry.get(Order.class);
        RowMapper<Order> orderRowMapper = new MetadataRowMapper<>(orderEntityMetadata, typeRegistry);
        OrderJdbcDao orderJdbcDao = new OrderJdbcDao(jdbcExecutor, orderRowMapper);

        List<Order> orders = orderJdbcDao.selectAll();
        System.out.println("Все ордеры:" + orders);

        Long orderId = 1L;
        Order orderById = orderJdbcDao.selectById(orderId)
                .orElseThrow(() -> new RuntimeException("Ордер не найден по id=" + orderId));
        System.out.println("Первый ордер:" + orderById);

        List<User> users = userJdbcDao.selectAll();
        System.out.println("Все пользователи:" + users);

        Long userId = 1L;
        User userById = userJdbcDao.selectById(userId)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден по id=" + userId));
        System.out.println("Первый пользователь:" + userById);

        /*final Long USER3_ID = new Random().nextLong(5,10000); // todo улучшит, так делать нельзя
        final String USER3_NAME = "Sasha";
        final int USER3_AGE = 20;
        int addedCount = userJdbcDao.add(USER3_ID, USER3_NAME, USER3_AGE);
        System.out.println("Кол-во найденных пользователи: " + addedCount);*/

        final String USER_NEW_NAME = "Bakht";
        userById.setName(USER_NEW_NAME);
        int updatedCount = userJdbcDao.update(userById);
        System.out.println("Кол-во найденных пользователи: " + updatedCount);

        EntityMetadata<Event> eventEntityMetadata = metadataRegistry.get(Event.class);
        RowMapper<Event> eventRowMapper = new MetadataRowMapper<>(eventEntityMetadata, typeRegistry);
        EventJdbcDao eventJdbcDao = new EventJdbcDao(jdbcExecutor, eventRowMapper);
        List<Event> events = eventJdbcDao.selectAll();
        System.out.println("Все событии:" + events);
    }
}