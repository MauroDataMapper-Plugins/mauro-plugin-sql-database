# Synthetic clinical query-lineage fixtures

These fixtures contain invented identifiers and text only. They are intended to exercise query-lineage analysis and DuckDB-backed query discovery; they are not clinical data and do not represent production de-identification practice.

The file-source schemas are `raw`, `redacted`, `linkage`, and `reference`. Raw files deliberately contain synthetic direct identifiers and unredacted narrative. The menu queries use raw values for unchanged codes, dates, statuses, and measurements, and join redacted record text using a stable event key; the raw identifying fields and original narrative are not projected into the menu outputs. They also join a shared patient identifier map and use one purpose-keyed code-to-label table. `reference.pathology_range` supplies numeric interpretation limits, which are distinct from the code labels.

The SQL files under `queries/menu` represent target relations in one `menu` schema: patient profile, allergies, pathology, surgery, medicines, and a combined clinical-event timeline. No query generates a patient pseudonym; each joins `linkage.patient_id_map` so the same de-identified identifier is used consistently.
