# AGENTS.md (`sdk_lakehouse`)

Multi-module **Java 17** SDK (Maven) for declarative GitOps of lakehouse namespaces and tables across Apache Iceberg catalogs. All paths and commands below are relative to the repository root. `README.md` has the architecture diagram and design principles.

## Modules

| Module | Role | Depends on |
| :--- | :--- | :--- |
| `lakehouse-core` | Immutable domain `record`s (`Catalog` → `Namespace` → `Table` → `Column`), `ColumnType`, template-method managers, YAML parsing, exception hierarchy. Engine-agnostic | none |
| `lakehouse-iceberg` | Cloud-agnostic Iceberg adapter, `ServiceLoader` catalog SPI, built-ins `in_memory` / `generic` | core |
| `lakehouse-iceberg-aws` | Plugin: `local_minio`, `aws_rest` (S3FileIO) | iceberg |
| `lakehouse-iceberg-gcp` | Plugin: `gcp_biglake` (GCSFileIO, Google auth) | iceberg |

`lakehouse-iceberg` must stay free of AWS and GCP dependencies; cloud code belongs only in the plugin modules. Dependency and plugin versions are managed in the root `pom.xml` (no external parent POM).

## Commands

| Task | Command |
| :--- | :--- |
| All unit tests | `mvn clean test` |
| One module | `mvn test -pl lakehouse-core` (add `-am` for its dependencies) |
| One test | `mvn test -pl <module> -am -Dtest=<Class>#<method> -Dsurefire.failIfNoSpecifiedTests=false` |
| Strict Javadoc | `mvn test javadoc:javadoc -Ddoclint=all` |
| Local sandbox | `docker compose up -d` (REST catalog `:8181`, MinIO `:9000`/`:9001`, Spark Iceberg) |
| MinIO integration test (opt-in) | `mvn test -pl lakehouse-iceberg-aws -am -Dtest=IcebergRestCatalogIT -Dsurefire.failIfNoSpecifiedTests=false` |
| BigLake integration test (opt-in, needs ADC) | `mvn test -pl lakehouse-iceberg-gcp -am -Dtest=BigLakeRestCatalogIT -Dsurefire.failIfNoSpecifiedTests=false -Dbiglake.warehouse=gs://<bucket>/ -Dbiglake.project=<project>` |

The unit suite needs no Docker or cloud credentials; ITs are opt-in. The `Makefile` targets (`deploy`, `spark-sql`) are for the Spark sandbox only. Build and test with JDK 17 semantics (`release` is set via `java.version`).

## Rules that are easy to get wrong

- **Models are immutable and self-validating.** Invariants live in the `record` constructors; fail with the `LakehouseException` hierarchy, never raw exceptions.
- **Managers are template methods.** `TableManager` / `NamespaceManager` are `abstract` with `public final` `Path`-based methods that own YAML parsing; adapters extend them. Package-private helpers (`YamlFileModelManager`, `IcebergTypeMapper`) stay package-private.
- **Catalogs are provisioned externally**, never created from YAML. Managers enforce exact `catalog.name()` identity (`CatalogNotFoundException`).
- **New catalog backends are SPI providers** registered in `META-INF/services`, selected by `CATALOG_BACKEND`; don't branch on backend names inside `lakehouse-iceberg`.
- Packages follow `x.ruiz.playground.data.engineering.lakehouse.*`; see Spec 00 for visibility and naming.

## Specs & conventions

- Specs live at the monorepo root in `../../specs/sdk_lakehouse/NN_*.md` (one subdirectory per project, which the SDD PR reviewer scans); `../../specs/sdk_lakehouse/README.md` holds the generated index and roadmap (the index block may lag behind spec files, so list the directory for the truth). Specs are decision records: contracts only, no application code blocks, one Obsidian Violet Mermaid diagram; `Implemented` specs are frozen and changed by a new spec that declares `Supersedes`.
- Spec-backed work uses `spec-driven-implementation`; drafting and diff review use `spec-driven-development`. In SDD mode the user writes the implementation and tests; don't write them unless asked.
- Branches off `main` (`feat|fix|chore|docs|spec/<slug>`); the repo has also used `develop`. GitHub writes go through `gh-bot claude …`; never auto-merge.
- Ignore stray `* 2.*` duplicate files (sync copies); don't edit or commit them. `warehouse/` is local sandbox data.
- Behavior changes update `README.md` (and its changelog if present) alongside the code.
