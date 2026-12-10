package x.ruiz.playground.data.engineering.lakehouse.iceberg;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SpecFileDiscoveryTest {

    private static void touch(Path root, String relative) throws IOException {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x: 1\n");
    }

    @Test
    void tc002SelectsOnlyDomainAndTableFilesInSortedOrder(@TempDir Path root) throws IOException {
        for (String f : List.of("domain.yaml", "table.yaml", "table_a.yaml", "table_b.yml",
                "ci.yaml", "notes.yaml", "sub/domain.yml", ".git/domain.yaml")) {
            touch(root, f);
        }

        SpecFileDiscovery.DiscoveryResult result = SpecFileDiscovery.discover(root, List.of());

        assertThat(result.domainFiles()).containsExactly(root.resolve("domain.yaml"), root.resolve("sub/domain.yml"));
        assertThat(result.tableFiles()).containsExactly(
                root.resolve("table.yaml"), root.resolve("table_a.yaml"), root.resolve("table_b.yml"));
    }

    @Test
    void tc007EmptyDiscoveryIsEmpty(@TempDir Path root) throws IOException {
        assertThat(SpecFileDiscovery.discover(root, List.of()).isEmpty()).isTrue();
        touch(root, "ci.yaml");
        assertThat(SpecFileDiscovery.discover(null, List.of(root.resolve("ci.yaml"))).isEmpty()).isTrue();
    }

    @Test
    void explicitFilesMustExistAndOneInputIsRequired(@TempDir Path root) {
        assertThatThrownBy(() -> SpecFileDiscovery.discover(null, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SpecFileDiscovery.discover(root, List.of(Path.of("missing/table.yaml"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("missing");
        assertThatThrownBy(() -> SpecFileDiscovery.discover(root.resolve("nope"), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void explicitFilesAreDeduplicatedAndResolvedAgainstRoot(@TempDir Path root) throws IOException {
        touch(root, "a/table_x.yaml");
        touch(root, "a/domain.yaml");

        SpecFileDiscovery.DiscoveryResult result = SpecFileDiscovery.discover(root,
                List.of(Path.of("a/table_x.yaml"), Path.of("a/table_x.yaml"), Path.of("a/domain.yaml")));

        assertThat(result.tableFiles()).containsExactly(root.resolve("a/table_x.yaml"));
        assertThat(result.domainFiles()).containsExactly(root.resolve("a/domain.yaml"));
    }
}
