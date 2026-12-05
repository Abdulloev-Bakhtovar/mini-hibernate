package ru.bakht.jdbc;

import ru.bakht.mapping.ReflectiveRowMapper;
import ru.bakht.mapping.RowMapper;
import ru.bakht.model.User;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class UserJdbcDao {

    private final JdbcExecutor jdbcExecutor;
    private final RowMapper<User> rowMapper;

    public UserJdbcDao(JdbcExecutor jdbcExecutor, RowMapper<User> rowMapper) {
        this.jdbcExecutor = jdbcExecutor;
        this.rowMapper = rowMapper;
    }

    public List<User> selectAll() throws SQLException {
        final String SELECT_ALL = "select id, name, age from users";
        return jdbcExecutor.query(SELECT_ALL, rowMapper);
    }

    public Optional<User> selectById(Long id) throws SQLException {
        final String SELECT_ALL_BY_ID = "select id, name, age from users where id = ?";
        return jdbcExecutor.querySingle(SELECT_ALL_BY_ID,rowMapper, id);
    }

    public int add(Long id, String name, Integer age) throws SQLException {
        final String ADD_NEW = "insert into users (id, name, age) values (?, ?, ?)";
        return jdbcExecutor.update(ADD_NEW, id, name, age);
    }

    public int update(User userById) throws SQLException {
        final String UPDATE_USER = "update users set name = ?, age = ? where id = ?";
        return jdbcExecutor.update(UPDATE_USER, userById.getName(), userById.getAge(), userById.getId());
    }
}
