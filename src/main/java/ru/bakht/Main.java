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
import ru.bakht.mapping.type.BasicType;
import ru.bakht.mapping.type.BasicTypeRegistry;
import ru.bakht.mapping.type.BasicTypeRegistryFactory;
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
        BasicTypeRegistryFactory factory = new BasicTypeRegistryFactory();
        BasicTypeRegistry basicTypeRegistry = factory.getRegistry();

        EntityMetadata<User> userEntityMetadata = metadataRegistry.get(User.class);
        RowMapper<User> userRowMapper = new MetadataRowMapper<>(userEntityMetadata, basicTypeRegistry);
        UserJdbcDao userJdbcDao = new UserJdbcDao(jdbcExecutor, userRowMapper);

        List<User> users = userJdbcDao.selectAll();
        System.out.println("Все пользователи:" + users);

        Long userId = 1L;
        User userById = userJdbcDao.selectById(userId)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден по id=" + userId));
        System.out.println("Первый пользователь:" + userById);

       /* final String USER_NEW_NAME = "Bakht";
        userById.setName(USER_NEW_NAME);
        int updatedCount = userJdbcDao.update(userById);
        System.out.println("Кол-во найденных пользователи: " + updatedCount);

        EntityMetadata<Event> eventEntityMetadata = metadataRegistry.get(Event.class);
        RowMapper<Event> eventRowMapper = new MetadataRowMapper<>(eventEntityMetadata, basicTypeRegistry);
        EventJdbcDao eventJdbcDao = new EventJdbcDao(jdbcExecutor, eventRowMapper);
        List<Event> events = eventJdbcDao.selectAll();
        System.out.println("Все событии:" + events);*/
    }
}