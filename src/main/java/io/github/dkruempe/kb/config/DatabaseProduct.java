package io.github.dkruempe.kb.config;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;

/**
 * Small JDBC metadata helper so bootstrap and backup pick the right dialect
 * without trusting the configured URL (which may be a proxy or a test data source).
 */
public final class DatabaseProduct {

    private DatabaseProduct() {
    }

    public static String name(Connection connection) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        String product = metaData == null ? null : metaData.getDatabaseProductName();
        return product == null ? "unknown" : product;
    }

    public static boolean isH2(Connection connection) throws SQLException {
        return isH2(name(connection));
    }

    public static boolean isH2(String product) {
        return product != null && product.toUpperCase(java.util.Locale.ROOT).contains("H2");
    }
}
