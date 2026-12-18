package com.studiomediatech.example.ai.data;

import java.util.List;
import java.util.Map;

public final class MarkdownTables {

    private MarkdownTables() {
    }

    public static String toMarkdown(List<Map<String, Object>> rows, int limit) {
        if (rows.isEmpty()) {
            return "No rows returned.";
        }

        var columns = rows.getFirst().keySet();
        var table = new StringBuilder("| ").append(String.join(" | ", columns)).append(" |\n|");
        columns.forEach(column -> table.append("---|"));
        table.append('\n');

        for (Map<String, Object> row : rows) {
            table.append("| ");
            for (String column : columns) {
                Object value = row.get(column);
                table.append(value == null ? "" : formatValue(value)).append(" | ");
            }
            table.append('\n');
        }

        if (rows.size() >= limit) {
            table.append("\n(truncated at ").append(limit).append(" rows)");
        }
        return table.toString();
    }

    private static String formatValue(Object value) {
        String text = String.valueOf(value).replace("|", "\\|");
        if (text.contains("\n")) {
            text = text.replace("\n", "<br/>");
        }
        return text;
    }
}
