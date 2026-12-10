-- H17: «Sin alergias conocidas», recorded apart from allergies never asked (R-43). Clinical data (R-14).
ALTER TABLE patient_clinical ADD no_known_allergies BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE patient_clinical_versions ADD no_known_allergies BOOLEAN DEFAULT FALSE NOT NULL;
