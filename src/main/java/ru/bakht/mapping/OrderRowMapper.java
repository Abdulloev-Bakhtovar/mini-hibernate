package ru.bakht.mapping;

import ru.bakht.model.Order;
import ru.bakht.model.User;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;

@Deprecated
public class OrderRowMapper implements RowMapper<Order> {

    @Override
    public Order mapRow(ResultSet rs) throws SQLException {
        return new Order(
                rs.getLong("id"),
                rs.getLong("user_id"),
                (BigDecimal) rs.getObject("total")
        );
    }
}
