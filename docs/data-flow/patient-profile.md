# Patient profile: query data flow

The output uses the shared de-identification map and derives a coarse age band from raw date of birth without exposing the date in the output. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    CASE
        WHEN 2025 - YEAR(patient.date_of_birth) < 18 THEN '0-17'
        WHEN 2025 - YEAR(patient.date_of_birth) < 40 THEN '18-39'
        WHEN 2025 - YEAR(patient.date_of_birth) < 65 THEN '40-64'
        ELSE '65+'
    END AS age_band,
    patient.sex AS sex,
    patient.region_code AS region_code
FROM raw.patient patient
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = patient.source_patient_id
````

## Projected abstract view

```mermaid
flowchart LR
  subgraph abstract_schema_0["linkage"]
    subgraph abstract_relation_0_0["linkage.patient_id_map"]
      abstract_input_0_0_0["deidentified_patient_id"]
      abstract_input_0_0_1["source_patient_id"]
    end
  end
  subgraph abstract_schema_1["menu"]
    subgraph abstract_relation_1_0["menu.patient_profile"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["age_band<br/><i>value domain: '0-17', '18-39', '40-64', '65+'</i>"]
      abstract_output_1_0_2["sex"]
      abstract_output_1_0_3["region_code"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.patient"]
      abstract_input_2_0_0["date_of_birth"]
      abstract_input_2_0_1["region_code"]
      abstract_input_2_0_2["sex"]
      abstract_input_2_0_3["source_patient_id"]
    end
  end
  abstract_component["DataFlow: menu.patient_profile"]
  abstract_input_2_0_0 --> abstract_component
  abstract_input_2_0_1 --> abstract_component
  abstract_input_2_0_2 --> abstract_component
  abstract_input_2_0_3 --> abstract_component
  abstract_input_0_0_0 --> abstract_component
  abstract_input_0_0_1 --> abstract_component
  abstract_component --> abstract_output_1_0_0
  abstract_component --> abstract_output_1_0_1
  abstract_component --> abstract_output_1_0_2
  abstract_component --> abstract_output_1_0_3
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  class abstract_input_0_0_0 schema_colour_0
  class abstract_input_0_0_1 schema_colour_0
  class abstract_output_1_0_0 schema_colour_1
  class abstract_output_1_0_1 schema_colour_1
  class abstract_output_1_0_2 schema_colour_1
  class abstract_output_1_0_3 schema_colour_1
  class abstract_input_2_0_0 schema_colour_2
  class abstract_input_2_0_1 schema_colour_2
  class abstract_input_2_0_2 schema_colour_2
  class abstract_input_2_0_3 schema_colour_2
  class abstract_relation_2_0 schema_colour_2
  class abstract_relation_0_0 schema_colour_0
  class abstract_relation_1_0 schema_colour_1
```

## Refinement detail

```mermaid
flowchart LR
  subgraph source_table_1["raw.patient"]
    source_field_1_0["date_of_birth"]
    source_field_1_1["region_code"]
    source_field_1_2["sex"]
    source_field_1_3["source_patient_id"]
  end
  subgraph query_transform["DataFlow: menu.patient_profile"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    output_mapping_1["Derive: age_band"]
    pass_through_2(( ))
    pass_through_3(( ))
    constant_0["2025"]
    constant_1["18"]
    constant_2["40"]
    constant_3["65"]
  end
  subgraph target_table["menu.patient_profile"]
    target_field_0["patient_id"]
    target_field_1["age_band<br/><i>value domain: '0-17', '18-39', '40-64', '65+'</i>"]
    target_field_2["sex"]
    target_field_3["region_code"]
  end
  output_mapping_1 --> target_field_1
  pass_through_2 --> target_field_2
  pass_through_3 --> target_field_3
  source_field_0_0 --> target_field_0
  source_field_1_0 --> output_mapping_1
  source_field_1_2 --> pass_through_2
  source_field_1_1 --> pass_through_3
  source_field_1_3 -->|join match| source_field_0_1
  constant_0 --> output_mapping_1
  constant_1 --> output_mapping_1
  constant_2 --> output_mapping_1
  constant_3 --> output_mapping_1
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_0 schema_colour_2
  class source_field_1_2 schema_colour_2
  class source_field_1_1 schema_colour_2
  class source_field_1_3 schema_colour_2
  class target_field_0 schema_colour_1
  class target_field_1 schema_colour_1
  class target_field_2 schema_colour_1
  class target_field_3 schema_colour_1
```
