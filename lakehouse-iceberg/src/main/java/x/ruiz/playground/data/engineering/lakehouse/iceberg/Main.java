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
     * @param args CLI flags ({@code --backend}, {@code --catalog}, {@code --prop}, {@code --props-file},
     *             {@code --root}, {@code --files})
     */
    public static void main(String[] args) {
        LakehouseCli.main(args);
    }
}
