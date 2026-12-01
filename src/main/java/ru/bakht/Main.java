package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.UserJdbcDao;
import ru.bakht.model.User;

import java.sql.SQLException;
import java.util.List;

public class Main {
    public static void main(String[] args) throws SQLException {
        UserJdbcDao userJdbcDao = new UserJdbcDao(DataSourceProvider.getDataSource());

        List<User> users = userJdbcDao.selectAll();
        System.out.println("Все пользователи:" + users);

        Long userId = 1L;
        User user = userJdbcDao.selectById(userId)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден по id=" + userId));
        System.out.println("Первый пользователь:" + user);
    }
}