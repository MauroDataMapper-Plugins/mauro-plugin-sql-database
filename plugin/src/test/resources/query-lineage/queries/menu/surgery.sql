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
