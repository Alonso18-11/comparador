package com.comparador.ui;

import com.comparador.compare.RecordKey;
import com.comparador.data.DataRow;

/**
 * One line of the table of problems. A record can have several.
 *
 * @param description what happened, and in which side if it matters
 * @param key the key as text; empty if the record does not have one
 * @param otherKey the key in the right side if it is not the same text; otherwise empty
 * @param rows where to find it in its file
 * @param leftRow the record in the left side, or null if it is not there or there are several
 * @param rightRow the same in the right side
 */
record Problem(
        Group group, String description, String key, String otherKey, String rows, String column, String left,
        String right, DataRow leftRow, DataRow rightRow) {

    enum Group {
        ONLY_IN_LEFT("Solo en izquierda", true),
        ONLY_IN_RIGHT("Solo en derecha", true),
        LOST_ZEROS("Ceros iniciales perdidos", true),
        DIFFERENCES("Diferencias", true),
        DUPLICATE_KEYS("Claves duplicadas", false),
        EMPTY_KEYS("Claves vacías", false),
        INVALID_VALUES("Valores inválidos", false);

        final String label;
        /** The others are only listed if there is any. */
        final boolean alwaysListed;

        Group(String label, boolean alwaysListed) {
            this.label = label;
            this.alwaysListed = alwaysListed;
        }
    }

    static String text(RecordKey key) {
        return String.join(", ", key.values());
    }

    boolean isFor(String search) {
        return key.contains(search) || otherKey.contains(search);
    }
}
