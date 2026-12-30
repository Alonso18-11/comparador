package com.comparador.query;

import com.comparador.data.DataTable;
import com.comparador.data.TableSource;
import java.nio.file.Path;

/**
 * A query and the database where it runs.
 *
 * @param user null if the database does not need one
 * @param password null if the database does not need one
 */
public record QuerySource(String url, String user, String password, Path queryFile) implements TableSource {

    @Override
    public DataTable read() {
        return new QueryReader().read(this);
    }

    /** The url is not used because it can contain the name of a server. */
    @Override
    public String label() {
        return queryFile.toString();
    }

    /** Records print all their values by default, and that would reveal the password. */
    @Override
    public String toString() {
        return "QuerySource[" + queryFile + "]";
    }
}
