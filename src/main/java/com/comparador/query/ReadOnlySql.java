package com.comparador.query;

import com.comparador.ComparatorException;
import java.nio.file.Path;
import java.util.regex.Pattern;

/** Accepts a single SELECT or WITH statement and rejects anything else before it reaches the database. */
final class ReadOnlySql {

    /** Comments and quoted texts. They can contain words or semicolons that are not part of the statement. */
    private static final Pattern IGNORED =
            Pattern.compile("--[^\\r\\n]*|/\\*.*?(\\*/|$)|'[^']*('|$)|\"[^\"]*(\"|$)", Pattern.DOTALL);
    private static final Pattern QUERY = Pattern.compile("(SELECT|WITH)\\b.*",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private ReadOnlySql() {
    }

    /** Returns the statement without its final semicolon, which some databases do not accept. */
    static String check(String sql, Path file) {
        // Replaced by spaces of the same length, so positions are the same in both texts.
        String code = IGNORED.matcher(sql).replaceAll(match -> " ".repeat(match.group().length()));
        int end = code.indexOf(';');
        if (end < 0) {
            end = code.length();
        } else if (!code.substring(end).replace(";", "").isBlank()) {
            throw new ComparatorException("La query de " + file
                    + " no se ejecutó: contiene más de una sentencia. Deja una sola.");
        }
        if (!QUERY.matcher(code.substring(0, end).strip()).matches()) {
            throw new ComparatorException("La query de " + file
                    + " no se ejecutó: solo se permite una consulta que empiece con SELECT o WITH.");
        }
        return sql.substring(0, end);
    }
}
