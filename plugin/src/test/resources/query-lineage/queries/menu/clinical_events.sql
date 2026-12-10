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
