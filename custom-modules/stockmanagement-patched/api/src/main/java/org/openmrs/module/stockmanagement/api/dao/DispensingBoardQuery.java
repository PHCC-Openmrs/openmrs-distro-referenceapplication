package org.openmrs.module.stockmanagement.api.dao;

import org.apache.commons.lang.StringUtils;
import org.hibernate.Query;
import org.openmrs.api.db.hibernate.DbSession;
import org.openmrs.module.stockmanagement.api.dto.DispensingBoardSearch;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The Dispensing prescriptions table in ONE SQL statement. fhir2's
 * {@code Encounter?_query=encountersWithMedicationRequests} builds the same page from about 1,800 statements
 * (every request, dispense, patient, practitioner and concept is translated on its own).
 * <p>
 * The inner query picks the page of encounters, newest first, and counts every match with
 * {@code COUNT(*) OVER ()}. The outer query returns one row per drug order of those encounters, the
 * patient, location, drug and prescriber filled in by correlated subqueries, and the order's dispenses
 * packed into one column. Rows come back in {@link #COLUMNS} order.
 * <p>
 * The filters match fhir2 4.2.0's:
 * <ul>
 * <li>an encounter counts when it has a drug order that is not voided and not a DISCONTINUE order;</li>
 * <li>"active" also needs that order to be not stopped yet and its fulfiller status to be neither
 * COMPLETED nor DECLINED;</li>
 * <li>a search term matches when any of its words starts a given, middle or family name, or when it is
 * an identifier;</li>
 * <li>locations are encounter locations, any of them.</li>
 * </ul>
 * The orders returned for an encounter are all its drug orders that are not voided and not DISCONTINUE,
 * like fhir2's MedicationRequest include, and the dispenses are those not voided.
 */
public class DispensingBoardQuery {
	
	/** Between the fields of one packed dispense, and between packed dispenses. */
	public static final String FIELD_SEPARATOR = "\u001f";
	
	public static final String ITEM_SEPARATOR = "\u001e";
	
	/** Packed dispense fields: uuid, FHIR status code, date handed over, dispenser provider uuid, name. */
	public static final String[] COLUMNS = { "encounterUuid", "encounterDatetime", "patientUuid", "patientName",
	        "identifierType", "identifier", "locationUuid", "locationName", "orderUuid", "dateActivated", "dateStopped",
	        "autoExpireDate", "fulfillerStatus", "drugUuid", "drugName", "conceptUuid", "conceptName", "drugNonCoded",
	        "requesterUuid", "requesterName", "quantity", "numRefills", "dispenses", "totalCount" };
	
	private static final String MEDICATION_DISPENSE_STATUS_SYSTEM = "http://terminology.hl7.org/CodeSystem/medicationdispense-status";
	
	/** concept_map_type SAME-AS. */
	private static final String SAME_AS_MAP_TYPE_UUID = "35543629-7d8c-11e1-909d-c80aa9edcf4e";
	
	private DispensingBoardQuery() {
	}
	
	public static int column(String name) {
		for (int i = 0; i < COLUMNS.length; i++) {
			if (COLUMNS[i].equals(name)) {
				return i;
			}
		}
		throw new IllegalArgumentException(name);
	}
	
	public static List<Object[]> run(DbSession session, DispensingBoardSearch search) {
		Map<String, Object> params = new LinkedHashMap<>();
		Map<String, List<String>> listParams = new LinkedHashMap<>();
		String sql = build(search, params, listParams);
		Query query = session.createSQLQuery(sql);
		for (Map.Entry<String, Object> param : params.entrySet()) {
			query.setParameter(param.getKey(), param.getValue());
		}
		for (Map.Entry<String, List<String>> param : listParams.entrySet()) {
			query.setParameterList(param.getKey(), param.getValue());
		}
		return query.list();
	}
	
	static String build(DispensingBoardSearch search, Map<String, Object> params, Map<String, List<String>> listParams) {
		String fs = "'" + FIELD_SEPARATOR + "'";
		String is = "'" + ITEM_SEPARATOR + "'";
		
		// a drug order fhir2 shows as a MedicationRequest
		String drugOrder = "o.voided = 0 AND o.order_action <> 'DISCONTINUE' "
		        + "AND EXISTS (SELECT 1 FROM drug_order dox WHERE dox.order_id = o.order_id)";
		
		StringBuilder where = new StringBuilder("e.voided = 0");
		where.append(" AND e.encounter_id IN (SELECT o.encounter_id FROM orders o WHERE ").append(drugOrder);
		if (search.isActive()) {
			where.append(" AND (o.date_stopped IS NULL OR o.date_stopped > CURRENT_TIMESTAMP)")
			        .append(" AND (o.fulfiller_status IS NULL OR o.fulfiller_status NOT IN ('COMPLETED', 'DECLINED'))");
		}
		where.append(")");
		if (search.getEncounterDateFrom() != null) {
			where.append(" AND e.encounter_datetime >= :dateFrom");
			params.put("dateFrom", search.getEncounterDateFrom());
		}
		if (!search.getLocationUuids().isEmpty()) {
			where.append(" AND e.location_id IN (SELECT l.location_id FROM location l WHERE l.uuid IN (:locations))");
			listParams.put("locations", search.getLocationUuids());
		}
		String term = StringUtils.trimToNull(search.getPatientSearchTerm());
		if (term != null) {
			List<String> nameTests = new ArrayList<>();
			int i = 0;
			for (String word : StringUtils.split(term, " \t,")) {
				String param = "word" + i++;
				params.put(param, escapeLike(word) + "%");
				nameTests.add("pn.given_name LIKE :" + param + " OR pn.middle_name LIKE :" + param
				        + " OR pn.family_name LIKE :" + param);
			}
			where.append(" AND (");
			if (!nameTests.isEmpty()) {
				where.append("EXISTS (SELECT 1 FROM person_name pn WHERE pn.person_id = e.patient_id AND pn.voided = 0 AND (")
				        .append(StringUtils.join(nameTests, " OR ")).append(")) OR ");
			}
			where.append("EXISTS (SELECT 1 FROM patient_identifier pi WHERE pi.patient_id = e.patient_id")
			        .append(" AND pi.voided = 0 AND pi.identifier LIKE :identifier))");
			params.put("identifier", escapeLike(term));
		}
		
		String page = "SELECT e.encounter_id, e.patient_id, e.location_id, e.encounter_datetime, "
		        + "COUNT(*) OVER () AS total_count FROM encounter e WHERE " + where
		        + " ORDER BY e.encounter_datetime DESC, e.encounter_id DESC LIMIT :limit OFFSET :startIndex";
		params.put("limit", search.getLimit());
		params.put("startIndex", search.getStartIndex());
		params.put("locale", search.getLocale());
		params.put("dispenseStatusSystem", MEDICATION_DISPENSE_STATUS_SYSTEM);
		params.put("sameAs", SAME_AS_MAP_TYPE_UUID);
		
		String patientName = fullName("pn", "pg.patient_id");
		String requesterName = providerName("o.orderer");
		String dispenserName = providerName("md.dispenser");
		String dispenseStatus = "(SELECT crt.code FROM concept_reference_map crm"
		        + " JOIN concept_reference_term crt ON crt.concept_reference_term_id = crm.concept_reference_term_id"
		        + " JOIN fhir_concept_source fcs ON fcs.concept_source_id = crt.concept_source_id"
		        + " JOIN concept_map_type cmt ON cmt.concept_map_type_id = crm.concept_map_type_id"
		        + " WHERE crm.concept_id = md.status AND fcs.url = :dispenseStatusSystem AND cmt.uuid = :sameAs"
		        + " ORDER BY crm.concept_map_id LIMIT 1)";
		String dispenses = "(SELECT GROUP_CONCAT(CONCAT(md.uuid, " + fs + ", COALESCE(" + dispenseStatus + ", ''), " + fs
		        + ", COALESCE(CAST(md.date_handed_over AS CHAR(30)), ''), " + fs
		        + ", COALESCE((SELECT pv.uuid FROM provider pv WHERE pv.provider_id = md.dispenser), ''), " + fs
		        + ", COALESCE(" + dispenserName + ", '')) ORDER BY md.medication_dispense_id SEPARATOR " + is + ")"
		        + " FROM medication_dispense md WHERE md.drug_order_id = o.order_id AND md.voided = 0)";
		String preferredIdentifier = "(SELECT pi.patient_identifier_id FROM patient_identifier pi"
		        + " WHERE pi.patient_id = pg.patient_id AND pi.voided = 0"
		        + " ORDER BY pi.preferred DESC, pi.patient_identifier_id LIMIT 1)";
		
		String[] select = { "e.uuid", "pg.encounter_datetime", "pp.uuid", patientName,
		        "(SELECT pit.name FROM patient_identifier pi JOIN patient_identifier_type pit"
		                + " ON pit.patient_identifier_type_id = pi.identifier_type WHERE pi.patient_identifier_id = "
		                + preferredIdentifier + ")",
		        "(SELECT pi.identifier FROM patient_identifier pi WHERE pi.patient_identifier_id = " + preferredIdentifier
		                + ")", "loc.uuid", "loc.name", "o.uuid", "o.date_activated", "o.date_stopped", "o.auto_expire_date",
		        "o.fulfiller_status", "dr.uuid", "dr.name", "c.uuid", conceptName("o.concept_id"), "dro.drug_non_coded",
		        "(SELECT pv.uuid FROM provider pv WHERE pv.provider_id = o.orderer)", requesterName, "dro.quantity",
		        "dro.num_refills", dispenses, "pg.total_count" };
		StringBuilder sql = new StringBuilder("SELECT ");
		for (int i = 0; i < select.length; i++) {
			sql.append(i == 0 ? "" : ", ").append(select[i]).append(" AS ").append(COLUMNS[i]);
		}
		sql.append(" FROM (").append(page).append(") pg")
		        .append(" JOIN encounter e ON e.encounter_id = pg.encounter_id")
		        .append(" JOIN person pp ON pp.person_id = pg.patient_id")
		        .append(" LEFT JOIN location loc ON loc.location_id = pg.location_id")
		        .append(" JOIN orders o ON o.encounter_id = pg.encounter_id AND ").append(drugOrder)
		        .append(" JOIN drug_order dro ON dro.order_id = o.order_id")
		        .append(" LEFT JOIN drug dr ON dr.drug_id = dro.drug_inventory_id")
		        .append(" LEFT JOIN concept c ON c.concept_id = o.concept_id")
		        .append(" ORDER BY pg.encounter_datetime DESC, pg.encounter_id DESC, o.order_id");
		return sql.toString();
	}
	
	/** PersonName.getFullName(): the non-blank parts, space separated; the preferred name first. */
	private static String fullName(String alias, String personIdExpression) {
		String a = alias + ".";
		return "(SELECT CONCAT_WS(' ', NULLIF(" + a + "prefix, ''), NULLIF(" + a + "given_name, ''), NULLIF(" + a
		        + "middle_name, ''), NULLIF(" + a + "family_name_prefix, ''), NULLIF(" + a + "family_name, ''), NULLIF("
		        + a + "family_name2, ''), NULLIF(" + a + "family_name_suffix, ''), NULLIF(" + a + "degree, ''))"
		        + " FROM person_name " + alias + " WHERE " + a + "person_id = " + personIdExpression + " AND " + a
		        + "voided = 0 ORDER BY " + a + "preferred DESC, " + a + "person_name_id LIMIT 1)";
	}
	
	/** Provider.getName(): the person's full name, or the provider's own name when there is no person. */
	private static String providerName(String providerIdExpression) {
		return "(SELECT COALESCE(" + fullName("ppn", "pv.person_id") + ", pv.name) FROM provider pv WHERE pv.provider_id = "
		        + providerIdExpression + ")";
	}
	
	/** The concept's name in the user's locale, preferred first, falling back to any name. */
	private static String conceptName(String conceptIdExpression) {
		return "(SELECT cn.name FROM concept_name cn WHERE cn.concept_id = " + conceptIdExpression + " AND cn.voided = 0"
		        + " ORDER BY CASE WHEN cn.locale = :locale AND cn.locale_preferred = 1 THEN 0"
		        + " WHEN cn.locale = :locale AND cn.concept_name_type = 'FULLY_SPECIFIED' THEN 1"
		        + " WHEN cn.locale = :locale THEN 2 WHEN cn.locale_preferred = 1 THEN 3 ELSE 4 END, cn.concept_name_id LIMIT 1)";
	}
	
	private static String escapeLike(String value) {
		return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
	}
}
