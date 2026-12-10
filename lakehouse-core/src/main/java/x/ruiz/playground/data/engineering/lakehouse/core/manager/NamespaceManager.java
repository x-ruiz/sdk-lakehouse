package x.ruiz.playground.data.engineering.lakehouse.core.manager;

import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidCatalogModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.exception.InvalidNamespaceModelException;
import x.ruiz.playground.data.engineering.lakehouse.core.model.CatalogModel;
import x.ruiz.playground.data.engineering.lakehouse.core.model.NamespaceModel;

import java.nio.file.Path;

/**
 * Engine-agnostic Template-Method base class for managing lakehouse namespaces from declarative
 * spec files and checking namespace existence.
 *
 * <p>File parsing and null-spec validation are enforced in the {@code final} public template methods
 * so calling libraries never interact with internal file parsers directly and subclasses implement
 * only {@link #doCreateNamespace(NamespaceModel)} and {@link #doNamespaceExists(NamespaceModel)}.
 */
public abstract class NamespaceManager {

    private final FileModelManager fileModelManager;

    /**
     * Constructs a {@code NamespaceManager} backed by the default internal YAML spec file manager.
     */
    protected NamespaceManager() {
        this(YamlFileModelManager.INSTANCE);
    }

    /**
     * Package-private constructor allowing internal tests and future format routers to supply
     * a custom {@link FileModelManager}.
     *
     * @param fileModelManager non-null file spec manager used to parse namespace definitions
     * @throws IllegalArgumentException if {@code fileModelManager} is null
     */
    NamespaceManager(FileModelManager fileModelManager) {
        if (fileModelManager == null) {
            throw new IllegalArgumentException("File model manager must not be null");
        }
        this.fileModelManager = fileModelManager;
    }

    /**
     * Parses and validates a declarative {@code domain.yaml} specification file using the
     * caller-supplied {@code catalog}, then delegates creation to {@link #doCreateNamespace(NamespaceModel)}.
     *
     * <p>If {@code catalog} is null, or file parsing or spec validation fails,
     * {@link #doCreateNamespace(NamespaceModel)} is never invoked.
     *
     * @param catalog    non-null target catalog model supplied by the pipeline/environment
     * @param sourcePath path to the {@code domain.yaml} specification file
     * @throws InvalidCatalogModelException
     *         if {@code catalog} is null
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.ModelParseException
     *         if {@code sourcePath} is null, unreadable, empty, or malformed YAML
     * @throws InvalidNamespaceModelException
     *         if the {@code domain} field is missing or invalid, or the internal file manager returns {@code null}
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogNotFoundException
     *         if the target catalog has not been provisioned by the platform
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogOperationException
     *         if the underlying catalog engine fails unexpectedly
     */
    public final void createNamespace(CatalogModel catalog, Path sourcePath) {
        if (catalog == null) {
            throw new InvalidCatalogModelException("Catalog model must not be null");
        }
        NamespaceModel spec = fileModelManager.parseNamespace(catalog, sourcePath);
        if (spec == null) {
            throw new InvalidNamespaceModelException("Parsed namespace model must not be null");
        }
        doCreateNamespace(spec);
    }

    /**
     * Parses a declarative {@code domain.yaml} specification file using the caller-supplied
     * {@code catalog} and checks whether the target namespace exists.
     *
     * @param catalog    non-null target catalog model supplied by the pipeline/environment
     * @param sourcePath path to the {@code domain.yaml} specification file
     * @return {@code true} if the namespace currently exists in the target catalog, {@code false} otherwise
     * @throws InvalidCatalogModelException
     *         if {@code catalog} is null
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.ModelParseException
     *         if {@code sourcePath} is null, unreadable, empty, or malformed YAML
     * @throws InvalidNamespaceModelException
     *         if the {@code domain} field is missing or invalid, or the internal file manager returns {@code null}
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogNotFoundException
     *         if the target catalog has not been provisioned by the platform
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogOperationException
     *         if the underlying catalog engine fails unexpectedly
     */
    public final boolean namespaceExists(CatalogModel catalog, Path sourcePath) {
        if (catalog == null) {
            throw new InvalidCatalogModelException("Catalog model must not be null");
        }
        NamespaceModel spec = fileModelManager.parseNamespace(catalog, sourcePath);
        return namespaceExists(spec);
    }

    /**
     * Checks whether the namespace identified by {@code spec} currently exists in its catalog.
     *
     * @param spec non-null namespace specification
     * @return {@code true} if the namespace exists, {@code false} otherwise
     * @throws InvalidNamespaceModelException if {@code spec} is null
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogNotFoundException
     *         if {@code spec.catalog()} has not been provisioned by the platform
     * @throws x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogOperationException
     *         if the underlying catalog engine fails unexpectedly
     */
    public final boolean namespaceExists(NamespaceModel spec) {
        if (spec == null) {
            throw new InvalidNamespaceModelException("Namespace model must not be null");
        }
        return doNamespaceExists(spec);
    }

    /**
     * Engine-specific hook to create the namespace represented by a validated {@link NamespaceModel}.
     *
     * <p>Implementations must be idempotent (no-op if the namespace already exists) and must throw
     * {@link x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogNotFoundException}
     * if {@code spec.catalog()} does not exist—never auto-creating missing catalogs.
     *
     * @param spec non-null, pre-validated namespace specification
     */
    protected abstract void doCreateNamespace(NamespaceModel spec);

    /**
     * Engine-specific hook to test whether a validated {@link NamespaceModel} exists in its catalog.
     *
     * <p>Implementations must fail fast with
     * {@link x.ruiz.playground.data.engineering.lakehouse.core.exception.CatalogNotFoundException}
     * if {@code spec.catalog()} has not been provisioned by the platform.
     *
     * @param spec non-null, pre-validated namespace specification
     * @return {@code true} if the namespace exists, {@code false} otherwise
     */
    protected abstract boolean doNamespaceExists(NamespaceModel spec);
}
