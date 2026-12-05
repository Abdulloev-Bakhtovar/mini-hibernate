package ru.bakht.mapping;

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
}
