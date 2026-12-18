/*
package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.MetadataRegistry;
import ru.bakht.jdbc.SqlGenerator;
import ru.bakht.jdbc.UserJdbcDao;
import ru.bakht.mapping.MetadataRowMapper;
import ru.bakht.mapping.NamingStrategy;
import ru.bakht.mapping.RowMapper;
import ru.bakht.mapping.type.BasicTypeRegistry;
import ru.bakht.mapping.type.BasicTypeRegistryFactory;
import ru.bakht.model.Event;
import ru.bakht.model.User;

import javax.net.ssl.SSLException;
import java.sql.SQLException;
import java.util.List;

public class Main {

    public static void main(String[] args) throws SQLException, IllegalAccessException {
        NamingStrategy namingStrategy = new NamingStrategy();
        MetadataRegistry metadataRegistry = new MetadataRegistry(namingStrategy);
        BasicTypeRegistryFactory factory = new BasicTypeRegistryFactory();
        BasicTypeRegistry basicTypeRegistry = factory.getRegistry();
        SqlGenerator sqlGenerator = new SqlGenerator();

        JdbcExecutor jdbcExecutor = new JdbcExecutor(
                DataSourceProvider.getDataSource(),
                metadataRegistry,
                basicTypeRegistry,
                sqlGenerator
        );

        EntityMetadata<User> userEntityMetadata = metadataRegistry.get(User.class);
        RowMapper<User> userRowMapper = new MetadataRowMapper<>(userEntityMetadata, basicTypeRegistry);
        UserJdbcDao userJdbcDao = new UserJdbcDao(jdbcExecutor, userRowMapper);

        List<User> users = userJdbcDao.selectAll();
        System.out.println("Все пользователи:" + users);

        Long userId = 1L;
        User userById = userJdbcDao.selectById(userId)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден по id=" + userId));
        System.out.println("Первый пользователь:" + userById);


        */
/*insert
        User user = new User();
        user.setName("Bakht");
        user.setAge(25);
        jdbcExecutor.insert(user);
        System.out.println("User: " + user);
        jdbcExecutor.update(user);*//*


        */
/*update
        User user = new User();
        user.setId(393L);
        user.setName("Root");
        user.setAge(99);
        jdbcExecutor.update(user);
        System.out.println("User updated: " + user);*//*


        //get by ud
        */
/*long id = 2L;
        User user = jdbcExecutor.selectById(User.class, id)
                        .orElseThrow(() -> new SQLException("User not found by id:" + id));
        System.out.println("User by id: " + user);

        List<User> users1 = jdbcExecutor.selectAll(User.class);
        System.out.println("Users: " + users1);

        jdbcExecutor.deleteById(User.class, 50L);

        user = jdbcExecutor.selectById(User.class, id)
                .orElseThrow(() -> new SQLException("User not found by id:" + id));
        System.out.println("User by id: " + user);*//*


        final String USER_NEW_NAME = "Tutu";
        userById.setName(USER_NEW_NAME);
        int updatedCount = userJdbcDao.update(userById);
        System.out.println("Кол-во найденных пользователи: " + updatedCount);

        Long eventId = 1L;
        EntityMetadata<Event> eventEntityMetadata = metadataRegistry.get(Event.class);
        RowMapper<Event> eventRowMapper = new MetadataRowMapper<>(eventEntityMetadata, basicTypeRegistry);
        Event event = jdbcExecutor.selectById(Event.class, eventId, eventRowMapper)
                .orElseThrow(() -> new SQLException("Event not found by id:" + eventId));
        System.out.println("Событие по id:" + event);

        List<Event> events = jdbcExecutor.selectAll(Event.class, eventRowMapper);
        System.out.println("Все события:" + events);
    }
}*/
