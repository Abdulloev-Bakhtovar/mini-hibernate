package ru.bakht;

import ru.bakht.jdbc.DataSourceProvider;
import ru.bakht.jdbc.EntityMetadata;
import ru.bakht.jdbc.JdbcExecutor;
import ru.bakht.jdbc.MetadataRegistry;
import ru.bakht.jdbc.SqlGenerator;
import ru.bakht.mapping.MetadataRowMapper;
import ru.bakht.mapping.NamingStrategy;
import ru.bakht.mapping.RowMapper;
import ru.bakht.mapping.type.BasicTypeRegistry;
import ru.bakht.mapping.type.BasicTypeRegistryFactory;
import ru.bakht.model.User;
import ru.bakht.persistence.EntityManager;
import ru.bakht.persistence.PersistenceContext;

import java.sql.SQLException;

public class IdentityMapExamp {

    public static void main(String[] args) throws SQLException, IllegalAccessException {
        NamingStrategy namingStrategy = new NamingStrategy();
        MetadataRegistry metadataRegistry = new MetadataRegistry(namingStrategy);
        BasicTypeRegistryFactory factory = new BasicTypeRegistryFactory();
        BasicTypeRegistry basicTypeRegistry = factory.getRegistry();
        SqlGenerator sqlGenerator = new SqlGenerator();

        JdbcExecutor jdbcExecutor = new JdbcExecutor(
                DataSourceProvider.getDataSource(),
                metadataRegistry,
                basicTypeRegistry,
                sqlGenerator
        );

        EntityMetadata<User> metadata = metadataRegistry.get(User.class);
        RowMapper<User> rowMapper = new MetadataRowMapper<>(metadata, basicTypeRegistry);
        PersistenceContext persistenceContext = new PersistenceContext();
        EntityManager entityManager = new EntityManager(persistenceContext, jdbcExecutor, metadataRegistry);
//        User first = entityManager.find(User.class, 1L, rowMapper);
//        User second = entityManager.find(User.class, 1L, rowMapper);
//        System.out.println(first == second);
//        entityManager.close();

        /*User user = entityManager.find(User.class, 1L, rowMapper);

        entityManager.remove(user);
        entityManager.persist(user);

        User second = entityManager.find(User.class, 1L, rowMapper);

        System.out.println(user == second); // true*/


        User user = entityManager.find(User.class, 1L, rowMapper);

        user.setName("Root309");
        //entityManager.remove(user);

        entityManager.flush();
    }
}