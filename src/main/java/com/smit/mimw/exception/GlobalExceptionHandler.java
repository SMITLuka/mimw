package com.smit.mimw.exception;

import com.smit.mimw.tenant.MimvSchemaException;
import com.smit.mimw.tenant.TenantConfigurationException;

import com.smit.mimw.dto.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotFound(ResourceNotFoundException ex) {
        log.warn("Resource not found: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .body(ApiResponse.error(ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiResponse<Void>> handleBadRequest(IllegalArgumentException ex) {
        log.warn("Bad request: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.error(ex.getMessage()));
    }

    @ExceptionHandler({SQLException.class, DataAccessException.class})
    public ResponseEntity<ApiResponse<Void>> handleDatabaseError(Exception ex) {
        log.error("Database connection error: {}", ex.getMessage(), ex);

        // MIMV tables missing and the SQL user may not create them: the message says what to run.
        for (Throwable t = ex; t != null; t = t.getCause()) {
            if (t instanceof MimvSchemaException schema) {
                return ResponseEntity
                        .status(HttpStatus.SERVICE_UNAVAILABLE)
                        .body(ApiResponse.error(schema.getMessage()));
            }
        }

        String loginError = loginErrorOf(ex);
        if (loginError != null) {
            return ResponseEntity
                    .status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(ApiResponse.error(loginError));
        }

        // The database refused the data (wrong type, missing value, duplicate key, too long text):
        // that is not a connection problem, so say what was refused.
        String dataError = dataErrorOf(ex);
        if (dataError != null) {
            return ResponseEntity
                    .status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error("Baza je odbila podatke obrasca: " + dataError
                            + " Provjerite vozila (npr. šifra vozila mora biti broj) i pokušajte ponovno."));
        }

        String message = "Greška u povezivanju sa bazom podataka. Provjerite mrežnu konfiguraciju.";
        
        if (ex.getMessage() != null && ex.getMessage().contains("timed out")) {
            message = "Timeout pri povezivanju sa AS400 bazom podataka. Baza podataka nije dostupna sa ovog servera.";
        }
        
        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error(message));
    }

    /**
     * SQL Server refused the login of the user from Integration Hub (wrong password, login missing
     * or disabled): a clear message instead of "check the network", otherwise null.
     */
    private static String loginErrorOf(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            String m = t.getMessage();
            if (m != null && m.contains("Login failed for user")) {
                return "SQL Server je odbio prijavu korisnika iz Integration Huba (" + m.replaceAll("\\s*ClientConnectionId:.*$", "")
                        + "). Provjerite da su SPRING_DATASOURCE_USERNAME i SPRING_DATASOURCE_PASSWORD u Hubu isti kao login na SQL Serveru"
                        + " i da login nije onemogućen.";
            }
        }
        return null;
    }

    /** Message of the SQL error when the database refused the data itself, otherwise null. */
    private static String dataErrorOf(Throwable ex) {
        for (Throwable t = ex; t != null; t = t.getCause()) {
            String m = t.getMessage();
            if (m == null) {
                continue;
            }
            String l = m.toLowerCase(java.util.Locale.ROOT);
            if (l.contains("error converting") || l.contains("conversion failed")
                    || l.contains("cannot insert the value null") || l.contains("constraint")
                    || l.contains("duplicate key") || l.contains("truncated")) {
                return m;
            }
        }
        return null;
    }

    @ExceptionHandler(TenantConfigurationException.class)
    public ResponseEntity<ApiResponse<Void>> handleTenantConfiguration(TenantConfigurationException ex) {
        log.error("Company configuration error: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ApiResponse.error(ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneral(Exception ex) {
        log.error("Unexpected error", ex);
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.error("Interna greška servera: " + ex.getMessage()));
    }
}

