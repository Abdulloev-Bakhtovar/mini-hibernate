package ru.bakht.jdbc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SqlGenerator {

    private final Map<Class<?>, String> insertSqlCache = new ConcurrentHashMap<>();
    private final Map<Class<?>, String> updateSqlCache = new ConcurrentHashMap<>();
    private final Map<Class<?>, String> selectSqlCache = new ConcurrentHashMap<>();
    private final Map<Class<?>, String> selectByIdSqlCache = new ConcurrentHashMap<>();
    private final Map<Class<?>, String> deleteSqlCache = new ConcurrentHashMap<>();

    public <T> String generateInsert(EntityMetadata<T> metadata) {
        return insertSqlCache.computeIfAbsent(
                metadata.getType(),
                type -> generateNewInsert(metadata)
        );
    }

    public <T> String generateUpdate(EntityMetadata<T> metadata) {
        return updateSqlCache.computeIfAbsent(
                metadata.getType(),
                type -> generateNewUpdate(metadata)
        );
    }

    public <T> String generateSelectById(EntityMetadata<T> metadata) {
        return selectByIdSqlCache.computeIfAbsent(
                metadata.getType(),
                type -> generateNewSelectById(metadata)
        );
    }

    public <T> String generateSelectAll(EntityMetadata<T> metadata) {
        return selectSqlCache.computeIfAbsent(
                metadata.getType(),
                type -> generateNewSelectAll(metadata)
        );
    }

    public <T> String generateDelete(EntityMetadata<T> metadata) {
        return deleteSqlCache.computeIfAbsent(
                metadata.getType(),
                type -> generateNewDelete(metadata)
        );
    }

    private <T> String generateNewDelete(EntityMetadata<T> metadata) {
        return "delete from " +
                metadata.getTableName() +
                " where " +
                metadata.getPrimaryKey().getColumnName() +
                " = ?";
    }

    private <T> String generateNewInsert(EntityMetadata<T> metadata) {
        StringBuilder sql = new StringBuilder("insert into " + metadata.getTableName() + " (");
        List<String> columnNames = new ArrayList<>();
        for (FieldMetadata field : metadata.getFields()) {
            if (field != metadata.getPrimaryKey()) {
                columnNames.add(field.getColumnName());
            }
        }

        if (columnNames.isEmpty()) {
            throw new IllegalStateException("No insertable fields for " + metadata.getType().getName());
        }

        sql.append(String.join(",", columnNames));
        sql.append(") values (");
        for (int i = 0; i < columnNames.size(); i++) {
            if (i == columnNames.size() - 1) {
                sql.append("?");
                continue;
            }
            sql.append("?,");
        }
        sql.append(")");
        return sql.toString();
    }

    private <T> String generateNewUpdate(EntityMetadata<T> metadata) {
        StringBuilder sql = new StringBuilder("update " + metadata.getTableName() + " set ");
        List<String> columnNames = new ArrayList<>();
        for (FieldMetadata field : metadata.getFields()) {
            if (field != metadata.getPrimaryKey()) {
                columnNames.add(field.getColumnName());
            }
        }
        if (columnNames.isEmpty()) {
            throw new IllegalStateException("No updatable fields for " + metadata.getType().getName());
        }
        for (int i = 0; i < columnNames.size(); i++) {
            if (i == columnNames.size() - 1) {
                sql.append(columnNames.get(i)).append(" = ? ");
                continue;
            }
            sql.append(columnNames.get(i)).append("= ?, ");
        }
        sql.append("where ").append(metadata.getPrimaryKey().getColumnName()).append(" = ?");
        return sql.toString();
    }

    private <T> String generateNewSelectById(EntityMetadata<T> metadata) {
        StringBuilder sql = new StringBuilder("select ");
        List<String> columnNames = new ArrayList<>();
        for (FieldMetadata field : metadata.getFields()) {
            columnNames.add(field.getColumnName());
        }
        if (columnNames.isEmpty()) {
            throw new IllegalStateException("No fields for " + metadata.getType().getName());
        }
        sql.append(String.join(",", columnNames))
                .append(" from ").append(metadata.getTableName())
                .append(" where ")
                .append(metadata.getPrimaryKey().getColumnName())
                .append(" = ?");

        return sql.toString();
    }

    private <T> String generateNewSelectAll(EntityMetadata<T> metadata) {
        StringBuilder sql = new StringBuilder("select ");
        List<String> columnNames = new ArrayList<>();
        for (FieldMetadata field : metadata.getFields()) {
            columnNames.add(field.getColumnName());
        }
        if (columnNames.isEmpty()) {
            throw new IllegalStateException("No fields for " + metadata.getType().getName());
        }
        sql.append(String.join(",", columnNames))
                .append(" from ").append(metadata.getTableName());
        return sql.toString();
    }
}
