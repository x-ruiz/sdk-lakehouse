# Specs

Specs are decision records: once `Implemented` they are frozen. A later change is a new spec that declares `Supersedes: NN §x`, and references only ever point to older specs. This file is the living map of what exists and what is planned.

## Index

<!-- spec-index:start -->
<!-- Generated from spec headers. Do not edit this block by hand. -->
| Spec | Title | Status | Depends On | Supersedes |
| :--- | :--- | :--- | :--- | :--- |
| [00](./00_project_structure_and_organization.md) | Repository Folder Structure & Class Organization | `Approved` | — | — |
| [01](./01_lakehouse_core_domain_models.md) | `lakehouse-core` Domain Models & Exception Hierarchy | `Approved` | 00 | — |
| [02](./02_lakehouse_core_managers_and_yaml.md) | `lakehouse-core` Template-Method Managers & YAML Parsing | `Approved` | 00, 01 | — |
| [03](./03_iceberg_core_adapter_and_spi.md) | `lakehouse-iceberg` Core Adapter & Catalog SPI | `Approved` | 00, 01, 02 | — |
| [04](./04_iceberg_aws_plugin.md) | `lakehouse-iceberg-aws` SPI Plugin (Local MinIO & AWS REST) | `Approved` | 00, 03 | — |
| [05](./05_iceberg_gcp_biglake_plugin.md) | `lakehouse-iceberg-gcp` BigLake REST SPI Plugin & Iceberg `1.10.1` Upgrade | `Approved` | 00, 03, 04 | — |
| [07](./07_required_descriptions.md) | Required Table & Column Descriptions | `Implemented` | 01, 02 | 06 §3, §4.4 |
| [08](./08_domain_yaml_namespace_manager.md) | `domain.yaml` Namespace Parsing & Pipeline Catalog Binding | `Implemented` | 01, 02, 03 | 02 §3, §4 |
| [09](./09_pipeline_cli_and_github_actions_bridge.md) | GitHub Actions Pipeline Bridge & Multi-Table Discovery | `Implemented` | 02, 03, 04, 05, 07, 08 | — |
<!-- spec-index:end -->
