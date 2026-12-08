package x.ruiz.playground.data.engineering.lakehouse.core.model;

import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;

/**
 * Immutable leaf specification describing a single table column.
 *
 * <p>Intentionally does not implement {@link LakehouseModel} and holds no back-reference
 * to its owning {@link TableModel} to keep the spec graph strictly acyclic.
 *
 * @param name        validated column identifier matching {@link LakehouseModel#VALID_IDENTIFIER}
 * @param type        non-null {@link DataType}
 * @param nullable    whether the column permits {@code null} values
 * @param description optional documentation, 1 to 1024 non-blank characters, or {@code null}
 */
public record ColumnModel(String name, DataType type, boolean nullable, String description) {

    /**
     * Validates the column name, type, and optional description.
     *
     * @throws InvalidTableModelException if {@code name} is invalid, {@code type} is null, or
     *                                    {@code description} is blank or too long
     */
    public ColumnModel {
        LakehouseModel.validateIdentifier("column name", name, InvalidTableModelException::new);
        if (type == null) {
            throw new InvalidTableModelException("Column type must not be null for column '" + name + "'");
        }
        Descriptions.validate("column '" + name + "'", description);
    }

    /**
     * Creates a column model without a description (equivalent to passing {@code null} for it).
     *
     * @param name     validated column identifier
     * @param type     non-null {@link DataType}
     * @param nullable whether the column permits {@code null} values
     */
    public ColumnModel(String name, DataType type, boolean nullable) {
        this(name, type, nullable, null);
    }
}
