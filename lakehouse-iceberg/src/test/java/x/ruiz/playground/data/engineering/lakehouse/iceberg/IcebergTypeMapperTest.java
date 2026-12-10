package x.ruiz.playground.data.engineering.lakehouse.iceberg;

import org.apache.iceberg.PartitionField;
import org.apache.iceberg.PartitionSpec;
import org.apache.iceberg.Schema;
import org.apache.iceberg.catalog.Namespace;
import org.apache.iceberg.catalog.TableIdentifier;
import org.apache.iceberg.types.Types;
import org.junit.jupiter.api.Test;
import x.ruiz.playground.data.engineering.lakehouse.core.model.CatalogModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.ColumnModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.DataType;
import x.ruiz.playground.data.engineering.lakehouse.core.model.NamespaceModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.TableModel;

import java.lang.reflect.Modifier;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IcebergTypeMapperTest {

    @Test
    void tc011MapsAllCanonicalColumnTypesNullabilityIdsPartitionsAndIdentifiers() {
        CatalogModel catalog = new CatalogModel("data_lake");
        NamespaceModel namespace = new NamespaceModel(catalog, "market_data");
        List<ColumnModel> columns = List.of(
                new ColumnModel("c_string", DataType.parse("STRING"), false, "Test column."),
                new ColumnModel("c_int", DataType.parse("INT"), true, "Test column."),
                new ColumnModel("c_bigint", DataType.parse("BIGINT"), false, "Test column."),
                new ColumnModel("c_double", DataType.parse("DOUBLE"), true, "Test column."),
                new ColumnModel("c_boolean", DataType.parse("BOOLEAN"), false, "Test column."),
                new ColumnModel("c_date", DataType.parse("DATE"), false, "Test column."),
                new ColumnModel("c_timestamp", DataType.parse("TIMESTAMP"), true, "Test column."),
                new ColumnModel("c_decimal", DataType.parse("DECIMAL(38,9)"), true, "Test column.")
        );
        TableModel partitionedTable = new TableModel(namespace, "all_types", "Test table.", columns, "c_date");
        TableModel unpartitionedTable = new TableModel(namespace, "unpartitioned", "Test table.", columns, null);

        Schema schema = IcebergTypeMapper.toIcebergSchema(columns);
        assertThat(schema.columns()).hasSize(8);

        assertField(schema.columns().get(0), 1, "c_string", Types.StringType.get(), false);
        assertField(schema.columns().get(1), 2, "c_int", Types.IntegerType.get(), true);
        assertField(schema.columns().get(2), 3, "c_bigint", Types.LongType.get(), false);
        assertField(schema.columns().get(3), 4, "c_double", Types.DoubleType.get(), true);
        assertField(schema.columns().get(4), 5, "c_boolean", Types.BooleanType.get(), false);
        assertField(schema.columns().get(5), 6, "c_date", Types.DateType.get(), false);
        assertField(schema.columns().get(6), 7, "c_timestamp", Types.TimestampType.withZone(), true);
        assertField(schema.columns().get(7), 8, "c_decimal", Types.DecimalType.of(38, 9), true);

        PartitionSpec partitionedSpec = IcebergTypeMapper.toPartitionSpec(schema, partitionedTable);
        assertThat(partitionedSpec.isPartitioned()).isTrue();
        assertThat(partitionedSpec.fields()).hasSize(1);
        PartitionField partitionField = partitionedSpec.fields().get(0);
        assertThat(partitionField.name()).isEqualTo("c_date");
        assertThat(partitionField.transform().isIdentity()).isTrue();

        PartitionSpec unpartitionedSpec = IcebergTypeMapper.toPartitionSpec(schema, unpartitionedTable);
        assertThat(unpartitionedSpec.isUnpartitioned()).isTrue();

        assertThat(IcebergTypeMapper.toIcebergNamespace(namespace)).isEqualTo(Namespace.of("market_data"));
        assertThat(IcebergTypeMapper.toIcebergTableIdentifier(partitionedTable))
                .isEqualTo(TableIdentifier.of(Namespace.of("market_data"), "all_types"));
    }

    @Test
    void tc006MapsEveryKindAndParameterizedDecimal() {
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("STRING"))).isEqualTo(Types.StringType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("INT"))).isEqualTo(Types.IntegerType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("BIGINT"))).isEqualTo(Types.LongType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("FLOAT"))).isEqualTo(Types.FloatType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("DOUBLE"))).isEqualTo(Types.DoubleType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("DECIMAL(18,4)")))
                .isEqualTo(Types.DecimalType.of(18, 4));
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("BOOLEAN"))).isEqualTo(Types.BooleanType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("DATE"))).isEqualTo(Types.DateType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("TIME"))).isEqualTo(Types.TimeType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("BINARY"))).isEqualTo(Types.BinaryType.get());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("UUID"))).isEqualTo(Types.UUIDType.get());
    }

    @Test
    void tc007TimestampRegressionAndNtz() {
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("TIMESTAMP")))
                .isEqualTo(Types.TimestampType.withZone());
        assertThat(IcebergTypeMapper.toIcebergType(DataType.parse("TIMESTAMP_NTZ")))
                .isEqualTo(Types.TimestampType.withoutZone());
    }

    @Test
    void tc008ColumnDescriptionBecomesFieldDoc() {
        Schema schema = IcebergTypeMapper.toIcebergSchema(List.of(
                new ColumnModel("id", DataType.parse("INT"), false, "Primary key."),
                new ColumnModel("name", DataType.parse("STRING"), true, "Test column.")));

        assertThat(schema.columns().get(0).doc()).isEqualTo("Primary key.");
        assertThat(schema.columns().get(1).doc()).isEqualTo("Test column.");
    }

    @Test
    void tc014IcebergTypeMapperIsPackagePrivateAndFinal() {
        assertThat(Modifier.isPublic(IcebergTypeMapper.class.getModifiers())).isFalse();
        assertThat(Modifier.isFinal(IcebergTypeMapper.class.getModifiers())).isTrue();
    }

    private static void assertField(
            Types.NestedField field,
            int expectedId,
            String expectedName,
            org.apache.iceberg.types.Type expectedType,
            boolean expectedOptional) {
        assertThat(field.fieldId()).isEqualTo(expectedId);
        assertThat(field.name()).isEqualTo(expectedName);
        assertThat(field.type()).isEqualTo(expectedType);
        assertThat(field.isOptional()).isEqualTo(expectedOptional);
    }
}
