package org.openmrs.module.stockmanagement.dao;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.Before;
import org.junit.Test;
import org.openmrs.api.context.Context;
import org.openmrs.api.db.hibernate.DbSessionFactory;
import org.openmrs.module.stockmanagement.api.dao.DispensingBoardQuery;
import org.openmrs.module.stockmanagement.api.dao.StockManagementDao;
import org.openmrs.module.stockmanagement.api.dto.DispensingBoardSearch;
import org.openmrs.test.BaseModuleContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;

/**
 * The Dispensing board query against the H2 standard test dataset: one statement per page, and the same
 * prescriptions fhir2's encountersWithMedicationRequests search would return.
 */
public class DispensingBoardQueryTest extends BaseModuleContextSensitiveTest {

	@Autowired
	DbSessionFactory dbSessionFactory;

	@Autowired
	@Qualifier("sessionFactory")
	SessionFactory sessionFactory;

	private StockManagementDao dao;

	@Before
	public void setup() {
		dao = new StockManagementDao();
		dao.setSessionFactory(dbSessionFactory);
		// fhir2 creates this table; the stock module's tests do not load fhir2
		Context.getAdministrationService().executeSQL(
		    "CREATE TABLE IF NOT EXISTS fhir_concept_source (fhir_concept_source_id INT PRIMARY KEY, "
		            + "concept_source_id INT, url VARCHAR(255))", false);
	}

	private static Object col(Object[] row, String name) {
		return row[DispensingBoardQuery.column(name)];
	}

	private static List<String> encounterUuids(List<Object[]> rows) {
		Set<String> uuids = new LinkedHashSet<>();
		for (Object[] row : rows) {
			uuids.add((String) col(row, "encounterUuid"));
		}
		return new ArrayList<>(uuids);
	}

	private List<String> sql(String query) {
		List<String> result = new ArrayList<>();
		for (List<Object> row : Context.getAdministrationService().executeSQL(query, true)) {
			result.add(String.valueOf(row.get(0)));
		}
		return result;
	}

	/** Encounters fhir2 counts: not voided, with a drug order that is not voided and not DISCONTINUE. */
	private static final String ALL_PRESCRIPTIONS = "select e.uuid from encounter e where e.voided = false and exists "
	        + "(select 1 from orders o join drug_order d on d.order_id = o.order_id where o.encounter_id = e.encounter_id "
	        + "and o.voided = false and o.order_action <> 'DISCONTINUE')";

	@Test
	public void shouldBuildThePageInOneStatement() {
		Statistics stats = sessionFactory.getStatistics();
		boolean enabled = stats.isStatisticsEnabled();
		stats.setStatisticsEnabled(true);
		stats.clear();

		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setLimit(100);
		List<Object[]> rows = dao.getDispensingBoardRows(search);

		assertThat(stats.getPrepareStatementCount(), is(1L));
		stats.setStatisticsEnabled(enabled);

		List<String> expected = sql(ALL_PRESCRIPTIONS);
		assertThat(expected, not(empty()));
		List<String> actual = encounterUuids(rows);
		assertThat(actual, hasSize(expected.size()));
		assertThat(new LinkedHashSet<>(actual), equalTo(new LinkedHashSet<>(sortedLike(actual, expected))));
		assertThat(((Number) col(rows.get(0), "totalCount")).intValue(), is(expected.size()));
	}

	@Test
	public void shouldReturnEveryDrugOrderOfTheEncounterWithItsDrugAndPrescriber() {
		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setLimit(100);
		List<Object[]> rows = dao.getDispensingBoardRows(search);

		// encounter 3 holds drug orders 1 and 111 (a revision of 1)
		List<String> orders = new ArrayList<>();
		for (Object[] row : rows) {
			if (col(row, "encounterUuid").equals(uuidOfEncounter(3))) {
				orders.add((String) col(row, "orderUuid"));
				assertThat(col(row, "drugUuid"), not(equalTo(null)));
				assertThat(col(row, "requesterUuid"), not(equalTo(null)));
				assertThat(col(row, "patientUuid"), equalTo(Context.getPatientService().getPatient(7).getUuid()));
			}
		}
		assertThat(orders, contains("921de0a3-05c4-444a-be03-e01b4c4b9142", "e1f95924-697a-11e3-bd76-0800271c1b75"));
	}

	@Test
	public void shouldPageNewestFirstAndKeepTheTotal() {
		DispensingBoardSearch all = new DispensingBoardSearch();
		all.setLimit(100);
		List<String> everything = encounterUuids(dao.getDispensingBoardRows(all));

		DispensingBoardSearch second = new DispensingBoardSearch();
		second.setStartIndex(1);
		second.setLimit(1);
		List<Object[]> rows = dao.getDispensingBoardRows(second);

		assertThat(encounterUuids(rows), contains(everything.get(1)));
		assertThat(((Number) col(rows.get(0), "totalCount")).intValue(), is(everything.size()));
	}

	@Test
	public void shouldLeaveOutPrescriptionsWithNothingLeftToDispenseWhenActive() {
		// every order in the dataset is either stopped or still open; complete the open ones of encounter 3
		Context.getAdministrationService().executeSQL(
		    "update orders set fulfiller_status = 'COMPLETED' where encounter_id = 3", false);
		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setActive(true);
		search.setLimit(100);

		List<String> active = encounterUuids(dao.getDispensingBoardRows(search));

		List<String> expected = sql(ALL_PRESCRIPTIONS + " and exists (select 1 from orders o join drug_order d on "
		        + "d.order_id = o.order_id where o.encounter_id = e.encounter_id and o.voided = false and "
		        + "o.order_action <> 'DISCONTINUE' and (o.date_stopped is null or o.date_stopped > now()) and "
		        + "(o.fulfiller_status is null or o.fulfiller_status not in ('COMPLETED', 'DECLINED')))");
		assertThat(active, not(contains(uuidOfEncounter(3))));
		assertThat(new LinkedHashSet<>(active), equalTo(new LinkedHashSet<>(sortedLike(active, expected))));
	}

	@Test
	public void shouldFilterByLocationAndPatientName() {
		String patientUuid = Context.getPatientService().getPatient(7).getUuid();
		String givenName = Context.getPatientService().getPatient(7).getGivenName();
		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setLimit(100);
		// any word may match; MariaDB compares case-insensitively, H2 does not
		search.setPatientSearchTerm("zzz " + givenName.substring(0, 3));

		List<Object[]> rows = dao.getDispensingBoardRows(search);

		assertThat(rows, not(empty()));
		List<Object> patients = new ArrayList<>();
		for (Object[] row : rows) {
			patients.add(col(row, "patientUuid"));
			assertThat((String) col(row, "patientName"), containsString(givenName));
		}
		assertThat(patients, everyItem(equalTo((Object) patientUuid)));

		search.setLocationUuids(Collections.singletonList("no-such-location"));
		assertThat(dao.getDispensingBoardRows(search), empty());
	}

	@Test
	public void shouldPackTheOrdersDispensesWithTheirFhirStatus() {
		Context.getAdministrationService().executeSQL(
		    "insert into concept_reference_source (concept_source_id, name, description, creator, date_created, retired, "
		            + "uuid) values (9001, 'HL7-MedicationDispenseStatus', '', 1, now(), false, 'dispense-status-source')",
		    false);
		Context.getAdministrationService().executeSQL(
		    "insert into fhir_concept_source (fhir_concept_source_id, concept_source_id, url) values "
		            + "(1, 9001, 'http://terminology.hl7.org/CodeSystem/medicationdispense-status')", false);
		Context.getAdministrationService().executeSQL(
		    "insert into concept_reference_term (concept_reference_term_id, concept_source_id, code, creator, "
		            + "date_created, retired, uuid) values (9001, 9001, 'completed', 1, now(), false, 'dispense-status-term')",
		    false);
		Context.getAdministrationService().executeSQL(
		    "insert into concept_reference_map (concept_map_id, concept_id, concept_reference_term_id, concept_map_type_id, "
		            + "creator, date_created, uuid) values (9001, 5089, 9001, (select concept_map_type_id from "
		            + "concept_map_type where uuid = '35543629-7d8c-11e1-909d-c80aa9edcf4e'), 1, now(), 'dispense-status-map')",
		    false);
		Context.getAdministrationService().executeSQL(
		    "insert into medication_dispense (uuid, patient_id, encounter_id, concept, drug_order_id, status, dispenser, "
		            + "date_handed_over, creator, date_created, voided) values ('dispense-1', 7, 3, 88, 111, 5089, 1, "
		            + "'2026-10-06 10:29:24', 1, now(), false)", false);
		DispensingBoardSearch search = new DispensingBoardSearch();
		search.setLimit(100);

		String packed = null;
		for (Object[] row : dao.getDispensingBoardRows(search)) {
			if ("e1f95924-697a-11e3-bd76-0800271c1b75".equals(col(row, "orderUuid"))) {
				packed = (String) col(row, "dispenses");
			}
		}

		String[] fields = packed.split(DispensingBoardQuery.FIELD_SEPARATOR, -1);
		assertThat(fields[0], is("dispense-1"));
		assertThat(fields[1], is("completed"));
		assertThat(fields[2], containsString("2026-10-06 10:29:24"));
		assertThat(fields[3], is(Context.getProviderService().getProvider(1).getUuid()));
	}

	private String uuidOfEncounter(int id) {
		return Context.getEncounterService().getEncounter(id).getUuid();
	}

	/** The expected uuids, in the order the board returned them (the set comparison is what matters). */
	private static List<String> sortedLike(List<String> actual, List<String> expected) {
		List<String> sorted = new ArrayList<>(expected);
		sorted.sort((a, b) -> {
			int ia = actual.indexOf(a), ib = actual.indexOf(b);
			return Integer.compare(ia < 0 ? Integer.MAX_VALUE : ia, ib < 0 ? Integer.MAX_VALUE : ib);
		});
		return sorted;
	}
}
