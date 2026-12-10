# Pathology: query data flow

The raw test code selects a label and reference range; the result band is derived from the raw value and those limits. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    labels.label AS test_label,
    result.numeric_value AS result_value,
    result.unit AS result_unit,
    CASE
        WHEN result.numeric_value < limits.low_limit THEN 'LOW'
        WHEN result.numeric_value > limits.high_limit THEN 'HIGH'
        ELSE 'IN_RANGE'
    END AS result_band,
    redacted.report_text_redacted AS report_summary
FROM raw.pathology_result result
JOIN redacted.pathology_result redacted
  ON redacted.result_id = result.result_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = result.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'pathology'
 AND labels.value = result.test_code
LEFT JOIN reference.pathology_range limits
  ON limits.test_code = result.test_code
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
    subgraph abstract_relation_1_0["menu.pathology"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["test_label"]
      abstract_output_1_0_2["result_value"]
      abstract_output_1_0_3["result_unit"]
      abstract_output_1_0_4["result_band<br/><i>value domain: 'LOW', 'HIGH', 'IN_RANGE'</i>"]
      abstract_output_1_0_5["report_summary"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.pathology_result"]
      abstract_input_2_0_0["numeric_value"]
      abstract_input_2_0_1["result_id"]
      abstract_input_2_0_2["source_patient_id"]
      abstract_input_2_0_3["test_code"]
      abstract_input_2_0_4["unit"]
    end
  end
  subgraph abstract_schema_3["redacted"]
    subgraph abstract_relation_3_0["redacted.pathology_result"]
      abstract_input_3_0_0["report_text_redacted"]
      abstract_input_3_0_1["result_id"]
    end
  end
  subgraph abstract_schema_4["reference"]
    subgraph abstract_relation_4_0["reference.pathology_range"]
      abstract_input_4_0_0["high_limit"]
      abstract_input_4_0_1["low_limit"]
      abstract_input_4_0_2["test_code"]
    end
    subgraph abstract_relation_4_1["reference.value_label"]
      abstract_input_4_1_0["label"]
      abstract_input_4_1_1["purpose"]
      abstract_input_4_1_2["value"]
    end
  end
  abstract_component["DataFlow: menu.pathology"]
  abstract_input_2_0_0 --> abstract_component
  abstract_input_2_0_1 --> abstract_component
  abstract_input_2_0_2 --> abstract_component
  abstract_input_2_0_3 --> abstract_component
  abstract_input_2_0_4 --> abstract_component
  abstract_input_3_0_0 --> abstract_component
  abstract_input_3_0_1 --> abstract_component
  abstract_input_0_0_0 --> abstract_component
  abstract_input_0_0_1 --> abstract_component
  abstract_input_4_1_0 --> abstract_component
  abstract_input_4_1_1 --> abstract_component
  abstract_input_4_1_2 --> abstract_component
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
  class abstract_input_3_0_0 schema_colour_3
  class abstract_input_3_0_1 schema_colour_3
  class abstract_input_4_0_0 schema_colour_4
  class abstract_input_4_0_1 schema_colour_4
  class abstract_input_4_0_2 schema_colour_4
  class abstract_input_4_1_0 schema_colour_4
  class abstract_input_4_1_1 schema_colour_4
  class abstract_input_4_1_2 schema_colour_4
  class abstract_relation_2_0 schema_colour_2
  class abstract_relation_3_0 schema_colour_3
  class abstract_relation_0_0 schema_colour_0
  class abstract_relation_4_1 schema_colour_4
  class abstract_relation_4_0 schema_colour_4
  class abstract_relation_1_0 schema_colour_1
```

## Refinement detail

```mermaid
flowchart LR
  subgraph source_table_1["raw.pathology_result"]
    source_field_1_0["numeric_value"]
    source_field_1_1["result_id"]
    source_field_1_2["source_patient_id"]
    source_field_1_3["test_code"]
    source_field_1_4["unit"]
  end
  subgraph query_transform["DataFlow: menu.pathology"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    subgraph source_table_2["redacted.pathology_result"]
      source_field_2_0["report_text_redacted"]
      source_field_2_1["result_id"]
    end
    subgraph source_table_3["reference.pathology_range"]
      source_field_3_0["high_limit"]
      source_field_3_1["low_limit"]
      source_field_3_2["test_code"]
      output_mapping_4["Derive: result_band"]
      source_field_3_1 --> output_mapping_4
      source_field_3_0 --> output_mapping_4
    end
    subgraph source_table_4["reference.value_label"]
      source_field_4_0["label"]
      source_field_4_1["purpose"]
      source_field_4_2["value"]
      lookup_filter_0["Lookup filter: purpose = 'pathology'"]
      lookup_filter_0_literal_0["'pathology'"]
      source_field_4_1 --> lookup_filter_0
      lookup_filter_0_literal_0 --> lookup_filter_0
    end
    pass_through_2(( ))
    pass_through_3(( ))
  end
  subgraph target_table["menu.pathology"]
    target_field_0["patient_id"]
    target_field_1["test_label"]
    target_field_2["result_value"]
    target_field_3["result_unit"]
    target_field_4["result_band<br/><i>value domain: 'LOW', 'HIGH', 'IN_RANGE'</i>"]
    target_field_5["report_summary"]
  end
  pass_through_2 --> target_field_2
  pass_through_3 --> target_field_3
  output_mapping_4 --> target_field_4
  source_field_0_0 --> target_field_0
  source_field_4_0 --> target_field_1
  source_field_1_0 --> pass_through_2
  source_field_1_4 --> pass_through_3
  source_field_1_0 --> output_mapping_4
  source_field_2_0 --> target_field_5
  source_field_1_1 -->|join match| source_field_2_1
  source_field_1_2 -->|join match| source_field_0_1
  source_field_1_3 -->|join match| source_field_4_2
  source_field_1_3 -->|join match| source_field_3_2
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_0 schema_colour_2
  class source_field_1_4 schema_colour_2
  class source_field_1_1 schema_colour_2
  class source_field_1_2 schema_colour_2
  class source_field_1_3 schema_colour_2
  class source_field_2_0 schema_colour_3
  class source_field_2_1 schema_colour_3
  class source_field_3_1 schema_colour_4
  class source_field_3_0 schema_colour_4
  class source_field_3_2 schema_colour_4
  class source_field_4_0 schema_colour_4
  class source_field_4_2 schema_colour_4
  class source_field_4_1 schema_colour_4
  class target_field_0 schema_colour_1
  class target_field_1 schema_colour_1
  class target_field_2 schema_colour_1
  class target_field_3 schema_colour_1
  class target_field_4 schema_colour_1
  class target_field_5 schema_colour_1
```
