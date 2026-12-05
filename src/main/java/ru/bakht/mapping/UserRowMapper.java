package ru.bakht.mapping;

import ru.bakht.model.User;

import java.sql.ResultSet;
import java.sql.SQLException;

@Deprecated
public class UserRowMapper implements RowMapper<User> {

    @Override
    public User mapRow(ResultSet rs) throws SQLException {
        return new User(
                rs.getLong("id"),
                rs.getString("name"),
                (Integer) rs.getObject("age")
        );
    }
}
