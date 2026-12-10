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
