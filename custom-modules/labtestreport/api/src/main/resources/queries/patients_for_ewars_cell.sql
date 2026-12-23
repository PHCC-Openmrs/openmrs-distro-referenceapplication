-- One row per patient behind the clicked cell. recordCount is how many times the patient is counted in
-- that cell, so the list always adds up to the number clicked; the filters must match ewars_report.sql.
WITH ewars_map AS (
  SELECT 1  AS sort_order, 'Acute Respiratory Infections' AS label, 'Acute Respiratory Infections' AS concept_name
  UNION ALL SELECT 2,  'Acute watery Diarrhea',        'Acute Watery Diarrhea'
  UNION ALL SELECT 3,  'Acute flaccid paralysis',      'Acute Flaccid Paralysis'
  UNION ALL SELECT 4,  'Suspected Cholera',            'Suspected Cholera'
  UNION ALL SELECT 5,  'Suspected Measles',            'Suspected Measles'
  UNION ALL SELECT 6,  'Suspected Mumps',              'Suspected Mumps'
  UNION ALL SELECT 7,  'Suspected Diphtheria',         'Suspected Diptheria'
  UNION ALL SELECT 8,  'Acute Jaundice Syndrome',      'Acute Jaundice Syndrome'
  UNION ALL SELECT 9,  'Suspected Neonatal Tetanus',            'Suspected Neonatal Tetanus'
  UNION ALL SELECT 10, 'Suspected Shigellosis',        'Suspected Shigellosis'
  UNION ALL SELECT 11, 'Suspected Meningitis',         'Suspected Meningitis'
  UNION ALL SELECT 12, 'Suspected Tuberculosis',       'Suspected Tuberculosis'
  UNION ALL SELECT 13, 'Suspected Chickenpox',         'Suspected Chickenpox'
  UNION ALL SELECT 14, 'Ectoparasitic Skin Disease',   'Ectoparasitic Skin Disease'
  UNION ALL SELECT 15, 'Suspected Impetigo',           'Suspected Impetigo'
  UNION ALL SELECT 16, 'Unusual Communicable Disease/Event',                'Unusual Communicable Disease/Event'
),
ewars_concepts AS (
  SELECT em.sort_order, em.label, cn.concept_id
  FROM ewars_map em
  JOIN concept_name cn ON cn.name = em.concept_name
                       AND cn.locale = 'en'
                       AND cn.concept_name_type = 'FULLY_SPECIFIED'
                       AND cn.voided = 0
  JOIN concept c ON c.concept_id = cn.concept_id AND c.retired = 0
)
SELECT
  p.person_id                  AS patientId,
  p.uuid                       AS patientUuid,
  COALESCE(pn.given_name, '')  AS givenName,
  COALESCE(pn.family_name, '') AS familyName,
  -- Scalar subqueries (rather than plain joins) so a patient with more than one non-voided
  -- identifier/phone number doesn't appear twice in the list.
  (SELECT pi.identifier
     FROM patient_identifier pi
    WHERE pi.patient_id = p.person_id AND pi.voided = 0
    ORDER BY pi.preferred DESC, pi.patient_identifier_id
    LIMIT 1)                   AS identifier,
  p.gender                     AS sex,
  (SELECT pi_nid.identifier
     FROM patient_identifier pi_nid
    WHERE pi_nid.patient_id = p.person_id AND pi_nid.voided = 0
      AND pi_nid.identifier_type = (SELECT patient_identifier_type_id FROM patient_identifier_type WHERE name = 'National ID')
    ORDER BY pi_nid.preferred DESC, pi_nid.patient_identifier_id
    LIMIT 1)                   AS nationalId,
  (SELECT pa_phone.value
     FROM person_attribute pa_phone
    WHERE pa_phone.person_id = p.person_id AND pa_phone.voided = 0
      AND pa_phone.person_attribute_type_id = (SELECT person_attribute_type_id FROM person_attribute_type WHERE name = 'Phone Number')
    ORDER BY pa_phone.person_attribute_id
    LIMIT 1)                   AS phoneNumber,
  COALESCE(pn.middle_name, '') AS middleName,
  matched.record_count         AS recordCount
FROM (
  SELECT ed.patient_id, COUNT(*) AS record_count
  FROM (
    SELECT ed.diagnosis_coded AS concept_id, ed.patient_id, e.encounter_datetime AS event_date, e.location_id
    FROM encounter_diagnosis ed
    JOIN encounter e ON e.encounter_id = ed.encounter_id
    WHERE ed.voided = 0
    UNION ALL
    -- Conditions aren't tied to an encounter, so they're placed at the location of the visit the
    -- patient had open when the condition was recorded (NULL if none, i.e. only counted under all locations).
    SELECT cd.condition_coded, cd.patient_id, COALESCE(cd.onset_date, cd.date_created),
      (SELECT v.location_id
         FROM visit v
        WHERE v.patient_id = cd.patient_id AND v.voided = 0
          AND v.date_started <= cd.date_created
          AND (v.date_stopped IS NULL OR v.date_stopped >= cd.date_created)
        ORDER BY v.date_started DESC
        LIMIT 1)
    FROM conditions cd
    WHERE cd.voided = 0 AND cd.condition_coded IS NOT NULL
  ) ed
  JOIN person p ON p.person_id = ed.patient_id
  WHERE ed.concept_id IN (SELECT concept_id FROM ewars_concepts WHERE label = :diagnosisLabel)
    AND (:gender IS NULL OR p.gender = :gender)
    AND (:startDate IS NULL OR ed.event_date >= :startDate)
    AND (:endDate IS NULL OR ed.event_date < DATE_ADD(:endDate, INTERVAL 1 DAY))
    AND (:locationUuid IS NULL OR ed.location_id = (SELECT location_id FROM location WHERE uuid = :locationUuid))
    AND (
      :ageGroup IS NULL
      OR (:ageGroup = '0-4'   AND TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) BETWEEN 0  AND 4)
      OR (:ageGroup = '5-14'  AND TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) BETWEEN 5  AND 14)
      OR (:ageGroup = '15-18' AND TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) BETWEEN 15 AND 18)
      OR (:ageGroup = '19-49' AND TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) BETWEEN 19 AND 49)
      OR (:ageGroup = '50-65' AND TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) BETWEEN 50 AND 65)
      -- No (or an impossible) age counts as 65+, the same as in the report.
      OR (:ageGroup = '65+'   AND (p.birthdate IS NULL OR TIMESTAMPDIFF(YEAR, p.birthdate, ed.event_date) NOT BETWEEN 0 AND 65))
    )
  GROUP BY ed.patient_id
) matched
JOIN person p ON p.person_id = matched.patient_id
LEFT JOIN person_name pn ON pn.person_id = p.person_id AND pn.voided = 0 AND pn.preferred = 1
ORDER BY familyName, givenName
