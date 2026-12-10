package x.ruiz.playground.data.engineering.lakehouse.core.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.LakehouseException;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TableModelTest {

    private static final CatalogModel DATA_LAKE = new CatalogModel("data_lake");
    private static final NamespaceModel MARKET_DATA = new NamespaceModel(DATA_LAKE, "market_data");

    private static final List<ColumnModel> SAMPLE_COLUMNS = List.of(
            new ColumnModel("date", DataType.parse("DATE"), false, "Test column."),
            new ColumnModel("id", DataType.parse("BIGINT"), false, "Test column."),
            new ColumnModel("amount", DataType.parse("DECIMAL(38,9)"), true, "Test column.")
    );

    @Test
    void composesNamespaceModelAndExposesCatalogAndFqn() {
        TableModel spec = new TableModel(MARKET_DATA, "transactions", "Test table.", SAMPLE_COLUMNS, "date");

        assertThat(spec).isInstanceOf(LakehouseModel.class);
        assertThat(spec.catalog()).isEqualTo(DATA_LAKE);
        assertThat(spec.namespace()).isEqualTo(MARKET_DATA);
        assertThat(spec.name()).isEqualTo("transactions");
        assertThat(spec.fullyQualifiedName()).isEqualTo("data_lake.market_data.transactions");
        assertThat(spec.columns()).containsExactlyElementsOf(SAMPLE_COLUMNS);
        assertThat(spec.isPartitioned()).isTrue();
        assertThat(spec.partitionColumnOptional()).contains("date");
    }

    @Test
    void partitionColumnMatchesExistingColumnCaseInsensitivelyAndNormalizesToCanonicalName() {
        TableModel spec = new TableModel(MARKET_DATA, "transactions", "Test table.", SAMPLE_COLUMNS, "DATE");

        assertThat(spec.isPartitioned()).isTrue();
        assertThat(spec.partitionColumn()).isEqualTo("date");
        assertThat(spec.partitionColumnOptional()).contains("date");
    }

    @Test
    void unpartitionedTableModelAllowsNullPartitionColumn() {
        TableModel spec = new TableModel(MARKET_DATA, "transactions", "Test table.", SAMPLE_COLUMNS, null);

        assertThat(spec.isPartitioned()).isFalse();
        assertThat(spec.partitionColumnOptional()).isEmpty();
    }

    @Test
    void rejectsNullNamespaceModel() {
        assertThatThrownBy(() -> new TableModel(null, "transactions", "Test table.", SAMPLE_COLUMNS, "date"))
                .isInstanceOf(InvalidTableModelException.class)
                .isInstanceOf(LakehouseException.class);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "bad.table", "table name", "9table", "bad-table", "name$"})
    void rejectsInvalidTableName(String badName) {
        assertThatThrownBy(() -> new TableModel(MARKET_DATA, badName, "Test table.", SAMPLE_COLUMNS, null))
                .isInstanceOf(InvalidTableModelException.class)
                .isInstanceOf(LakehouseException.class);
    }

    @Test
    void rejectsNullOrEmptyColumns() {
        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", null, null))
                .isInstanceOf(InvalidTableModelException.class);

        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", List.of(), null))
                .isInstanceOf(InvalidTableModelException.class);
    }

    @Test
    void rejectsNullColumnEntry() {
        List<ColumnModel> withNull = new ArrayList<>();
        withNull.add(new ColumnModel("id", DataType.parse("BIGINT"), false, "Test column."));
        withNull.add(null);

        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", withNull, null))
                .isInstanceOf(InvalidTableModelException.class);
    }

    @Test
    void rejectsDuplicateColumnNamesCaseInsensitively() {
        List<ColumnModel> duplicates = List.of(
                new ColumnModel("id", DataType.parse("BIGINT"), false, "Test column."),
                new ColumnModel("ID", DataType.parse("STRING"), true, "Test column.")
        );

        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", duplicates, null))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("ID");
    }

    @Test
    void rejectsBlankOrNonExistentPartitionColumn() {
        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", SAMPLE_COLUMNS, "   "))
                .isInstanceOf(InvalidTableModelException.class);

        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", "Test table.", SAMPLE_COLUMNS, "non_existent"))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("non_existent");
    }

    @Test
    void defensivelyCopiesColumnsAndReturnsUnmodifiableList() {
        List<ColumnModel> mutable = new ArrayList<>(SAMPLE_COLUMNS);
        TableModel spec = new TableModel(MARKET_DATA, "transactions", "Test table.", mutable, "date");

        mutable.add(new ColumnModel("extra", DataType.parse("STRING"), true, "Test column."));

        assertThat(spec.columns()).hasSize(3);
        assertThatThrownBy(() -> spec.columns().add(new ColumnModel("mutated", DataType.parse("INT"), true, "Test column.")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void tc002RejectsMissingTableDescription() {
        assertThatThrownBy(() -> new TableModel(MARKET_DATA, "transactions", null, SAMPLE_COLUMNS, null))
                .isInstanceOf(InvalidTableModelException.class)
                .hasMessageContaining("transactions");
    }

    @Test
    void tc005RecordsHaveNoDescriptionLessConstructors() {
        assertThat(TableModel.class.getConstructors()).allSatisfy(c -> assertThat(c.getParameterCount()).isEqualTo(5));
        assertThat(ColumnModel.class.getConstructors()).allSatisfy(c -> assertThat(c.getParameterCount()).isEqualTo(4));
    }
}
