package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;
import ru.bakht.model.User;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class UserJdbcDao {

    private final DataSource dataSource;
    private final RowMapper<User> rowMapper;

    public UserJdbcDao(DataSource dataSource, RowMapper<User> rowMapper) {
        this.dataSource = dataSource;
        this.rowMapper = rowMapper;
    }

    public List<User> selectAll() throws SQLException {
        List<User> users = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("select id, name, age from users");
             ResultSet resultSet = statement.executeQuery();
        ) {
            while (resultSet.next()) {
                users.add(rowMapper.mapRow(resultSet));
            }
        }
        return users;
    }

    public Optional<User> selectById(Long id) throws SQLException {
        Optional<User> user = Optional.empty();
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("select id, name, age from users where id = ?")
        ) {
            statement.setLong(1, id);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    user = Optional.of(rowMapper.mapRow(resultSet));
                }
            }
        }
        return user;
    }
}
