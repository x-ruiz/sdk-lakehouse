package x.ruiz.playground.data.engineering.lakehouse.core.model;

import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;

import java.util.Locale;

/**
 * Closed set of engine-agnostic canonical column types supported by {@code lakehouse-core}.
 *
 * <p>Engine adapter modules (such as {@code lakehouse-iceberg}) map each value to its
 * corresponding engine-native schema type.
 */
public enum ColumnType {
    /** Variable-length UTF-8 character string. */
    STRING,
    /** 32-bit signed integer. */
    INT,
    /** 64-bit signed integer. */
    BIGINT,
    /** 32-bit IEEE 754 floating-point number. */
    FLOAT,
    /** 64-bit IEEE 754 floating-point number. */
    DOUBLE,
    /** Fixed-point exact decimal number; always parameterized as {@code DECIMAL(p,s)} via {@link DataType}. */
    DECIMAL,
    /** Logical true/false value. */
    BOOLEAN,
    /** Calendar date without time-of-day or timezone. */
    DATE,
    /** Time of day with microsecond precision and no timezone. */
    TIME,
    /** UTC instant: a point in time with microsecond precision, stored with a timezone. */
    TIMESTAMP,
    /** Wall-clock timestamp with microsecond precision and no timezone. */
    TIMESTAMP_NTZ,
    /** Variable-length binary data. */
    BINARY,
    /** Universally unique identifier (128-bit). */
    UUID;

    /**
     * Parses a raw column type string case-insensitively after trimming surrounding whitespace.
     *
     * @param raw raw type name (for example, {@code "date"} or {@code " BIGINT "})
     * @return the matching canonical {@link ColumnType}
     * @throws InvalidTableModelException if {@code raw} is null, blank, or does not match a supported type
     */
    public static ColumnType fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidTableModelException("Column type must not be null or blank");
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        try {
            return ColumnType.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new InvalidTableModelException("Unsupported column type: '" + raw + "'", e);
        }
    }
}
