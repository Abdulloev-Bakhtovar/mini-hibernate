package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;
import ru.bakht.mapping.type.BasicType;
import ru.bakht.mapping.type.BasicTypeRegistry;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class JdbcExecutor {

    private final DataSource dataSource;
    private final MetadataRegistry metadataRegistry;
    private final BasicTypeRegistry basicTypeRegistry;
    private final SqlGenerator sqlGenerator;

    public JdbcExecutor(DataSource dataSource, MetadataRegistry metadataRegistry,
                        BasicTypeRegistry basicTypeRegistry, SqlGenerator sqlGenerator) {
        this.dataSource = dataSource;
        this.metadataRegistry = metadataRegistry;
        this.basicTypeRegistry = basicTypeRegistry;
        this.sqlGenerator = sqlGenerator;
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

    @SuppressWarnings("unchecked")
    public <T> void insert(T entity) throws SQLException {
        if (entity == null) {
            throw new IllegalArgumentException("Entity must not be null");
        }

        EntityMetadata<T> metadata = metadataRegistry.get((Class<T>) entity.getClass());
        String generatedInsert = sqlGenerator.generateInsert(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(
                        generatedInsert,
                        java.sql.Statement.RETURN_GENERATED_KEYS
                )
        ) {
            int index = 1;

            for (FieldMetadata field : metadata.getFields()) {
                if (metadata.getPrimaryKey() == field) {
                    continue;
                }

                BasicType<?, ?> basicType = basicTypeRegistry.get(field.getType());
                Object value;
                try {
                    value = field.getField().get(entity);
                } catch (IllegalAccessException e) {
                    throw new SQLException(
                            "Не удалось получить значение поля " + field.getFieldName(),
                            e
                    );
                }

                basicType.bindValue(statement, index++, value);
            }

            int affectedRows = statement.executeUpdate();
            if (affectedRows != 1) {
                throw new SQLException("Ожидалась вставка одной записи, но вставлено: " + affectedRows);
            }

            try (ResultSet generatedKeys = statement.getGeneratedKeys()) {
                if (!generatedKeys.next()) {
                    throw new SQLException("База данных не вернула сгенерированный ID");
                }

                Object generatedId = generatedKeys.getObject(1);
                FieldMetadata idField = metadata.getPrimaryKey();

                try {
                    idField.getField().set(entity, generatedId);
                } catch (IllegalAccessException | IllegalArgumentException e) {
                    throw new SQLException(
                            "Не удалось записать сгенерированный ID в объект",
                            e
                    );
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    public <T> void update(T entity) throws SQLException {
        if (entity == null) {
            throw new IllegalArgumentException("Entity must not be null");
        }
        EntityMetadata<T> metadata = metadataRegistry.get((Class<T>) entity.getClass());
        String generatedUpdate = sqlGenerator.generateUpdate(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(generatedUpdate)
        ) {
            int index = 1;

            FieldMetadata primaryKey = metadata.getPrimaryKey();
            for (FieldMetadata field : metadata.getFields()) {
                if (primaryKey == field) {
                    continue;
                }
                BasicType<?, ?> basicType = basicTypeRegistry.get(field.getType());
                Object value;
                try {
                    value = field.getField().get(entity);
                } catch (IllegalAccessException e) {
                    throw new SQLException(
                            "Не удалось получить значение поля " + field.getFieldName(),
                            e
                    );
                }
                basicType.bindValue(statement, index++, value);
            }

            BasicType<?, ?> basicType = basicTypeRegistry.get(primaryKey.getType());
            Object value;
            try {
                value = primaryKey.getField().get(entity);
            } catch (IllegalAccessException e) {
                throw new SQLException(
                        "Не удалось получить значение поля " + primaryKey.getFieldName(),
                        e
                );
            }
            basicType.bindValue(statement, index, value);

            int affectedRows = statement.executeUpdate();
            if (affectedRows != 1) {
                throw new SQLException("Ожидалась обновление одной записи, но обновлен: " + affectedRows);
            }
        }
    }

    public <T> Optional<T> selectById(Class<T> clazz, Object id) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String generatedSelectById = sqlGenerator.generateSelectById(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(generatedSelectById)
        ) {
            for (FieldMetadata field : metadata.getFields()) {
                if (metadata.getPrimaryKey() == field) {
                    BasicType<?, ?> basicType = basicTypeRegistry.get(field.getType());
                    basicType.bindValue(statement, 1, id);
                }
            }

            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    T first = mapRow(metadata, basicTypeRegistry, resultSet);
                    if (resultSet.next()) {
                        throw new SQLException("Найден боле одного записи с такой id");
                    }
                    return Optional.ofNullable(first);
                }
                return Optional.empty();
            }
        }
    }

    public <T> List<T> selectAll(Class<T> clazz) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String generatedSelectAll = sqlGenerator.generateSelectAll(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(generatedSelectAll)
        ) {
            try (ResultSet resultSet = statement.executeQuery()) {
                List<T> results = new ArrayList<>();
                while (resultSet.next()) {
                    T tmpEntity = mapRow(metadata, basicTypeRegistry, resultSet);
                    results.add(tmpEntity);
                }
                return results;
            }
        }
    }

    public <T> void deleteById(Class<T> clazz, Object id) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String generatedDeleteById = sqlGenerator.generateDelete(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(generatedDeleteById)
        ) {
            FieldMetadata primaryKey = metadata.getPrimaryKey();
            BasicType<?, ?> basicType = basicTypeRegistry.get(primaryKey.getType());
            basicType.bindValue(statement, 1, id);
            int affectedRows = statement.executeUpdate();
            if (affectedRows > 1) {
                throw new SQLException("Ожидалась удаление одной записи, но удалено: " + affectedRows);
            }
            if (affectedRows < 1) {
                throw new SQLException("Запись не найдена с идентификатором: " + id);
            }
        }
    }

    private <T> T mapRow(EntityMetadata<T> entityMetadata, BasicTypeRegistry registry, ResultSet resultSet) throws SQLException {
        T obj;
        try {
            obj = entityMetadata.getConstructor().newInstance();
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            throw new RuntimeException(e);
        }
        for (FieldMetadata fm : entityMetadata.getFields()) {
            BasicType<?, ?> basicType = registry.get(fm.getType());
            Object value = basicType.extract(resultSet, fm.getColumnName());
            try {
                fm.getField().set(obj, value);
            } catch (IllegalAccessException e) {
                throw new RuntimeException(e);
            }
        }

        return obj;
    }
}
