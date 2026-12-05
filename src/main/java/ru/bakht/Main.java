package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.OrderJdbcDao;
import ru.bakht.jdbc.UserJdbcDao;
import ru.bakht.mapping.NamingStrategy;
import ru.bakht.mapping.ReflectiveRowMapper;
import ru.bakht.mapping.RowMapper;
import ru.bakht.model.Order;
import ru.bakht.model.User;

import java.sql.SQLException;
import java.util.List;
import java.util.Random;

public class Main {

    public static void main(String[] args) throws SQLException {
        NamingStrategy namingStrategy = new NamingStrategy();
        RowMapper<User> userRowMapper = new ReflectiveRowMapper<>(User.class, namingStrategy);
        JdbcExecutor jdbcExecutor = new JdbcExecutor(DataSourceProvider.getDataSource());
        UserJdbcDao userJdbcDao = new UserJdbcDao(jdbcExecutor, userRowMapper);

        RowMapper<Order> orderRowMapper = new ReflectiveRowMapper<>(Order.class, namingStrategy);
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

        final Long USER3_ID = new Random().nextLong(5,10000); // todo улучшит, так делать нельзя
        final String USER3_NAME = "Sasha";
        final int USER3_AGE = 20;
        int addedCount = userJdbcDao.add(USER3_ID, USER3_NAME, USER3_AGE);
        System.out.println("Кол-во найденных пользователи: " + addedCount);

        final String USER_NEW_NAME = "Bakht";
        userById.setName(USER_NEW_NAME);
        int updatedCount = userJdbcDao.update(userById);
        System.out.println("Кол-во найденных пользователи: " + updatedCount);
    }
}