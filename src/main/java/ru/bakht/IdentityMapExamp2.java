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

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * M10 — Persistence Context: 10 проверок шага D.
 */
public class IdentityMapExamp2 {

    static JdbcExecutor exec;
    static MetadataRegistry registry;
    static RowMapper<User> mapper;

    public static void main(String[] args) throws Exception {
        registry = new MetadataRegistry(new NamingStrategy());
        BasicTypeRegistry btr = new BasicTypeRegistryFactory().getRegistry();
        exec = new JdbcExecutor(DataSourceProvider.getDataSource(), registry, btr, new SqlGenerator());
        EntityMetadata<User> md = registry.get(User.class);
        mapper = new MetadataRowMapper<>(md, btr);

        cleanup();

        // 2. persist(new) -> id filled immediately, MANAGED, row exists
        try (EntityManager em = newManager()) {
            User u = new User();
            u.setName("m10-new");
            u.setAge(30);
            em.persist(u);
            System.out.println("2. after persist: id=" + u.getId() + " state=" + em.getState(u)
                    + " rows=" + countByName("m10-new"));
        }

        // 3. persist same again -> no-op, one row
        try (EntityManager em = newManager()) {
            User u = new User();
            u.setName("m10-once");
            em.persist(u);
            Long id = u.getId();
            em.persist(u);
            System.out.println("3. persist twice: id=" + id + " rows=" + countByName("m10-once"));
        }

        // 4. persist with existing id=1 -> IllegalStateException, no SELECT
        try (EntityManager em = newManager()) {
            User dup = new User(1L, "m10-dup", 1);
            try {
                em.persist(dup);
                System.out.println("4. FAIL: no exception");
            } catch (IllegalStateException e) {
                System.out.println("4. OK: " + e.getMessage());
            }
        }

        // 5. persist with non-existing id=500 -> IllegalStateException, no row
        try (EntityManager em = newManager()) {
            User ghost = new User(500L, "m10-ghost", 1);
            try {
                em.persist(ghost);
                System.out.println("5. FAIL: no exception");
            } catch (IllegalStateException e) {
                System.out.println("5. OK: " + e.getMessage() + " rows=" + countByName("m10-ghost"));
            }
        }

        // 6. find -> clear -> DETACHED
        try (EntityManager em = newManager()) {
            User u = em.find(User.class, 1L, mapper);
            em.clear();
            System.out.println("6. after clear state=" + em.getState(u));
        }

        // 7. merge(detached) -> different object, result MANAGED, arg DETACHED
        try (EntityManager em = newManager()) {
            User detached = new User(1L, "m10-merged", 77);
            User merged = em.merge(detached, mapper);
            System.out.println("7. merged==detached ? " + (merged == detached)
                    + " state(merged)=" + em.getState(merged)
                    + " state(detached)=" + em.getState(detached));
            em.flush();
            System.out.println("7. after flush db=" + dbName(1L));
        }

        // 8. merge(transient) -> different object, arg id stays null
        try (EntityManager em = newManager()) {
            User u = new User();
            u.setName("m10-merge-new");
            User merged = em.merge(u, mapper);
            System.out.println("8. merged==u ? " + (merged == u)
                    + " u.id=" + u.getId() + " merged.id=" + merged.getId()
                    + " state(merged)=" + em.getState(merged));
        }

        // 9. remove(transient) silent; remove(managed) -> REMOVED, contains=false, flush -> gone
        try (EntityManager em = newManager()) {
            User t = new User();
            t.setName("m10-transient");
            em.remove(t);
            System.out.println("9. remove(transient) state=" + em.getState(t));

            User u = new User();
            u.setName("m10-del");
            em.persist(u);
            Long id = u.getId();
            em.remove(u);
            System.out.println("9. after remove: state=" + em.getState(u) + " contains=" + em.contains(u));
            em.flush();
            System.out.println("9. after flush: find=" + em.find(User.class, id, mapper)
                    + " rows=" + countByName("m10-del"));
        }

        // 10. persist(new) + remove before flush -> INSERT then DELETE, no row
        try (EntityManager em = newManager()) {
            User u = new User();
            u.setName("m10-cancel");
            em.persist(u);
            em.remove(u);
            System.out.println("10. after persist+remove: contains=" + em.contains(u));
            em.flush();
            System.out.println("10. after flush: rows=" + countByName("m10-cancel"));
        }

        cleanup();
    }

    static EntityManager newManager() {
        return new EntityManager(new PersistenceContext(), exec, registry);
    }

    static void cleanup() throws SQLException {
        try (Connection c = DataSourceProvider.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("update users set name='Ali', age=23 where id=1")) {
            ps.executeUpdate();
        }
        try (Connection c = DataSourceProvider.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("delete from users where name like 'm10-%'")) {
            ps.executeUpdate();
        }
    }

    static int countByName(String name) throws SQLException {
        try (Connection c = DataSourceProvider.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("select count(*) from users where name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    static String dbName(Long id) throws SQLException {
        try (Connection c = DataSourceProvider.getDataSource().getConnection();
             PreparedStatement ps = c.prepareStatement("select name from users where id = ?")) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }
}
