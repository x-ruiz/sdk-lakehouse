package x.ruiz.playground.data.engineering.lakehouse.iceberg;

/**
 * Default JVM entry point delegating to {@link LakehouseCli}.
 */
public final class Main {

    private Main() {
    }

    /**
     * Delegates CLI execution to {@link LakehouseCli#main(String[])}.
     *
     * @param args CLI flags ({@code create-namespace} or {@code create-table} plus flags
     */
    public static void main(String[] args) {
        LakehouseCli.main(args);
    }
}
