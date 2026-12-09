package ru.bakht.mapping;

import java.util.Locale;

public class NamingStrategy {

    // "userId" → "user_id", "id" → "id"
    public String toColumnName(String fieldName) {
        StringBuilder columnName = new StringBuilder();

        for (int i = 0; i < fieldName.length(); i++) {
            char c = fieldName.charAt(i);
            if (Character.isUpperCase(c)) {
                columnName.append("_").append(Character.toLowerCase(c));
            } else {
                columnName.append(c);
            }
        }
        return columnName.toString();
    }

    // User → users
    public String toTableName(String simpleName) {
        return simpleName.toLowerCase(Locale.ROOT) + "s";
    }
}
