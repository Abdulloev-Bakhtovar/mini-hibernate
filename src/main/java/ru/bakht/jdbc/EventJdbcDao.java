package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;
import ru.bakht.model.Event;
import ru.bakht.model.Event;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public class EventJdbcDao {

    private final JdbcExecutor jdbcExecutor;
    private final RowMapper<Event> rowMapper;

    public EventJdbcDao(JdbcExecutor jdbcExecutor, RowMapper<Event> rowMapper) {
        this.jdbcExecutor = jdbcExecutor;
        this.rowMapper = rowMapper;
    }

    public List<Event> selectAll() throws SQLException {
        final String SELECT_ALL = "select * from events";
        return jdbcExecutor.query(SELECT_ALL, rowMapper);
    }
}
