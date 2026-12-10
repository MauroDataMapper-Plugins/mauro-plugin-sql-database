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
