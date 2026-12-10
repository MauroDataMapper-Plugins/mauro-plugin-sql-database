SELECT
    ids.deidentified_patient_id AS patient_id,
    CASE
        WHEN 2025 - YEAR(patient.date_of_birth) < 18 THEN '0-17'
        WHEN 2025 - YEAR(patient.date_of_birth) < 40 THEN '18-39'
        WHEN 2025 - YEAR(patient.date_of_birth) < 65 THEN '40-64'
        ELSE '65+'
    END AS age_band,
    patient.sex AS sex,
    patient.region_code AS region_code
FROM raw.patient patient
JOIN linkage.patient_id_map ids
  ON ids.source_patient_id = patient.source_patient_id
