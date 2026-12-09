package ru.bakht.model;

import java.math.BigDecimal;
import java.time.LocalDate;

public class Event extends Base {
    private String name;
    private LocalDate eventDate;
    private StatusType status;        // enum NEW, PAID
    private BigDecimal amount;
    private boolean active;       // примитив!

    public Event() {}

    public Event(Long id, String name, LocalDate eventDate, StatusType status, BigDecimal amount, boolean active) {
        this.id = id;
        this.name = name;
        this.eventDate = eventDate;
        this.status = status;
        this.amount = amount;
        this.active = active;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public LocalDate getEventDate() {
        return eventDate;
    }

    public void setEventDate(LocalDate eventDate) {
        this.eventDate = eventDate;
    }

    public StatusType getStatus() {
        return status;
    }

    public void setStatus(StatusType status) {
        this.status = status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public String toString() {
        return "Event{" +
                "id=" + id +
                ", name='" + name + '\'' +
                ", eventDate=" + eventDate +
                ", status=" + status +
                ", amount=" + amount +
                ", active=" + active +
                '}';
    }
}
