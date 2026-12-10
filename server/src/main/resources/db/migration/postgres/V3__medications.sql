-- Per-clinic medication catalog. updated_by is an e-mail with no foreign key to users, like members (R-31).
CREATE TABLE IF NOT EXISTS medications (id BIGSERIAL PRIMARY KEY, uid VARCHAR(36) NOT NULL, clinic_id BIGINT NOT NULL, generic_name VARCHAR(80) NOT NULL, brand_name VARCHAR(80) NULL, concentration VARCHAR(80) NOT NULL, form VARCHAR(80) NOT NULL, route VARCHAR(80) NOT NULL, unit VARCHAR(80) NOT NULL, antimicrobial BOOLEAN NOT NULL, hidden BOOLEAN DEFAULT FALSE NOT NULL, updated_at BIGINT NOT NULL, updated_by VARCHAR(320) NOT NULL, CONSTRAINT fk_medications_clinic_id__id FOREIGN KEY (clinic_id) REFERENCES clinics(id) ON DELETE RESTRICT ON UPDATE RESTRICT);
CREATE UNIQUE INDEX medications_uid_unique ON medications (uid);
CREATE INDEX medications_clinic_id ON medications (clinic_id);
