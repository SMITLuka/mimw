package com.smit.mimw.tenant;

import java.sql.SQLException;

/**
 * The MIMV tables (or some of their columns) are missing in the company database and the SQL user
 * from Integration Hub is not allowed to create them. The message says what an admin has to run.
 */
public class MimvSchemaException extends SQLException {

    private static final long serialVersionUID = 1L;

    public MimvSchemaException(String database, String user, SQLException cause) {
        super("U bazi " + database + " nedostaju MIMV tablice ili kolone, a SQL korisnik '" + user //$NON-NLS-1$ //$NON-NLS-2$
                + "' ih ne može napraviti (" + cause.getMessage() + "). Administrator baze neka jednom pokrene: " //$NON-NLS-1$ //$NON-NLS-2$
                + "GRANT CREATE TABLE TO [" + user + "]; " //$NON-NLS-1$ //$NON-NLS-2$
                + "GRANT ALTER, REFERENCES, SELECT, INSERT, UPDATE, DELETE ON SCHEMA::dbo TO [" + user + "]; " //$NON-NLS-1$ //$NON-NLS-2$
                + "nakon toga MIMW sam napravi tablice.", cause); //$NON-NLS-1$
    }
}
