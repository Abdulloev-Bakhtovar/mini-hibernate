package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.UserJdbcDao;
import ru.bakht.model.User;

import java.util.List;

public class Main {
    public static void main(String[] args) {
        UserJdbcDao userJdbcDao = new UserJdbcDao(DataSourceProvider.getDataSource());

        List<User> users = userJdbcDao.selectAll();
        System.out.println("Все пользователи:" + users);

        Long userId = users.getFirst().getId()+10;
        User user = userJdbcDao.selectById(userId)
                .orElseThrow(() -> new RuntimeException("Пользователь не найден по id=" + userId));
        System.out.println("Первый пользователь:" + user);
    }
}