package ru.bakht.mapping.type.jdbc;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public interface JdbcType<T> {

    T extract(ResultSet rs, String columnName) throws SQLException;

    void bind(PreparedStatement statement, int index, T value) throws SQLException;
}
