-- One row per patient behind the clicked cell. recordCount is how many times the patient is counted in
-- that cell, so the list always adds up to the number clicked; the filters must match summary_report.sql.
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
  SELECT o.patient_id, COUNT(*) AS record_count
  FROM orders o
  JOIN test_order tord ON tord.order_id = o.order_id
  JOIN encounter e     ON e.encounter_id = o.encounter_id
  JOIN person p        ON p.person_id = o.patient_id
  WHERE o.voided = 0
    AND o.order_action <> 'DISCONTINUE'
    AND (o.fulfiller_status IS NULL OR o.fulfiller_status <> 'DECLINED')
    AND o.concept_id = :testConceptId
    AND (:gender IS NULL OR p.gender = :gender)
    AND (:startDate IS NULL OR e.encounter_datetime >= :startDate)
    AND (:endDate IS NULL OR e.encounter_datetime < DATE_ADD(:endDate, INTERVAL 1 DAY))
    AND (:locationUuid IS NULL OR e.location_id = (SELECT location_id FROM location WHERE uuid = :locationUuid))
    AND (
      :ageGroup IS NULL
      OR (:ageGroup = '0-4'   AND TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) BETWEEN 0  AND 4)
      OR (:ageGroup = '5-14'  AND TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) BETWEEN 5  AND 14)
      OR (:ageGroup = '15-18' AND TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) BETWEEN 15 AND 18)
      OR (:ageGroup = '19-49' AND TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) BETWEEN 19 AND 49)
      OR (:ageGroup = '50-65' AND TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) BETWEEN 50 AND 65)
      OR (:ageGroup = '65+'   AND (p.birthdate IS NULL OR TIMESTAMPDIFF(YEAR, p.birthdate, e.encounter_datetime) NOT BETWEEN 0 AND 65))
    )
  GROUP BY o.patient_id
) matched
JOIN person p ON p.person_id = matched.patient_id
LEFT JOIN person_name pn ON pn.person_id = p.person_id AND pn.voided = 0 AND pn.preferred = 1
ORDER BY familyName, givenName
