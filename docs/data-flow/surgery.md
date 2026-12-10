# Surgery: query data flow

The raw procedure code selects a lookup label and raw urgency is grouped; the report text comes from the redacted record. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    labels.label AS procedure_label,
    surgery.performed_at AS performed_at,
    CASE WHEN surgery.urgency = 'EMERGENCY' THEN 'URGENT' ELSE 'PLANNED' END AS urgency_group,
    redacted.report_text_redacted AS report_summary
FROM raw.surgery_report surgery
JOIN redacted.surgery_report redacted
  ON redacted.surgery_id = surgery.surgery_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = surgery.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'procedure'
 AND labels.value = surgery.procedure_code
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
    subgraph abstract_relation_1_0["menu.surgery"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["procedure_label"]
      abstract_output_1_0_2["performed_at"]
      abstract_output_1_0_3["urgency_group<br/><i>value domain: 'URGENT', 'PLANNED'</i>"]
      abstract_output_1_0_4["report_summary"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.surgery_report"]
      abstract_input_2_0_0["performed_at"]
      abstract_input_2_0_1["procedure_code"]
      abstract_input_2_0_2["source_patient_id"]
      abstract_input_2_0_3["surgery_id"]
      abstract_input_2_0_4["urgency"]
    end
  end
  subgraph abstract_schema_3["redacted"]
    subgraph abstract_relation_3_0["redacted.surgery_report"]
      abstract_input_3_0_0["report_text_redacted"]
      abstract_input_3_0_1["surgery_id"]
    end
  end
  subgraph abstract_schema_4["reference"]
    subgraph abstract_relation_4_0["reference.value_label"]
      abstract_input_4_0_0["label"]
      abstract_input_4_0_1["purpose"]
      abstract_input_4_0_2["value"]
    end
  end
  abstract_component["DataFlow: menu.surgery"]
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
  subgraph source_table_1["raw.surgery_report"]
    source_field_1_0["performed_at"]
    source_field_1_1["procedure_code"]
    source_field_1_2["source_patient_id"]
    source_field_1_3["surgery_id"]
    source_field_1_4["urgency"]
  end
  subgraph query_transform["DataFlow: menu.surgery"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    subgraph source_table_2["redacted.surgery_report"]
      source_field_2_0["report_text_redacted"]
      source_field_2_1["surgery_id"]
    end
    subgraph source_table_3["reference.value_label"]
      source_field_3_0["label"]
      source_field_3_1["purpose"]
      source_field_3_2["value"]
      lookup_filter_0["Lookup filter: purpose = 'procedure'"]
      lookup_filter_0_literal_0["'procedure'"]
      source_field_3_1 --> lookup_filter_0
      lookup_filter_0_literal_0 --> lookup_filter_0
    end
    pass_through_2(( ))
    output_mapping_3["Derive: urgency_group"]
    constant_0["'EMERGENCY'"]
  end
  subgraph target_table["menu.surgery"]
    target_field_0["patient_id"]
    target_field_1["procedure_label"]
    target_field_2["performed_at"]
    target_field_3["urgency_group<br/><i>value domain: 'URGENT', 'PLANNED'</i>"]
    target_field_4["report_summary"]
  end
  pass_through_2 --> target_field_2
  output_mapping_3 --> target_field_3
  source_field_0_0 --> target_field_0
  source_field_3_0 --> target_field_1
  source_field_1_0 --> pass_through_2
  source_field_1_4 --> output_mapping_3
  source_field_2_0 --> target_field_4
  source_field_1_3 -->|join match| source_field_2_1
  source_field_1_2 -->|join match| source_field_0_1
  source_field_1_1 -->|join match| source_field_3_2
  constant_0 --> output_mapping_3
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_0 schema_colour_2
  class source_field_1_4 schema_colour_2
  class source_field_1_3 schema_colour_2
  class source_field_1_2 schema_colour_2
  class source_field_1_1 schema_colour_2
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
```
