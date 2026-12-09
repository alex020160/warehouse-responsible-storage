package ru.mirea.warehouse.infrastructure;

import java.sql.*;
import java.util.Properties;

/** Секреты поступают только из окружения и не выводятся в сообщениях. */
public final class DatabaseConfig {
    private final String url;
    private final String user;
    private final String password;
    public DatabaseConfig(String url, String user, String password) {
        if (url == null || !url.startsWith("jdbc:postgresql://") || url.contains("?") || url.contains("@"))
            throw new IllegalArgumentException("DB_URL: используйте jdbc:postgresql://host:port/database без параметров и пароля.");
        if (user == null || user.isBlank()) throw new IllegalArgumentException("Укажите DB_USER.");
        this.url=url; this.user=user; this.password=password == null ? "" : password;
    }
    public static DatabaseConfig fromEnvironment() {
        return new DatabaseConfig(System.getenv("DB_URL"),System.getenv("DB_USER"),System.getenv("DB_PASSWORD"));
    }
    public Connection open() throws SQLException {
        Properties properties=new Properties(); properties.setProperty("user",user); properties.setProperty("password",password);
        properties.setProperty("connectTimeout","5"); properties.setProperty("socketTimeout","30");
        properties.setProperty("ApplicationName","warehouse-kt4");
        properties.setProperty("options","-c search_path=public -c lock_timeout=5000 -c statement_timeout=15000");
        return DriverManager.getConnection(url,properties);
    }
}
