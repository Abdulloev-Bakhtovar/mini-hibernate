package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class JdbcExecutor {

    private final DataSource dataSource;

    public JdbcExecutor(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... params) throws SQLException {
        List<T> result = new ArrayList<>();
        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
        ) {

            setPreparedStatementParams(params, statement);

            try (ResultSet resultSet = statement.executeQuery()) {
                while (resultSet.next()) {
                    result.add(rowMapper.mapRow(resultSet));
                }
                return result;
            }
        }
    }

    public <T> Optional<T> querySingle(String sql, RowMapper<T> rowMapper, Object... params) throws SQLException {
        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
        ) {

            setPreparedStatementParams(params, statement);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    T first = rowMapper.mapRow(resultSet);
                    if (resultSet.next()) {
                        throw new SQLException("Найден боле одного записи с такой id");
                    }
                    return Optional.of(first);
                }
                return Optional.empty();
            }
        }
    }

    public int update(final String sql, Object... params) throws SQLException {
        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement preparedStatement = connection.prepareStatement(sql)
        ) {
            setPreparedStatementParams(params, preparedStatement);

            return preparedStatement.executeUpdate();
        }
    }

    private static void setPreparedStatementParams(Object[] params, PreparedStatement preparedStatement) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            preparedStatement.setObject(i + 1, params[i]);
        }
    }
}
