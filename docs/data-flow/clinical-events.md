# Clinical event timeline: query data flow

Four clinical domains are combined into a common timeline with one consistent de-identified patient identifier. These diagrams use synthetic fixture data only. The first is a projected abstract view: it shows every source column used by the query and the output columns, including inferred value domains, while leaving the internal process to the refinement. The second shows column mappings, constants, derivations and row selections or restrictions. A lookup filter and its inputs sit inside the relation it scopes; a derivation that has an explicit supporting-relation link sits inside that relation too. Lookup labels still flow directly to destination fields, and derivation inputs from other relations remain visible across the boundary. A simple one-column mapping gets an unlabelled pass-through point only when its source is outside the component; mappings from relations already inside it connect directly to the target. Exact `CASE` result values appear as the destination column's value domain. Each schema has a consistent colour across the diagrams. Columns are grouped inside their table areas.

## Query source

This is the synthetic SQL used to produce the data flow below. The tool does not include originating query text in catalogue metadata by default; this fixture is shown here to make the relationship between query and diagram concrete.

````sql
SELECT
    ids.deidentified_patient_id AS patient_id,
    allergy.onset_date AS event_date,
    'ALLERGY' AS event_type,
    labels.label AS event_label,
    redacted.reaction_text_redacted AS event_summary,
    allergy.allergy_event_id AS source_event_id
FROM raw.allergy_event allergy
JOIN redacted.allergy_event redacted
  ON redacted.allergy_event_id = allergy.allergy_event_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = allergy.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'allergy'
 AND labels.value = allergy.allergy_code

UNION ALL

SELECT
    ids.deidentified_patient_id AS patient_id,
    result.collected_at AS event_date,
    'PATHOLOGY' AS event_type,
    labels.label AS event_label,
    redacted.report_text_redacted AS event_summary,
    result.result_id AS source_event_id
FROM raw.pathology_result result
JOIN redacted.pathology_result redacted
  ON redacted.result_id = result.result_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = result.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'pathology'
 AND labels.value = result.test_code

UNION ALL

SELECT
    ids.deidentified_patient_id AS patient_id,
    surgery.performed_at AS event_date,
    'SURGERY' AS event_type,
    labels.label AS event_label,
    redacted.report_text_redacted AS event_summary,
    surgery.surgery_id AS source_event_id
FROM raw.surgery_report surgery
JOIN redacted.surgery_report redacted
  ON redacted.surgery_id = surgery.surgery_id
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = surgery.source_patient_id
LEFT JOIN reference.value_label labels
  ON labels.purpose = 'procedure'
 AND labels.value = surgery.procedure_code

UNION ALL

SELECT
    ids.deidentified_patient_id AS patient_id,
    medication.start_date AS event_date,
    'MEDICATION' AS event_type,
    labels.label AS event_label,
    redacted.instructions_redacted AS event_summary,
    medication.order_id AS source_event_id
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
    subgraph abstract_relation_1_0["menu.clinical_events"]
      abstract_output_1_0_0["patient_id"]
      abstract_output_1_0_1["event_date"]
      abstract_output_1_0_2["event_type<br/><i>value domain: 'ALLERGY', 'PATHOLOGY', 'SURGERY', 'MEDICATION'</i>"]
      abstract_output_1_0_3["event_label"]
      abstract_output_1_0_4["event_summary"]
      abstract_output_1_0_5["source_event_id"]
    end
  end
  subgraph abstract_schema_2["raw"]
    subgraph abstract_relation_2_0["raw.allergy_event"]
      abstract_input_2_0_0["allergy_code"]
      abstract_input_2_0_1["allergy_event_id"]
      abstract_input_2_0_2["onset_date"]
      abstract_input_2_0_3["source_patient_id"]
    end
    subgraph abstract_relation_2_1["raw.medication_order"]
      abstract_input_2_1_0["medication_code"]
      abstract_input_2_1_1["order_id"]
      abstract_input_2_1_2["source_patient_id"]
      abstract_input_2_1_3["start_date"]
    end
    subgraph abstract_relation_2_2["raw.pathology_result"]
      abstract_input_2_2_0["collected_at"]
      abstract_input_2_2_1["result_id"]
      abstract_input_2_2_2["source_patient_id"]
      abstract_input_2_2_3["test_code"]
    end
    subgraph abstract_relation_2_3["raw.surgery_report"]
      abstract_input_2_3_0["performed_at"]
      abstract_input_2_3_1["procedure_code"]
      abstract_input_2_3_2["source_patient_id"]
      abstract_input_2_3_3["surgery_id"]
    end
  end
  subgraph abstract_schema_3["redacted"]
    subgraph abstract_relation_3_0["redacted.allergy_event"]
      abstract_input_3_0_0["allergy_event_id"]
      abstract_input_3_0_1["reaction_text_redacted"]
    end
    subgraph abstract_relation_3_1["redacted.medication_order"]
      abstract_input_3_1_0["instructions_redacted"]
      abstract_input_3_1_1["order_id"]
    end
    subgraph abstract_relation_3_2["redacted.pathology_result"]
      abstract_input_3_2_0["report_text_redacted"]
      abstract_input_3_2_1["result_id"]
    end
    subgraph abstract_relation_3_3["redacted.surgery_report"]
      abstract_input_3_3_0["report_text_redacted"]
      abstract_input_3_3_1["surgery_id"]
    end
  end
  subgraph abstract_schema_4["reference"]
    subgraph abstract_relation_4_0["reference.value_label"]
      abstract_input_4_0_0["label"]
      abstract_input_4_0_1["purpose"]
      abstract_input_4_0_2["value"]
    end
  end
  abstract_component["DataFlow: menu.clinical_events"]
  abstract_input_2_0_0 --> abstract_component
  abstract_input_2_0_1 --> abstract_component
  abstract_input_2_0_2 --> abstract_component
  abstract_input_2_0_3 --> abstract_component
  abstract_input_3_0_0 --> abstract_component
  abstract_input_3_0_1 --> abstract_component
  abstract_input_0_0_0 --> abstract_component
  abstract_input_0_0_1 --> abstract_component
  abstract_input_4_0_0 --> abstract_component
  abstract_input_4_0_1 --> abstract_component
  abstract_input_4_0_2 --> abstract_component
  abstract_input_2_2_0 --> abstract_component
  abstract_input_2_2_1 --> abstract_component
  abstract_input_2_2_2 --> abstract_component
  abstract_input_2_2_3 --> abstract_component
  abstract_input_3_2_0 --> abstract_component
  abstract_input_3_2_1 --> abstract_component
  abstract_input_2_3_0 --> abstract_component
  abstract_input_2_3_1 --> abstract_component
  abstract_input_2_3_2 --> abstract_component
  abstract_input_2_3_3 --> abstract_component
  abstract_input_3_3_0 --> abstract_component
  abstract_input_3_3_1 --> abstract_component
  abstract_input_2_1_0 --> abstract_component
  abstract_input_2_1_1 --> abstract_component
  abstract_input_2_1_2 --> abstract_component
  abstract_input_2_1_3 --> abstract_component
  abstract_input_3_1_0 --> abstract_component
  abstract_input_3_1_1 --> abstract_component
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
  class abstract_input_2_1_0 schema_colour_2
  class abstract_input_2_1_1 schema_colour_2
  class abstract_input_2_1_2 schema_colour_2
  class abstract_input_2_1_3 schema_colour_2
  class abstract_input_2_2_0 schema_colour_2
  class abstract_input_2_2_1 schema_colour_2
  class abstract_input_2_2_2 schema_colour_2
  class abstract_input_2_2_3 schema_colour_2
  class abstract_input_2_3_0 schema_colour_2
  class abstract_input_2_3_1 schema_colour_2
  class abstract_input_2_3_2 schema_colour_2
  class abstract_input_2_3_3 schema_colour_2
  class abstract_input_3_0_0 schema_colour_3
  class abstract_input_3_0_1 schema_colour_3
  class abstract_input_3_1_0 schema_colour_3
  class abstract_input_3_1_1 schema_colour_3
  class abstract_input_3_2_0 schema_colour_3
  class abstract_input_3_2_1 schema_colour_3
  class abstract_input_3_3_0 schema_colour_3
  class abstract_input_3_3_1 schema_colour_3
  class abstract_input_4_0_0 schema_colour_4
  class abstract_input_4_0_1 schema_colour_4
  class abstract_input_4_0_2 schema_colour_4
  class abstract_relation_2_0 schema_colour_2
  class abstract_relation_3_0 schema_colour_3
  class abstract_relation_0_0 schema_colour_0
  class abstract_relation_4_0 schema_colour_4
  class abstract_relation_2_2 schema_colour_2
  class abstract_relation_3_2 schema_colour_3
  class abstract_relation_2_3 schema_colour_2
  class abstract_relation_3_3 schema_colour_3
  class abstract_relation_2_1 schema_colour_2
  class abstract_relation_3_1 schema_colour_3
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
  end
  subgraph source_table_2["raw.medication_order"]
    source_field_2_0["medication_code"]
    source_field_2_1["order_id"]
    source_field_2_2["source_patient_id"]
    source_field_2_3["start_date"]
  end
  subgraph source_table_3["raw.pathology_result"]
    source_field_3_0["collected_at"]
    source_field_3_1["result_id"]
    source_field_3_2["source_patient_id"]
    source_field_3_3["test_code"]
  end
  subgraph source_table_4["raw.surgery_report"]
    source_field_4_0["performed_at"]
    source_field_4_1["procedure_code"]
    source_field_4_2["source_patient_id"]
    source_field_4_3["surgery_id"]
  end
  subgraph query_transform["DataFlow: menu.clinical_events"]
    direction LR
    subgraph source_table_0["linkage.patient_id_map"]
      source_field_0_0["deidentified_patient_id"]
      source_field_0_1["source_patient_id"]
    end
    subgraph source_table_5["redacted.allergy_event"]
      source_field_5_0["allergy_event_id"]
      source_field_5_1["reaction_text_redacted"]
    end
    subgraph source_table_6["redacted.medication_order"]
      source_field_6_0["instructions_redacted"]
      source_field_6_1["order_id"]
    end
    subgraph source_table_7["redacted.pathology_result"]
      source_field_7_0["report_text_redacted"]
      source_field_7_1["result_id"]
    end
    subgraph source_table_8["redacted.surgery_report"]
      source_field_8_0["report_text_redacted"]
      source_field_8_1["surgery_id"]
    end
    subgraph source_table_9["reference.value_label"]
      source_field_9_0["label"]
      source_field_9_1["purpose"]
      source_field_9_2["value"]
      lookup_filter_0["Lookup filter: purpose = 'allergy'"]
      lookup_filter_0_literal_0["'allergy'"]
      lookup_filter_1["Lookup filter: purpose = 'pathology'"]
      lookup_filter_1_literal_0["'pathology'"]
      lookup_filter_2["Lookup filter: purpose = 'procedure'"]
      lookup_filter_2_literal_0["'procedure'"]
      lookup_filter_3["Lookup filter: purpose = 'medication'"]
      lookup_filter_3_literal_0["'medication'"]
      source_field_9_1 --> lookup_filter_0
      lookup_filter_0_literal_0 --> lookup_filter_0
      source_field_9_1 --> lookup_filter_1
      lookup_filter_1_literal_0 --> lookup_filter_1
      source_field_9_1 --> lookup_filter_2
      lookup_filter_2_literal_0 --> lookup_filter_2
      source_field_9_1 --> lookup_filter_3
      lookup_filter_3_literal_0 --> lookup_filter_3
    end
    output_mapping_1["Derive: event_date"]
    pass_through_2(( ))
    output_mapping_4["Derive: event_summary"]
    output_mapping_5["Derive: source_event_id"]
  end
  subgraph target_table["menu.clinical_events"]
    target_field_0["patient_id"]
    target_field_1["event_date<br/><i>derived from multiple inputs</i>"]
    target_field_2["event_type<br/><i>value domain: 'ALLERGY', 'PATHOLOGY', 'SURGERY', 'MEDICATION'</i>"]
    target_field_3["event_label"]
    target_field_4["event_summary<br/><i>derived from multiple inputs</i>"]
    target_field_5["source_event_id<br/><i>derived from multiple inputs</i>"]
  end
  output_mapping_1 --> target_field_1
  pass_through_2 --> target_field_2
  output_mapping_4 --> target_field_4
  output_mapping_5 --> target_field_5
  source_field_0_0 --> target_field_0
  source_field_1_2 --> output_mapping_1
  source_field_3_0 --> output_mapping_1
  source_field_4_0 --> output_mapping_1
  source_field_2_3 --> output_mapping_1
  source_field_9_0 --> target_field_3
  source_field_5_1 --> output_mapping_4
  source_field_7_0 --> output_mapping_4
  source_field_8_0 --> output_mapping_4
  source_field_6_0 --> output_mapping_4
  source_field_1_1 --> output_mapping_5
  source_field_3_1 --> output_mapping_5
  source_field_4_3 --> output_mapping_5
  source_field_2_1 --> output_mapping_5
  source_field_1_1 -->|join match| source_field_5_0
  source_field_1_3 -->|join match| source_field_0_1
  source_field_1_0 -->|join match| source_field_9_2
  source_field_3_1 -->|join match| source_field_7_1
  source_field_3_2 -->|join match| source_field_0_1
  source_field_3_3 -->|join match| source_field_9_2
  source_field_4_3 -->|join match| source_field_8_1
  source_field_4_2 -->|join match| source_field_0_1
  source_field_4_1 -->|join match| source_field_9_2
  source_field_2_1 -->|join match| source_field_6_1
  source_field_2_2 -->|join match| source_field_0_1
  source_field_2_0 -->|join match| source_field_9_2
  classDef schema_colour_0 fill:#ffd1d1,stroke:#9e2c2c,color:#172b4d
  classDef schema_colour_1 fill:#d1deff,stroke:#2c4d9e,color:#172b4d
  classDef schema_colour_2 fill:#ecffd1,stroke:#6f9e2c,color:#172b4d
  classDef schema_colour_3 fill:#ffd1f9,stroke:#9e2c90,color:#172b4d
  classDef schema_colour_4 fill:#d1fff7,stroke:#2c9e8b,color:#172b4d
  class source_field_0_0 schema_colour_0
  class source_field_0_1 schema_colour_0
  class source_field_1_2 schema_colour_2
  class source_field_1_1 schema_colour_2
  class source_field_1_3 schema_colour_2
  class source_field_1_0 schema_colour_2
  class source_field_2_3 schema_colour_2
  class source_field_2_1 schema_colour_2
  class source_field_2_2 schema_colour_2
  class source_field_2_0 schema_colour_2
  class source_field_3_0 schema_colour_2
  class source_field_3_1 schema_colour_2
  class source_field_3_2 schema_colour_2
  class source_field_3_3 schema_colour_2
  class source_field_4_0 schema_colour_2
  class source_field_4_3 schema_colour_2
  class source_field_4_2 schema_colour_2
  class source_field_4_1 schema_colour_2
  class source_field_5_1 schema_colour_3
  class source_field_5_0 schema_colour_3
  class source_field_6_0 schema_colour_3
  class source_field_6_1 schema_colour_3
  class source_field_7_0 schema_colour_3
  class source_field_7_1 schema_colour_3
  class source_field_8_0 schema_colour_3
  class source_field_8_1 schema_colour_3
  class source_field_9_0 schema_colour_4
  class source_field_9_2 schema_colour_4
  class source_field_9_1 schema_colour_4
  class target_field_0 schema_colour_1
  class target_field_1 schema_colour_1
  class target_field_2 schema_colour_1
  class target_field_3 schema_colour_1
  class target_field_4 schema_colour_1
  class target_field_5 schema_colour_1
```
