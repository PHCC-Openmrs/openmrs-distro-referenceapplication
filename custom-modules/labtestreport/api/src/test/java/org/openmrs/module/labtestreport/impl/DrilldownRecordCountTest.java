package org.openmrs.module.labtestreport.impl;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Date;
import java.util.List;

import org.junit.Test;
import org.openmrs.module.labtestreport.MonthlyHealthPromotionRow;
import org.openmrs.module.labtestreport.PatientRow;
import org.openmrs.module.labtestreport.RhActivityReportRow;
import org.openmrs.module.labtestreport.db.MonthlyHealthPromotionDAO;
import org.openmrs.module.labtestreport.db.RhActivityReportDAO;

/**
 * A drill-down lists each patient once, and its record counts must add up to the number clicked.
 */
public class DrilldownRecordCountTest {

	private static final String RH_ROW = "ancFirstVisitBeforeFirstTrimester";

	@Test
	public void rhActivityDrilldownShouldCountEveryEventOfAPatient() {
		RhActivityReportServiceImpl service = new RhActivityReportServiceImpl();
		service.setDao(new RhActivityReportDAO() {

			@Override
			public List<Object[]> getEvents(Date startDate, Date endDate, String locationUuid) {
				return Arrays.asList(new Object[] { RH_ROW, 1, "19-49", "F" }, new Object[] { RH_ROW, 1, "19-49", "F" },
				    new Object[] { RH_ROW, 2, "19-49", "F" }, new Object[] { RH_ROW, 1, "50-65", "F" },
				    new Object[] { "ancSecondVisit", 1, "19-49", "F" });
			}

			@Override
			public List<Object[]> getPatients(Collection<Integer> patientIds) {
				return patientRows(patientIds);
			}
		});

		RhActivityReportRow reportRow = service.getReport(null, null, null).stream()
		        .filter(row -> RH_ROW.equals(row.getIndicatorKey())).findFirst().get();
		List<PatientRow> cell = service.getPatientsForCell(RH_ROW, "F", "19-49", null, null, null);
		List<PatientRow> total = service.getPatientsForCell(RH_ROW, null, null, null, null, null);

		assertEquals(2, cell.size());
		assertEquals(2, cell.get(0).getRecordCount());
		assertEquals(1, cell.get(1).getRecordCount());
		assertEquals((long) reportRow.getCounts().get("19-49_F"), sum(cell));
		assertEquals(reportRow.getTotal(), sum(total));
	}

	@Test
	public void healthPromotionGrandTotalShouldCountAPatientOncePerReportRow() {
		MonthlyHealthPromotionServiceImpl service = new MonthlyHealthPromotionServiceImpl();
		service.setDao(new MonthlyHealthPromotionDAO() {

			@Override
			public List<Object[]> getEvents(String locationUuid) {
				return Arrays.asList(session(1, 10, "Individual", "Hygiene"),
				    // Same row again, spelled differently: still one.
				    session(1, 11, "Individual", "hygiene"), session(1, 12, "Group", "Hygiene"),
				    session(1, 13, "Individual", "Nutrition"), session(2, 14, "Individual", "Hygiene"));
			}

			@Override
			public List<Object[]> getPatients(Collection<Integer> patientIds) {
				return patientRows(patientIds);
			}
		});

		assertGrandTotalMatches(service, null, "all", 4);
		assertGrandTotalMatches(service, "individual", "individual", 3);
		assertGrandTotalMatches(service, "followUp", "followUp", 2);

		List<PatientRow> subjectRow = service.getPatientsForCell("individual", "Health", "Hygiene", null, null, null, null,
		    null);
		assertEquals(2, subjectRow.size());
		assertEquals(2, sum(subjectRow));
	}

	private static void assertGrandTotalMatches(MonthlyHealthPromotionServiceImpl service, String filter,
	        String drilldownType, long expected) {
		List<MonthlyHealthPromotionRow> report = service.getReport(null, null, null, filter, null, null);
		assertEquals(expected, report.get(report.size() - 1).getTotal());
		assertEquals(expected, sum(service.getPatientsForCell(drilldownType, null, null, null, null, null, null, null)));
	}

	private static Object[] session(int patientId, int encounterId, String type, String subject) {
		return new Object[] { patientId, encounterId, new Date(encounterId * 1000L), type, "Health", subject, 30, "F" };
	}

	private static List<Object[]> patientRows(Collection<Integer> patientIds) {
		List<Object[]> rows = new ArrayList<>();
		for (Integer id : patientIds) {
			rows.add(new Object[] { id, "uuid-" + id, "Given", "Family", "ID" + id, "F", null, null, "" });
		}
		return rows;
	}

	private static long sum(List<PatientRow> rows) {
		return rows.stream().mapToLong(PatientRow::getRecordCount).sum();
	}
}
