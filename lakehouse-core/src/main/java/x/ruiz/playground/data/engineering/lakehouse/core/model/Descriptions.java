package x.ruiz.playground.data.engineering.lakehouse.core.model;

import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;

/** Package-private validation for optional table and column descriptions. */
final class Descriptions {

    /** Maximum allowed description length in characters. */
    static final int MAX_LENGTH = 1024;

    private Descriptions() {
    }

    /**
     * Validates an optional description.
     *
     * @param owner       human-readable owner included in error messages (for example {@code "column 'id'"})
     * @param description description to validate, or {@code null} when omitted
     * @throws InvalidTableModelException if present but blank or longer than {@link #MAX_LENGTH}
     */
    static void validate(String owner, String description) {
        if (description == null) {
            return;
        }
        if (description.isBlank()) {
            throw new InvalidTableModelException("Description must not be blank for " + owner);
        }
        if (description.length() > MAX_LENGTH) {
            throw new InvalidTableModelException(
                    "Description for " + owner + " exceeds " + MAX_LENGTH + " characters");
        }
    }
}
