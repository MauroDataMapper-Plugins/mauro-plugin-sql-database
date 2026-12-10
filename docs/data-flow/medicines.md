# Medicines: query data flow

The raw medication code selects a lookup label and active status is derived at a fixed snapshot date. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    labels.label AS medication_label,
    medication.dose AS dose,
    medication.route AS route,
    CASE
        WHEN medication.start_date <= DATE '2025-01-01'
         AND (medication.end_date IS NULL OR medication.end_date >= DATE '2025-01-01')
        THEN 'ACTIVE'
        ELSE 'INACTIVE'
    END AS status_at_snapshot,
    redacted.instructions_redacted AS instructions
FROM raw.medication_order medication
JOIN redacted.medication_order redacted
  ON redacted.order_id = medication.order_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = medication.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'medication'
 AND labels.value = medication.medication_code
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
    subgraph abstract_relation_1_0["menu.medicines"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["medication_label"]
      abstract_output_1_0_2["dose"]
      abstract_output_1_0_3["route"]
      abstract_output_1_0_4["status_at_snapshot<br/><i>value domain: 'ACTIVE', 'INACTIVE'</i>"]
      abstract_output_1_0_5["instructions"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.medication_order"]
      abstract_input_2_0_0["dose"]
      abstract_input_2_0_1["end_date"]
      abstract_input_2_0_2["medication_code"]
      abstract_input_2_0_3["order_id"]
      abstract_input_2_0_4["route"]
      abstract_input_2_0_5["source_patient_id"]
      abstract_input_2_0_6["start_date"]
    end
  end
  subgraph abstract_schema_3["redacted"]
    subgraph abstract_relation_3_0["redacted.medication_order"]
      abstract_input_3_0_0["instructions_redacted"]
      abstract_input_3_0_1["order_id"]
    end
  end
  subgraph abstract_schema_4["reference"]
    subgraph abstract_relation_4_0["reference.value_label"]
      abstract_input_4_0_0["label"]
      abstract_input_4_0_1["purpose"]
      abstract_input_4_0_2["value"]
    end
  end
  abstract_component["DataFlow: menu.medicines"]
  abstract_input_2_0_0 --> abstract_component
  abstract_input_2_0_1 --> abstract_component
  abstract_input_2_0_2 --> abstract_component
  abstract_input_2_0_3 --> abstract_component
  abstract_input_2_0_4 --> abstract_component
  abstract_input_2_0_5 --> abstract_component
  abstract_input_2_0_6 --> abstract_component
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
  abstract_component --> abstract_output_1_0_5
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
  class abstract_output_1_0_5 schema_colour_1
  class abstract_input_2_0_0 schema_colour_2
  class abstract_input_2_0_1 schema_colour_2
  class abstract_input_2_0_2 schema_colour_2
  class abstract_input_2_0_3 schema_colour_2
  class abstract_input_2_0_4 schema_colour_2
  class abstract_input_2_0_5 schema_colour_2
  class abstract_input_2_0_6 schema_colour_2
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
  subgraph source_table_1["raw.medication_order"]
    source_field_1_0["dose"]
    source_field_1_1["end_date"]
    source_field_1_2["medication_code"]
    source_field_1_3["order_id"]
    source_field_1_4["route"]
    source_field_1_5["source_patient_id"]
    source_field_1_6["start_date"]
  end
  subgraph query_transform["DataFlow: menu.medicines"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    subgraph source_table_2["redacted.medication_order"]
      source_field_2_0["instructions_redacted"]
      source_field_2_1["order_id"]
    end
    subgraph source_table_3["reference.value_label"]
      source_field_3_0["label"]
      source_field_3_1["purpose"]
      source_field_3_2["value"]
      lookup_filter_0["Lookup filter: purpose = 'medication'"]
      lookup_filter_0_literal_0["'medication'"]
      source_field_3_1 --> lookup_filter_0
      lookup_filter_0_literal_0 --> lookup_filter_0
    end
    pass_through_2(( ))
    pass_through_3(( ))
    output_mapping_4["Derive: status_at_snapshot"]
    constant_0["DATE '2025-01-01'"]
  end
  subgraph target_table["menu.medicines"]
    target_field_0["patient_id"]
    target_field_1["medication_label"]
    target_field_2["dose"]
    target_field_3["route"]
    target_field_4["status_at_snapshot<br/><i>value domain: 'ACTIVE', 'INACTIVE'</i>"]
    target_field_5["instructions"]
  end
  pass_through_2 --> target_field_2
  pass_through_3 --> target_field_3
  output_mapping_4 --> target_field_4
  source_field_0_0 --> target_field_0
  source_field_3_0 --> target_field_1
  source_field_1_0 --> pass_through_2
  source_field_1_4 --> pass_through_3
  source_field_1_6 --> output_mapping_4
  source_field_1_1 --> output_mapping_4
  source_field_2_0 --> target_field_5
  source_field_1_3 -->|join match| source_field_2_1
  source_field_1_5 -->|join match| source_field_0_1
  source_field_1_2 -->|join match| source_field_3_2
  constant_0 --> output_mapping_4
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_0 schema_colour_2
  class source_field_1_4 schema_colour_2
  class source_field_1_6 schema_colour_2
  class source_field_1_1 schema_colour_2
  class source_field_1_3 schema_colour_2
  class source_field_1_5 schema_colour_2
  class source_field_1_2 schema_colour_2
  class source_field_2_0 schema_colour_3
  class source_field_2_1 schema_colour_3
  class source_field_3_0 schema_colour_4
  class source_field_3_2 schema_colour_4
  class source_field_3_1 schema_colour_4
  class target_field_0 schema_colour_1
  class target_field_1 schema_colour_1
  class target_field_2 schema_colour_1
  class target_field_3 schema_colour_1
  class target_field_4 schema_colour_1
  class target_field_5 schema_colour_1
```
