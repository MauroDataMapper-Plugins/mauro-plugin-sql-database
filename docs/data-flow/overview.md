# Query-derived data flow overview

These diagrams are generated from entirely synthetic clinical fixtures; they contain no real patient data. Each arrow in this overview is a plain table-to-table flow: a source table is used by a query that produces a target table. It intentionally leaves out columns, query Components, joins and transformation details. The individual diagrams show each query's projected column boundary and its refinement. The queries use raw fields for unchanged values, redacted tables for scrubbed narrative, a shared patient-ID map and reference data.

```mermaid
flowchart LR
  subgraph overview_schema_0["linkage"]
    table_2["linkage.patient_id_map"]
  end
  subgraph overview_schema_1["menu"]
    table_4["menu.allergies"]
    table_11["menu.clinical_events"]
    table_12["menu.medicines"]
    table_14["menu.pathology"]
    table_16["menu.patient_profile"]
    table_17["menu.surgery"]
  end
  subgraph overview_schema_2["raw"]
    table_0["raw.allergy_event"]
    table_9["raw.medication_order"]
    table_5["raw.pathology_result"]
    table_15["raw.patient"]
    table_7["raw.surgery_report"]
  end
  subgraph overview_schema_3["redacted"]
    table_1["redacted.allergy_event"]
    table_10["redacted.medication_order"]
    table_6["redacted.pathology_result"]
    table_8["redacted.surgery_report"]
  end
  subgraph overview_schema_4["reference"]
    table_13["reference.pathology_range"]
    table_3["reference.value_label"]
  end
  table_0 --> table_4
  table_1 --> table_4
  table_2 --> table_4
  table_3 --> table_4
  table_0 --> table_11
  table_1 --> table_11
  table_2 --> table_11
  table_3 --> table_11
  table_5 --> table_11
  table_6 --> table_11
  table_7 --> table_11
  table_8 --> table_11
  table_9 --> table_11
  table_10 --> table_11
  table_9 --> table_12
  table_10 --> table_12
  table_2 --> table_12
  table_3 --> table_12
  table_5 --> table_14
  table_6 --> table_14
  table_2 --> table_14
  table_3 --> table_14
  table_13 --> table_14
  table_15 --> table_16
  table_2 --> table_16
  table_7 --> table_17
  table_8 --> table_17
  table_2 --> table_17
  table_3 --> table_17
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class table_0 schema_colour_2
  class table_1 schema_colour_3
  class table_2 schema_colour_0
  class table_3 schema_colour_4
  class table_4 schema_colour_1
  class table_5 schema_colour_2
  class table_6 schema_colour_3
  class table_7 schema_colour_2
  class table_8 schema_colour_3
  class table_9 schema_colour_2
  class table_10 schema_colour_3
  class table_11 schema_colour_1
  class table_12 schema_colour_1
  class table_13 schema_colour_4
  class table_14 schema_colour_1
  class table_15 schema_colour_2
  class table_16 schema_colour_1
  class table_17 schema_colour_1
```

## Column-level diagrams

- [Patient profile](patient-profile.md)
- [Allergies](allergies.md)
- [Pathology](pathology.md)
- [Surgery](surgery.md)
- [Medicines](medicines.md)
- [Clinical event timeline](clinical-events.md)
