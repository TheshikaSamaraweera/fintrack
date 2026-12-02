package com.fintrack.transactions.internal;

/**
 * Minimal RFC 4180 CSV writing. Text cells that a spreadsheet would treat as a formula (starting with
 * {@code = + - @}, tab or CR) get a leading apostrophe, so an expense note can't run code when the export is
 * opened (CSV injection). Number cells are written as-is.
 */
final class Csv {

    private Csv() {
    }

    static String text(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        String safe = (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r')
                ? "'" + value : value;
        return quote(safe);
    }

    static String number(String value) {
        return value == null ? "" : value;
    }

    /** Joins already-encoded cells; lines end with CRLF. */
    static String row(String... cells) {
        return String.join(",", cells) + "\r\n";
    }

    private static String quote(String value) {
        boolean needs = value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        return needs ? "\"" + value.replace("\"", "\"\"") + "\"" : value;
    }
}
