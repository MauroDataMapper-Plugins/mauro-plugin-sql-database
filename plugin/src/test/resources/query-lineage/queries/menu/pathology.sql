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
