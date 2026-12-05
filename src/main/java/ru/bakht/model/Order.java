package ru.bakht.model;

import java.math.BigDecimal;

public class Order {
    private Long id;
    private Long userId;
    private BigDecimal total;

    public Order() {}

    public Order(Long id, Long userId, BigDecimal total) {
        this.id = id;
        this.userId = userId;
        this.total = total;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public void setTotal(BigDecimal total) {
        this.total = total;
    }

    @Override
    public String toString() {
        return "Order{" + "id=" + id + ", userId=" + userId + ", total=" + total + '}';
    }
}
