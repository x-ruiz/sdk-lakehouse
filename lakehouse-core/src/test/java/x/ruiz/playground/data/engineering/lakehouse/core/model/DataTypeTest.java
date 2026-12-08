package x.ruiz.playground.data.engineering.lakehouse.core.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidTableModelException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataTypeTest {

    @Test
    void tc001ParsesDecimalWithSpacingAndRendersCanonicalForm() {
        DataType type = DataType.parse(" decimal( 18 , 4 ) ");

        assertThat(type.kind()).isEqualTo(ColumnType.DECIMAL);
        assertThat(type.precision()).isEqualTo(18);
        assertThat(type.scale()).isEqualTo(4);
        assertThat(type).hasToString("DECIMAL(18,4)");
    }

    @ParameterizedTest
    @ValueSource(strings = {"DECIMAL", "DECIMAL(39,0)", "DECIMAL(5,6)", "DECIMAL(0,0)", "DECIMAL(18)",
            "DECIMAL(18,4", "DECIMAL(,)", "DECIMAL(1,2,3)", "DECIMAL(a,b)", "DECIMAL(-1,0)", "DECIMAL((1,1))"})
    void tc002RejectsBadDecimals(String raw) {
        assertThatThrownBy(() -> DataType.parse(raw)).isInstanceOf(InvalidTableModelException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"FLOAT", "TIME", "TIMESTAMP_NTZ", "BINARY", "UUID"})
    void tc003ParsesNewKinds(String raw) {
        DataType type = DataType.parse(raw.toLowerCase());

        assertThat(type.kind()).isEqualTo(ColumnType.valueOf(raw));
        assertThat(type.precision()).isNull();
        assertThat(type).hasToString(raw);
    }

    @ParameterizedTest
    @ValueSource(strings = {"INT(4)", "STRING(10)", "FLOAT()", "STRING)"})
    void tc003RejectsStrayParameters(String raw) {
        assertThatThrownBy(() -> DataType.parse(raw)).isInstanceOf(InvalidTableModelException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "VARCHR"})
    void rejectsBlankAndUnknownKinds(String raw) {
        assertThatThrownBy(() -> DataType.parse(raw)).isInstanceOf(InvalidTableModelException.class);
    }

    @Test
    void rejectsNullInput() {
        assertThatThrownBy(() -> DataType.parse(null)).isInstanceOf(InvalidTableModelException.class);
    }
}
