package ru.bakht.jdbc;

import com.zaxxer.hikari.HikariDataSource;

public class DataSourceProvider {

    private static volatile HikariDataSource dataSource;

    private static final String url = "jdbc:postgresql://localhost:5433/hiber";
    private static final String user = "hiber";
    private static final String password = "hiber";

    public static HikariDataSource getDataSource() {
        if (dataSource == null) {
            synchronized (DataSourceProvider.class) {
                if (dataSource == null) {
                    initConfig();
                }
            }
        }
        return dataSource;
    }

    private static void initConfig() {
        dataSource = new HikariDataSource();
        dataSource.setJdbcUrl(url);
        dataSource.setUsername(user);
        dataSource.setPassword(password);
        dataSource.setMaximumPoolSize(5);
    }
}
