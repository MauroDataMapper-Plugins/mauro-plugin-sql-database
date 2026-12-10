# Allergies: query data flow

The raw allergy code selects a purpose-filtered lookup label; the reaction text comes from the redacted record. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    labels.label AS allergy_label,
    redacted.reaction_text_redacted AS reaction_summary,
    allergy.onset_date AS onset_date,
    CASE WHEN allergy.status = 'ACTIVE' THEN 'ACTIVE' ELSE 'INACTIVE' END AS allergy_status
FROM raw.allergy_event allergy
JOIN redacted.allergy_event redacted
  ON redacted.allergy_event_id = allergy.allergy_event_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = allergy.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'allergy'
 AND labels.value = allergy.allergy_code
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
    subgraph abstract_relation_1_0["menu.allergies"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["allergy_label"]
      abstract_output_1_0_2["reaction_summary"]
      abstract_output_1_0_3["onset_date"]
      abstract_output_1_0_4["allergy_status<br/><i>value domain: 'ACTIVE', 'INACTIVE'</i>"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.allergy_event"]
      abstract_input_2_0_0["allergy_code"]
      abstract_input_2_0_1["allergy_event_id"]
      abstract_input_2_0_2["onset_date"]
      abstract_input_2_0_3["source_patient_id"]
      abstract_input_2_0_4["status"]
    end
  end
  subgraph abstract_schema_3["redacted"]
    subgraph abstract_relation_3_0["redacted.allergy_event"]
      abstract_input_3_0_0["allergy_event_id"]
      abstract_input_3_0_1["reaction_text_redacted"]
    end
  end
  subgraph abstract_schema_4["reference"]
    subgraph abstract_relation_4_0["reference.value_label"]
      abstract_input_4_0_0["label"]
      abstract_input_4_0_1["purpose"]
      abstract_input_4_0_2["value"]
    end
  end
  abstract_component["DataFlow: menu.allergies"]
  abstract_input_2_0_0 --> abstract_component
  abstract_input_2_0_1 --> abstract_component
  abstract_input_2_0_2 --> abstract_component
  abstract_input_2_0_3 --> abstract_component
  abstract_input_2_0_4 --> abstract_component
  abstract_input_3_0_0 --> abstract_component
  abstract_input_3_0_1 --> abstract_component
  abstract_input_0_0_0 --> abstract_component
  abstract_input_0_0_1 --> abstract_component
  abstract_input_4_0_0 --> abstract_component
  abstract_input_4_0_1 --> abstract_component
  abstract_input_4_0_2 --> abstract_component
  abstract_component --> abstract_output_1_0_0
  abstract_component --> abstract_output_1_0_1
  abstract_component --> abstract_output_1_0_2
  abstract_component --> abstract_output_1_0_3
  abstract_component --> abstract_output_1_0_4
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class abstract_input_0_0_0 schema_colour_0
  class abstract_input_0_0_1 schema_colour_0
  class abstract_output_1_0_0 schema_colour_1
  class abstract_output_1_0_1 schema_colour_1
  class abstract_output_1_0_2 schema_colour_1
  class abstract_output_1_0_3 schema_colour_1
  class abstract_output_1_0_4 schema_colour_1
  class abstract_input_2_0_0 schema_colour_2
  class abstract_input_2_0_1 schema_colour_2
  class abstract_input_2_0_2 schema_colour_2
  class abstract_input_2_0_3 schema_colour_2
  class abstract_input_2_0_4 schema_colour_2
  class abstract_input_3_0_0 schema_colour_3
  class abstract_input_3_0_1 schema_colour_3
  class abstract_input_4_0_0 schema_colour_4
  class abstract_input_4_0_1 schema_colour_4
  class abstract_input_4_0_2 schema_colour_4
  class abstract_relation_2_0 schema_colour_2
  class abstract_relation_3_0 schema_colour_3
  class abstract_relation_0_0 schema_colour_0
  class abstract_relation_4_0 schema_colour_4
  class abstract_relation_1_0 schema_colour_1
```

## Refinement detail

```mermaid
flowchart LR
  subgraph source_table_1["raw.allergy_event"]
    source_field_1_0["allergy_code"]
    source_field_1_1["allergy_event_id"]
    source_field_1_2["onset_date"]
    source_field_1_3["source_patient_id"]
    source_field_1_4["status"]
  end
  subgraph query_transform["DataFlow: menu.allergies"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    subgraph source_table_2["redacted.allergy_event"]
      source_field_2_0["allergy_event_id"]
      source_field_2_1["reaction_text_redacted"]
    end
    subgraph source_table_3["reference.value_label"]
      source_field_3_0["label"]
      source_field_3_1["purpose"]
      source_field_3_2["value"]
      lookup_filter_0["Lookup filter: purpose = 'allergy'"]
      lookup_filter_0_literal_0["'allergy'"]
      source_field_3_1 --> lookup_filter_0
      lookup_filter_0_literal_0 --> lookup_filter_0
    end
    pass_through_3(( ))
    output_mapping_4["Derive: allergy_status"]
    constant_0["'ACTIVE'"]
  end
  subgraph target_table["menu.allergies"]
    target_field_0["patient_id"]
    target_field_1["allergy_label"]
    target_field_2["reaction_summary"]
    target_field_3["onset_date"]
    target_field_4["allergy_status<br/><i>value domain: 'ACTIVE', 'INACTIVE'</i>"]
  end
  pass_through_3 --> target_field_3
  output_mapping_4 --> target_field_4
  source_field_0_0 --> target_field_0
  source_field_3_0 --> target_field_1
  source_field_2_1 --> target_field_2
  source_field_1_2 --> pass_through_3
  source_field_1_4 --> output_mapping_4
  source_field_1_1 -->|join match| source_field_2_0
  source_field_1_3 -->|join match| source_field_0_1
  source_field_1_0 -->|join match| source_field_3_2
  constant_0 --> output_mapping_4
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_2 schema_colour_2
  class source_field_1_4 schema_colour_2
  class source_field_1_1 schema_colour_2
  class source_field_1_3 schema_colour_2
  class source_field_1_0 schema_colour_2
  class source_field_2_1 schema_colour_3
  class source_field_2_0 schema_colour_3
  class source_field_3_0 schema_colour_4
  class source_field_3_2 schema_colour_4
  class source_field_3_1 schema_colour_4
  class target_field_0 schema_colour_1
  class target_field_1 schema_colour_1
  class target_field_2 schema_colour_1
  class target_field_3 schema_colour_1
  class target_field_4 schema_colour_1
```
