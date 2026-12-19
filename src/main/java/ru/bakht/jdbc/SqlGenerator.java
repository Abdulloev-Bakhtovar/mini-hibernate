package ru.bakht.jdbc;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class SqlGenerator {

    // Ключ — EntityMetadata, а не Class: SQL зависит от имён таблицы/колонок,
    // а они вычисляются NamingStrategy при построении метаданных.
    // Два реестра с разными стратегиями дают два разных EntityMetadata на один класс.
    private final Map<EntityMetadata<?>, String> insertSqlCache = new ConcurrentHashMap<>();
    private final Map<EntityMetadata<?>, String> updateSqlCache = new ConcurrentHashMap<>();
    private final Map<EntityMetadata<?>, String> selectSqlCache = new ConcurrentHashMap<>();
    private final Map<EntityMetadata<?>, String> selectByIdSqlCache = new ConcurrentHashMap<>();
    private final Map<EntityMetadata<?>, String> deleteSqlCache = new ConcurrentHashMap<>();
    private final Map<EntityMetadata<?>, String> existsByIdCache = new ConcurrentHashMap<>();

    public <T> String generateInsert(EntityMetadata<T> metadata) {
        return insertSqlCache.computeIfAbsent(metadata, md -> generateNewInsert(metadata));
    }

    public <T> String generateUpdate(EntityMetadata<T> metadata, List<FieldMetadata> changedFields) {
        String sql = generateNewUpdate(metadata, changedFields);
        if (metadata.getFields().size() == changedFields.size()) {
            return updateSqlCache.computeIfAbsent(metadata, md -> sql);
        }
        return sql;
    }

    public <T> String generateSelectById(EntityMetadata<T> metadata) {
        return selectByIdSqlCache.computeIfAbsent(metadata, md -> generateNewSelectById(metadata));
    }

    public <T> String generateSelectAll(EntityMetadata<T> metadata) {
        return selectSqlCache.computeIfAbsent(metadata, md -> generateNewSelectAll(metadata));
    }

    public <T> String generateDelete(EntityMetadata<T> metadata) {
        return deleteSqlCache.computeIfAbsent(metadata, md -> generateNewDelete(metadata));
    }

    public <T> String generateExistsById(EntityMetadata<T> metadata) {
        return existsByIdCache.computeIfAbsent(metadata, md -> generateNewExistsById(metadata));
    }

    public <T> String generateNewExistsById(EntityMetadata<T> metadata) {
        return "select exists (select 1 from " + metadata.getTableName()
                + " where " + metadata.getPrimaryKey().getColumnName() + " = ?)";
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

    private <T> String generateNewUpdate(EntityMetadata<T> metadata, List<FieldMetadata> changedFields) {
        StringBuilder sql = new StringBuilder("update " + metadata.getTableName() + " set ");
        List<String> columnNames = new ArrayList<>();
        for (FieldMetadata field : changedFields) {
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
