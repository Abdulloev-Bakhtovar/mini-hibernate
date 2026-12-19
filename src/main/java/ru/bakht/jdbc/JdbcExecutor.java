package ru.bakht.jdbc;

import ru.bakht.mapping.RowMapper;
import ru.bakht.mapping.type.BasicType;
import ru.bakht.mapping.type.BasicTypeRegistry;

import javax.sql.DataSource;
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

    @Deprecated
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

    @Deprecated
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

    public <T> void insert(T entity) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            insert(connection, entity);
        }
    }

    public <T> void update(T entity) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            update(connection, entity, null);
        }
    }

    @SuppressWarnings("unchecked")
    public <T> void insert(Connection connection, T entity) throws SQLException {
        if (entity == null) {
            throw new IllegalArgumentException("Entity must not be null");
        }

        EntityMetadata<T> metadata = metadataRegistry.get((Class<T>) entity.getClass());
        String generatedInsert = sqlGenerator.generateInsert(metadata);

        try (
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
    public <T> void update(Connection connection, T entity, List<FieldMetadata> changedFields) throws SQLException {
        if (entity == null) {
            throw new IllegalArgumentException("Entity must not be null");
        }
        EntityMetadata<T> metadata = metadataRegistry.get((Class<T>) entity.getClass());
        List<FieldMetadata> fields = changedFields != null ? changedFields : metadata.getFields();
        String generatedUpdate = sqlGenerator.generateUpdate(metadata, fields);

        try (
                PreparedStatement statement = connection.prepareStatement(generatedUpdate)
        ) {
            int index = 1;

            FieldMetadata primaryKey = metadata.getPrimaryKey();
            for (FieldMetadata field : fields) {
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

    public <T> void deleteById(Class<T> clazz, Object id) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            deleteById(connection, clazz, id);
        }
    }

    public <T> List<T> selectAll(Class<T> clazz, RowMapper<T> rowMapper) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return selectAll(connection, clazz, rowMapper);
        }
    }

    public <T> Optional<T> selectById(Class<T> clazz, Object id, RowMapper<T> rowMapper) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            return selectById(connection, clazz, id, rowMapper);
        }
    }

    public <T> Optional<T> selectById(Connection connection, Class<T> clazz, Object id, RowMapper<T> rowMapper) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String sql = sqlGenerator.generateSelectById(metadata);

        try (
                PreparedStatement statement = connection.prepareStatement(sql)
        ) {
            FieldMetadata primaryKey = metadata.getPrimaryKey();
            BasicType<?, ?> basicType = basicTypeRegistry.get(primaryKey.getType());
            basicType.bindValue(statement, 1, id);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    return Optional.empty();
                }
                T entity = rowMapper.mapRow(resultSet);
                if (resultSet.next()) {
                    throw new SQLException("Найдено больше одной записи по id=" + id);
                }
                return Optional.of(entity);
            }
        }
    }

    public <T> List<T> selectAll(Connection connection, Class<T> clazz, RowMapper<T> rowMapper) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String sql = sqlGenerator.generateSelectAll(metadata);

        try (
                PreparedStatement statement = connection.prepareStatement(sql);
                ResultSet resultSet = statement.executeQuery()
        ) {
            List<T> result = new ArrayList<>();
            while (resultSet.next()) {
                result.add(rowMapper.mapRow(resultSet));
            }
            return result;
        }
    }

    public <T> void deleteById(Connection connection, Class<T> clazz, Object id) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String generatedDeleteById = sqlGenerator.generateDelete(metadata);

        try (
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

    public <T> boolean existsById(Class<T> clazz, Object id) throws SQLException {
        EntityMetadata<T> metadata = metadataRegistry.get(clazz);
        String sql = sqlGenerator.generateExistsById(metadata);

        try (
                Connection connection = dataSource.getConnection();
                PreparedStatement statement = connection.prepareStatement(sql)
        ) {
            FieldMetadata primaryKey = metadata.getPrimaryKey();
            BasicType<?, ?> basicType = basicTypeRegistry.get(primaryKey.getType());
            basicType.bindValue(statement, 1, id);

            try (ResultSet resultSet = statement.executeQuery()) {
                if (resultSet.next()) {
                    return resultSet.getBoolean(1);
                }

                throw new SQLException("Запрос EXISTS не вернул результат");
            }
        }
    }


    public <T> T inTransaction(SqlWork<T> work) throws SQLException {
        if (work == null) {
            throw new IllegalArgumentException("SqlWork must not be null");
        }

        try (Connection connection = dataSource.getConnection()) {
            boolean originalAutoCommit = connection.getAutoCommit();
            try {
                connection.setAutoCommit(false);

                T result = work.execute(connection);

                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackException) {
                    e.addSuppressed(rollbackException);
                }

                throw e;
            } finally {
                try {
                    connection.setAutoCommit(originalAutoCommit);
                } catch (SQLException ignored) {
                    // Соединение всё равно будет закрыто.
                }
            }
        }
    }

}
