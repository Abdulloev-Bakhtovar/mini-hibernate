package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;
import ru.bakht.model.Order;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class OrderJdbcDao {

    private final JdbcExecutor jdbcExecutor;
    private final RowMapper<Order> rowMapper;

    public OrderJdbcDao(JdbcExecutor jdbcExecutor, RowMapper<Order> rowMapper) {
        this.jdbcExecutor = jdbcExecutor;
        this.rowMapper = rowMapper;
    }

    public List<Order> selectAll() throws SQLException {
        final String SELECT_ALL = "select id, user_id, total from orders";
        return jdbcExecutor.query(SELECT_ALL, rowMapper);
    }

    public Optional<Order> selectById(Long id) throws SQLException {
        final String SELECT_ALL_BY_ID = "select id, user_id, total from orders where id = ?";
        return jdbcExecutor.querySingle(SELECT_ALL_BY_ID, rowMapper, id);
    }
}
