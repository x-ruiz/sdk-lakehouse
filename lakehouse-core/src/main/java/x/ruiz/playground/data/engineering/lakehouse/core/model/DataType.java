package x.ruiz.playground.data.engineering.lakehouse.core.model;

import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;

/**
 * Immutable column data type: a {@link ColumnType} kind plus the parameters that kind requires.
 *
 * <p>Only {@link ColumnType#DECIMAL} is parameterized ({@code DECIMAL(p,s)}); every other kind
 * must carry no parameters. Instances are normally created via {@link #parse(String)}.
 *
 * @param kind      non-null type kind
 * @param precision decimal precision {@code 1..38}, set only for {@link ColumnType#DECIMAL}
 * @param scale     decimal scale {@code 0..precision}, set only for {@link ColumnType#DECIMAL}
 */
public record DataType(ColumnType kind, Integer precision, Integer scale) {

    private static final int MAX_DECIMAL_PRECISION = 38;

    /**
     * Validates the kind and its parameters.
     *
     * @throws InvalidTableModelException if {@code kind} is null, a {@code DECIMAL} lacks a valid
     *                                    precision and scale, or another kind carries parameters
     */
    public DataType {
        if (kind == null) {
            throw new InvalidTableModelException("Data type kind must not be null");
        }
        if (kind == ColumnType.DECIMAL) {
            if (precision == null || scale == null) {
                throw new InvalidTableModelException("DECIMAL requires precision and scale, e.g. DECIMAL(18,4)");
            }
            if (precision < 1 || precision > MAX_DECIMAL_PRECISION) {
                throw new InvalidTableModelException(
                        "DECIMAL precision must be between 1 and 38 but was " + precision);
            }
            if (scale < 0 || scale > precision) {
                throw new InvalidTableModelException(
                        "DECIMAL scale must be between 0 and precision (" + precision + ") but was " + scale);
            }
        } else if (precision != null || scale != null) {
            throw new InvalidTableModelException("Type " + kind + " does not accept parameters");
        }
    }

    /**
     * Parses a type string such as {@code "STRING"} or {@code " decimal( 18 , 4 ) "}.
     *
     * <p>Case-insensitive; whitespace around the kind, parentheses, and comma is ignored.
     *
     * @param raw raw type string
     * @return the parsed type
     * @throws InvalidTableModelException if {@code raw} is null, blank, unknown, malformed, or has
     *                                    missing, out-of-range, or unexpected parameters
     */
    public static DataType parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidTableModelException("Column type must not be null or blank");
        }
        String trimmed = raw.trim();
        int open = trimmed.indexOf('(');
        if (open < 0) {
            if (trimmed.indexOf(')') >= 0) {
                throw malformed(raw);
            }
            return new DataType(ColumnType.fromString(trimmed), null, null);
        }
        if (trimmed.indexOf('(', open + 1) >= 0 || trimmed.indexOf(')') != trimmed.length() - 1) {
            throw malformed(raw);
        }
        ColumnType kind = ColumnType.fromString(trimmed.substring(0, open));
        if (kind != ColumnType.DECIMAL) {
            throw new InvalidTableModelException("Type " + kind + " does not accept parameters: '" + raw + "'");
        }
        String[] parts = trimmed.substring(open + 1, trimmed.length() - 1).split(",", -1);
        if (parts.length != 2) {
            throw new InvalidTableModelException("DECIMAL requires exactly (precision,scale): '" + raw + "'");
        }
        return new DataType(kind, parseInt(parts[0], raw), parseInt(parts[1], raw));
    }

    /**
     * Renders the canonical upper-case form with no spaces, e.g. {@code DECIMAL(18,4)} or {@code STRING}.
     *
     * @return canonical type string
     */
    @Override
    public String toString() {
        return kind == ColumnType.DECIMAL ? "DECIMAL(" + precision + "," + scale + ")" : kind.name();
    }

    private static int parseInt(String part, String raw) {
        String digits = part.trim();
        if (!digits.matches("\\d{1,9}")) {
            throw new InvalidTableModelException("Invalid DECIMAL parameter '" + digits + "' in '" + raw + "'");
        }
        return Integer.parseInt(digits);
    }

    private static InvalidTableModelException malformed(String raw) {
        return new InvalidTableModelException("Malformed column type: '" + raw + "'");
    }
}
